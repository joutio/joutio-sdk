package com.joutio.axon.console;

import org.axonframework.eventhandling.EventMessage;
import org.axonframework.messaging.MetaData;
import org.axonframework.messaging.deadletter.Decisions;
import org.axonframework.messaging.deadletter.DeadLetter;
import org.axonframework.messaging.deadletter.EnqueuePolicy;

/**
 * Nombre de traitements en échec d'un message mis de côté, tenu dans les diagnostics de la lettre
 * ({@value #KEY}) : la politique de mise en DLQ du SDK l'incrémente à chaque échec, premier compris.
 */
public final class DeadLetterAttempts {

    public static final String KEY = "attempts";

    private DeadLetterAttempts() {
    }

    /** Politique par défaut des groupes avec DLQ : met de côté en comptant l'essai. */
    public static EnqueuePolicy<EventMessage<?>> policy() {
        return (letter, cause) -> Decisions.enqueue(cause,
                failed -> failed.diagnostics().and(KEY, of(failed) + 1));
    }

    public static int of(DeadLetter<?> letter) {
        MetaData diagnostics = letter.diagnostics();
        Object value = diagnostics == null ? null : diagnostics.get(KEY);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException exception) {
                return 0;
            }
        }
        return 0;
    }
}
