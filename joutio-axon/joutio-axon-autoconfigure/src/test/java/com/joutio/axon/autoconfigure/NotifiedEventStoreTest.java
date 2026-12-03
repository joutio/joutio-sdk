package com.joutio.axon.autoconfigure;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.axonframework.common.jpa.EntityManagerProvider;
import org.axonframework.eventhandling.EventMessage;
import org.axonframework.eventhandling.GenericEventMessage;
import org.axonframework.eventsourcing.eventstore.EmbeddedEventStore;
import org.axonframework.eventsourcing.eventstore.EventStorageEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.List;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NotifiedEventStoreTest {

    private final EventStorageEngine storageEngine = mock(EventStorageEngine.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final Query notify = mock(Query.class);
    private final NotifiedEventStore eventStore;

    NotifiedEventStoreTest() {
        EntityManagerProvider entityManagerProvider = () -> entityManager;
        when(entityManager.createNativeQuery("NOTIFY axon_events")).thenReturn(notify);
        eventStore = new NotifiedEventStore(EmbeddedEventStore.builder().storageEngine(storageEngine),
                entityManagerProvider);
    }

    @AfterEach
    void shutDown() {
        eventStore.shutDown();
    }

    @Test
    void notifiesOtherPodsInTheTransactionThatStoresTheEvents() {
        List<EventMessage<?>> events = List.of(GenericEventMessage.asEventMessage("created"));

        eventStore.prepareCommit(events);

        InOrder order = inOrder(storageEngine, notify);
        order.verify(storageEngine).appendEvents(events);
        order.verify(notify).executeUpdate();
    }
}
