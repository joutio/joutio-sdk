package com.joutio.microservice.core.domain.exception;

import java.util.Map;

/**
 * Problèmes des identifiants typés du domaine (ADR 0004) : un identifiant n'est jamais nul ni vide, son constructeur le
 * garantit.
 */
public interface IdentifierProblems {

    class InvalidIdentifierProblem extends BaseProblem {
        public InvalidIdentifierProblem(Class<?> identifier) {
            super(
                    "urn:joutio:invalid-identifier",
                    ProblemCategory.BUSINESS_INVALID_COMMAND,
                    "Invalid identifier",
                    "A " + identifier.getSimpleName() + " requires a non-blank value",
                    Map.of("identifier", identifier.getSimpleName())
            );
        }
    }

    /**
     * {@code value} s'il n'est ni nul ni vide, sinon {@link InvalidIdentifierProblem}.
     */
    static void requireValue(String value, Class<?> identifier) {
        if (value == null || value.isBlank()) {
            throw new InvalidIdentifierProblem(identifier);
        }
    }
}
