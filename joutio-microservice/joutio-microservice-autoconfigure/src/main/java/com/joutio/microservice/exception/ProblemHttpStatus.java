package com.joutio.microservice.exception;

import com.joutio.microservice.core.domain.exception.ProblemCategory;
import org.springframework.http.HttpStatus;

/**
 * Le statut HTTP d'une catégorie de problème, seule table de correspondance : les services ({@link
 * GlobalExceptionHandler}) et le BFF, qui relaie les problèmes des services, s'en servent tous deux.
 */
public final class ProblemHttpStatus {

    private ProblemHttpStatus() {
    }

    public static HttpStatus of(ProblemCategory category) {
        return switch (category) {
            case BUSINESS_INVALID_COMMAND, VALIDATION -> HttpStatus.BAD_REQUEST;
            case PERMISSION -> HttpStatus.FORBIDDEN;
            case BUSINESS_RESOURCE_MISSING -> HttpStatus.NOT_FOUND;
            case BUSINESS_CONFLICT -> HttpStatus.CONFLICT;
            case BUSINESS_QUOTA_EXCEEDED -> HttpStatus.TOO_MANY_REQUESTS;
            case BUSINESS_AGGREGATE, TECHNICAL -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }
}
