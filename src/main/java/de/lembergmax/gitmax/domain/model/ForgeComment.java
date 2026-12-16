package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein Beitrag zum Gespräch über einen Request oder ein Issue.
 *
 * @param path die Datei, an der ein Kommentar im Code hängt, sonst leer
 */
public record ForgeComment(
        @NonNull String author,
        @NonNull String body,
        long createdMillis,
        @NonNull Kind kind,
        @NonNull String path
) {

    public enum Kind {
        COMMENT,
        APPROVED,
        CHANGES_REQUESTED
    }

    public ForgeComment {
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(path, "path");
    }
}
