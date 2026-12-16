package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Die früheren Stände eines Branches, neueste zuerst.
 *
 * @param branch    Name des Branches, {@code HEAD} bei losgelöstem HEAD
 * @param positions die Stände, leer solange sich nichts bewegt hat
 */
public record Reflog(
        @NonNull String branch,
        @NonNull List<ReflogPosition> positions
) {

    public Reflog {
        Objects.requireNonNull(branch, "branch");
        positions = List.copyOf(Objects.requireNonNull(positions, "positions"));
    }
}
