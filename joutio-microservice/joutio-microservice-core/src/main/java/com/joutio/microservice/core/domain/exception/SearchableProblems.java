package com.joutio.microservice.core.domain.exception;

import com.joutio.microservice.core.domain.model.search.FieldType;

import java.util.Map;

public interface SearchableProblems {

    class NoSearchableFieldsFoundProblem extends SearchableProblem {
        public NoSearchableFieldsFoundProblem(Class<?> clazz) {
            super(
                    "urn:joutio:search:noSearchableFieldsFound",
                    "No @Searchable fields found",
                    "The class '" + clazz.getName() + "' is not a valid, no fields annotated with @Searchable",
                    Map.of("class", clazz,
                            "className", clazz.getSimpleName())
            );
        }
    }

    class TextFieldNotStringProblem extends SearchableProblem {
        public TextFieldNotStringProblem(Class<?> clazz, String fieldKey, FieldType type) {
            super(
                    "urn:joutio:search:textFieldNotString",
                    "Text field must be a string",
                    "The field '" + fieldKey + "' of '" + clazz.getName() + "' is a text field of type " + type,
                    Map.of("class", clazz,
                            "field", fieldKey,
                            "fieldType", type.name())
            );
        }
    }
}
