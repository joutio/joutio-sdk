package com.joutio.microservice.core.domain.model.search;

import org.jspecify.annotations.Nullable;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * La saisie libre d'une recherche ({@code SearchRequest.query}), en mots normalisés : sans accents, en minuscules,
 * coupée sur tout ce qui n'est ni lettre ni chiffre, sans doublon. Chaque mot doit être contenu dans au moins un champ
 * texte ({@link Searchable#text()}), dans n'importe quel ordre, comme sous-chaîne :
 * « romaine antiq » trouve « Antiquité romaine », mais « rome » ne trouve pas « romaine » (ni racine, ni tolérance aux
 * fautes).
 *
 * <p>Un champ texte stocke sa valeur sous la forme de {@link #normalize(String)} : la recherche la compare telle
 * quelle, ce qui laisse un index (trigrammes) la servir.
 */
public record TextQuery(List<String> words) {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");

    public TextQuery {
        words = List.copyOf(words);
    }

    /** Les mots d'une saisie ; aucune saisie, ou une saisie sans lettre ni chiffre : aucun mot. */
    public static TextQuery of(@Nullable String text) {
        if (text == null) {
            return new TextQuery(List.of());
        }
        List<String> words = Arrays.stream(SEPARATORS.split(normalize(text)))
                .filter(word -> !word.isEmpty())
                .distinct()
                .toList();
        return new TextQuery(words);
    }

    /** La forme normalisée d'un texte : accents retirés, minuscules, sans espace autour. */
    public static String normalize(String text) {
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
        return MARKS.matcher(decomposed).replaceAll("").toLowerCase().strip();
    }

    /** La saisie ne restreint rien. */
    public boolean none() {
        return words.isEmpty();
    }
}
