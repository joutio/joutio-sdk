package com.joutio.axon.autoconfigure;

import org.axonframework.commandhandling.CommandExecutionException;
import org.axonframework.commandhandling.NoHandlerForCommandException;
import org.axonframework.commandhandling.SimpleCommandBus;
import org.axonframework.commandhandling.distributed.CommandDispatchException;
import org.axonframework.commandhandling.gateway.CommandGateway;
import org.axonframework.modelling.command.ConcurrencyException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransientCommandRetrySchedulerTest {

    @Test
    void localSequenceConflict_isTransient() {
        assertThat(TransientCommandRetryScheduler.isTransient(new ConcurrencyException("seq 5"))).isTrue();
    }

    @Test
    void undeliveredCommand_isTransient() {
        assertThat(TransientCommandRetryScheduler.isTransient(
                new CommandDispatchException("game-2 unavailable", null))).isTrue();
        assertThat(TransientCommandRetryScheduler.isTransient(
                new NoHandlerForCommandException("ring being rebuilt"))).isTrue();
    }

    @Test
    void wrappedSequenceConflict_isTransient() {
        assertThat(TransientCommandRetryScheduler.isTransient(
                new CommandExecutionException("handler failed", new ConcurrencyException("seq 5")))).isTrue();
    }

    @Test
    void businessRefusalOrTimeout_isNotRetried() {
        assertThat(TransientCommandRetryScheduler.isTransient(new CommandExecutionException("ended", null,
                Map.of("type", "urn:joutio:game:ended")))).isFalse();
        assertThat(TransientCommandRetryScheduler.isTransient(new CommandExecutionException("no response in time",
                new TimeoutException("deadline exceeded")))).isFalse();
        assertThat(TransientCommandRetryScheduler.isTransient(new IllegalStateException("refus"))).isFalse();
    }

    @Test
    void gateway_retriesASequenceConflictThenSucceeds() throws Exception {
        SimpleCommandBus commandBus = SimpleCommandBus.builder().build();
        AtomicInteger attempts = new AtomicInteger();
        commandBus.subscribe(String.class.getName(), command -> {
            if (attempts.incrementAndGet() == 1) {
                throw new ConcurrencyException("agrégat en cache périmé");
            }
            return "ok";
        });
        CommandGatewayRetryAutoConfiguration autoConfiguration = new CommandGatewayRetryAutoConfiguration();
        try {
            CommandGateway gateway = autoConfiguration.commandGateway(commandBus,
                    new CommandBusResilienceProperties(3, Duration.ofMillis(10)));

            Object result = gateway.send("close-round").get();

            assertThat(result).isEqualTo("ok");
            assertThat(attempts).hasValue(2);
        } finally {
            autoConfiguration.destroy();
        }
    }

    @Test
    void gateway_doesNotRetryABusinessRefusal() {
        SimpleCommandBus commandBus = SimpleCommandBus.builder().build();
        AtomicInteger attempts = new AtomicInteger();
        commandBus.subscribe(String.class.getName(), command -> {
            attempts.incrementAndGet();
            throw new IllegalStateException("partie terminée");
        });
        CommandGatewayRetryAutoConfiguration autoConfiguration = new CommandGatewayRetryAutoConfiguration();
        try {
            CommandGateway gateway = autoConfiguration.commandGateway(commandBus,
                    new CommandBusResilienceProperties(3, Duration.ofMillis(10)));

            assertThatThrownBy(() -> gateway.send("close-round").get()).hasCauseInstanceOf(IllegalStateException.class);
            assertThat(attempts).hasValue(1);
        } finally {
            autoConfiguration.destroy();
        }
    }
}
