package com.joutio.axon.autoconfigure;

import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.Node;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.axonframework.extensions.kafka.eventhandling.consumer.Fetcher;
import org.axonframework.extensions.kafka.eventhandling.consumer.streamable.KafkaTrackingToken;
import org.axonframework.extensions.kafka.eventhandling.consumer.streamable.StreamableKafkaMessageSource;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

class ClosingStreamableKafkaMessageSourceTest {

    private static final String TOPIC = "Axon.Events";
    private static final TopicPartition PARTITION = new TopicPartition(TOPIC, 0);

    private final List<MockConsumer<String, byte[]>> consumers = new ArrayList<>();

    @Test
    void headTokenClosesItsConsumer() {
        KafkaTrackingToken token = (KafkaTrackingToken) source().createHeadToken();

        assertThat(token.getPositions()).containsEntry(PARTITION, 41L);
        assertThat(consumers).singleElement().satisfies(consumer -> assertThat(consumer.closed()).isTrue());
    }

    @Test
    void tokenAtFallsBackToTheEndAndClosesItsConsumer() {
        KafkaTrackingToken token = (KafkaTrackingToken) source().createTokenAt(Instant.now());

        assertThat(token.getPositions()).containsEntry(PARTITION, 41L);
        assertThat(consumers).singleElement().satisfies(consumer -> assertThat(consumer.closed()).isTrue());
    }

    @SuppressWarnings("unchecked")
    private ClosingStreamableKafkaMessageSource<String, byte[]> source() {
        return new ClosingStreamableKafkaMessageSource<>(
                StreamableKafkaMessageSource.<String, byte[]>builder().fetcher(mock(Fetcher.class)),
                groupId -> {
                    // MockConsumer n'implémente pas offsetsForTimes : aucune position à cette date, repli sur la fin.
                    MockConsumer<String, byte[]> consumer = spy(new MockConsumer<String, byte[]>(OffsetResetStrategy.LATEST));
                    doReturn(Map.of()).when(consumer).offsetsForTimes(anyMap());
                    consumer.updatePartitions(TOPIC, List.of(new PartitionInfo(TOPIC, 0, Node.noNode(),
                            new Node[0], new Node[0])));
                    consumer.updateEndOffsets(Map.of(PARTITION, 42L));
                    consumers.add(consumer);
                    return consumer;
                },
                List.of(TOPIC));
    }
}
