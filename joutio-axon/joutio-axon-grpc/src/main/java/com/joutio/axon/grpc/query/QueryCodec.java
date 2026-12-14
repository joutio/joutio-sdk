package com.joutio.axon.grpc.query;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.joutio.axon.grpc.LocalMember;
import com.joutio.microservice.core.infrastructure.axon.SearchResponseType;
import com.joutio.microservice.core.infrastructure.in.api.response.SearchResponse;
import io.axoniq.axonserver.grpc.SerializedObject;
import io.axoniq.axonserver.grpc.ErrorMessage;
import io.axoniq.axonserver.grpc.query.QueryRequest;
import io.axoniq.axonserver.grpc.query.QueryResponse;
import io.axoniq.axonserver.grpc.query.QueryUpdate;
import io.axoniq.axonserver.grpc.query.QueryUpdateCompleteExceptionally;
import io.axoniq.axonserver.grpc.query.SubscriptionQuery;
import org.axonframework.axonserver.connector.AxonServerConfiguration;
import org.axonframework.axonserver.connector.ErrorCode;
import org.axonframework.axonserver.connector.query.QuerySerializer;
import org.axonframework.axonserver.connector.query.subscription.SubscriptionMessageSerializer;
import org.axonframework.axonserver.connector.util.ExceptionSerializer;
import org.axonframework.messaging.GenericMessage;
import org.axonframework.messaging.responsetypes.ConvertingResponseMessage;
import org.axonframework.messaging.responsetypes.MultipleInstancesResponseType;
import org.axonframework.messaging.responsetypes.ResponseType;
import org.axonframework.queryhandling.GenericQueryMessage;
import org.axonframework.queryhandling.GenericQueryResponseMessage;
import org.axonframework.queryhandling.GenericSubscriptionQueryMessage;
import org.axonframework.queryhandling.GenericSubscriptionQueryUpdateMessage;
import org.axonframework.queryhandling.NoHandlerForQueryException;
import org.axonframework.queryhandling.QueryMessage;
import org.axonframework.queryhandling.QueryResponseMessage;
import org.axonframework.queryhandling.SubscriptionQueryMessage;
import org.axonframework.queryhandling.SubscriptionQueryUpdateMessage;
import org.axonframework.serialization.json.JacksonSerializer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.google.protobuf.ByteString;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.Optional;

/**
 * Messages du bus de requêtes ↔ messages du proto d'Axon Server.
 *
 * <p>S'appuie sur les sérialiseurs d'{@code axon-server-connector} ({@link QuerySerializer},
 * {@link SubscriptionMessageSerializer}), avec le sérialiseur Jackson du bus (codec {@link EventEnvelopeModule}).
 * Trois adaptations gardent la forme des réponses :</p>
 * <ul>
 *     <li>un {@code ResponseType} optionnel voyage en {@link RawOptionalResponseType} : Axon le dégraderait en
 *     réponse simple ;</li>
 *     <li>la réponse voyage sans {@link Optional} (l'élément, ou rien) et une collection voyage en tableau typé :
 *     le type des éléments survit au JSON. Le dispatcher reconstruit la forme attendue par
 *     {@link ResponseType#convert(Object)} ;</li>
 *     <li>le contenu d'une {@link SearchResponse} perd son type dans le JSON : le dispatcher le relit dans le type
 *     demandé par {@link SearchResponseType}.</li>
 * </ul>
 */
public class QueryCodec {

    private final String clientId;
    private final String componentName;
    private final QuerySerializer querySerializer;
    private final SubscriptionMessageSerializer subscriptionSerializer;
    private final ObjectMapper objectMapper;

    public QueryCodec(JacksonSerializer serializer, LocalMember localMember) {
        this.objectMapper = serializer.getObjectMapper();
        this.clientId = localMember.clientId();
        this.componentName = localMember.componentName();
        AxonServerConfiguration configuration = new AxonServerConfiguration();
        configuration.setClientId(clientId);
        configuration.setComponentName(componentName);
        this.querySerializer = new QuerySerializer(serializer, serializer, configuration);
        this.subscriptionSerializer = new SubscriptionMessageSerializer(serializer, serializer, configuration);
    }

    public QueryRequest serializeRequest(QueryMessage<?, ?> query, int numberOfResults, long timeoutMillis,
                                         int priority) {
        return querySerializer.serializeRequest(onWire(query), numberOfResults, timeoutMillis, priority);
    }

    public <Q, R> QueryMessage<Q, R> deserializeRequest(QueryRequest request) {
        return querySerializer.deserializeRequest(request);
    }

    /** Réponse du pod qui traite la requête, mise en forme de transport. */
    public QueryResponse serializeResponse(QueryResponseMessage<?> response, ResponseType<?> responseType,
                                           String requestId) {
        if (response.isExceptional()) {
            return serializeResponse(response, requestId);
        }
        if (responseType instanceof RawJsonResponseType) {
            return serializeRawResponse(response, requestId);
        }
        Object payload = response.getPayload();
        Object transported = forTransport(payload, responseType);
        if (transported == payload) {
            return serializeResponse(response, requestId);
        }
        @SuppressWarnings({"unchecked", "rawtypes"})
        GenericMessage<?> message = new GenericMessage(response.getIdentifier(),
                transported == null ? responseType.getExpectedResponseType() : transported.getClass(),
                transported, response.getMetaData());
        return serializeResponse(new GenericQueryResponseMessage<>(message), requestId);
    }

    /**
     * Réponse brute : l'objet du handler est sérialisé une seule fois, dans le payload du fil ; le type du record de
     * contrat n'est pas nécessaire au caller, qui relaie le JSON tel quel.
     */
    private QueryResponse serializeRawResponse(QueryResponseMessage<?> response, String requestId) {
        Object payload = response.getPayload();
        Object source = payload instanceof RawJson raw ? raw.source() : payload;
        if (source == null) {
            // Valeur absente (ressource pas encore projetée) : aucun payload, le caller reçoit null.
            return querySerializer.serializeResponse(response, requestId).toBuilder().clearPayload().build();
        }
        byte[] data;
        try {
            data = objectMapper.writeValueAsBytes(source);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Impossible de sérialiser la réponse brute", failure);
        }
        SerializedObject serialized = SerializedObject.newBuilder()
                .setData(ByteString.copyFrom(data))
                .setType(source.getClass().getName())
                .setRevision("")
                .build();
        return querySerializer.serializeResponse(response, requestId).toBuilder()
                .setPayload(serialized)
                .build();
    }

    private QueryResponse serializeResponse(QueryResponseMessage<?> response, String requestId) {
        if (response.isExceptional() && response.exceptionResult() instanceof NoHandlerForQueryException noHandler) {
            return errorResponse(noHandler, requestId);
        }
        return querySerializer.serializeResponse(response, requestId);
    }

    /** Échec sans réponse du handler (désérialisation, délai, absence de handler). */
    public QueryResponse errorResponse(Throwable failure, String requestId) {
        return QueryResponse.newBuilder()
                .setErrorCode(errorCode(failure).errorCode())
                .setErrorMessage(error(failure))
                .setRequestIdentifier(requestId)
                .build();
    }

    /** Réponse reçue par le dispatcher, convertie vers le type attendu (y compris une erreur distante). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public <R> QueryResponseMessage<R> deserializeResponse(QueryResponse response, ResponseType<R> expectedType) {
        if (expectedType instanceof RawJsonResponseType) {
            if (response.hasErrorMessage()) {
                return new ConvertingResponseMessage<>(typed(expectedType),
                        querySerializer.deserializeResponse(response));
            }
            SerializedObject payload = response.getPayload();
            RawJson raw = payload.getData().isEmpty() ? null : new RawJson(payload.getData().toStringUtf8());
            return (QueryResponseMessage<R>) new GenericQueryResponseMessage<>(RawJson.class, raw);
        }
        return new ConvertingResponseMessage<>(typed(expectedType), querySerializer.deserializeResponse(response));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private <R> ResponseType<R> typed(ResponseType<R> expectedType) {
        if (expectedType instanceof SearchResponseType<?> searchType) {
            return (ResponseType<R>) new TypedSearchResponseType(searchType.getExpectedResponseType(), objectMapper);
        }
        return expectedType;
    }

    /** Relit le contenu d'une page reçue, livré en maps, dans le type demandé. */
    private static final class TypedSearchResponseType<E> extends SearchResponseType<E> {

        private final Class<E> elementType;
        private final ObjectMapper objectMapper;

        private TypedSearchResponseType(Class<E> elementType, ObjectMapper objectMapper) {
            super(elementType);
            this.elementType = elementType;
            this.objectMapper = objectMapper;
        }

        @Override
        @SuppressWarnings("unchecked")
        public SearchResponse<E> convert(Object response) {
            SearchResponse<Object> page = (SearchResponse<Object>) response;
            return page.map(item -> objectMapper.convertValue(item, elementType));
        }
    }

    public SubscriptionQuery serializeSubscription(SubscriptionQueryMessage<?, ?, ?> query, long permits) {
        SubscriptionQueryMessage<?, ?, ?> wire = onWire(query);
        return SubscriptionQuery.newBuilder()
                .setSubscriptionIdentifier(query.getIdentifier())
                .setNumberOfPermits(permits)
                .setQueryRequest(subscriptionSerializer.serializeQuery(wire))
                .setUpdateResponseType(subscriptionSerializer.serializeUpdateType(wire))
                .build();
    }

    public <Q, I, U> SubscriptionQueryMessage<Q, I, U> deserializeSubscription(SubscriptionQuery subscription) {
        return subscriptionSerializer.deserialize(subscription);
    }

    public QueryUpdate serializeUpdate(SubscriptionQueryUpdateMessage<?> update) {
        return subscriptionSerializer.serialize(update);
    }

    /** Update en erreur : l'émetteur a terminé l'abonnement sur une exception. */
    public QueryUpdate errorUpdate(Throwable failure) {
        return QueryUpdate.newBuilder()
                .setErrorCode(errorCode(failure).errorCode())
                .setErrorMessage(error(failure))
                .setClientId(clientId)
                .setComponentName(componentName)
                .build();
    }

    public <U> SubscriptionQueryUpdateMessage<U> deserializeUpdate(QueryUpdate update) {
        return subscriptionSerializer.deserialize(update);
    }

    /** Update reçu par le dispatcher : brut si le type d'update attendu est {@link RawJsonResponseType}. */
    @SuppressWarnings("unchecked")
    public <U> SubscriptionQueryUpdateMessage<U> deserializeUpdate(QueryUpdate update, ResponseType<?> updateType) {
        if (!(updateType instanceof RawJsonResponseType)) {
            return subscriptionSerializer.deserialize(update);
        }
        if (update.hasErrorMessage()) {
            return subscriptionSerializer.deserialize(update);
        }
        SerializedObject payload = update.getPayload();
        RawJson raw = payload.getData().isEmpty() ? null : new RawJson(payload.getData().toStringUtf8());
        return (SubscriptionQueryUpdateMessage<U>) GenericSubscriptionQueryUpdateMessage.asUpdateMessage(raw);
    }

    public QueryUpdateCompleteExceptionally completeExceptionally(Throwable failure) {
        return QueryUpdateCompleteExceptionally.newBuilder()
                .setErrorCode(errorCode(failure).errorCode())
                .setErrorMessage(error(failure))
                .setClientId(clientId)
                .setComponentName(componentName)
                .build();
    }

    public Throwable failureOf(QueryUpdateCompleteExceptionally completion) {
        return ErrorCode.getFromCode(completion.getErrorCode()).convert(completion.getErrorMessage());
    }

    private ErrorMessage error(Throwable failure) {
        return ExceptionSerializer.serialize(clientId, failure);
    }

    private static ErrorCode errorCode(Throwable failure) {
        return failure instanceof NoHandlerForQueryException
                ? ErrorCode.NO_HANDLER_FOR_QUERY
                : ErrorCode.getQueryExecutionErrorCode(failure);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static QueryMessage<?, ?> onWire(QueryMessage<?, ?> query) {
        ResponseType<?> wire = ResponseTypeWire.forSerialization(query.getResponseType());
        if (wire == query.getResponseType()) {
            return query;
        }
        return new GenericQueryMessage(query, query.getQueryName(), wire);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static SubscriptionQueryMessage<?, ?, ?> onWire(SubscriptionQueryMessage<?, ?, ?> query) {
        ResponseType<?> wire = ResponseTypeWire.forSerialization(query.getResponseType());
        if (wire == query.getResponseType()) {
            return query;
        }
        return new GenericSubscriptionQueryMessage(query, query.getQueryName(), wire, query.getUpdateResponseType());
    }

    static Object forTransport(Object payload, ResponseType<?> responseType) {
        if (payload instanceof Optional<?> optional) {
            return optional.orElse(null);
        }
        if (responseType instanceof MultipleInstancesResponseType<?> && payload instanceof Collection<?> collection) {
            Object array = Array.newInstance(responseType.getExpectedResponseType(), collection.size());
            int index = 0;
            for (Object element : collection) {
                Array.set(array, index++, element);
            }
            return array;
        }
        return payload;
    }
}
