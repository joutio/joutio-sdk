package com.joutio.microservice.core.domain.model.search;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** La saisie libre en mots normalisés : sans accents, en minuscules, sans séparateur ni doublon. */
class TextQueryTest {

    @Test
    void a_query_is_cut_into_normalized_words() {
        assertThat(TextQuery.of("  Antiquité  ROMAINE, l'Empire ").words())
                .containsExactly("antiquite", "romaine", "l", "empire");
    }

    @Test
    void a_repeated_word_counts_once() {
        assertThat(TextQuery.of("rome Rome").words()).containsExactly("rome");
    }

    @Test
    void no_query_or_only_separators_restrict_nothing() {
        assertThat(TextQuery.of(null).none()).isTrue();
        assertThat(TextQuery.of(" %_- ").none()).isTrue();
    }

    @Test
    void a_stored_text_is_normalized_the_same_way() {
        assertThat(TextQuery.normalize(" Élève Æsop ")).isEqualTo("eleve æsop");
    }
}
