package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein Pull-/Merge-Request, der angelegt werden soll. Quell- und Ziel-Branch liegen im selben Projekt.
 *
 * @param title        Titel
 * @param description  Beschreibung, leer für keine
 * @param sourceBranch Branch mit den neuen Commits
 * @param targetBranch Branch, in den gemergt werden soll
 * @param draft        noch nicht zum Mergen bereit
 */
public record NewChangeRequest(
        @NonNull String title,
        @NonNull String description,
        @NonNull String sourceBranch,
        @NonNull String targetBranch,
        boolean draft
) {

    public NewChangeRequest {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(sourceBranch, "sourceBranch");
        Objects.requireNonNull(targetBranch, "targetBranch");
    }
}
