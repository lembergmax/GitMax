package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Ergebnis von „Verwerfen rückgängig“.
 *
 * @param restored Zahl der Dateien, die zurückgeholt wurden
 * @param skipped  Dateien, die seit dem Verwerfen erneut verändert wurden und deshalb unberührt blieben
 */
public record DiscardUndo(
        int restored,
        @NonNull List<String> skipped
) {

    public DiscardUndo {
        skipped = List.copyOf(Objects.requireNonNull(skipped, "skipped"));
    }
}
