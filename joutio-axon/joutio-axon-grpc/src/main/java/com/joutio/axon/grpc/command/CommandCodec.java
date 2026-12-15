package com.joutio.axon.grpc.command;

import com.joutio.axon.grpc.LocalMember;
import io.axoniq.axonserver.grpc.MetaDataValue;
import io.axoniq.axonserver.grpc.ProcessingInstruction;
import io.axoniq.axonserver.grpc.ProcessingKey;
import io.axoniq.axonserver.grpc.command.Command;
import io.axoniq.axonserver.grpc.command.CommandResponse;
import org.axonframework.axonserver.connector.AxonServerConfiguration;
import org.axonframework.axonserver.connector.ErrorCode;
import org.axonframework.axonserver.connector.command.CommandSerializer;
import org.axonframework.axonserver.connector.util.ExceptionSerializer;
import org.axonframework.axonserver.connector.util.GrpcObjectSerializer;
import org.axonframework.commandhandling.CommandMessage;
import org.axonframework.commandhandling.CommandResultMessage;
import org.axonframework.commandhandling.NoHandlerForCommandException;
import org.axonframework.modelling.command.ConcurrencyException;
import org.axonframework.serialization.json.JacksonSerializer;

import java.util.UUID;

import static org.axonframework.commandhandling.GenericCommandResultMessage.asCommandResultMessage;

/**
 * Messages du bus de commandes ↔ messages du proto d'Axon Server ({@link CommandSerializer}), avec le sérialiseur
 * Jackson du bus.
 *
 * <p>Une erreur garde son type à travers le fil quand le dispatcher en dépend : un conflit de séquence revient en
 * {@link ConcurrencyException} et une commande sans handler en {@link NoHandlerForCommandException}, que le
 * {@code CommandGateway} du SDK réessaie. Tout autre échec revient en {@code CommandExecutionException}, avec ses
 * détails (le {@code Problem} métier).</p>
 */
public class CommandCodec {

    private static final int DEFAULT_PRIORITY = 0;

    private final String clientId;
    private final CommandSerializer serializer;
    private final GrpcObjectSerializer<Object> detailsSerializer;

    public CommandCodec(JacksonSerializer serializer, LocalMember localMember) {
        this.clientId = localMember.clientId();
        AxonServerConfiguration configuration = new AxonServerConfiguration();
        configuration.setClientId(localMember.clientId());
        configuration.setComponentName(localMember.componentName());
        this.serializer = new CommandSerializer(serializer, configuration);
        this.detailsSerializer = new GrpcObjectSerializer<>(serializer);
    }

    /** Commande envoyée à un pair, avec sa clé de routage et son délai ({@code ROUTING_KEY}, {@code TIMEOUT}). */
    public Command serializeCommand(CommandMessage<?> command, String routingKey, long timeoutMillis) {
        return serializer.serialize(command, routingKey, DEFAULT_PRIORITY).toBuilder()
                .addProcessingInstructions(ProcessingInstruction.newBuilder()
                        .setKey(ProcessingKey.TIMEOUT)
                        .setValue(MetaDataValue.newBuilder().setNumberValue(timeoutMillis)))
                .build();
    }

    public <C> CommandMessage<C> deserializeCommand(Command command) {
        @SuppressWarnings("unchecked")
        CommandMessage<C> message = (CommandMessage<C>) serializer.deserialize(command);
        return message;
    }

    /** Résultat du pod qui a traité la commande. */
    public CommandResponse serializeResult(CommandResultMessage<?> result, String requestId) {
        if (!result.isExceptional()) {
            return serializer.serialize(result, requestId);
        }
        Throwable failure = result.exceptionResult();
        CommandResponse.Builder response = CommandResponse.newBuilder()
                .setMessageIdentifier(UUID.randomUUID().toString())
                .setRequestIdentifier(requestId)
                .setErrorCode(errorCode(failure).errorCode())
                .setErrorMessage(ExceptionSerializer.serialize(clientId, failure));
        result.exceptionDetails().ifPresent(details -> response.setPayload(detailsSerializer.apply(details)));
        return response.build();
    }

    /** Échec sans résultat du handler (commande illisible, résultat impossible à sérialiser). */
    public CommandResponse errorResponse(Throwable failure, String requestId) {
        return serializeResult(asCommandResultMessage(failure), requestId);
    }

    /** Résultat reçu par le dispatcher, y compris une erreur distante. */
    public <R> CommandResultMessage<R> deserializeResult(CommandResponse response) {
        return serializer.deserialize(response);
    }

    static ErrorCode errorCode(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof ConcurrencyException) {
                return ErrorCode.CONCURRENCY_EXCEPTION;
            }
            if (current instanceof NoHandlerForCommandException) {
                return ErrorCode.NO_HANDLER_FOR_COMMAND;
            }
        }
        return ErrorCode.getCommandExecutionErrorCode(failure);
    }
}
