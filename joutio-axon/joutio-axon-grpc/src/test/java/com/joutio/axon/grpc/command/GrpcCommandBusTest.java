package com.joutio.axon.grpc.command;

import com.joutio.axon.grpc.GrpcTestCluster;
import com.joutio.axon.grpc.GrpcTestCluster.TestPod;
import org.axonframework.commandhandling.CommandExecutionException;
import org.axonframework.commandhandling.CommandMessage;
import org.axonframework.commandhandling.CommandResultMessage;
import org.axonframework.commandhandling.GenericCommandMessage;
import org.axonframework.commandhandling.NoHandlerForCommandException;
import org.axonframework.commandhandling.distributed.AnnotationRoutingStrategy;
import org.axonframework.commandhandling.distributed.CommandDispatchException;
import org.axonframework.commandhandling.distributed.Member;
import org.axonframework.commandhandling.distributed.UnresolvedRoutingKeyPolicy;
import org.axonframework.common.Registration;
import org.axonframework.modelling.command.ConcurrencyException;
import org.axonframework.modelling.command.TargetAggregateIdentifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static com.joutio.axon.grpc.GrpcTestCluster.sleep;
import static org.assertj.core.api.Assertions.assertThat;

class GrpcCommandBusTest {

    private final GrpcTestCluster cluster = new GrpcTestCluster(AnnotationRoutingStrategy.builder()
            .fallbackRoutingStrategy(UnresolvedRoutingKeyPolicy.RANDOM_KEY)
            .build());

    @AfterEach
    void tearDown() {
        cluster.close();
    }

    @Test
    void dispatches_to_the_pod_that_handles_the_command_and_returns_its_result() throws Exception {
        TestPod game = pod("game-1", 1);
        AtomicReference<String> handledBy = new AtomicReference<>();
        game.commandBus().subscribe(StartGame.class.getName(), command -> {
            handledBy.set(((StartGame) command.getPayload()).gameId());
            return "started";
        });
        TestPod bff = pod("bff-1", 9);
        cluster.refreshAll();

        CommandResultMessage<?> result = send(bff, new StartGame("g-1"));

        assertThat(result.isExceptional()).isFalse();
        assertThat(result.getPayload()).isEqualTo("started");
        assertThat(handledBy).hasValue("g-1");
    }

    @Test
    void handles_a_command_of_its_own_without_a_network_hop() throws Exception {
        TestPod game = pod("game-1", 1);
        game.commandBus().subscribe(StartGame.class.getName(), command -> Thread.currentThread().getName());
        cluster.refreshAll();
        game.server().shutdownNow();

        CommandResultMessage<?> result = send(game, new StartGame("g-1"));

        assertThat(result.isExceptional()).isFalse();
    }

    @Test
    void business_problem_reaches_the_dispatcher_with_its_details() throws Exception {
        TestPod game = pod("game-1", 1);
        game.commandBus().subscribe(StartGame.class.getName(), command -> {
            throw new CommandExecutionException("Game already ended", null,
                    Map.of("type", "urn:joutio:game:ended", "title", "Game already ended"));
        });
        TestPod bff = pod("bff-1", 9);
        cluster.refreshAll();

        CommandResultMessage<?> result = send(bff, new StartGame("g-1"));

        assertThat(result.exceptionResult()).isInstanceOf(CommandExecutionException.class)
                .hasMessageContaining("Game already ended");
        assertThat(result.exceptionDetails()).hasValueSatisfying(details -> assertThat(details)
                .isEqualTo(Map.of("type", "urn:joutio:game:ended", "title", "Game already ended")));
    }

    @Test
    void a_remote_sequence_conflict_arrives_typed_so_the_gateway_retries_it() throws Exception {
        TestPod game = pod("game-1", 1);
        game.commandBus().subscribe(StartGame.class.getName(), command -> {
            throw new ConcurrencyException("An event for aggregate [g-1] at sequence [5] was already inserted");
        });
        TestPod bff = pod("bff-1", 9);
        cluster.refreshAll();

        assertThat(send(bff, new StartGame("g-1")).exceptionResult()).isInstanceOf(ConcurrencyException.class);
    }

    @Test
    void a_remote_pod_that_lost_its_handler_answers_no_handler() throws Exception {
        TestPod game = pod("game-1", 1);
        Registration registration = game.commandBus().subscribe(StartGame.class.getName(), command -> "started");
        TestPod bff = pod("bff-1", 9);
        cluster.refreshAll();

        registration.cancel();

        assertThat(send(bff, new StartGame("g-1")).exceptionResult())
                .isInstanceOf(NoHandlerForCommandException.class);
        bff.membership().refresh();
        assertThat(bff.router().findDestination(command(new StartGame("g-1")))).isEmpty();
    }

    @Test
    void a_command_nobody_handles_fails_without_leaving_the_pod() throws Exception {
        TestPod bff = pod("bff-1", 9);
        cluster.refreshAll();

        assertThat(send(bff, new StartGame("g-1")).exceptionResult())
                .isInstanceOf(NoHandlerForCommandException.class);
    }

    @Test
    void a_slow_handler_times_out_and_is_not_reported_as_transient() throws Exception {
        TestPod game = pod("game-1", 1);
        game.commandBus().subscribe(StartGame.class.getName(), command -> {
            sleep(GrpcTestCluster.TIMEOUT.toMillis() * 4);
            return "late";
        });
        TestPod bff = pod("bff-1", 9);
        cluster.refreshAll();

        Throwable failure = send(bff, new StartGame("g-1")).exceptionResult();

        assertThat(failure).isInstanceOf(CommandExecutionException.class)
                .hasCauseInstanceOf(TimeoutException.class);
    }

    @Test
    void an_unreachable_pod_is_a_dispatch_failure_the_gateway_may_retry() throws Exception {
        TestPod game = pod("game-1", 1);
        game.commandBus().subscribe(StartGame.class.getName(), command -> "started");
        TestPod bff = pod("bff-1", 9);
        cluster.refreshAll();

        game.server().shutdownNow();

        assertThat(send(bff, new StartGame("g-1")).exceptionResult()).isInstanceOf(CommandDispatchException.class);
    }

    /**
     * Deux répliques, trois émetteurs : chaque émetteur route un agrégat vers la même réplique, sinon deux pods
     * traiteraient le même agrégat.
     */
    @Test
    void every_emitter_routes_an_aggregate_to_the_same_replica() {
        TestPod game1 = pod("game-1", 1);
        TestPod game2 = pod("game-2", 2);
        for (TestPod replica : List.of(game1, game2)) {
            replica.commandBus().subscribe(StartGame.class.getName(), command -> "started");
        }
        TestPod bff = pod("bff-1", 9);
        cluster.refreshAll();

        Set<String> replicasUsed = new HashSet<>();
        IntStream.range(0, 200).mapToObj(i -> command(new StartGame("g-" + i))).forEach(command -> {
            List<String> destinations = List.of(game1, game2, bff).stream()
                    .map(emitter -> emitter.router().findDestination(command).map(Member::name).orElseThrow())
                    .toList();
            assertThat(destinations).as("destinations of %s", command.getPayload()).containsOnly(destinations.getFirst());
            replicasUsed.add(destinations.getFirst());
        });
        assertThat(replicasUsed).containsExactlyInAnyOrder("game-1", "game-2");
    }

    @Test
    void a_replica_announces_its_load_factor_in_the_ring() {
        TestPod game = pod("game-1", 1);
        game.commandBus().subscribe(StartGame.class.getName(), command -> "started");
        game.commandBus().updateLoadFactor(250);
        TestPod bff = pod("bff-1", 9);
        cluster.refreshAll();

        assertThat(bff.membership().topology().members())
                .filteredOn(member -> member.clientId().equals("game-1"))
                .singleElement()
                .satisfies(member -> assertThat(member.loadFactor()).isEqualTo(250));
    }

    private TestPod pod(String clientId, int address) {
        return cluster.pod(clientId, address);
    }

    private static CommandMessage<StartGame> command(StartGame payload) {
        return GenericCommandMessage.asCommandMessage(payload);
    }

    private static CommandResultMessage<?> send(TestPod emitter, StartGame payload) throws Exception {
        CompletableFuture<CommandResultMessage<?>> result = new CompletableFuture<>();
        emitter.commandBus().dispatch(command(payload), (message, outcome) -> result.complete(outcome));
        return result.get(5, TimeUnit.SECONDS);
    }

    public record StartGame(@TargetAggregateIdentifier String gameId) {
    }
}
