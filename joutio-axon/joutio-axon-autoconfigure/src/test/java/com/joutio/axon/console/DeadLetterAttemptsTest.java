package com.joutio.axon.console;

import org.axonframework.eventhandling.EventMessage;
import org.axonframework.eventhandling.GenericEventMessage;
import org.axonframework.messaging.MetaData;
import org.axonframework.messaging.deadletter.DeadLetter;
import org.axonframework.messaging.deadletter.EnqueueDecision;
import org.axonframework.messaging.deadletter.GenericDeadLetter;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.assertj.core.api.Assertions.assertThat;

class DeadLetterAttemptsTest {

    @Test
    void policyCountsEachFailedAttempt() {
        DeadLetter<EventMessage<?>> letter = new GenericDeadLetter<>("sequence", GenericEventMessage.asEventMessage("e"));

        EnqueueDecision<EventMessage<?>> first = DeadLetterAttempts.policy().decide(letter, new IllegalStateException());
        DeadLetter<? extends EventMessage<?>> failedOnce = letter.withDiagnostics(first.withDiagnostics(letter).diagnostics());
        EnqueueDecision<EventMessage<?>> second = DeadLetterAttempts.policy().decide(
                (DeadLetter<EventMessage<?>>) failedOnce, new IllegalStateException());

        assertThat(first.shouldEnqueue()).isTrue();
        assertThat(DeadLetterAttempts.of(failedOnce)).isEqualTo(1);
        assertThat(DeadLetterAttempts.of(second.withDiagnostics(failedOnce))).isEqualTo(2);
    }

    @Test
    void lettersWithoutDiagnosticsHaveNoAttempt() {
        DeadLetter<EventMessage<?>> letter = new GenericDeadLetter<>("sequence", GenericEventMessage.asEventMessage("e"));

        assertThat(DeadLetterAttempts.of(letter)).isZero();
        assertThat(DeadLetterAttempts.of(letter.withDiagnostics(MetaData.with(DeadLetterAttempts.KEY, "3"))))
                .isEqualTo(3);
    }

    @Test
    void filterMatchesCauseAgeAndAttempts() {
        DeadLetter<EventMessage<?>> letter = new GenericDeadLetter<EventMessage<?>>("sequence",
                GenericEventMessage.asEventMessage("e"), new IllegalStateException("Topic missing"))
                .withDiagnostics(MetaData.with(DeadLetterAttempts.KEY, 2));
        Instant later = Instant.now().plusSeconds(60);

        assertThat(new ConsoleController.DlqFilter("topic MISSING", later, 2).test(letter)).isTrue();
        assertThat(new ConsoleController.DlqFilter("timeout", null, null).test(letter)).isFalse();
        assertThat(new ConsoleController.DlqFilter(null, Instant.EPOCH, null).test(letter)).isFalse();
        assertThat(new ConsoleController.DlqFilter(null, null, 3).test(letter)).isFalse();
    }
}
