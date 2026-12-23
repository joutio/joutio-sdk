package com.joutio.axon.deadline;

import org.axonframework.common.Registration;
import org.axonframework.deadline.DeadlineManager;
import org.axonframework.deadline.DeadlineMessage;
import org.axonframework.messaging.MessageDispatchInterceptor;
import org.axonframework.messaging.MessageHandlerInterceptor;
import org.axonframework.messaging.ScopeDescriptor;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CombinedDeadlineManagerTest {

    private final RecordingDeadlineManager transientManager = new RecordingDeadlineManager();
    private final RecordingDeadlineManager persistentManager = new RecordingDeadlineManager();
    private final CombinedDeadlineManager manager = new CombinedDeadlineManager(transientManager, persistentManager);

    @Test
    void a_short_deadline_goes_to_the_transient_manager() {
        manager.schedule(Instant.now().plusSeconds(30), "round", null, UnresolvedScope.INSTANCE);

        assertThat(transientManager.scheduled).containsExactly("round");
        assertThat(persistentManager.scheduled).isEmpty();
    }

    @Test
    void a_long_deadline_goes_to_the_persistent_manager() {
        manager.schedule(Instant.now().plus(Duration.ofDays(1)), "expiry", null, UnresolvedScope.INSTANCE);

        assertThat(persistentManager.scheduled).containsExactly("expiry");
        assertThat(transientManager.scheduled).isEmpty();
    }

    /** Portée d'un agrégat encore en construction : la décrire échoue, comme lire son identifiant. */
    private enum UnresolvedScope implements ScopeDescriptor {
        INSTANCE;

        @Override
        public String scopeDescription() {
            throw new IllegalStateException("L'agrégat n'a pas encore d'identifiant");
        }
    }

    /** Retient le nom des échéances reçues. */
    private static final class RecordingDeadlineManager implements DeadlineManager {

        private final List<String> scheduled = new ArrayList<>();

        @Override
        public String schedule(Instant triggerDateTime, String deadlineName, Object messageOrPayload,
                               ScopeDescriptor deadlineScope) {
            scheduled.add(deadlineName);
            return deadlineName;
        }

        @Override
        public void cancelSchedule(String deadlineName, String scheduleId) {
        }

        @Override
        public void cancelAll(String deadlineName) {
        }

        @Override
        public void cancelAllWithinScope(String deadlineName, ScopeDescriptor scope) {
        }

        @Override
        public Registration registerDispatchInterceptor(
                MessageDispatchInterceptor<? super DeadlineMessage<?>> interceptor) {
            return () -> true;
        }

        @Override
        public Registration registerHandlerInterceptor(
                MessageHandlerInterceptor<? super DeadlineMessage<?>> interceptor) {
            return () -> true;
        }
    }
}
