package com.joutio.axon.autoconfigure;

import org.axonframework.common.jpa.EntityManagerProvider;
import org.axonframework.eventhandling.EventMessage;
import org.axonframework.eventsourcing.eventstore.EmbeddedEventStore;

import java.util.List;

/**
 * Event store embarqué qui pousse ses écritures aux autres pods, comme Axon Server : la transaction qui enregistre des
 * événements envoie {@code NOTIFY axon_events}, que Postgres ne livre qu'à son commit. Chaque pod l'écoute
 * ({@link EventStoreNotificationListener}) et réveille aussitôt la lecture de son event store ({@link #wake()}) : le
 * publisher Kafka voit l'événement d'une autre réplique en quelques millisecondes, sans relecture périodique.
 * {@code axon.eventstore.fetch-delay} ne sert plus que de filet.
 */
public class NotifiedEventStore extends EmbeddedEventStore {

    static final String CHANNEL = "axon_events";

    private final EntityManagerProvider entityManagerProvider;

    public NotifiedEventStore(EmbeddedEventStore.Builder builder, EntityManagerProvider entityManagerProvider) {
        super(builder);
        this.entityManagerProvider = entityManagerProvider;
    }

    @Override
    protected void prepareCommit(List<? extends EventMessage<?>> events) {
        super.prepareCommit(events);
        // Même EntityManager, donc même transaction, que le moteur JPA qui vient d'écrire les événements.
        entityManagerProvider.getEntityManager().createNativeQuery("NOTIFY " + CHANNEL).executeUpdate();
    }

    /** Relit l'event store sans attendre {@code fetch-delay} : des événements ont été commités ailleurs. */
    public void wake() {
        afterCommit(List.of());
    }
}
