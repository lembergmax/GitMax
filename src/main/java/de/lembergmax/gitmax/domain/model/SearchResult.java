package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Ergebnis einer Suche in den Dateien eines Repos.
 *
 * @param hits              Treffer, nach Datei und Zeile geordnet
 * @param truncated         es gäbe mehr Treffer als gezeigt
 * @param skippedBinary     nicht durchsuchte Binärdateien
 * @param skippedLarge      nicht durchsuchte, zu große Dateien
 * @param skippedUnreadable Dateien, die sich nicht lesen ließen
 */
public record SearchResult(
        @NonNull List<SearchHit> hits,
        boolean truncated,
        int skippedBinary,
        int skippedLarge,
        int skippedUnreadable
) {

    /** Noch nichts gefunden und nichts übersprungen. */
    public static final SearchResult EMPTY = new SearchResult(List.of(), false, 0, 0, 0);

    public SearchResult {
        hits = List.copyOf(Objects.requireNonNull(hits, "hits"));
    }
}
