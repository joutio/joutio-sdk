package com.joutio.axon.deadline;


import org.axonframework.deadline.AbstractDeadlineManager;
import org.axonframework.deadline.DeadlineManager;
import org.axonframework.messaging.ScopeDescriptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.NonNull;

import java.time.Instant;

/**
 * Route chaque échéance selon son délai : moins de 5 min sur le gestionnaire transitoire, au-delà sur le persistant.
 *
 * <p>La portée ({@link ScopeDescriptor}) n'est jamais lue ici : un agrégat qui pose une échéance dans son
 * constructeur n'a pas encore de racine, et Axon ne résout son identifiant qu'au moment de l'enregistrer.</p>
 */
public class CombinedDeadlineManager extends AbstractDeadlineManager {

    private static final Logger logger = LoggerFactory.getLogger(CombinedDeadlineManager.class);
    private static final long TRANSIENT_LIMIT = 300L;
    private final DeadlineManager transientDeadlineManager;
    private final DeadlineManager persistentDeadlineManager;

    public CombinedDeadlineManager(DeadlineManager transientDeadlineManager, DeadlineManager persistentDeadlineManager) {
        this.transientDeadlineManager = transientDeadlineManager;
        this.persistentDeadlineManager = persistentDeadlineManager;
    }

    @Override
    public String schedule(@NonNull Instant triggerDateTime, @NonNull String deadlineName, Object messageOrPayload, @NonNull ScopeDescriptor deadlineScope) {
        if (Instant.now().plusSeconds(TRANSIENT_LIMIT).isAfter(triggerDateTime)) {
            logger.debug("Scheduling deadline {} at {} on transientDeadlineManager", deadlineName, triggerDateTime);
            return transientDeadlineManager.schedule(triggerDateTime, deadlineName, messageOrPayload, deadlineScope);
        } else {
            logger.debug("Scheduling deadline {} at {} on persistentDeadlineManager", deadlineName, triggerDateTime);
            return persistentDeadlineManager.schedule(triggerDateTime, deadlineName, messageOrPayload, deadlineScope);
        }
    }

    @Override
    public void cancelSchedule(@NonNull String deadlineName, @NonNull String scheduleId) {
        transientDeadlineManager.cancelSchedule(deadlineName, scheduleId);
        persistentDeadlineManager.cancelSchedule(deadlineName, scheduleId);
    }

    @Override
    public void cancelAll(@NonNull String deadlineName) {
        transientDeadlineManager.cancelAll(deadlineName);
        persistentDeadlineManager.cancelAll(deadlineName);
    }

    @Override
    public void cancelAllWithinScope(@NonNull String deadlineName, @NonNull ScopeDescriptor scope) {
        transientDeadlineManager.cancelAllWithinScope(deadlineName, scope);
        persistentDeadlineManager.cancelAllWithinScope(deadlineName, scope);
    }
}