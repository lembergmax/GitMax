package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Ergebnis des Verwerfens von Änderungen.
 *
 * @param discarded Zahl der Dateien, die verworfen wurden
 * @param saved     Zahl der Dateien, die vorher gesichert wurden und sich zurückholen lassen
 * @param unsaved   Dateien ohne Sicherung (zu groß oder mit einem Namen, der sich nicht sicher speichern lässt)
 */
public record DiscardOutcome(
        int discarded,
        int saved,
        @NonNull List<String> unsaved
) {

    /** Es gab nichts zu verwerfen. */
    public static final DiscardOutcome NOTHING = new DiscardOutcome(0, 0, List.of());

    public DiscardOutcome {
        unsaved = List.copyOf(Objects.requireNonNull(unsaved, "unsaved"));
    }
}
