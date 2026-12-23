package com.joutio.axon.grpc.query;

import com.joutio.axon.grpc.BusSerializer;
import com.joutio.axon.grpc.GrpcEndpoint;
import com.joutio.axon.grpc.GrpcTestCluster;
import com.joutio.axon.grpc.LocalMember;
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
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verrouille la forme des réponses sur le fil : un {@code Optional} reste un {@code Optional} (vide compris), une liste
 * garde le type de ses éléments, et un {@code Problem} métier (détails d'une {@link QueryExecutionException}) traverse
 * intact.
 */
class QueryCodecTest {

    record Rank(String userId, int rank) {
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
    void list_element_type_survives_the_wire() {
        ResponseType<List<Rank>> type = QueryResponseTypes.multipleInstancesOf(Rank.class);

        Object payload = exchange(new GenericQueryResponseMessage<>(List.of(new Rank("u", 3))), type).getPayload();

        assertThat(payload).isEqualTo(List.of(new Rank("u", 3)));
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

    @Test
    void absent_response_has_no_json() {
        ResponseType<Rank> type = ResponseTypes.instanceOf(Rank.class);
        QueryResponse wire = codec.serializeResponse(new GenericQueryResponseMessage<>(Rank.class, (Rank) null), type,
                "q");

        QueryResponseMessage<Rank> back = codec.deserializeResponse(wire, type);

        assertThat(back.getPayload()).isNull();
    }

    @Test
    void received_update_is_read_back() {
        SubscriptionQueryUpdateMessage<?> update = GenericSubscriptionQueryUpdateMessage.asUpdateMessage(new Rank("u", 8));

        SubscriptionQueryUpdateMessage<Rank> back = codec.deserializeUpdate(codec.serializeUpdate(update));

        assertThat(back.getPayload()).isEqualTo(new Rank("u", 8));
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
}
