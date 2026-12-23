package com.joutio.microservice.autoconfigure;

import com.joutio.microservice.autoconfigure.web.LanguageConverter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;

/**
 * Conversions des types du SDK dans les requêtes web (variables de chemin, paramètres) : Spring Boot ajoute chaque
 * {@code Converter} déclaré en bean au service de conversion de Spring MVC.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class WebConversionAutoConfiguration {

    @Bean
    public LanguageConverter languageConverter() {
        return new LanguageConverter();
    }
}
