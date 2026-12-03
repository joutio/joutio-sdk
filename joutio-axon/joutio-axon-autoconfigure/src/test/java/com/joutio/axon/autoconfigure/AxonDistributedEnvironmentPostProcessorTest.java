package com.joutio.axon.autoconfigure;

import org.axonframework.extensions.kafka.KafkaProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class AxonDistributedEnvironmentPostProcessorTest {

    private final StandardEnvironment environment = new StandardEnvironment();
    private final AxonDistributedEnvironmentPostProcessor postProcessor =
            new AxonDistributedEnvironmentPostProcessor();

    @Test
    void includesNotReadyAddressesSoTheLocalPodIsDiscoverableAtStartup() {
        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty(
                "spring.cloud.kubernetes.discovery.include-not-ready-addresses", Boolean.class))
                .isTrue();
    }

    @Test
    void disablesAxonIqConsoleMessageSystemPropertyByDefault() {
        String previous = System.getProperty("disable-axoniq-console-message");
        System.clearProperty("disable-axoniq-console-message");
        try {
            postProcessor.postProcessEnvironment(environment, new SpringApplication());

            assertThat(System.getProperty("disable-axoniq-console-message")).isEqualTo("true");
        } finally {
            if (previous == null) {
                System.clearProperty("disable-axoniq-console-message");
            } else {
                System.setProperty("disable-axoniq-console-message", previous);
            }
        }
    }

    @Test
    void keepsAxonDistributedDefaults() {
        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("axon.distributed.enabled", Boolean.class)).isTrue();
        assertThat(environment.getProperty("spring.cloud.kubernetes.discovery.enabled", Boolean.class)).isFalse();
    }

    @Test
    void storesAxonBinaryColumnsAsBytea() {
        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("spring.jpa.properties.hibernate.dialect"))
                .isEqualTo(ByteaPostgreSQLDialect.class.getName());
    }

    @Test
    void rereadsTheEventStoreOnlyAsAFallbackToCommitNotifications() {
        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("axon.eventstore.fetch-delay")).isEqualTo("5s");
    }

    @Test
    void keepsIdleWorkersClaimsForThirtySeconds() {
        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("axon.eventhandling.tokenstore.claim-timeout")).isEqualTo("30s");
    }

    @Test
    void waitsFiveSecondsForAnEmptyKafkaFetch() {
        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        KafkaProperties kafka = Binder.get(environment).bind("axon.kafka", KafkaProperties.class).get();
        assertThat(kafka.buildConsumerProperties()).containsEntry("fetch.max.wait.ms", "5000");
    }

    @Test
    void replacesAxonIgnoreListingWithLastKnownCapabilities() {
        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("axon.distributed.spring-cloud.enable-ignore-listing", Boolean.class))
                .isFalse();
    }
}
