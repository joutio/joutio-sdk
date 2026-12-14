package com.joutio.axon.autoconfigure.metrics;

import org.axonframework.common.Registration;
import org.axonframework.deadline.DeadlineManager;
import org.axonframework.deadline.DeadlineMessage;
import org.axonframework.messaging.MessageDispatchInterceptor;
import org.axonframework.messaging.MessageHandlerInterceptor;
import org.axonframework.messaging.ScopeDescriptor;

import java.time.Instant;

/** Décore un {@link DeadlineManager} pour alimenter {@link DeadlineDelayRecorder} au schedule et au déclenchement. */
public class TimedDeadlineManager implements DeadlineManager {

    private final DeadlineManager delegate;
    private final DeadlineDelayRecorder recorder;

    public TimedDeadlineManager(DeadlineManager delegate, DeadlineDelayRecorder recorder) {
        this.delegate = delegate;
        this.recorder = recorder;
    }

    @Override
    public String schedule(Instant triggerDateTime, String deadlineName, Object messageOrPayload,
                           ScopeDescriptor deadlineScope) {
        String scheduleId = delegate.schedule(triggerDateTime, deadlineName, messageOrPayload, deadlineScope);
        recorder.scheduled(scheduleId, deadlineName, triggerDateTime, deadlineScope);
        return scheduleId;
    }

    @Override
    public void cancelSchedule(String deadlineName, String scheduleId) {
        recorder.cancelled(scheduleId);
        delegate.cancelSchedule(deadlineName, scheduleId);
    }

    @Override
    public void cancelAll(String deadlineName) {
        recorder.cancelledAll(deadlineName);
        delegate.cancelAll(deadlineName);
    }

    @Override
    public void cancelAllWithinScope(String deadlineName, ScopeDescriptor scope) {
        recorder.cancelledWithinScope(deadlineName, scope);
        delegate.cancelAllWithinScope(deadlineName, scope);
    }

    @Override
    public Registration registerDispatchInterceptor(MessageDispatchInterceptor<? super DeadlineMessage<?>> interceptor) {
        return delegate.registerDispatchInterceptor(interceptor);
    }

    @Override
    public Registration registerHandlerInterceptor(MessageHandlerInterceptor<? super DeadlineMessage<?>> interceptor) {
        return delegate.registerHandlerInterceptor(interceptor);
    }
}
