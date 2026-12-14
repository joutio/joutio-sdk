package com.joutio.axon.autoconfigure.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.axonframework.commandhandling.CommandBus;
import org.axonframework.commandhandling.CommandCallback;
import org.axonframework.commandhandling.CommandMessage;
import org.axonframework.commandhandling.CommandResultMessage;
import org.axonframework.common.Registration;
import org.axonframework.messaging.MessageDispatchInterceptor;
import org.axonframework.messaging.MessageHandler;
import org.axonframework.messaging.MessageHandlerInterceptor;

/**
 * Décore le bus de commandes distribué : {@code joutio_axon_command_transport_seconds{command, result}} mesure
 * l'aller-retour d'un envoi, du dispatch jusqu'à l'arrivée du résultat — routage, appel HTTP vers le pod cible et
 * traitement du pair compris. C'est ce temps qui occupe le thread de saga ou de deadline appelant tant que
 * {@code SpringHttpCommandBusConnector} reste en {@code DirectExecutor}.
 */
public class TimedCommandBus implements CommandBus {

    static final String METRIC = "joutio.axon.command.transport";

    private final CommandBus delegate;
    private final MeterRegistry registry;

    public TimedCommandBus(CommandBus delegate, MeterRegistry registry) {
        this.delegate = delegate;
        this.registry = registry;
    }

    @Override
    public <C> void dispatch(CommandMessage<C> command) {
        Timer.Sample sample = Timer.start(registry);
        try {
            delegate.dispatch(command);
        } catch (RuntimeException | Error failure) {
            stop(sample, command, "error");
            throw failure;
        }
        stop(sample, command, "sent");
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public <C, R> void dispatch(CommandMessage<C> command, CommandCallback<? super C, ? super R> callback) {
        Timer.Sample sample = Timer.start(registry);
        CommandCallback timed = (message, result) -> {
            stop(sample, command, ((CommandResultMessage<?>) result).isExceptional() ? "failure" : "success");
            callback.onResult((CommandMessage) message, (CommandResultMessage) result);
        };
        try {
            delegate.dispatch(command, timed);
        } catch (RuntimeException | Error failure) {
            stop(sample, command, "error");
            throw failure;
        }
    }

    @Override
    public Registration subscribe(String commandName, MessageHandler<? super CommandMessage<?>> handler) {
        return delegate.subscribe(commandName, handler);
    }

    @Override
    public Registration registerDispatchInterceptor(
            MessageDispatchInterceptor<? super CommandMessage<?>> interceptor) {
        return delegate.registerDispatchInterceptor(interceptor);
    }

    @Override
    public Registration registerHandlerInterceptor(
            MessageHandlerInterceptor<? super CommandMessage<?>> interceptor) {
        return delegate.registerHandlerInterceptor(interceptor);
    }

    private void stop(Timer.Sample sample, CommandMessage<?> command, String result) {
        sample.stop(Timer.builder(METRIC)
                .description("Aller-retour d'un envoi de commande : routage, transport vers le pair et traitement")
                .tag("command", command.getCommandName())
                .tag("result", result)
                .publishPercentileHistogram()
                .register(registry));
    }
}
