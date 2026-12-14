package com.joutio.axon.autoconfigure.metrics;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.axonframework.commandhandling.CommandBus;
import org.axonframework.commandhandling.CommandCallback;
import org.axonframework.commandhandling.CommandMessage;
import org.axonframework.commandhandling.CommandResultMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TimedCommandBusTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final CommandBus delegate = mock(CommandBus.class);
    private final TimedCommandBus bus = new TimedCommandBus(delegate, registry);

    @Test
    @SuppressWarnings("unchecked")
    void records_the_command_round_trip_until_the_callback() {
        CommandMessage<Object> command = mock(CommandMessage.class);
        when(command.getCommandName()).thenReturn("AnswerQuestionCommand");
        CommandResultMessage<Object> success = mock(CommandResultMessage.class);
        when(success.isExceptional()).thenReturn(false);
        CommandCallback<Object, Object> callback = mock(CommandCallback.class);
        doAnswer(invocation -> {
            CommandCallback<Object, Object> timed = invocation.getArgument(1);
            timed.onResult(command, success);
            return null;
        }).when(delegate).dispatch(eq(command), any(CommandCallback.class));

        bus.dispatch(command, callback);

        ArgumentCaptor<CommandResultMessage> result = ArgumentCaptor.forClass(CommandResultMessage.class);
        verify(callback).onResult(eq(command), result.capture());
        assertThat(result.getValue()).isSameAs(success);
        assertThat(registry.get("joutio.axon.command.transport")
                .tags("command", "AnswerQuestionCommand", "result", "success").timer().count()).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void records_a_failed_command_result() {
        CommandMessage<Object> command = mock(CommandMessage.class);
        when(command.getCommandName()).thenReturn("CreateRoomCommand");
        CommandResultMessage<Object> failure = mock(CommandResultMessage.class);
        when(failure.isExceptional()).thenReturn(true);
        CommandCallback<Object, Object> callback = mock(CommandCallback.class);
        doAnswer(invocation -> {
            CommandCallback<Object, Object> timed = invocation.getArgument(1);
            timed.onResult(command, failure);
            return null;
        }).when(delegate).dispatch(eq(command), any(CommandCallback.class));

        bus.dispatch(command, callback);

        assertThat(registry.get("joutio.axon.command.transport")
                .tags("command", "CreateRoomCommand", "result", "failure").timer().count()).isEqualTo(1);
    }

    @Test
    void records_a_one_way_dispatch() {
        CommandMessage<Object> command = mock(CommandMessage.class);
        when(command.getCommandName()).thenReturn("MarkNotificationReadCommand");

        bus.dispatch(command);

        assertThat(registry.get("joutio.axon.command.transport")
                .tags("command", "MarkNotificationReadCommand", "result", "sent").timer().count()).isEqualTo(1);
    }
}
