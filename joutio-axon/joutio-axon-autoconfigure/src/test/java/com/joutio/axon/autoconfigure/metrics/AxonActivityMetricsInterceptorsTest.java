package com.joutio.axon.autoconfigure.metrics;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.axonframework.eventhandling.GenericEventMessage;
import org.axonframework.eventhandling.GenericTrackedEventMessage;
import org.axonframework.eventhandling.GlobalSequenceTrackingToken;
import org.axonframework.eventhandling.ReplayToken;
import org.axonframework.messaging.GenericMessage;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.axonframework.commandhandling.CommandMessage;
import org.axonframework.eventhandling.EventMessage;
import org.axonframework.messaging.InterceptorChain;
import org.axonframework.messaging.unitofwork.UnitOfWork;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SuppressWarnings({"unchecked", "rawtypes"})
class AxonActivityMetricsInterceptorsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @Test
    void countsSuccessfulCommandWithDuration() throws Exception {
        MessageMetricsHandlerInterceptor<CommandMessage<?>> interceptor =
                new MessageMetricsHandlerInterceptor<>(registry, "joutio.axon.commands",
                        "joutio.axon.command.duration", null);

        UnitOfWork unitOfWork = mock(UnitOfWork.class);
        CommandMessage<?> message = mock(CommandMessage.class);
        when(unitOfWork.getMessage()).thenReturn(message);
        when(message.getPayloadType()).thenReturn((Class) String.class);
        InterceptorChain chain = mock(InterceptorChain.class);
        when(chain.proceed()).thenReturn("ok");

        interceptor.handle(unitOfWork, chain);

        assertThat(registry.get("joutio.axon.commands")
                .tags("name", "String", "result", "success").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("joutio.axon.command.duration")
                .tags("name", "String", "result", "success").timer().count()).isEqualTo(1);
    }

    @Test
    void countsFailedEventWithProcessorTag() throws Exception {
        MessageMetricsHandlerInterceptor<EventMessage<?>> interceptor =
                new MessageMetricsHandlerInterceptor<>(registry, "joutio.axon.events.processed",
                        "joutio.axon.event.duration", "joutio-game-projection");

        UnitOfWork unitOfWork = mock(UnitOfWork.class);
        EventMessage<?> message = mock(EventMessage.class);
        when(unitOfWork.getMessage()).thenReturn(message);
        when(message.getPayloadType()).thenReturn((Class) Integer.class);
        InterceptorChain chain = mock(InterceptorChain.class);
        when(chain.proceed()).thenThrow(new IllegalStateException("boom"));

        assertThatThrownBy(() -> interceptor.handle(unitOfWork, chain)).isInstanceOf(IllegalStateException.class);

        assertThat(registry.get("joutio.axon.events.processed")
                .tags("name", "Integer", "result", "failure", "processor", "joutio-game-projection")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    void recordsTheAgeOfLiveEventsOnly() throws Exception {
        MessageMetricsHandlerInterceptor<EventMessage<?>> interceptor =
                new MessageMetricsHandlerInterceptor<>(registry, "joutio.axon.events.processed",
                        "joutio.axon.event.duration", "game-projection");
        InterceptorChain chain = mock(InterceptorChain.class);
        EventMessage<?> live = new GenericTrackedEventMessage<>(new GlobalSequenceTrackingToken(5),
                new GenericEventMessage<>(new GenericMessage<>("e"), () -> Instant.now().minusSeconds(3)));
        EventMessage<?> replayed = new GenericTrackedEventMessage<>(
                ReplayToken.createReplayToken(new GlobalSequenceTrackingToken(10), new GlobalSequenceTrackingToken(5)),
                new GenericEventMessage<>(new GenericMessage<>("e"), () -> Instant.now().minusSeconds(3600)));

        for (EventMessage<?> message : List.of(live, replayed)) {
            UnitOfWork unitOfWork = mock(UnitOfWork.class);
            when(unitOfWork.getMessage()).thenReturn(message);
            interceptor.handle(unitOfWork, chain);
        }

        Timer age = registry.get("joutio.axon.event.age").tag("processor", "game-projection").timer();
        assertThat(age.count()).isEqualTo(1);
        assertThat(age.max(TimeUnit.SECONDS)).isBetween(2.0, 10.0);
    }

    @Test
    void countsPublishedEvents() {
        EventPublishMetricsDispatchInterceptor interceptor = new EventPublishMetricsDispatchInterceptor(registry);
        EventMessage<?> message = mock(EventMessage.class);
        when(message.getPayloadType()).thenReturn((Class) Long.class);

        interceptor.handle(List.of(message)).apply(0, message);

        assertThat(registry.get("joutio.axon.events.published").tag("name", "Long").counter().count())
                .isEqualTo(1.0);
    }
}
