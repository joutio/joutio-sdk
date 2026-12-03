package com.joutio.axon.autoconfigure;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.OffsetAndTimestamp;
import org.apache.kafka.common.TopicPartition;
import org.axonframework.eventhandling.TrackingToken;
import org.axonframework.extensions.kafka.eventhandling.consumer.ConsumerFactory;
import org.axonframework.extensions.kafka.eventhandling.consumer.ConsumerSeekUtil;
import org.axonframework.extensions.kafka.eventhandling.consumer.streamable.KafkaTrackingToken;
import org.axonframework.extensions.kafka.eventhandling.consumer.streamable.StreamableKafkaMessageSource;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Source streamable Kafka dont les tokens de tête et de date ferment leur consumer.
 *
 * <p>Axon Kafka 4.12 ouvre un consumer à chaque {@link #createHeadToken()} et {@link #createTokenAt(Instant)} sans
 * jamais le fermer. Le moniteur de lag demande la tête à chaque tour : chaque pod accumulait des consumers (threads,
 * tampons, connexion au broker, séries {@code kafka_consumer_*}) jusqu'à l'{@code OutOfMemoryError}. Les positions
 * sont calculées comme dans Axon ({@code ConsumerPositionsUtil}) : offset - 1, partition ignorée sous l'offset 2.</p>
 */
public class ClosingStreamableKafkaMessageSource<K, V> extends StreamableKafkaMessageSource<K, V> {

    private final ConsumerFactory<K, V> consumerFactory;
    private final List<String> topics;

    public ClosingStreamableKafkaMessageSource(Builder<K, V> builder, ConsumerFactory<K, V> consumerFactory,
                                               List<String> topics) {
        super(builder.consumerFactory(consumerFactory).topics(topics));
        this.consumerFactory = consumerFactory;
        this.topics = List.copyOf(topics);
    }

    @Override
    public TrackingToken createHeadToken() {
        return token(consumer -> consumer.endOffsets(ConsumerSeekUtil.topicPartitions(consumer, topics)));
    }

    @Override
    public TrackingToken createTokenAt(Instant dateTime) {
        return token(consumer -> {
            List<TopicPartition> partitions = ConsumerSeekUtil.topicPartitions(consumer, topics);
            Map<TopicPartition, Long> timestamps = new HashMap<>();
            partitions.forEach(partition -> timestamps.put(partition, dateTime.toEpochMilli()));
            Map<TopicPartition, OffsetAndTimestamp> atTime = consumer.offsetsForTimes(timestamps);
            Map<TopicPartition, Long> ends = consumer.endOffsets(partitions);
            Map<TopicPartition, Long> offsets = new HashMap<>();
            partitions.forEach(partition -> {
                OffsetAndTimestamp found = atTime.get(partition);
                offsets.put(partition, found != null ? found.offset() : ends.get(partition));
            });
            return offsets;
        });
    }

    private TrackingToken token(Function<Consumer<K, V>, Map<TopicPartition, Long>> offsets) {
        try (Consumer<K, V> consumer = consumerFactory.createConsumer(null)) {
            Map<TopicPartition, Long> positions = new HashMap<>();
            offsets.apply(consumer).forEach((partition, offset) -> {
                if (offset > 1) {
                    positions.put(partition, offset - 1);
                }
            });
            return KafkaTrackingToken.newInstance(positions);
        }
    }
}
