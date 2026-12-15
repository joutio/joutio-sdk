package com.joutio.axon.grpc;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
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
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.axonframework.commandhandling.DefaultCommandBusSpanFactory;
import org.axonframework.commandhandling.SimpleCommandBus;
import org.axonframework.commandhandling.distributed.DistributedCommandBus;
import org.axonframework.commandhandling.distributed.RoutingStrategy;
import org.axonframework.queryhandling.DefaultQueryBusSpanFactory;
import org.axonframework.queryhandling.SimpleQueryBus;
import org.axonframework.serialization.json.JacksonSerializer;
import org.axonframework.tracing.NoOpSpanFactory;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pods reliés par le bus gRPC en in-process : serveur, membership, bus de commandes et de requêtes, comme les câble
 * l'auto-configuration du SDK. Un pod est découvert dès sa création ; {@link #refreshAll()} fait relire la topologie.
 */
public final class GrpcTestCluster implements AutoCloseable {

    public static final Duration TIMEOUT = Duration.ofMillis(500);

    private final FakeDiscovery discovery = new FakeDiscovery();
    private final List<TestPod> pods = new ArrayList<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final RoutingStrategy routingStrategy;

    /** @param routingStrategy clé de routage des commandes de test */
    public GrpcTestCluster(RoutingStrategy routingStrategy) {
        this.routingStrategy = routingStrategy;
    }

    public static JacksonSerializer serializer() {
        return JacksonSerializer.builder()
                .objectMapper(JsonMapper.builder()
                        .addModule(new Jdk8Module())
                        .addModule(new JavaTimeModule())
                        .addModule(new EventEnvelopeModule())
                        .build())
                .build();
    }

    /** Pod {@code clientId} (composant : le nom sans son numéro), à l'adresse {@code 10.0.0.<address>}. */
    public TestPod pod(String clientId, int address) {
        LocalMember member = new LocalMember(clientId, clientId.replaceAll("-\\d+$", ""),
                new GrpcEndpoint("10.0.0." + address, 8124));
        LocalCapabilities capabilities = new LocalCapabilities(100);
        BusSerializer busSerializer = new BusSerializer(serializer());
        PeerChannels channels = new PeerChannels(endpoint -> InProcessChannelBuilder.forName(endpoint.toString())
                .executor(executor)
                .build());
        Membership membership = new Membership(member, capabilities, discovery, channels,
                Duration.ofSeconds(10), Duration.ofSeconds(2), Duration.ofMinutes(2), Clock.systemUTC());

        SimpleQueryBus localQueries = SimpleQueryBus.builder().build();
        DefaultQueryBusSpanFactory querySpans = DefaultQueryBusSpanFactory.builder()
                .spanFactory(NoOpSpanFactory.INSTANCE).build();
        QueryCodec queryCodec = new QueryCodec(busSerializer.serializer(), member);
        QueryGrpcService queryService = new QueryGrpcService(localQueries, queryCodec, querySpans);
        GrpcDistributedQueryBus queryBus = new GrpcDistributedQueryBus(localQueries, capabilities, membership,
                channels, queryCodec, querySpans, TIMEOUT, BusMetrics.NONE);

        SimpleCommandBus localCommands = SimpleCommandBus.builder().build();
        DefaultCommandBusSpanFactory commandSpans = DefaultCommandBusSpanFactory.builder()
                .spanFactory(NoOpSpanFactory.INSTANCE).build();
        CommandCodec commandCodec = new CommandCodec(busSerializer.serializer(), member);
        GrpcCommandRouter router = new GrpcCommandRouter(routingStrategy, capabilities);
        membership.addListener(router);
        DistributedCommandBus commandBus = DistributedCommandBus.builder()
                .commandRouter(router)
                .connector(new GrpcCommandBusConnector(localCommands, capabilities, channels, commandCodec,
                        routingStrategy, TIMEOUT, BusMetrics.NONE))
                .build();

        MembershipGrpcService membershipService = new MembershipGrpcService(member, capabilities);
        try {
            Server server = InProcessServerBuilder.forName(member.endpoint().toString())
                    .executor(executor)
                    .addService(membershipService)
                    .addService(new CommandGrpcService(localCommands, commandCodec, commandSpans))
                    .addService(queryService)
                    .build()
                    .start();
            discovery.add(member.componentName(), member.endpoint());
            TestPod pod = new TestPod(member, busSerializer, capabilities, localQueries, queryService, queryBus, localCommands,
                    commandBus, router, membershipService, membership, server);
            pods.add(pod);
            return pod;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public void refreshAll() {
        pods.forEach(pod -> pod.membership().refresh());
    }

    @Override
    public void close() {
        pods.forEach(TestPod::stop);
        executor.shutdownNow();
    }

    public static void eventually(Runnable assertion) {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (true) {
            try {
                assertion.run();
                return;
            } catch (AssertionError e) {
                if (System.nanoTime() > deadline) {
                    throw e;
                }
                sleep(20);
            }
        }
    }

    public static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Un pod du cluster et ses composants. */
    public record TestPod(LocalMember member,
                          BusSerializer busSerializer,
                          LocalCapabilities capabilities,
                          SimpleQueryBus localQueries,
                          QueryGrpcService queryService,
                          GrpcDistributedQueryBus queryBus,
                          SimpleCommandBus localCommands,
                          DistributedCommandBus commandBus,
                          GrpcCommandRouter router,
                          MembershipGrpcService membershipService,
                          Membership membership,
                          Server server) {

        void stop() {
            server.shutdownNow();
            membership.stop();
        }
    }

    private static final class FakeDiscovery implements DiscoveryClient {

        private final Map<GrpcEndpoint, ServiceInstance> instances = new LinkedHashMap<>();

        synchronized void add(String service, GrpcEndpoint endpoint) {
            instances.put(endpoint, new DefaultServiceInstance(endpoint.toString(), service, endpoint.host(), 8080,
                    false, Map.of(GrpcEndpoint.PORT_METADATA, String.valueOf(endpoint.port()))));
        }

        @Override
        public String description() {
            return "fake";
        }

        @Override
        public synchronized List<ServiceInstance> getInstances(String serviceId) {
            return instances.values().stream().filter(instance -> instance.getServiceId().equals(serviceId)).toList();
        }

        @Override
        public synchronized List<String> getServices() {
            return instances.values().stream().map(ServiceInstance::getServiceId).distinct().toList();
        }
    }
}
