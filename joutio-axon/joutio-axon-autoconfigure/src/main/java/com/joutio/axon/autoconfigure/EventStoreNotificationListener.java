package com.joutio.axon.autoconfigure;

import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.jdbc.JdbcConnectionDetails;
import org.springframework.context.SmartLifecycle;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;

/**
 * Écoute {@code LISTEN axon_events} sur une connexion dédiée, hors pool, et réveille l'event store du pod à chaque
 * commit d'événements d'une autre réplique ({@link NotifiedEventStore}). L'attente se fait sur la socket, sans requête :
 * au repos, rien ne circule. Après une coupure, il se reconnecte et relit une fois l'event store, puisqu'une
 * notification a pu se perdre pendant la coupure.
 */
public class EventStoreNotificationListener implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(EventStoreNotificationListener.class);
    private static final int WAIT_MILLIS = (int) Duration.ofSeconds(30).toMillis();
    private static final Duration RECONNECT_DELAY = Duration.ofSeconds(5);

    private final NotifiedEventStore eventStore;
    private final JdbcConnectionDetails database;

    private volatile boolean running;
    private volatile Connection connection;
    private Thread thread;

    public EventStoreNotificationListener(NotifiedEventStore eventStore, JdbcConnectionDetails database) {
        this.eventStore = eventStore;
        this.database = database;
    }

    @Override
    public void start() {
        running = true;
        thread = Thread.ofPlatform().daemon().name("axon-event-notifications").start(this::listen);
    }

    @Override
    public void stop() {
        running = false;
        close();
        thread.interrupt();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void listen() {
        while (running) {
            try (Connection listening = DriverManager.getConnection(
                    database.getJdbcUrl(), database.getUsername(), database.getPassword())) {
                connection = listening;
                try (Statement statement = listening.createStatement()) {
                    statement.execute("LISTEN " + NotifiedEventStore.CHANNEL);
                }
                eventStore.wake();
                PGConnection notifications = listening.unwrap(PGConnection.class);
                while (running) {
                    PGNotification[] received = notifications.getNotifications(WAIT_MILLIS);
                    if (received != null && received.length > 0) {
                        eventStore.wake();
                    }
                }
            } catch (SQLException e) {
                if (running) {
                    log.warn("Écoute des commits de l'event store interrompue, reprise dans {}", RECONNECT_DELAY, e);
                    pause();
                }
            }
        }
    }

    private void pause() {
        try {
            Thread.sleep(RECONNECT_DELAY);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void close() {
        Connection current = connection;
        if (current != null) {
            try {
                current.close();
            } catch (SQLException e) {
                log.debug("Fermeture de la connexion d'écoute", e);
            }
        }
    }
}
