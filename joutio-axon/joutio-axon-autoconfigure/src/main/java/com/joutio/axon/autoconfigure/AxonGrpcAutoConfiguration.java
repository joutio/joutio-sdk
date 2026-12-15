package com.joutio.axon.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.joutio.axon.autoconfigure.metrics.MicrometerBusMetrics;
import com.joutio.axon.grpc.BusMetrics;
import com.joutio.axon.grpc.BusSerializer;
import com.joutio.axon.grpc.GrpcEndpoint;
import com.joutio.axon.grpc.GrpcServer;
import com.joutio.axon.grpc.LocalMember;
import com.joutio.axon.grpc.PeerChannels;
import com.joutio.axon.grpc.command.CommandCodec;
import com.joutio.axon.grpc.command.CommandGrpcService;
import com.joutio.axon.grpc.command.GrpcCommandBusConnector;
import com.joutio.axon.grpc.command.GrpcCommandRouter;
import com.joutio.axon.grpc.membership.LocalCapabilities;
import com.joutio.axon.grpc.membership.Membership;
import com.joutio.axon.grpc.membership.MembershipGrpcService;
import com.joutio.axon.grpc.query.EventEnvelopeModule;
import com.joutio.axon.grpc.query.GrpcDistributedQueryBus;
import com.joutio.axon.grpc.query.QueryCodec;
import com.joutio.axon.grpc.query.QueryGrpcService;
import com.joutio.axon.grpc.security.BearerTokenClientInterceptor;
import com.joutio.axon.grpc.security.BearerTokenServerInterceptor;
import com.joutio.axon.grpc.security.CachingTokenVerifier;
import io.grpc.ServerInterceptors;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.axonframework.commandhandling.CommandBus;
import org.axonframework.commandhandling.CommandBusSpanFactory;
import org.axonframework.commandhandling.DefaultCommandBusSpanFactory;
import org.axonframework.commandhandling.distributed.AnnotationRoutingStrategy;
import org.axonframework.commandhandling.distributed.DistributedCommandBus;
import org.axonframework.commandhandling.distributed.RoutingStrategy;
import org.axonframework.commandhandling.distributed.UnresolvedRoutingKeyPolicy;
import org.axonframework.queryhandling.DefaultQueryBusSpanFactory;
import org.axonframework.queryhandling.QueryBus;
import org.axonframework.queryhandling.QueryBusSpanFactory;
import org.axonframework.serialization.RevisionResolver;
import org.axonframework.serialization.json.JacksonSerializer;
import org.axonframework.springboot.autoconfig.AxonAutoConfiguration;
import org.axonframework.tracing.NoOpSpanFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.client.discovery.event.HeartbeatEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Bus gRPC entre pods ({@code docs/backend/axon.md#bus-grpc-entre-pods}) : serveur gRPC du pod, canaux vers les
 * pairs, membership, sécurité M2M, bus de commandes ({@link DistributedCommandBus} d'Axon sur
 * {@link GrpcCommandRouter} et {@link GrpcCommandBusConnector}) et bus de requêtes ({@link GrpcDistributedQueryBus}).
 */
@AutoConfiguration(after = AxonAutoConfiguration.class)
@EnableConfigurationProperties(AxonGrpcProperties.class)
public class AxonGrpcAutoConfiguration {

    /** Client M2M partagé par tous les services ({@code joutio-local.yml}, {@code joutio-oauth-client-config}). */
    static final String M2M_REGISTRATION = "server-client";

    private static final Logger logger = LoggerFactory.getLogger(AxonGrpcAutoConfiguration.class);

    @Bean
    public LocalMember grpcLocalMember(Environment environment, AxonGrpcProperties properties) {
        String componentName = environment.getProperty("spring.application.name", "axon-distributed-application");
        GrpcEndpoint endpoint = new GrpcEndpoint(LocalAddress.resolve(environment), properties.port());
        String clientId = StringUtils.hasText(properties.clientId()) ? properties.clientId()
                : environment.getProperty("HOSTNAME", componentName + "@" + endpoint);
        LocalMember member = new LocalMember(clientId, componentName, endpoint);
        logger.info("gRPC bus member: clientId={}, component={}, endpoint={}", clientId, componentName, endpoint);
        return member;
    }

    @Bean
    public LocalCapabilities grpcLocalCapabilities(AxonGrpcProperties properties) {
        return new LocalCapabilities(properties.loadFactor());
    }

    @Bean(destroyMethod = "close")
    public ExecutorService grpcExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("joutio-grpc-", 0).factory());
    }

    @Bean
    public BearerTokenClientInterceptor grpcBearerTokenClientInterceptor(OAuth2AuthorizedClientManager clientManager) {
        OAuth2AuthorizeRequest request = OAuth2AuthorizeRequest.withClientRegistrationId(M2M_REGISTRATION)
                .principal("joutio-axon-grpc")
                .build();
        return new BearerTokenClientInterceptor(() -> {
            OAuth2AuthorizedClient client = clientManager.authorize(request);
            if (client == null) {
                throw new IllegalStateException("No M2M token for " + M2M_REGISTRATION);
            }
            return client.getAccessToken().getTokenValue();
        });
    }

    /**
     * N'accepte que le jeton M2M des services : signature et validité par le {@link JwtDecoder} du pod, puis
     * sujet égal au client M2M ({@code client_credentials} n'a pas d'utilisateur). Un jeton de joueur est refusé.
     * Un jeton accepté est gardé jusqu'à son expiration ({@link CachingTokenVerifier}).
     */
    @Bean
    public BearerTokenServerInterceptor grpcBearerTokenServerInterceptor(JwtDecoder jwtDecoder,
                                                                         ClientRegistrationRepository registrations) {
        ClientRegistration registration = registrations.findByRegistrationId(M2M_REGISTRATION);
        if (registration == null) {
            throw new IllegalStateException("OAuth2 client registration '" + M2M_REGISTRATION
                    + "' is required by the gRPC bus");
        }
        String m2mSubject = registration.getClientId();
        return new BearerTokenServerInterceptor(new CachingTokenVerifier(token -> {
            Jwt jwt = jwtDecoder.decode(token);
            if (!m2mSubject.equals(jwt.getSubject())) {
                throw new IllegalArgumentException("not an M2M token");
            }
            return jwt.getExpiresAt();
        }, Clock.systemUTC()));
    }

    @Bean
    public MembershipGrpcService grpcMembershipService(LocalMember localMember, LocalCapabilities localCapabilities) {
        return new MembershipGrpcService(localMember, localCapabilities);
    }

    @Bean
    public BusMetrics grpcBusMetrics(ObjectProvider<MeterRegistry> meterRegistry) {
        MeterRegistry registry = meterRegistry.getIfAvailable();
        return registry == null ? BusMetrics.NONE : new MicrometerBusMetrics(registry);
    }

    /**
     * Sérialiseur des messages du bus : une copie de l'{@link ObjectMapper} du transport Axon (tolérant aux constantes
     * d'énumération inconnues, {@link AxonObjectMapperAutoConfiguration}), enrichie du codec
     * {@link EventEnvelopeModule}. Les sérialiseurs général, message et événement d'Axon (format de l'event store)
     * restent inchangés.
     */
    @Bean
    public BusSerializer grpcBusSerializer(@Qualifier(AxonObjectMapperAutoConfiguration.AXON_OBJECT_MAPPER) ObjectMapper objectMapper,
                                           RevisionResolver revisionResolver) {
        ObjectMapper busObjectMapper = objectMapper.copy();
        busObjectMapper.registerModule(new EventEnvelopeModule());
        return new BusSerializer(JacksonSerializer.builder()
                .objectMapper(busObjectMapper)
                .revisionResolver(revisionResolver)
                .build());
    }

    @Bean
    public QueryCodec grpcQueryCodec(BusSerializer busSerializer, LocalMember localMember) {
        return new QueryCodec(busSerializer.serializer(), localMember);
    }

    @Bean
    public CommandCodec grpcCommandCodec(BusSerializer busSerializer, LocalMember localMember) {
        return new CommandCodec(busSerializer.serializer(), localMember);
    }

    @Bean
    public QueryGrpcService grpcQueryService(@Qualifier("localSegment") QueryBus localSegment,
                                             QueryCodec codec,
                                             ObjectProvider<QueryBusSpanFactory> spanFactory) {
        return new QueryGrpcService(localSegment, codec, querySpanFactory(spanFactory));
    }

    @Bean
    public CommandGrpcService grpcCommandService(@Qualifier("localSegment") CommandBus localSegment,
                                                 CommandCodec codec,
                                                 ObjectProvider<CommandBusSpanFactory> spanFactory) {
        return new CommandGrpcService(localSegment, codec, commandSpanFactory(spanFactory));
    }

    @Primary
    @Bean("distributedQueryBus")
    public GrpcDistributedQueryBus distributedQueryBus(@Qualifier("localSegment") QueryBus localSegment,
                                                       LocalCapabilities localCapabilities,
                                                       Membership membership,
                                                       PeerChannels channels,
                                                       QueryCodec codec,
                                                       ObjectProvider<QueryBusSpanFactory> spanFactory,
                                                       BusMetrics metrics,
                                                       AxonGrpcProperties properties) {
        return new GrpcDistributedQueryBus(localSegment, localCapabilities, membership, channels, codec,
                querySpanFactory(spanFactory), properties.queryTimeout(), metrics);
    }

    /** Clé de routage d'une commande : son {@code @TargetAggregateIdentifier}, sinon une clé aléatoire. */
    @Bean
    @ConditionalOnMissingBean
    public RoutingStrategy routingStrategy() {
        return AnnotationRoutingStrategy.builder()
                .fallbackRoutingStrategy(UnresolvedRoutingKeyPolicy.RANDOM_KEY)
                .build();
    }

    @Bean
    public GrpcCommandRouter grpcCommandRouter(RoutingStrategy routingStrategy,
                                               LocalCapabilities localCapabilities,
                                               Membership membership) {
        GrpcCommandRouter router = new GrpcCommandRouter(routingStrategy, localCapabilities);
        membership.addListener(router);
        return router;
    }

    @Bean
    public GrpcCommandBusConnector grpcCommandBusConnector(@Qualifier("localSegment") CommandBus localSegment,
                                                           LocalCapabilities localCapabilities,
                                                           PeerChannels channels,
                                                           CommandCodec codec,
                                                           RoutingStrategy routingStrategy,
                                                           BusMetrics metrics,
                                                           AxonGrpcProperties properties) {
        return new GrpcCommandBusConnector(localSegment, localCapabilities, channels, codec, routingStrategy,
                properties.commandTimeout(), metrics);
    }

    @Primary
    @Bean("distributedCommandBus")
    public DistributedCommandBus distributedCommandBus(GrpcCommandRouter router,
                                                       GrpcCommandBusConnector connector,
                                                       org.axonframework.config.Configuration axonConfiguration,
                                                       ObjectProvider<CommandBusSpanFactory> spanFactory,
                                                       AxonGrpcProperties properties) {
        DistributedCommandBus commandBus = DistributedCommandBus.builder()
                .commandRouter(router)
                .connector(connector)
                .messageMonitor(axonConfiguration.messageMonitor(DistributedCommandBus.class, "commandBus"))
                .spanFactory(commandSpanFactory(spanFactory))
                .build();
        commandBus.updateLoadFactor(properties.loadFactor());
        return commandBus;
    }

    @Bean
    public GrpcServer grpcServer(AxonGrpcProperties properties,
                                 MembershipGrpcService membershipService,
                                 CommandGrpcService commandService,
                                 QueryGrpcService queryService,
                                 BearerTokenServerInterceptor security,
                                 @Qualifier("grpcExecutor") ExecutorService executor) {
        Duration keepAlive = properties.keepAlive();
        return new GrpcServer(NettyServerBuilder.forPort(properties.port())
                .executor(executor)
                .keepAliveTime(keepAlive.toMillis(), TimeUnit.MILLISECONDS)
                .keepAliveTimeout(keepAliveTimeout(keepAlive).toMillis(), TimeUnit.MILLISECONDS)
                .permitKeepAliveTime(keepAlive.dividedBy(2).toMillis(), TimeUnit.MILLISECONDS)
                .addService(ServerInterceptors.intercept(membershipService, security))
                .addService(ServerInterceptors.intercept(commandService, security))
                .addService(ServerInterceptors.intercept(queryService, security)),
                () -> {
                    membershipService.leave();
                    queryService.leave();
                },
                properties.shutdownGrace());
    }

    @Bean
    public PeerChannels grpcPeerChannels(BearerTokenClientInterceptor credentials,
                                         @Qualifier("grpcExecutor") ExecutorService executor,
                                         AxonGrpcProperties properties) {
        Duration keepAlive = properties.keepAlive();
        return new PeerChannels(endpoint -> NettyChannelBuilder.forAddress(endpoint.host(), endpoint.port())
                .usePlaintext()
                .executor(executor)
                .keepAliveTime(keepAlive.toMillis(), TimeUnit.MILLISECONDS)
                .keepAliveTimeout(keepAliveTimeout(keepAlive).toMillis(), TimeUnit.MILLISECONDS)
                .intercept(credentials)
                .build());
    }

    @Bean
    public Membership grpcMembership(LocalMember localMember,
                                     LocalCapabilities localCapabilities,
                                     DiscoveryClient discoveryClient,
                                     PeerChannels channels,
                                     AxonGrpcProperties properties) {
        return new Membership(localMember, localCapabilities, discoveryClient, channels,
                properties.membershipRefresh(), properties.capabilitiesTimeout(), properties.capabilitiesRetention(),
                Clock.systemUTC());
    }

    /**
     * Un changement de découverte (pod ajouté ou retiré, publié par la découverte Kubernetes) relit aussitôt les
     * capacités, sans attendre le prochain rafraîchissement.
     */
    @Bean
    public ApplicationListener<HeartbeatEvent> grpcMembershipHeartbeatListener(Membership membership) {
        return event -> membership.refreshSoon();
    }

    /** Jauges enregistrées une fois l'application prête, jamais pendant l'initialisation d'Axon. */
    @Bean
    public ApplicationListener<ApplicationReadyEvent> grpcMembershipMetrics(Membership membership,
                                                                           GrpcDistributedQueryBus queryBus,
                                                                           QueryGrpcService queryService,
                                                                           ObjectProvider<MeterRegistry> registry) {
        return event -> registry.ifAvailable(meters -> {
            Gauge.builder("joutio.axon.grpc.members", membership, current -> current.topology().members().size())
                    .description("Membres du bus gRPC vus par ce pod")
                    .register(meters);
            Gauge.builder("joutio.axon.subscription.active", queryBus, GrpcDistributedQueryBus::activeSubscriptions)
                    .description("Abonnements de requêtes ouverts par ce pod")
                    .tag("role", "subscriber")
                    .register(meters);
            Gauge.builder("joutio.axon.subscription.active", queryService, QueryGrpcService::activeSubscriptions)
                    .description("Abonnements de requêtes servis par ce pod")
                    .tag("role", "provider")
                    .register(meters);
        });
    }

    /** Un pair qui ne répond pas à un ping dans ce délai est tenu pour perdu. */
    private static Duration keepAliveTimeout(Duration keepAlive) {
        return keepAlive.dividedBy(3);
    }

    private static QueryBusSpanFactory querySpanFactory(ObjectProvider<QueryBusSpanFactory> spanFactory) {
        return spanFactory.getIfAvailable(() -> DefaultQueryBusSpanFactory.builder()
                .spanFactory(NoOpSpanFactory.INSTANCE)
                .build());
    }

    private static CommandBusSpanFactory commandSpanFactory(ObjectProvider<CommandBusSpanFactory> spanFactory) {
        return spanFactory.getIfAvailable(() -> DefaultCommandBusSpanFactory.builder()
                .spanFactory(NoOpSpanFactory.INSTANCE)
                .build());
    }
}
