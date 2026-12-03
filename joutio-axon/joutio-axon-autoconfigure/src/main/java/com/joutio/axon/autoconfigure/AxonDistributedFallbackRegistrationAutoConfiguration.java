package com.joutio.axon.autoconfigure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.client.discovery.composite.CompositeDiscoveryClient;
import org.springframework.cloud.client.discovery.event.HeartbeatEvent;
import org.springframework.cloud.client.discovery.simple.SimpleDiscoveryClient;
import org.springframework.cloud.client.discovery.simple.SimpleDiscoveryClientAutoConfiguration;
import org.springframework.cloud.client.serviceregistry.Registration;
import org.springframework.context.ApplicationListener;
import org.springframework.cloud.client.discovery.event.InstanceRegisteredEvent;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

@AutoConfiguration
@ConditionalOnClass(Registration.class)
@AutoConfigureAfter(SimpleDiscoveryClientAutoConfiguration.class)
@EnableScheduling
public class AxonDistributedFallbackRegistrationAutoConfiguration {

    private static final Logger logger =
            LoggerFactory.getLogger(AxonDistributedFallbackRegistrationAutoConfiguration.class);

    /**
     * Fallback Registration : ne s'active que si aucun Registration n'existe déjà.
     *
     * <p>Spring Cloud Kubernetes ne fournit <b>pas</b> de {@code Registration} (en Kubernetes,
     * l'enregistrement est géré par la plateforme, cf. sa documentation « Service Registry
     * Implementation »). Ce fallback est donc la source du {@code Registration} pour le
     * {@code SpringCloudCommandRouter} d'Axon — y compris en production.</p>
     *
     * <p>L'adresse du {@code Registration} doit correspondre à celle annoncée par le
     * {@code DiscoveryClient}, sinon le routeur traite l'instance locale comme distante :
     * il récupère ses capacités par HTTP ({@code /command-capabilities}) au lieu de la mémoire,
     * et si ce handshake n'est pas prêt (démarrage), le nœud local se déclare incapable
     * ({@code No node known to accept command}). En Kubernetes on utilise donc l'IP locale du
     * pod ({@code spring.cloud.client.ip-address}) ; en local (SimpleDiscoveryClient) on garde
     * {@code localhost} pour matcher {@code spring.cloud.discovery.client.simple.instances}.</p>
     */
    @Bean
    @ConditionalOnMissingBean(Registration.class)
    public Registration axonDistributedFallbackRegistration(
            Environment environment,
            @Value("${spring.application.name:axon-distributed-application}") String serviceId,
            @Value("${server.port:8080}") int port) {
        String host = LocalAddress.resolve(environment);
        logger.info("Axon fallback Registration: serviceId={}, host={}, port={}", serviceId, host, port);
        return new SimpleRegistration(serviceId, host, port);
    }

    /**
     * Publie l'{@code InstanceRegisteredEvent} du {@code Registration} de repli quand l'application
     * est prête.
     *
     * <p>Sans cet événement, le {@code SpringCloudCommandRouter} se nomme {@code SERVICE[LOCAL]} dans
     * son propre anneau, alors que ses pairs le nomment par son URI : avec deux répliques, une
     * réplique et le BFF n'envoient pas une même partie au même pod (conflits de séquence, caches
     * d'agrégats divergents). Un registre de services (Eureka, Consul) publie cet événement ; ni la
     * découverte Kubernetes ni la Simple Discovery ne le font.</p>
     */
    @Bean
    public FallbackRegistrationPublisher fallbackRegistrationPublisher(Registration registration,
                                                                       ApplicationEventPublisher publisher) {
        return new FallbackRegistrationPublisher(registration, publisher);
    }

    /**
     * SimpleDiscoveryClient est passif : il ne publie jamais de HeartbeatEvent tout seul. On émet
     * donc un HeartbeatEvent périodique ({@code axon.distributed.spring-cloud.heartbeat-interval},
     * 30 s par défaut du SDK) dès qu'un SimpleDiscoveryClient est présent, y compris encapsulé dans
     * un CompositeDiscoveryClient.
     *
     * <p>C'est aussi le cas en prod : Spring Cloud Commons ajoute toujours un SimpleDiscoveryClient
     * au CompositeDiscoveryClient, à côté de la découverte Kubernetes. Chaque heartbeat fait relire
     * les capacités de tous les pairs (HTTP {@code /command-capabilities} et gRPC
     * {@code Capabilities}) : son intervalle fixe le coût au repos du bus, qui croît avec le carré
     * du nombre de pods.</p>
     */
    @Bean
    public SimpleDiscoveryHeartbeatEmitter simpleDiscoveryHeartbeatEmitter(
            ObjectProvider<DiscoveryClient> discoveryClientProvider,
            ApplicationEventPublisher publisher) {

        boolean usesSimpleDiscovery = discoveryClientProvider.stream()
                .anyMatch(this::containsSimpleDiscoveryClient);

        if (usesSimpleDiscovery) {
            SimpleDiscoveryHeartbeatEmitter emitter = new SimpleDiscoveryHeartbeatEmitter(publisher);
            emitter.emitHeartbeat();
            return emitter;
        } else {
            return null;
        }
    }

    private boolean containsSimpleDiscoveryClient(DiscoveryClient client) {
        if (client instanceof SimpleDiscoveryClient) {
            return true;
        }
        if (client instanceof CompositeDiscoveryClient composite) {
            List<DiscoveryClient> delegates = composite.getDiscoveryClients();
            return delegates.stream().anyMatch(SimpleDiscoveryClient.class::isInstance);
        }
        return false;
    }

    public record SimpleRegistration(String serviceId, String host, int port) implements Registration {

        @Override
        public String getServiceId() {
            return serviceId;
        }

        @Override
        public String getHost() {
            return host;
        }

        @Override
        public int getPort() {
            return port;
        }

        @Override
        public boolean isSecure() {
            return false;
        }

        @Override
        public URI getUri() {
            return URI.create("http://" + host + ":" + port);
        }

        @Override
        public Map<String, String> getMetadata() {
            return Collections.emptyMap();
        }
    }

    public static class SimpleDiscoveryHeartbeatEmitter {

        private final ApplicationEventPublisher publisher;
        private final AtomicInteger heartbeatState = new AtomicInteger(0);

        SimpleDiscoveryHeartbeatEmitter(ApplicationEventPublisher publisher) {
            this.publisher = publisher;
        }

        /**
         * SimpleDiscoveryClient ne publie pas de HeartbeatEvent nativement (contrairement
         * à Eureka/Consul/Kubernetes). On ré-émet donc périodiquement un heartbeat pour que
         * le {@code SpringCloudCommandRouter} rafraîchisse ses capacités de routage dès que
         * les autres noeuds sont disponibles (sans cela, un service démarré avant ses pairs
         * reste bloqué sur la liste découverte au boot → {@code No node known to accept command}).
         */
        @Scheduled(
                fixedDelayString = "${axon.distributed.spring-cloud.heartbeat-interval:30000}",
                initialDelayString = "${axon.distributed.spring-cloud.heartbeat-interval:30000}")
        public void emitHeartbeat() {
            publisher.publishEvent(new HeartbeatEvent(this, heartbeatState.incrementAndGet()));
        }
    }

    public static class FallbackRegistrationPublisher implements ApplicationListener<ApplicationReadyEvent> {

        private final Registration registration;
        private final ApplicationEventPublisher publisher;

        FallbackRegistrationPublisher(Registration registration, ApplicationEventPublisher publisher) {
            this.registration = registration;
            this.publisher = publisher;
        }

        @Override
        public void onApplicationEvent(ApplicationReadyEvent event) {
            // Un vrai registre publie déjà l'événement : seul le Registration de repli est concerné.
            if (registration instanceof SimpleRegistration) {
                logger.info("Instance locale enregistrée dans le bus de commandes: {}", registration.getUri());
                publisher.publishEvent(new InstanceRegisteredEvent<>(this, registration));
            }
        }
    }
}
