package com.joutio.axon.grpc.query;

import com.google.protobuf.ByteString;
import com.joutio.axon.grpc.BusSerializer;
import com.joutio.axon.grpc.GrpcEndpoint;
import com.joutio.axon.grpc.GrpcTestCluster;
import com.joutio.axon.grpc.LocalMember;
import com.joutio.microservice.core.domain.model.event.EventEnvelope;
import com.joutio.microservice.core.infrastructure.axon.QueryResponseTypes;
import com.joutio.microservice.core.infrastructure.in.api.response.SearchResponse;
import io.axoniq.axonserver.grpc.query.QueryResponse;
import org.axonframework.messaging.responsetypes.ResponseType;
import org.axonframework.messaging.responsetypes.ResponseTypes;
import org.axonframework.queryhandling.GenericQueryMessage;
import org.axonframework.queryhandling.GenericQueryResponseMessage;
import org.axonframework.queryhandling.GenericSubscriptionQueryUpdateMessage;
import org.axonframework.queryhandling.SubscriptionQueryUpdateMessage;
import org.axonframework.queryhandling.QueryExecutionException;
import org.axonframework.queryhandling.QueryMessage;
import org.axonframework.queryhandling.QueryResponseMessage;
import org.axonframework.serialization.SerializationException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verrouille la forme des réponses sur le fil : un {@code Optional} reste un {@code Optional} (vide compris), une liste
 * d'{@link EventEnvelope} garde le type concret de chaque payload, et un {@code Problem} métier (détails d'une
 * {@link QueryExecutionException}) traverse intact.
 */
class QueryCodecTest {

    record Rank(String userId, int rank) {
    }

    record SampleEvent(String gameId, int score) {
    }

    record GetRank(String userId) {
    }

    private final QueryCodec codec = codec();

    private static final BusSerializer BUS = new BusSerializer(GrpcTestCluster.serializer());

    static QueryCodec codec() {
        return new QueryCodec(BUS.serializer(), new LocalMember("game-1", "joutio-game", new GrpcEndpoint("10.0.0.1", 8124)));
    }

    @Test
    void optional_value_survives_the_wire() {
        ResponseType<Optional<Rank>> type = ResponseTypes.optionalInstanceOf(Rank.class);

        Object payload = exchange(new GenericQueryResponseMessage<>(Optional.of(new Rank("u", 7))), type).getPayload();

        assertThat(payload).isEqualTo(Optional.of(new Rank("u", 7)));
    }

    @Test
    void empty_optional_survives_the_wire() {
        ResponseType<Optional<Rank>> type = ResponseTypes.optionalInstanceOf(Rank.class);

        Object payload = exchange(new GenericQueryResponseMessage<>(Optional.empty()), type).getPayload();

        assertThat(payload).isEqualTo(Optional.empty());
    }

    @Test
    void optional_response_type_keeps_its_shape_in_the_request() {
        QueryMessage<GetRank, Optional<Rank>> query =
                new GenericQueryMessage<>(new GetRank("u"), ResponseTypes.optionalInstanceOf(Rank.class));

        QueryMessage<GetRank, Object> received = codec.deserializeRequest(codec.serializeRequest(query, 1, 1000, 0));

        assertThat(received.getResponseType()).isInstanceOf(RawOptionalResponseType.class);
        assertThat(received.getPayload()).isEqualTo(new GetRank("u"));
    }

    @Test
    void event_envelope_payload_type_survives_the_wire() {
        Instant occurredAt = Instant.parse("2026-09-27T10:00:00Z");
        EventEnvelope envelope = EventEnvelope.of("game-1", 3, occurredAt, new SampleEvent("game-1", 120));

        Object payload = exchange(new GenericQueryResponseMessage<>(List.of(envelope)), envelopes()).getPayload();

        assertThat(payload).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).singleElement()
                .isInstanceOfSatisfying(EventEnvelope.class, restored -> {
                    assertThat(restored.aggregateId()).isEqualTo("game-1");
                    assertThat(restored.sequenceNumber()).isEqualTo(3);
                    assertThat(restored.timestamp()).isEqualTo(occurredAt);
                    assertThat(restored.eventType()).isEqualTo(SampleEvent.class.getName());
                    assertThat(restored.payload()).isEqualTo(new SampleEvent("game-1", 120));
                });
    }

    @Test
    void event_envelope_without_payload_survives_the_wire() {
        EventEnvelope envelope = EventEnvelope.of("game-1", 1, Instant.now(), null);

        Object payload = exchange(new GenericQueryResponseMessage<>(List.of(envelope)), envelopes()).getPayload();

        assertThat(payload).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).singleElement()
                .isInstanceOfSatisfying(EventEnvelope.class, restored -> {
                    assertThat(restored.eventType()).isNull();
                    assertThat(restored.payload()).isNull();
                });
    }

    @Test
    void event_envelope_payload_outside_the_allowlist_is_rejected() {
        EventEnvelope envelope = EventEnvelope.of("game-1", 1, Instant.now(), "not-a-joutio-type");

        QueryResponseMessage<List<EventEnvelope>> back =
                exchange(new GenericQueryResponseMessage<>(List.of(envelope)), envelopes());

        assertThatThrownBy(back::getPayload).isInstanceOf(SerializationException.class);
    }

    @Test
    void business_problem_details_survive_the_wire() {
        Map<String, Object> details = Map.of("type", "game/not-found", "title", "Partie introuvable",
                "detail", "g-1", "category", "BUSINESS_RESOURCE_MISSING", "context", Map.of("gameId", "g-1"));
        QueryExecutionException problem = new QueryExecutionException("Partie introuvable", null, details);

        QueryResponseMessage<Rank> back = exchange(
                GenericQueryResponseMessage.asResponseMessage(Rank.class, problem), ResponseTypes.instanceOf(Rank.class));

        assertThat(back.isExceptional()).isTrue();
        assertThat(back.exceptionResult()).isInstanceOfSatisfying(QueryExecutionException.class, received -> {
            assertThat(received.getMessage()).contains("Partie introuvable");
            assertThat(received.getDetails()).contains(details);
        });
    }

    /** Le JSON reçu est relayé octet pour octet : un espace réécrit par une désérialisation aurait disparu. */
    @Test
    void received_payload_is_relayed_as_received_without_binding_it() {
        ResponseType<Rank> type = ResponseTypes.instanceOf(Rank.class);
        QueryResponse sent = codec.serializeResponse(new GenericQueryResponseMessage<>(new Rank("u", 7)), type, "q");
        QueryResponse wire = sent.toBuilder()
                .setPayload(sent.getPayload().toBuilder().setData(ByteString.copyFromUtf8("{\"userId\": \"u\", \"rank\": 7}")))
                .build();

        QueryResponseMessage<Rank> back = codec.deserializeResponse(wire, type);

        assertThat(BUS.payloadJson(back)).isEqualTo("{\"userId\": \"u\", \"rank\": 7}");
        assertThat(back.getPayload()).isEqualTo(new Rank("u", 7));
    }

    @Test
    void absent_response_has_no_json() {
        ResponseType<Rank> type = ResponseTypes.instanceOf(Rank.class);
        QueryResponse wire = codec.serializeResponse(new GenericQueryResponseMessage<>(Rank.class, (Rank) null), type,
                "q");

        QueryResponseMessage<Rank> back = codec.deserializeResponse(wire, type);

        assertThat(BUS.payloadJson(back)).isNull();
        assertThat(back.getPayload()).isNull();
    }

    @Test
    void received_update_is_relayed_as_received() {
        SubscriptionQueryUpdateMessage<?> update = GenericSubscriptionQueryUpdateMessage.asUpdateMessage(new Rank("u", 8));

        SubscriptionQueryUpdateMessage<Rank> back = codec.deserializeUpdate(codec.serializeUpdate(update));

        assertThat(BUS.payloadJson(back)).isEqualTo("{\"userId\":\"u\",\"rank\":8}");
        assertThat(back.getPayload()).isEqualTo(new Rank("u", 8));
    }

    @Test
    void local_payload_is_serialized_once() {
        assertThat(BUS.payloadJson(new GenericQueryResponseMessage<>(new Rank("u", 9))))
                .isEqualTo("{\"userId\":\"u\",\"rank\":9}");
    }

    @Test
    void search_response_content_type_survives_the_wire() {
        ResponseType<SearchResponse<Rank>> type = QueryResponseTypes.searchResponseOf(Rank.class);
        SearchResponse<Rank> page = new SearchResponse<>(
                List.of(new Rank("u", 7)), 0, 20, 1, 1, List.of(), true, true, false);

        Object payload = exchange(new GenericQueryResponseMessage<>(page), type).getPayload();

        assertThat(payload).isEqualTo(page);
    }

    private <R> QueryResponseMessage<R> exchange(QueryResponseMessage<?> response, ResponseType<R> type) {
        QueryResponse wire = codec.serializeResponse(response, type, "q");
        return codec.deserializeResponse(wire, type);
    }

    @SuppressWarnings("unchecked")
    private static ResponseType<List<EventEnvelope>> envelopes() {
        return (ResponseType<List<EventEnvelope>>) (ResponseType<?>)
                QueryResponseTypes.multipleInstancesOf(EventEnvelope.class);
    }
}
