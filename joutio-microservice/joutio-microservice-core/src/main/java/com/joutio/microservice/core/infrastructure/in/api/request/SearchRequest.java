package com.joutio.microservice.core.infrastructure.in.api.request;

import org.jspecify.annotations.Nullable;

import java.io.Serializable;
import java.util.List;

/**
 * DTO REST pour une requête de recherche dynamique.
 * Peut être utilisé comme {@code @RequestBody} dans les controllers REST.
 *
 * @param query   saisie libre, parcourue dans les champs texte de l'entité ({@code TextQuery}) ; {@code null} : aucune
 * @param filters filtres stricts
 * @param sorts   tris, dans l'ordre ; aucun : le tri par défaut de l'adaptateur
 * @param page    page demandée
 */
public record SearchRequest(
        @Nullable String query,
        List<FilterRequest> filters,
        List<SortRequest> sorts,
        PageRequest page
) implements Serializable {

    /** Une recherche sans saisie libre. */
    public static SearchRequest of(List<FilterRequest> filters, List<SortRequest> sorts, PageRequest page) {
        return new SearchRequest(null, filters, sorts, page);
    }

    /** La même recherche, avec cette saisie libre. */
    public SearchRequest withQuery(@Nullable String text) {
        return new SearchRequest(text, filters, sorts, page);
    }
}
