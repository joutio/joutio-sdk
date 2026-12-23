package com.joutio.microservice.core.infrastructure.adapter;

import com.joutio.microservice.core.domain.exception.SearchValidationProblems;
import com.joutio.microservice.core.domain.exception.SearchableProblems;
import com.joutio.microservice.core.domain.model.search.FieldType;
import com.joutio.microservice.core.domain.model.search.Searchable;
import com.joutio.microservice.core.domain.model.search.SortDirection;
import com.joutio.microservice.core.infrastructure.in.api.request.PageRequest;
import com.joutio.microservice.core.infrastructure.in.api.request.SearchRequest;
import com.joutio.microservice.core.infrastructure.in.api.request.SortRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Le tri par défaut s'applique à une requête sans tri, paginée ou non ; un tri demandé le remplace. Une saisie libre
 * demande un champ texte, de type chaîne.
 */
class JpaSearchAdapterTest {

    static class Row {
        @Searchable(type = FieldType.STRING)
        String name;

        @Searchable(type = FieldType.DATE)
        Instant createdAt;
    }

    private static final SortRequest NEWEST_FIRST = new SortRequest("createdAt", SortDirection.DESC);

    @SuppressWarnings("unchecked")
    private final JpaSpecificationExecutor<Row> rows = mock(JpaSpecificationExecutor.class);
    private final JpaSearchAdapter<Row> adapter =
            new JpaSearchAdapter<>(rows, new AnnotationSearchableEntity(Row.class), List.of(NEWEST_FIRST));

    @Test
    void a_paged_request_without_sort_takes_the_default_sort() {
        assertThat(sortOf(SearchRequest.of(List.of(), List.of(), new PageRequest(0, 5))))
                .isEqualTo(Sort.by(Sort.Order.desc("createdAt")));
    }

    @Test
    void an_unpaged_request_without_sort_takes_the_default_sort() {
        assertThat(sortOf(SearchRequest.of(List.of(), null, null))).isEqualTo(Sort.by(Sort.Order.desc("createdAt")));
    }

    @Test
    void a_requested_sort_replaces_the_default() {
        SearchRequest byName = SearchRequest.of(List.of(), List.of(new SortRequest("name", SortDirection.ASC)),
                new PageRequest(0, 5));

        assertThat(sortOf(byName)).isEqualTo(Sort.by(Sort.Order.asc("name")));
    }

    @Test
    void a_query_on_an_entity_without_text_field_is_refused() {
        SearchRequest query = SearchRequest.of(List.of(), List.of(), new PageRequest(0, 5)).withQuery("rome");

        assertThatThrownBy(() -> adapter.findAll(query))
                .isInstanceOf(SearchValidationProblems.NoTextFieldProblem.class);
    }

    @Test
    void a_text_field_must_be_a_string() {
        assertThatThrownBy(() -> new AnnotationSearchableEntity(NumberText.class))
                .isInstanceOf(SearchableProblems.TextFieldNotStringProblem.class);
    }

    static class NumberText {
        @Searchable(type = FieldType.NUMBER, text = true)
        int games;
    }

    @SuppressWarnings("unchecked")
    private Sort sortOf(SearchRequest request) {
        Page<Row> empty = new PageImpl<>(List.of());
        when(rows.findAll(any(Specification.class), any(Pageable.class))).thenReturn(empty);

        adapter.findAll(request);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(rows).findAll(any(Specification.class), pageable.capture());
        return pageable.getValue().getSort();
    }
}
