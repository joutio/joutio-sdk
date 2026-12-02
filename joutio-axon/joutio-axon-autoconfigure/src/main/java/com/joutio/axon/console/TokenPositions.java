package com.joutio.axon.console;

import org.axonframework.eventhandling.GapAwareTrackingToken;
import org.axonframework.eventhandling.GlobalSequenceTrackingToken;
import org.axonframework.eventhandling.ReplayToken;
import org.axonframework.eventhandling.TrackingToken;
import org.axonframework.extensions.kafka.eventhandling.consumer.streamable.KafkaTrackingToken;
import java.util.HashMap;
import java.util.Map;

/**
 * Positions d'un token de suivi, par partition : une entrée {@code topic-partition} par partition Kafka (offset du
 * dernier message lu), une seule entrée {@code global} pour l'event store. Une partition absente n'a encore rien lu
 * ({@code -1}).
 *
 * <p>La position scalaire est la somme des positions (affichage, progression d'un replay) ; le lag compare chaque
 * partition à la tête du flux. Un {@link ReplayToken} est lu par son token courant, la position de reset par son
 * token au reset.</p>
 */
final class TokenPositions {

    static final String GLOBAL = "global";

    private TokenPositions() {
    }

    /** Positions par partition, ou {@code null} pour un type de token inconnu. */
    static Map<String, Long> of(TrackingToken token) {
        TrackingToken current = token instanceof ReplayToken replay ? replay.getCurrentToken() : token;
        if (current instanceof ReplayToken) {
            return of(current);
        }
        if (current == null) {
            return Map.of();
        }
        if (current instanceof KafkaTrackingToken kafka) {
            Map<String, Long> positions = new HashMap<>();
            kafka.getPositions().forEach((partition, offset) -> positions.put(partition.toString(), offset));
            return positions;
        }
        if (current instanceof GapAwareTrackingToken gapAware) {
            return Map.of(GLOBAL, gapAware.getIndex());
        }
        if (current instanceof GlobalSequenceTrackingToken global) {
            return Map.of(GLOBAL, global.getGlobalIndex());
        }
        return null;
    }

    /** Position courante (somme des partitions), {@code null} si inconnue. */
    static Long position(TrackingToken token) {
        return sum(of(token));
    }

    /** Position où le replay rejoint le direct, {@code null} hors replay. */
    static Long resetPosition(TrackingToken token) {
        if (token instanceof ReplayToken replay) {
            return sum(of(replay.getTokenAtReset()));
        }
        return null;
    }

    /** Messages de la tête non encore lus, {@code null} si l'une des positions est inconnue. */
    static Long lag(Map<String, Long> head, TrackingToken token) {
        Map<String, Long> current = of(token);
        if (head == null || current == null) {
            return null;
        }
        long lag = 0;
        for (Map.Entry<String, Long> entry : head.entrySet()) {
            lag += Math.max(0L, entry.getValue() - current.getOrDefault(entry.getKey(), -1L));
        }
        return lag;
    }

    private static Long sum(Map<String, Long> positions) {
        if (positions == null) {
            return null;
        }
        return positions.values().stream().mapToLong(Long::longValue).sum();
    }
}
