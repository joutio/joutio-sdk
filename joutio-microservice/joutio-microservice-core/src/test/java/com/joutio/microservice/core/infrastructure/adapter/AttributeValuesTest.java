package com.joutio.microservice.core.infrastructure.adapter;

import com.joutio.microservice.core.domain.exception.SearchValidationProblems;
import jakarta.persistence.criteria.Path;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/** Une valeur de filtre sur un attribut enum devient sa constante ; les autres attributs la gardent telle quelle. */
class AttributeValuesTest {

    enum Status { PENDING, ACCEPTED }

    @Test
    void a_name_on_an_enum_attribute_becomes_its_constant() {
        Path<?> status = attributeOf(Status.class);

        assertThat(AttributeValues.of(status, "status", "PENDING")).isEqualTo(Status.PENDING);
        assertThat(AttributeValues.all(status, "status", List.of("PENDING", "ACCEPTED")))
                .containsExactly(Status.PENDING, Status.ACCEPTED);
    }

    @Test
    void an_unknown_name_on_an_enum_attribute_is_an_invalid_value() {
        Path<?> status = attributeOf(Status.class);

        assertThatThrownBy(() -> AttributeValues.of(status, "status", "PENDNG"))
                .isInstanceOf(SearchValidationProblems.InvalidValueProblem.class);
    }

    @Test
    void a_value_on_another_attribute_is_kept() {
        assertThat(AttributeValues.of(attributeOf(String.class), "name", "PENDING")).isEqualTo("PENDING");
    }

    private static Path<?> attributeOf(Class<?> type) {
        Path<?> path = mock(Path.class);
        doReturn(type).when(path).getJavaType();
        return path;
    }
}
