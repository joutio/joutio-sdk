package com.joutio.axon.grpc.command;

import io.axoniq.axonserver.grpc.command.Command;
import io.axoniq.axonserver.grpc.command.CommandResponse;
import io.axoniq.axonserver.grpc.command.CommandServiceGrpc;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import org.axonframework.commandhandling.CommandBus;
import org.axonframework.commandhandling.CommandBusSpanFactory;
import org.axonframework.commandhandling.CommandMessage;
import org.axonframework.commandhandling.CommandResultMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Traite les commandes de ses pairs sur le segment local du pod ({@code CommandService.Dispatch} du proto d'Axon
 * Server), jamais sur le bus distribué : le pair a déjà choisi ce pod sur son anneau.
 *
 * <p>Le délai est porté par la deadline gRPC du dispatcher : à son expiration, l'appel est annulé et la réponse
 * n'est plus envoyée, mais la commande déjà confiée au handler va jusqu'au bout. {@code OpenStream} reste
 * {@code UNIMPLEMENTED} : la membership le remplace.</p>
 */
public class CommandGrpcService extends CommandServiceGrpc.CommandServiceImplBase {

    private static final Logger logger = LoggerFactory.getLogger(CommandGrpcService.class);

    private final CommandBus localSegment;
    private final CommandCodec codec;
    private final CommandBusSpanFactory spanFactory;

    public CommandGrpcService(CommandBus localSegment, CommandCodec codec, CommandBusSpanFactory spanFactory) {
        this.localSegment = localSegment;
        this.codec = codec;
        this.spanFactory = spanFactory;
    }

    @Override
    public void dispatch(Command request, StreamObserver<CommandResponse> responseObserver) {
        ServerCallStreamObserver<CommandResponse> call = (ServerCallStreamObserver<CommandResponse>) responseObserver;
        String requestId = request.getMessageIdentifier();
        CommandMessage<Object> command;
        try {
            command = codec.deserializeCommand(request);
            command.getPayload();
        } catch (RuntimeException e) {
            logger.warn("Could not read incoming command {}: {}", request.getName(), e.getMessage());
            reply(call, codec.errorResponse(e, requestId));
            return;
        }
        spanFactory.createHandleCommandSpan(command, true).run(() -> localSegment.dispatch(command,
                (message, result) -> reply(call, serialize(command, result, requestId))));
    }

    private CommandResponse serialize(CommandMessage<?> command, CommandResultMessage<?> result, String requestId) {
        try {
            return codec.serializeResult(result, requestId);
        } catch (RuntimeException e) {
            logger.warn("Could not serialize the result of {}", command.getCommandName(), e);
            return codec.errorResponse(e, requestId);
        }
    }

    private static void reply(ServerCallStreamObserver<CommandResponse> call, CommandResponse response) {
        if (call.isCancelled()) {
            return;
        }
        try {
            call.onNext(response);
            call.onCompleted();
        } catch (RuntimeException e) {
            logger.debug("Command response not delivered: {}", e.getMessage());
        }
    }
}
