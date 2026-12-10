package com.joutio.microservice.autoconfigure.jackson;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.jmolecules.ddd.types.ValueObject;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

class JoutioJMoleculesModuleTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JoutioJMoleculesModule());

    record Period(@Nullable String month) implements ValueObject {
    }

    record Name(String value) implements ValueObject {
        Name {
            Objects.requireNonNull(value);
        }
    }

    record Query(Period period, @Nullable Name name) {
    }

    @Test
    void writesASingleValueWrapperAsItsAttribute() throws Exception {
        String json = mapper.writeValueAsString(new Query(new Period("2026-12"), new Name("joutio")));

        assertThat(json).isEqualTo("{\"period\":\"2026-12\",\"name\":\"joutio\"}");
        assertThat(mapper.readValue(json, Query.class)).isEqualTo(new Query(new Period("2026-12"), new Name("joutio")));
    }

    @Test
    void readsANullableAttributeBackIntoItsWrapper() throws Exception {
        String json = mapper.writeValueAsString(new Query(new Period(null), null));

        Query read = mapper.readValue(json, Query.class);

        assertThat(read.period()).isEqualTo(new Period(null));
        assertThat(read.name()).isNull();
    }
}
