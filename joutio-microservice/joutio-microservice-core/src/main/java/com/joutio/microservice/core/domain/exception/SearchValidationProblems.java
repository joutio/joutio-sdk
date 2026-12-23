package com.joutio.microservice.core.domain.exception;

import com.joutio.microservice.core.domain.model.search.FieldType;
import com.joutio.microservice.core.domain.model.search.FilterOperator;

import java.util.Map;

/**
 * Exceptions de validation liées à la recherche dynamique.
 * Levées lorsqu'un {@code SearchRequest}
 * contient des filtres ou tris invalides par rapport au descripteur de l'entité recherchable.
 */
public interface SearchValidationProblems {

    class UnknownFieldProblem extends SearchValidationProblem {
        public UnknownFieldProblem(String fieldKey) {
            super(
                    "urn:joutio:search:unknownField",
                    "Unknown search field",
                    "The field '" + fieldKey + "' is not a valid searchable property",
                    Map.of("field", fieldKey)
            );
        }
    }

    class IncompatibleOperatorProblem extends SearchValidationProblem {
        public IncompatibleOperatorProblem(String fieldKey, FilterOperator operator, FieldType fieldType) {
            super(
                    "urn:joutio:search:incompatibleOperator",
                    "Incompatible filter operator",
                    "The operator '" + operator + "' is not compatible with field '" + fieldKey + "' of type " + fieldType,
                    Map.of("field", fieldKey, "operator", operator.name(), "fieldType", fieldType.name())
            );
        }
    }

    class InvalidValueProblem extends SearchValidationProblem {
        public InvalidValueProblem(String fieldKey, Object value) {
            super(
                    "urn:joutio:search:invalidValue",
                    "Invalid filter value",
                    "The value '" + value + "' is not valid for field '" + fieldKey + "'",
                    Map.of("field", fieldKey, "value", String.valueOf(value))
            );
        }
    }

    class MissingValueProblem extends SearchValidationProblem {
        public MissingValueProblem(String fieldKey, FilterOperator operator, String missingField) {
            super(
                    "urn:joutio:search:missingValue",
                    "Missing filter value",
                    "The operator '" + operator + "' on field '" + fieldKey + "' requires '" + missingField + "' to be provided",
                    Map.of("field", fieldKey, "operator", operator.name(), "missing", missingField)
            );
        }
    }

    class NoTextFieldProblem extends SearchValidationProblem {
        public NoTextFieldProblem() {
            super(
                    "urn:joutio:search:noTextField",
                    "Text search not supported",
                    "This search declares no text field: a query cannot be applied",
                    Map.of()
            );
        }
    }
}
