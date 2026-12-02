package com.joutio.axon.console;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import org.axonframework.config.Configuration;
import org.axonframework.eventhandling.EventProcessor;
import org.axonframework.eventhandling.EventTrackerStatus;
import org.axonframework.eventhandling.TrackingEventProcessor;
import org.axonframework.messaging.StreamableMessageSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Lag des segments tenus par ce pod : messages de la tête du flux pas encore lus, partition par partition
 * ({@link TokenPositions}). Recalculé à intervalle fixe (la tête d'un flux Kafka ouvre un consumer : une seule lecture
 * par source et par tour), servi par la jauge {@code joutio.axon.console.processor.lag} ({@code processor},
 * {@code segment}) et l'instantané.
 *
 * <p>Un segment qui change de pod disparaît de la jauge au tour suivant : la série n'existe que là où le segment
 * est traité.</p>
 */
public class ProcessorLagMonitor implements DisposableBean {

    private static final Logger logger = LoggerFactory.getLogger(ProcessorLagMonitor.class);

    private final ObjectProvider<Configuration> configurationProvider;
    private final Duration interval;
    private final Map<String, Map<Integer, Long>> lags = new ConcurrentHashMap<>();
    private ScheduledExecutorService scheduler;
    private MultiGauge gauge;

    public ProcessorLagMonitor(ObjectProvider<Configuration> configurationProvider, Duration interval) {
        this.configurationProvider = configurationProvider;
        this.interval = interval;
    }

    /** Démarre les tours et la jauge ; à appeler une fois Axon démarré. */
    public synchronized void start(MeterRegistry registry) {
        if (scheduler != null) {
            return;
        }
        if (registry != null) {
            gauge = MultiGauge.builder("joutio.axon.console.processor.lag")
                    .description("Messages de la tête du flux pas encore lus par le segment")
                    .register(registry);
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "axon-console-lag");
            thread.setDaemon(true);
            return thread;
        });
        long millis = Math.max(1000L, interval.toMillis());
        scheduler.scheduleWithFixedDelay(this::safeRefresh, 0, millis, TimeUnit.MILLISECONDS);
    }

    /** Lag connu au dernier tour, par segment. */
    public Map<Integer, Long> lag(String processor) {
        return lags.getOrDefault(processor, Map.of());
    }

    void refresh() {
        Configuration configuration = configurationProvider.getIfAvailable();
        if (configuration == null) {
            return;
        }
        Map<StreamableMessageSource<?>, Map<String, Long>> heads = new IdentityHashMap<>();
        List<MultiGauge.Row<?>> rows = new ArrayList<>();
        Map<String, EventProcessor> processors = configuration.eventProcessingConfiguration().eventProcessors();
        lags.keySet().retainAll(processors.keySet());
        processors.forEach((name, processor) -> {
            if (!(processor instanceof TrackingEventProcessor tracking)) {
                return;
            }
            Map<String, Long> head = heads.computeIfAbsent(tracking.getMessageSource(), ProcessorLagMonitor::head);
            Map<Integer, Long> segments = new ConcurrentHashMap<>();
            for (Map.Entry<Integer, EventTrackerStatus> entry : tracking.processingStatus().entrySet()) {
                Long lag = TokenPositions.lag(head, entry.getValue().getTrackingToken());
                if (lag != null) {
                    segments.put(entry.getKey(), lag);
                    rows.add(MultiGauge.Row.of(Tags.of("processor", name, "segment", entry.getKey().toString()),
                            lag));
                }
            }
            lags.put(name, segments);
        });
        if (gauge != null) {
            gauge.register(rows, true);
        }
    }

    private void safeRefresh() {
        try {
            refresh();
        } catch (RuntimeException exception) {
            logger.warn("Could not compute processor lag: {}", exception.toString());
        }
    }

    private static Map<String, Long> head(StreamableMessageSource<?> source) {
        if (source == null) {
            return null;
        }
        try {
            return TokenPositions.of(source.createHeadToken());
        } catch (RuntimeException exception) {
            logger.warn("Could not read the head of {}: {}", source.getClass().getSimpleName(), exception.toString());
            return null;
        }
    }

    @Override
    public synchronized void destroy() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }
}
