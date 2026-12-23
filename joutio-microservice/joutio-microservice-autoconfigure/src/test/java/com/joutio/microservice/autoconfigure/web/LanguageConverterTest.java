package com.joutio.microservice.autoconfigure.web;

import com.joutio.microservice.MicroserviceProperties;
import com.joutio.microservice.autoconfigure.WebConversionAutoConfiguration;
import com.joutio.microservice.core.domain.model.i18n.Language;
import com.joutio.microservice.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.format.support.FormattingConversionService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LanguageConverterTest {

    @RestController
    static class NamesController {

        private final AtomicReference<Language> received = new AtomicReference<>();

        @PutMapping("/topics/{topicId}/names/{language}")
        void name(@PathVariable String topicId, @PathVariable Language language) {
            received.set(language);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(MicroserviceProperties.class)
    static class Properties {
    }

    private final NamesController controller = new NamesController();

    private MockMvc mockMvc() {
        FormattingConversionService conversions = new FormattingConversionService();
        conversions.addConverter(new LanguageConverter());
        AtomicReference<MicroserviceProperties> properties = new AtomicReference<>();
        new ApplicationContextRunner().withUserConfiguration(Properties.class)
                .run(context -> properties.set(context.getBean(MicroserviceProperties.class)));
        return MockMvcBuilders.standaloneSetup(controller)
                .setConversionService(conversions)
                .setControllerAdvice(new GlobalExceptionHandler(properties.get()))
                .build();
    }

    @Test
    void a_path_variable_is_read_by_its_code() throws Exception {
        mockMvc().perform(put("/topics/t/names/fr")).andExpect(status().isOk());

        assertThat(controller.received).hasValue(Language.FR);
    }

    @Test
    void an_unknown_code_is_a_bad_request_with_the_language_problem() throws Exception {
        mockMvc().perform(put("/topics/t/names/xx"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:joutio:language:unsupported"))
                .andExpect(jsonPath("$.context.language").value("xx"));
    }

    @Test
    void the_web_auto_configuration_declares_the_converter() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(WebConversionAutoConfiguration.class))
                .run(context -> assertThat(context).hasSingleBean(LanguageConverter.class));
    }
}
