package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein Pull-/Merge-Request mit allem, was die Liste allein nicht liefert.
 *
 * @param item                mit Branches und Commit an der Spitze
 * @param ci                  Ergebnis der Prüfläufe
 * @param state               offen, gemergt oder geschlossen
 * @param blocker             was dem Mergen im Weg steht
 * @param removesSourceBranch der Request ist so eingestellt, dass sein Quell-Branch beim Mergen gelöscht wird (nur GitLab)
 */
public record ForgeDetails(
        @NonNull ForgeItem item,
        @NonNull CiState ci,
        @NonNull RequestState state,
        @NonNull MergeBlocker blocker,
        boolean removesSourceBranch
) {

    public ForgeDetails {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(ci, "ci");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(blocker, "blocker");
    }
}
