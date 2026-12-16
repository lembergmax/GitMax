package de.lembergmax.gitmax.widget;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Was das Widget gerade zeigt.
 *
 * @param setUp {@code false} ohne Dateizugriff oder Arbeitsordner
 * @param repos die Repos mit Arbeit, in der Reihenfolge von „Lokal“
 */
record WidgetContent(
        boolean setUp,
        @NonNull List<WidgetRepo> repos
) {

    /** Solange GitMax noch nicht eingerichtet ist. */
    static final WidgetContent NOT_SET_UP = new WidgetContent(false, List.of());

    WidgetContent {
        repos = List.copyOf(Objects.requireNonNull(repos, "repos"));
    }
}
