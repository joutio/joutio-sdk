package com.joutio.axon.autoconfigure.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.axonframework.deadline.DeadlineMessage;
import org.axonframework.messaging.InterceptorChain;
import org.axonframework.messaging.Message;
import org.axonframework.messaging.MessageHandlerInterceptor;
import org.axonframework.messaging.ScopeDescriptor;
import org.axonframework.messaging.unitofwork.UnitOfWork;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mesure le retard de déclenchement des deadlines : instant réel de traitement moins l'instant prévu
 * ({@code joutio_axon_deadline_delay_seconds{deadline}}). Un pool de threads saturé ou un pod qui s'endort
 * décalent les révélations, les réponses du bot et les échéances de salle.
 */
public class DeadlineDelayRecorder implements MessageHandlerInterceptor<DeadlineMessage<?>> {

    static final String METRIC = "joutio.axon.deadline.delay";

    private final MeterRegistry registry;
    private final Map<String, Scheduled> pending = new ConcurrentHashMap<>();

    public DeadlineDelayRecorder(MeterRegistry registry) {
        this.registry = registry;
    }

    public void scheduled(String scheduleId, String deadlineName, Instant triggerAt, ScopeDescriptor scope) {
        pending.put(scheduleId, new Scheduled(deadlineName, triggerAt, scope));
    }

    public void cancelled(String scheduleId) {
        pending.remove(scheduleId);
    }

    public void cancelledAll(String deadlineName) {
        pending.entrySet().removeIf(entry -> entry.getValue().deadlineName().equals(deadlineName));
    }

    public void cancelledWithinScope(String deadlineName, ScopeDescriptor scope) {
        pending.entrySet().removeIf(entry -> entry.getValue().deadlineName().equals(deadlineName)
                && entry.getValue().scope().equals(scope));
    }

    @Override
    public Object handle(UnitOfWork<? extends DeadlineMessage<?>> unitOfWork, InterceptorChain chain) throws Exception {
        DeadlineMessage<?> message = unitOfWork.getMessage();
        Scheduled scheduled = pending.remove(message.getIdentifier());
        if (scheduled != null) {
            Duration delay = Duration.between(scheduled.triggerAt(), Instant.now());
            Timer.builder(METRIC)
                    .description("Retard de déclenchement d'une deadline, instant réel moins instant prévu")
                    .tag("deadline", message.getDeadlineName())
                    .publishPercentileHistogram()
                    .register(registry)
                    .record(delay.isNegative() ? Duration.ZERO : delay);
        }
        return chain.proceed();
    }

    public record Scheduled(String deadlineName, Instant triggerAt, ScopeDescriptor scope) {
    }
}
