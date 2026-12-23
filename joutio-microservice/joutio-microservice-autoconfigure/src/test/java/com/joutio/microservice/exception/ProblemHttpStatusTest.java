package com.joutio.microservice.exception;

import com.joutio.microservice.core.domain.exception.ProblemCategory;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class ProblemHttpStatusTest {

    @Test
    void conflictAndQuota_haveTheirOwnStatus() {
        assertThat(ProblemHttpStatus.of(ProblemCategory.BUSINESS_CONFLICT)).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ProblemHttpStatus.of(ProblemCategory.BUSINESS_QUOTA_EXCEEDED))
                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void anInvalidCommand_isABadRequest() {
        assertThat(ProblemHttpStatus.of(ProblemCategory.BUSINESS_INVALID_COMMAND)).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
