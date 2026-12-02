package com.joutio.axon.console;

import org.apache.kafka.common.TopicPartition;
import org.axonframework.eventhandling.GlobalSequenceTrackingToken;
import org.axonframework.eventhandling.ReplayToken;
import org.axonframework.eventhandling.TrackingToken;
import org.axonframework.extensions.kafka.eventhandling.consumer.streamable.KafkaTrackingToken;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class TokenPositionsTest {

    private static final TopicPartition P0 = new TopicPartition("joutio-events", 0);
    private static final TopicPartition P1 = new TopicPartition("joutio-events", 1);

    @Test
    void kafkaPositionIsTheSumOfPartitionOffsets() {
        KafkaTrackingToken token = KafkaTrackingToken.newInstance(Map.of(P0, 10L, P1, 4L));

        assertThat(TokenPositions.position(token)).isEqualTo(14L);
        assertThat(TokenPositions.resetPosition(token)).isNull();
    }

    @Test
    void kafkaLagCountsUnreadMessagesPerPartition() {
        Map<String, Long> head = TokenPositions.of(KafkaTrackingToken.newInstance(Map.of(P0, 12L, P1, 4L)));

        assertThat(TokenPositions.lag(head, KafkaTrackingToken.newInstance(Map.of(P0, 10L, P1, 4L)))).isEqualTo(2L);
        assertThat(TokenPositions.lag(head, KafkaTrackingToken.newInstance(Map.of(P0, 12L)))).isEqualTo(5L);
        assertThat(TokenPositions.lag(head, null)).isEqualTo(18L);
    }

    @Test
    void replayIsReadFromItsCurrentTokenAndResetsAtTheTokenAtReset() {
        TrackingToken atReset = new GlobalSequenceTrackingToken(100);
        TrackingToken replay = ReplayToken.createReplayToken(atReset, new GlobalSequenceTrackingToken(30));

        assertThat(TokenPositions.position(replay)).isEqualTo(30L);
        assertThat(TokenPositions.resetPosition(replay)).isEqualTo(100L);
        assertThat(TokenPositions.lag(Map.of(TokenPositions.GLOBAL, 100L), replay)).isEqualTo(70L);
    }

    @Test
    void unknownTokenHasNoPosition() {
        TrackingToken unknown = new TrackingToken() {
            @Override
            public TrackingToken lowerBound(TrackingToken other) {
                return this;
            }

            @Override
            public TrackingToken upperBound(TrackingToken other) {
                return this;
            }

            @Override
            public boolean covers(TrackingToken other) {
                return false;
            }
        };

        assertThat(TokenPositions.position(unknown)).isNull();
        assertThat(TokenPositions.lag(Map.of(), unknown)).isNull();
    }
}
