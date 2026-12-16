package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein Treffer der Suche in den Dateien eines Repos.
 *
 * @param path       Datei, relativ zum Repo mit {@code /}
 * @param line       Zeilennummer, ab 1
 * @param excerpt    Ausschnitt der Zeile; bei langen Zeilen mit „…“ an den gekappten Enden
 * @param matchStart Beginn des ersten Treffers im Ausschnitt
 * @param matchEnd   Ende des ersten Treffers im Ausschnitt (exklusiv)
 */
public record SearchHit(
        @NonNull String path,
        int line,
        @NonNull String excerpt,
        int matchStart,
        int matchEnd
) {

    public SearchHit {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(excerpt, "excerpt");
    }
}
