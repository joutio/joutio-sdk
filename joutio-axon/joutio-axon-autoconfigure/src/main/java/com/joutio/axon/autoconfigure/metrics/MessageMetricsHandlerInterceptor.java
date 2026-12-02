package com.joutio.axon.autoconfigure.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import org.axonframework.eventhandling.EventMessage;
import org.axonframework.eventhandling.ReplayToken;
import org.axonframework.messaging.InterceptorChain;
import org.axonframework.messaging.Message;
import org.axonframework.messaging.MessageHandlerInterceptor;
import org.axonframework.messaging.unitofwork.UnitOfWork;
import java.time.Duration;
import java.time.Instant;

/**
 * {@link MessageHandlerInterceptor} qui mesure le traitement d'un message Axon (commande, événement) :
 * compteur {@code result=success|failure} + timer de durée (histogramme). Pour un événement en direct (hors replay),
 * {@code joutio.axon.event.age} mesure aussi le délai entre sa publication et son traitement, par processor.
 *
 * @param <M> type de message (CommandMessage / EventMessage)
 */
public class MessageMetricsHandlerInterceptor<M extends Message<?>> implements MessageHandlerInterceptor<M> {

    static final String EVENT_AGE = "joutio.axon.event.age";

    private final MeterRegistry registry;
    private final String counterName;
    private final String timerName;
    private final String processorName;

    public MessageMetricsHandlerInterceptor(MeterRegistry registry,
                                            String counterName,
                                            String timerName,
                                            String processorName) {
        this.registry = registry;
        this.counterName = counterName;
        this.timerName = timerName;
        this.processorName = processorName;
    }

    @Override
    public Object handle(UnitOfWork<? extends M> unitOfWork, InterceptorChain chain) throws Exception {
        recordAge(unitOfWork.getMessage());
        String messageName = payloadName(unitOfWork.getMessage());
        Timer.Sample sample = Timer.start(registry);
        String result = "success";
        try {
            return chain.proceed();
        } catch (Exception exception) {
            result = "failure";
            throw exception;
        } finally {
            Tags tags = Tags.of("name", messageName, "result", result);
            if (processorName != null && !processorName.isBlank()) {
                tags = tags.and("processor", processorName);
            }
            Counter.builder(counterName).tags(tags).register(registry).increment();
            sample.stop(Timer.builder(timerName).tags(tags).publishPercentileHistogram().register(registry));
        }
    }

    private void recordAge(Message<?> message) {
        if (!(message instanceof EventMessage<?> event) || event.getTimestamp() == null
                || ReplayToken.isReplay(message)) {
            return;
        }
        Duration age = Duration.between(event.getTimestamp(), Instant.now());
        Timer.builder(EVENT_AGE)
                .description("Délai entre la publication d'un événement et son traitement")
                .tags(processorName == null || processorName.isBlank() ? Tags.empty() : Tags.of("processor", processorName))
                .publishPercentileHistogram()
                .register(registry)
                .record(age.isNegative() ? Duration.ZERO : age);
    }

    private static String payloadName(Message<?> message) {
        if (message == null || message.getPayloadType() == null) {
            return "unknown";
        }
        return message.getPayloadType().getSimpleName();
    }
}
