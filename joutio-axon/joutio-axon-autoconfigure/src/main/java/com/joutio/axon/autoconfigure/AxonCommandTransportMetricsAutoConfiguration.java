package com.joutio.axon.autoconfigure;

import com.joutio.axon.autoconfigure.metrics.TimedCommandBus;
import io.micrometer.core.instrument.MeterRegistry;
import org.axonframework.commandhandling.CommandBus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/**
 * Décore le bus de commandes distribué ({@code distributedCommandBus}) par {@link TimedCommandBus} :
 * {@code joutio_axon_command_transport_seconds{command, result}} mesure le temps passé par les threads de saga et de
 * deadline dans l'envoi d'une commande vers un autre pod. Le connecteur Spring Cloud (qui porte aussi l'endpoint HTTP
 * {@code /spring-command-bus-connector/command} en tant que contrôleur) n'est pas touché.
 */
@AutoConfiguration
@ConditionalOnClass({CommandBus.class, MeterRegistry.class})
public class AxonCommandTransportMetricsAutoConfiguration {

    @Bean
    public static BeanPostProcessor timedCommandBusPostProcessor(ObjectProvider<MeterRegistry> meterRegistry) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if ("distributedCommandBus".equals(beanName) && bean instanceof CommandBus commandBus
                        && !(bean instanceof TimedCommandBus)) {
                    return new TimedCommandBus(commandBus, meterRegistry.getObject());
                }
                return bean;
            }
        };
    }
}
