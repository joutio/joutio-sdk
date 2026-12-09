package com.joutio.microservice.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.jmolecules.ddd.types.Identifier;
import org.jmolecules.ddd.types.ValueObject;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JMoleculesJacksonAutoConfigurationTest {

    enum Choice { A, B }

    record Answers(Map<Choice, String> values) implements ValueObject {
    }

    record Label(String value) implements ValueObject {
    }

    record ItemIdentifier(String value) implements Identifier {
    }

    record Item(ItemIdentifier id, Label label, Answers answers) {
    }

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    org.jmolecules.jackson.config.JMoleculesJacksonAutoConfiguration.class,
                    JMoleculesJacksonAutoConfiguration.class));

    @Test
    void valueObjectsAreWrittenAndReadAsTheirValue_mapsIncluded() {
        context.run(application -> {
            ObjectMapper mapper = application.getBean(ObjectMapper.class);
            Item item = new Item(new ItemIdentifier("item-1"), new Label("Paris"),
                    new Answers(Map.of(Choice.A, "oui", Choice.B, "non")));

            String json = mapper.writeValueAsString(item);

            assertThat(json).contains("\"id\":\"item-1\"", "\"label\":\"Paris\"", "\"A\":\"oui\"");
            assertThat(mapper.readValue(json, Item.class)).isEqualTo(item);
        });
    }

    @Test
    void theModuleOfJmoleculesIsReplaced() {
        context.run(application -> {
            assertThat(application).doesNotHaveBean(JMoleculesJacksonAutoConfiguration.JMOLECULES_MODULE_BEAN);
            assertThat(application).hasSingleBean(org.jmolecules.jackson.JMoleculesModule.class);
        });
    }
}
