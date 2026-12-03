package com.joutio.axon.autoconfigure;

import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.axonframework.extensions.kafka.autoconfig.KafkaAutoConfiguration;
import org.axonframework.extensions.kafka.eventhandling.KafkaMessageConverter;
import org.axonframework.extensions.kafka.eventhandling.consumer.ConsumerFactory;
import org.axonframework.extensions.kafka.eventhandling.consumer.Fetcher;
import org.axonframework.serialization.Serializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AxonDistributedKafkaAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean("eventSerializer", Serializer.class, () -> mock(Serializer.class))
            .withBean("kafkaConsumerFactory", ConsumerFactory.class,
                    () -> groupId -> new MockConsumer<>(OffsetResetStrategy.EARLIEST))
            .withBean("kafkaFetcher", Fetcher.class, () -> mock(Fetcher.class))
            .withBean("kafkaMessageConverter", KafkaMessageConverter.class, () -> mock(KafkaMessageConverter.class))
            .withPropertyValues("axon.kafka.publisher.enabled=false")
            .withConfiguration(AutoConfigurations.of(KafkaAutoConfiguration.class,
                    AxonDistributedKafkaAutoConfiguration.class));

    @Test
    void replacesTheAxonStreamableSourceWithTheClosingOne() {
        runner.run(context -> assertThat(context.getBean("streamableKafkaMessageSource"))
                .isInstanceOf(ClosingStreamableKafkaMessageSource.class));
    }
}
