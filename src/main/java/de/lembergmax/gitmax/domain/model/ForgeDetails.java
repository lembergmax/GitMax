package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein Pull-/Merge-Request mit allem, was die Liste allein nicht liefert.
 *
 * @param item mit Branches und Commit an der Spitze
 * @param ci   Ergebnis der Prüfläufe
 */
public record ForgeDetails(
        @NonNull ForgeItem item,
        @NonNull CiState ci
) {

    public ForgeDetails {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(ci, "ci");
    }
}
