package com.joutio.axon.grpc.command;

import com.joutio.axon.grpc.BusMetrics;
import com.joutio.axon.grpc.GrpcEndpoint;
import com.joutio.axon.grpc.PeerChannels;
import com.joutio.axon.grpc.membership.LocalCapabilities;
import io.axoniq.axonserver.grpc.command.Command;
import io.axoniq.axonserver.grpc.command.CommandResponse;
import io.axoniq.axonserver.grpc.command.CommandServiceGrpc;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.axonframework.commandhandling.CommandBus;
import org.axonframework.commandhandling.CommandCallback;
import org.axonframework.commandhandling.CommandExecutionException;
import org.axonframework.commandhandling.CommandMessage;
import org.axonframework.commandhandling.CommandResultMessage;
import org.axonframework.commandhandling.callbacks.LoggingCallback;
import org.axonframework.commandhandling.distributed.CommandBusConnector;
import org.axonframework.commandhandling.distributed.CommandDispatchException;
import org.axonframework.commandhandling.distributed.Member;
import org.axonframework.commandhandling.distributed.RoutingStrategy;
import org.axonframework.common.Registration;
import org.axonframework.lifecycle.ShutdownLatch;
import org.axonframework.messaging.MessageHandler;
import org.axonframework.messaging.MessageHandlerInterceptor;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.axonframework.commandhandling.GenericCommandResultMessage.asCommandResultMessage;

/**
 * Transport des commandes du {@code DistributedCommandBus} d'Axon par gRPC ({@code CommandService.Dispatch}).
 *
 * <ul>
 *     <li>destination locale : segment local, sans saut réseau ;</li>
 *     <li>destination distante : appel asynchrone avec un {@code TIMEOUT} et la deadline gRPC correspondante ;
 *     le thread qui envoie (saga, deadline, requête du BFF) est rendu aussitôt, le résultat arrive au
 *     callback.</li>
 * </ul>
 *
 * <p>Échecs de transport : un pair injoignable ({@code UNAVAILABLE}, jeton refusé) revient en
 * {@link CommandDispatchException}, que le {@code CommandGateway} du SDK réessaie, l'anneau ayant pu changer ; un
 * délai dépassé ou un appel coupé revient en {@link CommandExecutionException}, jamais réessayé : la commande a pu
 * être traitée.</p>
 *
 * <p>Chaque handler abonné est annoncé aux pairs ({@link LocalCapabilities}).</p>
 */
public class GrpcCommandBusConnector implements CommandBusConnector {

    private final CommandBus localSegment;
    private final LocalCapabilities localCapabilities;
    private final PeerChannels channels;
    private final CommandCodec codec;
    private final RoutingStrategy routingStrategy;
    private final Duration commandTimeout;
    private final BusMetrics metrics;
    private final ShutdownLatch shutdownLatch = new ShutdownLatch();

    public GrpcCommandBusConnector(CommandBus localSegment,
                                   LocalCapabilities localCapabilities,
                                   PeerChannels channels,
                                   CommandCodec codec,
                                   RoutingStrategy routingStrategy,
                                   Duration commandTimeout,
                                   BusMetrics metrics) {
        this.localSegment = localSegment;
        this.localCapabilities = localCapabilities;
        this.channels = channels;
        this.codec = codec;
        this.routingStrategy = routingStrategy;
        this.commandTimeout = commandTimeout;
        this.metrics = metrics;
    }

    @Override
    public <C> void send(Member destination, CommandMessage<? extends C> command) {
        send(destination, command, LoggingCallback.INSTANCE);
    }

    @Override
    public <C, R> void send(Member destination, CommandMessage<C> command, CommandCallback<? super C, R> callback) {
        shutdownLatch.ifShuttingDown("The gRPC command connector is shutting down, no new command is sent");
        if (destination.local()) {
            ShutdownLatch.ActivityHandle activity = shutdownLatch.registerActivity();
            localSegment.dispatch(command, ending(activity, callback));
            return;
        }
        GrpcEndpoint endpoint = destination.getConnectionEndpoint(GrpcEndpoint.class)
                .orElseThrow(() -> new IllegalArgumentException("Member " + destination.name()
                        + " has no gRPC endpoint"));
        Command request = codec.serializeCommand(command, routingStrategy.getRoutingKey(command),
                commandTimeout.toMillis());
        ShutdownLatch.ActivityHandle activity = shutdownLatch.registerActivity();
        CommandCallback<C, R> ending = ending(activity, callback);
        long start = System.nanoTime();
        CommandServiceGrpc.newStub(channels.channel(endpoint))
                .withDeadlineAfter(commandTimeout.toMillis(), TimeUnit.MILLISECONDS)
                .dispatch(request, new StreamObserver<>() {

                    private final AtomicBoolean answered = new AtomicBoolean();

                    @Override
                    public void onNext(CommandResponse response) {
                        answered.set(true);
                        CommandResultMessage<R> result = codec.deserializeResult(response);
                        record(command, result.isExceptional() ? BusMetrics.Outcome.FAILURE
                                : BusMetrics.Outcome.SUCCESS, start);
                        ending.onResult(command, result);
                    }

                    @Override
                    public void onError(Throwable failure) {
                        RuntimeException mapped = transportFailure(command, destination, failure);
                        record(command, mapped.getCause() instanceof TimeoutException
                                ? BusMetrics.Outcome.TIMEOUT : BusMetrics.Outcome.ERROR, start);
                        ending.onResult(command, asCommandResultMessage(mapped));
                    }

                    @Override
                    public void onCompleted() {
                        if (!answered.get()) {
                            record(command, BusMetrics.Outcome.ERROR, start);
                            ending.onResult(command, asCommandResultMessage(new CommandExecutionException(
                                    "No response from " + destination.name() + " for " + command.getCommandName(),
                                    null)));
                        }
                    }
                });
    }

    @Override
    public Registration subscribe(String commandName, MessageHandler<? super CommandMessage<?>> handler) {
        Registration registration = localSegment.subscribe(commandName, handler);
        Runnable withdrawal = localCapabilities.addCommand(commandName);
        return () -> {
            withdrawal.run();
            return registration.cancel();
        };
    }

    @Override
    public Registration registerHandlerInterceptor(MessageHandlerInterceptor<? super CommandMessage<?>> interceptor) {
        return localSegment.registerHandlerInterceptor(interceptor);
    }

    @Override
    public Optional<CommandBus> localSegment() {
        return Optional.of(localSegment);
    }

    /** Plus aucun envoi ; résolu quand toutes les commandes en vol ont leur résultat. */
    @Override
    public CompletableFuture<Void> initiateShutdown() {
        return shutdownLatch.initiateShutdown();
    }

    private static <C, R> CommandCallback<C, R> ending(ShutdownLatch.ActivityHandle activity,
                                                      CommandCallback<? super C, R> callback) {
        return (message, result) -> {
            try {
                callback.onResult(message, result);
            } finally {
                activity.end();
            }
        };
    }

    private static RuntimeException transportFailure(CommandMessage<?> command, Member destination,
                                                     Throwable failure) {
        Status.Code code = failure instanceof StatusRuntimeException status ? status.getStatus().getCode() : null;
        if (code == Status.Code.UNAVAILABLE || code == Status.Code.UNAUTHENTICATED) {
            return new CommandDispatchException("Command " + command.getCommandName() + " could not be delivered to "
                    + destination.name() + ": " + failure.getMessage(), failure);
        }
        if (code == Status.Code.DEADLINE_EXCEEDED) {
            return new CommandExecutionException("Command " + command.getCommandName() + " sent to "
                    + destination.name() + " got no response in time", new TimeoutException(failure.getMessage()));
        }
        return new CommandExecutionException("Command " + command.getCommandName() + " sent to "
                + destination.name() + " failed in transport: " + failure.getMessage(), failure);
    }

    private void record(CommandMessage<?> command, BusMetrics.Outcome outcome, long start) {
        metrics.commandSent(command.getCommandName(), outcome, Duration.ofNanos(System.nanoTime() - start));
    }
}
