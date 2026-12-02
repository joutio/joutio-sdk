package com.joutio.axon.autoconfigure;

import com.joutio.axon.console.CommandActivityTracker;
import com.joutio.axon.console.ConsoleAgent;
import com.joutio.axon.console.ConsoleController;
import com.joutio.axon.console.ConsoleEventStoreController;
import com.joutio.axon.console.ConsoleEventStoreService;
import com.joutio.axon.console.ConsoleState;
import com.joutio.axon.console.JoutioAxonConsoleProperties;
import com.joutio.axon.console.ProcessorLagMonitor;
import com.joutio.axon.console.TokenClaims;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.axonframework.commandhandling.CommandBus;
import com.joutio.axon.grpc.membership.Membership;
import org.axonframework.config.Configuration;
import org.axonframework.eventhandling.EventMessage;
import org.axonframework.eventhandling.EventProcessor;
import org.axonframework.eventsourcing.eventstore.EventStore;
import org.axonframework.messaging.deadletter.SequencedDeadLetterQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import javax.sql.DataSource;
import java.util.Map;

/**
 * Console d'exploitation Axon (équivalent fonctionnel open source de la Axoniq Platform) :
 *
 * <ul>
 *     <li>{@link ConsoleState} — lecture de l'état local (processors, segments, DLQ) ;</li>
 *     <li>{@link ConsoleAgent} — push périodique M2M vers {@code joutio-console}
 *     ({@code joutio.axon.console.enabled=true}, défaut {@code false}) ;</li>
 *     <li>{@link ConsoleController} — API interne {@code /internal/console/**} (jamais ingressed,
 *     JWT M2M requis) consommée par le service console ;</li>
 *     <li>{@link ProcessorLagMonitor} — lag des segments tenus par le pod, recalculé à chaque intervalle de
 *     l'agent ;</li>
 *     <li>{@link TokenClaims} — lecture du token store partagé (qui tient quel segment) ;</li>
 *     <li>jauges Micrometer {@code joutio.axon.console.*} (DLQ, caught-up, replay, lag).</li>
 * </ul>
 */
@AutoConfiguration
@ConditionalOnClass({Configuration.class, RestController.class})
@EnableConfigurationProperties(JoutioAxonConsoleProperties.class)
public class AxonConsoleAutoConfiguration {

    private static final Logger logger = LoggerFactory.getLogger(AxonConsoleAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    public ConsoleState consoleState(ObjectProvider<Configuration> configurationProvider,
                                     Environment environment,
                                     ObjectProvider<BuildProperties> buildProperties,
                                     JoutioAxonConsoleProperties properties,
                                     ObjectProvider<Membership> membership,
                                     ObjectProvider<TokenClaims> tokenClaims,
                                     ProcessorLagMonitor lagMonitor) {
        return new ConsoleState(configurationProvider, environment, buildProperties, properties, membership,
                tokenClaims, lagMonitor);
    }

    @Bean
    @ConditionalOnMissingBean
    public ProcessorLagMonitor processorLagMonitor(ObjectProvider<Configuration> configurationProvider,
                                                   JoutioAxonConsoleProperties properties) {
        return new ProcessorLagMonitor(configurationProvider, properties.interval());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnClass(JdbcTemplate.class)
    public TokenClaims tokenClaims(ObjectProvider<DataSource> dataSource) {
        return new TokenClaims(dataSource);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "joutio.axon.console", name = "enabled", havingValue = "true")
    public ConsoleAgent consoleAgent(ConsoleState state,
                                     ObjectProvider<RestTemplate> restTemplateProvider,
                                     JoutioAxonConsoleProperties properties) {
        return new ConsoleAgent(state, restTemplateProvider, properties);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnWebApplication
    @ConditionalOnProperty(prefix = "joutio.axon.console", name = "internal-api-enabled",
            havingValue = "true", matchIfMissing = true)
    public ConsoleController consoleController(ConsoleState state, CommandActivityTracker commandActivityTracker,
                                               ObjectProvider<ObjectMapper> objectMapper) {
        logger.info("Axon console internal API enabled (/internal/console/**)");
        return new ConsoleController(state, commandActivityTracker, objectMapper.getIfAvailable(ObjectMapper::new));
    }

    @Bean
    @ConditionalOnMissingBean
    public CommandActivityTracker commandActivityTracker() {
        return new CommandActivityTracker();
    }

    /**
     * Suit les commandes en vol (nombre + âge) sur le bus de commandes distribué. Enregistrement
     * différé ({@code @PostConstruct}) — jamais via {@code ConfigurerModule} : résoudre le bus
     * pendant l'initialisation de la {@code Configuration} crée un cycle de beans dès qu'une
     * projection injecte {@code CommandGateway}.
     */
    @Bean
    @ConditionalOnMissingBean
    public CommandActivityTrackerRegistrar commandActivityTrackerRegistrar(
            CommandActivityTracker tracker,
            @Qualifier("distributedCommandBus") ObjectProvider<CommandBus> distributedCommandBus,
            ObjectProvider<CommandBus> anyCommandBus) {
        return new CommandActivityTrackerRegistrar(tracker, distributedCommandBus, anyCommandBus);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnWebApplication
    @ConditionalOnClass(JdbcTemplate.class)
    @ConditionalOnProperty(prefix = "joutio.axon.console", name = "internal-api-enabled",
            havingValue = "true", matchIfMissing = true)
    public ConsoleEventStoreService consoleEventStoreService(
            ObjectProvider<DataSource> dataSourceProvider,
            ObjectProvider<EventStore> eventStoreProvider,
            ObjectProvider<com.github.kagkarlsson.scheduler.Scheduler> schedulerProvider,
            @Qualifier("eventSerializer") ObjectProvider<org.axonframework.serialization.Serializer> eventSerializerProvider) {
        return new ConsoleEventStoreService(dataSourceProvider, eventStoreProvider,
                schedulerProvider, eventSerializerProvider);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnWebApplication
    @ConditionalOnClass(JdbcTemplate.class)
    @ConditionalOnProperty(prefix = "joutio.axon.console", name = "internal-api-enabled",
            havingValue = "true", matchIfMissing = true)
    public ConsoleEventStoreController consoleEventStoreController(ConsoleEventStoreService service) {
        return new ConsoleEventStoreController(service);
    }

    /**
     * Jauges d'exploitation, enregistrées sur {@link ApplicationReadyEvent} (les processors ne
     * doivent pas être touchés pendant l'initialisation Axon).
     */
    /** Lance le calcul du lag une fois Axon démarré (les processors ne se touchent pas pendant l'initialisation). */
    @Bean
    public ApplicationListener<ApplicationReadyEvent> joutioAxonProcessorLag(ProcessorLagMonitor lagMonitor,
                                                                            ObjectProvider<MeterRegistry> registries) {
        return event -> lagMonitor.start(registries.getIfAvailable());
    }

    @Bean
    @ConditionalOnBean(MeterRegistry.class)
    public ApplicationListener<ApplicationReadyEvent> joutioAxonConsoleMetrics(
            ObjectProvider<MeterRegistry> registries,
            ObjectProvider<ConsoleState> stateProvider) {
        return event -> {
            try {
                MeterRegistry registry = registries.getIfAvailable();
                ConsoleState state = stateProvider.getIfAvailable();
                if (registry != null && state != null) {
                    registerConsoleGauges(state, registry);
                }
            } catch (RuntimeException exception) {
                logger.warn("Could not register Axon console gauges: {}", exception.getMessage());
            }
        };
    }

    private void registerConsoleGauges(ConsoleState state, MeterRegistry registry) {
        Map<String, EventProcessor> processors = state.processors();
        processors.forEach((name, processor) -> {
            Gauge.builder("joutio.axon.console.processor.caught_up", processor,
                            p -> ConsoleState.caughtUp(p) ? 1 : 0)
                    .description("Event processor à jour sur tous ses segments")
                    .tag("processor", name)
                    .register(registry);
            Gauge.builder("joutio.axon.console.processor.replaying", processor,
                            p -> ConsoleState.replaying(p) ? 1 : 0)
                    .description("Event processor en cours de replay")
                    .tag("processor", name)
                    .register(registry);
            state.deadLetterQueue(name).ifPresent(queue -> {
                Gauge.builder("joutio.axon.console.dlq.size", queue, AxonConsoleAutoConfiguration::dlqSize)
                        .description("Nombre de messages en dead-letter queue")
                        .tag("processor", name)
                        .register(registry);
                Gauge.builder("joutio.axon.console.dlq.sequences", queue, AxonConsoleAutoConfiguration::dlqSequences)
                        .description("Nombre de séquences en dead-letter queue")
                        .tag("processor", name)
                        .register(registry);
            });
        });
        logger.info("Axon console gauges registered ({} processors)", processors.size());
    }

    private static double dlqSize(SequencedDeadLetterQueue<EventMessage<?>> queue) {
        try {
            return queue.size();
        } catch (RuntimeException exception) {
            return Double.NaN;
        }
    }

    private static double dlqSequences(SequencedDeadLetterQueue<EventMessage<?>> queue) {
        try {
            return queue.amountOfSequences();
        } catch (RuntimeException exception) {
            return Double.NaN;
        }
    }
}
