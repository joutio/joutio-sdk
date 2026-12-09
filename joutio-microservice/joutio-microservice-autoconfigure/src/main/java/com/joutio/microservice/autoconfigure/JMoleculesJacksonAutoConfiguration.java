package com.joutio.microservice.autoconfigure;

import com.joutio.microservice.autoconfigure.jackson.JoutioJMoleculesModule;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Value objects et identifiants jMolecules écrits comme leur valeur, par {@link JoutioJMoleculesModule} (REST, bus,
 * event store : tous les {@code ObjectMapper} viennent du même builder). Le module de jmolecules-jackson, déclaré par
 * sa propre auto-configuration, est retiré : deux modules du même type ne s'appliqueraient pas dans un ordre sûr.
 */
@AutoConfiguration
public class JMoleculesJacksonAutoConfiguration {

    static final String JMOLECULES_MODULE_BEAN = "jMoleculesModule";

    @Bean
    static BeanDefinitionRegistryPostProcessor jmoleculesModuleRemoval() {
        return new JMoleculesModuleRemoval();
    }

    @Bean
    JoutioJMoleculesModule joutioJMoleculesModule() {
        return new JoutioJMoleculesModule();
    }

    private static final class JMoleculesModuleRemoval implements BeanDefinitionRegistryPostProcessor {

        @Override
        public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) {
            if (registry.containsBeanDefinition(JMOLECULES_MODULE_BEAN)) {
                registry.removeBeanDefinition(JMOLECULES_MODULE_BEAN);
            }
        }

        @Override
        public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        }
    }
}
