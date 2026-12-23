package com.joutio.microservice.autoconfigure.web;

import com.joutio.microservice.core.domain.model.i18n.Language;
import org.springframework.core.convert.converter.Converter;

/**
 * Lit une {@link Language} de variable de chemin ou de paramètre par son code ({@code fr}, {@code en}), comme son JSON.
 * Un code inconnu lève {@code UnsupportedLanguageProblem} : 400 par le gestionnaire d'exceptions.
 */
public class LanguageConverter implements Converter<String, Language> {

    @Override
    public Language convert(String code) {
        return Language.fromCode(code);
    }
}
