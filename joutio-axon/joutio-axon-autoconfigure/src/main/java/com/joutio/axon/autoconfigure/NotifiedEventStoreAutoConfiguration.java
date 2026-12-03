package com.joutio.axon.autoconfigure;

import org.axonframework.common.jpa.EntityManagerProvider;
import org.axonframework.config.Configuration;
import org.axonframework.eventhandling.EventBusSpanFactory;
import org.axonframework.eventsourcing.eventstore.EmbeddedEventStore;
import org.axonframework.eventsourcing.eventstore.EventStorageEngine;
import org.axonframework.eventsourcing.eventstore.EventStore;
import org.axonframework.springboot.EmbeddedEventStoreProperties;
import org.axonframework.springboot.autoconfig.AxonAutoConfiguration;
import org.axonframework.springboot.autoconfig.JpaAutoConfiguration;
import org.axonframework.springboot.autoconfig.JpaEventStoreAutoConfiguration;
import org.postgresql.PGConnection;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.jdbc.JdbcConnectionDetails;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Remplace l'event store embarqué d'Axon par {@link NotifiedEventStore}, avec les mêmes réglages
 * ({@code axon.eventstore.*}), et démarre son écoute des commits ({@link EventStoreNotificationListener}).
 */
@AutoConfiguration(after = {JpaAutoConfiguration.class, JpaEventStoreAutoConfiguration.class},
        before = AxonAutoConfiguration.class)
@ConditionalOnClass({EmbeddedEventStore.class, PGConnection.class})
@ConditionalOnBean({EventStorageEngine.class, EntityManagerProvider.class, JdbcConnectionDetails.class})
@EnableConfigurationProperties(EmbeddedEventStoreProperties.class)
public class NotifiedEventStoreAutoConfiguration {

    @Qualifier("eventStore")
    @Bean(name = "eventBus")
    public NotifiedEventStore eventStore(EventStorageEngine storageEngine, Configuration configuration,
                                         EntityManagerProvider entityManagerProvider,
                                         EmbeddedEventStoreProperties properties) {
        return new NotifiedEventStore(EmbeddedEventStore.builder()
                .storageEngine(storageEngine)
                .messageMonitor(configuration.messageMonitor(EventStore.class, "eventStore"))
                .spanFactory(configuration.getComponent(EventBusSpanFactory.class))
                .optimizeEventConsumption(properties.isOptimizeEventConsumption())
                .cachedEvents(properties.getCachedEvents())
                .fetchDelay(properties.getFetchDelay().toMillis())
                .cleanupDelay(properties.getCleanupDelay().toMillis()), entityManagerProvider);
    }

    @Bean
    public EventStoreNotificationListener eventStoreNotificationListener(NotifiedEventStore eventStore,
                                                                         JdbcConnectionDetails database) {
        return new EventStoreNotificationListener(eventStore, database);
    }
}
