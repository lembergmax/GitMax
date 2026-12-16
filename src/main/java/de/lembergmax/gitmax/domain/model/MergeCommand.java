package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Auftrag, einen Request zu mergen.
 *
 * @param method             Art des Mergens
 * @param expectedSha        nur dieser Stand darf gemergt werden
 * @param deleteSourceBranch den Quell-Branch danach auf dem Server löschen
 */
public record MergeCommand(
        @NonNull MergeMethod method,
        @NonNull String expectedSha,
        boolean deleteSourceBranch
) {

    public MergeCommand {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(expectedSha, "expectedSha");
        if (expectedSha.isEmpty()) {
            throw new IllegalArgumentException("A merge needs the commit that was shown");
        }
    }
}
