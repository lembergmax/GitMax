package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.io.File;
import java.util.Objects;

/**
 * Auftrag, den Stand eines Pull-/Merge-Requests auszuchecken.
 *
 * @param repo         das lokale Repo, dessen Remote {@code origin} das Ziel des Requests ist
 * @param fromFork     der Quell-Branch liegt in einem anderen Repo
 * @param sourceBranch Quell-Branch
 * @param requestRef   Referenz des Requests beim Anbieter, etwa {@code refs/pull/5/head}
 * @param expectedSha  Commit, den der Anbieter als Spitze nennt, leer wenn unbekannt
 */
public record RequestCheckout(
        @NonNull File repo,
        boolean fromFork,
        @NonNull String sourceBranch,
        @NonNull String requestRef,
        @NonNull String expectedSha
) {

    public RequestCheckout {
        Objects.requireNonNull(repo, "repo");
        Objects.requireNonNull(sourceBranch, "sourceBranch");
        Objects.requireNonNull(requestRef, "requestRef");
        Objects.requireNonNull(expectedSha, "expectedSha");
    }
}
