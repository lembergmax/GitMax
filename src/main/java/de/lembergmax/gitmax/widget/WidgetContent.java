package de.lembergmax.gitmax.widget;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Was das Widget gerade zeigt.
 *
 * @param setUp  {@code false} ohne Dateizugriff oder Arbeitsordner
 * @param hidden {@code true} bei eingeschalteter App-Sperre: Der Startbildschirm zeigt keine Repo-Namen
 * @param repos die Repos mit Arbeit, in der Reihenfolge von „Lokal“
 */
record WidgetContent(
        boolean setUp,
        boolean hidden,
        @NonNull List<WidgetRepo> repos
) {

    /** Solange GitMax noch nicht eingerichtet ist. */
    static final WidgetContent NOT_SET_UP = new WidgetContent(false, false, List.of());

    /** Bei eingeschalteter App-Sperre. */
    static final WidgetContent HIDDEN = new WidgetContent(true, true, List.of());

    WidgetContent {
        repos = List.copyOf(Objects.requireNonNull(repos, "repos"));
    }
}
