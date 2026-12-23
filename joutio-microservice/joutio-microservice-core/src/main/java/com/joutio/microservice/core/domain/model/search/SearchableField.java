package com.joutio.microservice.core.domain.model.search;

/**
 * Descripteur d'un champ filtrable/triable.
 *
 * - {@code key}   : nom réel du champ Java dans l'entité JPA → utilisé dans le prédicat JPA.
 * - {@code alias} : nom public reçu du client dans les filtres → résolu vers {@code key}.
 * - {@code type}  : type sémantique pour la validation et la conversion des valeurs.
 * - {@code text}  : champ parcouru par la saisie libre ({@link TextQuery}), qui stocke un texte normalisé par
 *                   {@link TextQuery#normalize(String)}.
 */
public record SearchableField(
        String key,
        String alias,
        FieldType type,
        boolean nullable,
        boolean text
) {

    /**
     * Vérifie si ce champ correspond à la clé reçue (par key ou alias).
     */
    public boolean matches(String input) {
        return key.equals(input) || alias.equals(input);
    }
}
