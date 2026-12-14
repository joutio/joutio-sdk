package com.joutio.axon.autoconfigure.metrics;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.axonframework.deadline.DeadlineMessage;
import org.axonframework.deadline.GenericDeadlineMessage;
import org.axonframework.messaging.InterceptorChain;
import org.axonframework.messaging.ScopeDescriptor;
import org.axonframework.messaging.unitofwork.UnitOfWork;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeadlineDelayRecorderTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final DeadlineDelayRecorder recorder = new DeadlineDelayRecorder(registry);

    @Test
    void records_the_delay_between_planned_and_actual_trigger() throws Exception {
        GenericDeadlineMessage<String> message = new GenericDeadlineMessage<>("room-expiry", "payload");
        recorder.scheduled(message.getIdentifier(), "room-expiry", Instant.now().minusSeconds(2),
                mock(ScopeDescriptor.class));

        UnitOfWork<DeadlineMessage<String>> unitOfWork = mock(UnitOfWork.class);
        when(unitOfWork.getMessage()).thenReturn(message);
        InterceptorChain chain = mock(InterceptorChain.class);
        when(chain.proceed()).thenReturn("done");

        assertThat(recorder.handle(unitOfWork, chain)).isEqualTo("done");
        assertThat(registry.get("joutio.axon.deadline.delay").tag("deadline", "room-expiry").timer().count())
                .isEqualTo(1);
        assertThat(registry.get("joutio.axon.deadline.delay").tag("deadline", "room-expiry").timer().totalTime(
                java.util.concurrent.TimeUnit.SECONDS)).isGreaterThanOrEqualTo(1.9);
    }

    @Test
    void ignores_a_cancelled_or_restored_deadline() throws Exception {
        GenericDeadlineMessage<String> message = new GenericDeadlineMessage<>("room-expiry", "payload");
        recorder.scheduled(message.getIdentifier(), "room-expiry", Instant.now(), mock(ScopeDescriptor.class));
        recorder.cancelled(message.getIdentifier());

        UnitOfWork<DeadlineMessage<String>> unitOfWork = mock(UnitOfWork.class);
        when(unitOfWork.getMessage()).thenReturn(message);
        InterceptorChain chain = mock(InterceptorChain.class);
        when(chain.proceed()).thenReturn("done");

        recorder.handle(unitOfWork, chain);

        assertThat(registry.find("joutio.axon.deadline.delay").timer()).isNull();
    }
}
