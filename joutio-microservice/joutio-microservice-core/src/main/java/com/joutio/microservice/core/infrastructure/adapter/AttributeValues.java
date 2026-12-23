package com.joutio.microservice.core.infrastructure.adapter;

import com.joutio.microservice.core.domain.exception.SearchValidationProblems;
import jakarta.persistence.criteria.Path;
import org.springframework.core.convert.ConversionException;
import org.springframework.core.convert.ConversionService;
import org.springframework.core.convert.support.DefaultConversionService;

import java.util.List;

/**
 * Ajuste une valeur de filtre, déjà résolue selon son {@code FieldType}, au type Java de l'attribut. Hibernate 6 ne lie
 * pas une chaîne à un attribut enum (HHH-19032) : la valeur d'un attribut enum est convertie en sa constante par le
 * {@link ConversionService} de Spring ({@code Enum.valueOf}, correspondance exacte).
 */
final class AttributeValues {

    private static final ConversionService CONVERSIONS = DefaultConversionService.getSharedInstance();

    private AttributeValues() {
    }

    /**
     * La valeur au type de l'attribut ; inchangée hors attribut enum.
     *
     * @throws SearchValidationProblems.InvalidValueProblem si la valeur ne nomme aucune constante de l'enum
     */
    static Object of(Path<?> attribute, String fieldKey, Object value) {
        Class<?> type = attribute.getJavaType();
        if (value == null || !type.isEnum()) {
            return value;
        }
        try {
            return CONVERSIONS.convert(value, type);
        } catch (ConversionException e) {
            throw new SearchValidationProblems.InvalidValueProblem(fieldKey, value);
        }
    }

    /** Chaque valeur au type de l'attribut. */
    static List<Object> all(Path<?> attribute, String fieldKey, List<Object> values) {
        return values.stream()
                .map(value -> of(attribute, fieldKey, value))
                .toList();
    }
}
