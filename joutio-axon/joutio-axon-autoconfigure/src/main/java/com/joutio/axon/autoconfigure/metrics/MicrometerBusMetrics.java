package com.joutio.axon.autoconfigure.metrics;

import com.joutio.axon.grpc.BusMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mesures du bus gRPC :
 * <ul>
 *     <li>timer {@code joutio.axon.grpc.command} : commande envoyée à un pair, par nom et issue ;</li>
 *     <li>timer {@code joutio.axon.grpc.query} : requête envoyée à un pair, par nom et issue ;</li>
 *     <li>compteur {@code joutio.axon.subscription.updates} : updates reçus par les abonnés du pod, par nom.</li>
 * </ul>
 *
 * <p>Les timers publient leur histogramme (p95 du tableau de bord). Chaque mesure est créée au premier usage, puis
 * gardée : un envoi ne refait ni recherche dans le registre ni construction de tags.</p>
 */
public class MicrometerBusMetrics implements BusMetrics {

    static final String COMMAND_TIMER = "joutio.axon.grpc.command";
    static final String QUERY_TIMER = "joutio.axon.grpc.query";
    static final String UPDATE_COUNTER = "joutio.axon.subscription.updates";

    private final MeterRegistry registry;
    private final Map<MessageOutcome, Timer> commandTimers = new ConcurrentHashMap<>();
    private final Map<MessageOutcome, Timer> queryTimers = new ConcurrentHashMap<>();
    private final Map<String, Counter> updateCounters = new ConcurrentHashMap<>();

    public MicrometerBusMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void commandSent(String commandName, Outcome outcome, Duration duration) {
        commandTimers.computeIfAbsent(new MessageOutcome(commandName, outcome),
                        key -> timer(COMMAND_TIMER, "command", key, "Commandes envoyées à un pair par le bus gRPC"))
                .record(duration);
    }

    @Override
    public void querySent(String queryName, Outcome outcome, Duration duration) {
        queryTimers.computeIfAbsent(new MessageOutcome(queryName, outcome),
                        key -> timer(QUERY_TIMER, "query", key, "Requêtes envoyées à un pair par le bus gRPC"))
                .record(duration);
    }

    @Override
    public void updateReceived(String queryName) {
        updateCounters.computeIfAbsent(queryName, name -> Counter.builder(UPDATE_COUNTER)
                        .description("Updates de requêtes vivantes reçus par les abonnés de ce pod")
                        .tag("query", name)
                        .register(registry))
                .increment();
    }

    private Timer timer(String name, String messageTag, MessageOutcome key, String description) {
        return Timer.builder(name)
                .description(description)
                .tag(messageTag, key.messageName())
                .tag("outcome", key.outcome().name().toLowerCase(Locale.ROOT))
                .publishPercentileHistogram()
                .register(registry);
    }

    private record MessageOutcome(String messageName, Outcome outcome) {
    }
}
