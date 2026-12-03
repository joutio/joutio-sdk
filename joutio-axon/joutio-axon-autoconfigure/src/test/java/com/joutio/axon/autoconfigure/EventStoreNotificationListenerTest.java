package com.joutio.axon.autoconfigure;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.jdbc.JdbcConnectionDetails;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.mockito.Mockito.after;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/** Réveil de l'event store sur le vrai {@code LISTEN/NOTIFY} de Postgres : au commit seulement. */
@Testcontainers
class EventStoreNotificationListenerTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private final NotifiedEventStore eventStore = mock(NotifiedEventStore.class);
    private EventStoreNotificationListener listener;
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;

    @BeforeEach
    void listen() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        listener = new EventStoreNotificationListener(eventStore, new JdbcConnectionDetails() {
            @Override
            public String getUsername() {
                return POSTGRES.getUsername();
            }

            @Override
            public String getPassword() {
                return POSTGRES.getPassword();
            }

            @Override
            public String getJdbcUrl() {
                return POSTGRES.getJdbcUrl();
            }
        });
        listener.start();
        // Relecture à la connexion : rattrape ce qui a pu être commité avant l'écoute.
        verify(eventStore, timeout(5_000)).wake();
        clearInvocations(eventStore);
    }

    @AfterEach
    void stop() {
        listener.stop();
    }

    @Test
    void wakesTheEventStoreWhenEventsAreCommittedElsewhere() {
        transaction.executeWithoutResult(status -> jdbc.execute("NOTIFY axon_events"));

        verify(eventStore, timeout(2_000)).wake();
    }

    @Test
    void ignoresEventsOfARolledBackTransaction() {
        transaction.executeWithoutResult(status -> {
            jdbc.execute("NOTIFY axon_events");
            status.setRollbackOnly();
        });

        verify(eventStore, after(500).never()).wake();
    }
}
