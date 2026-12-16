package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein Stand, an dem der Branch einmal war.
 *
 * @param commitId  Kennung des Commits
 * @param action    wodurch der Branch dorthin kam
 * @param comment   Meldung des Reflogs, leer beim Stand vor dem ältesten Eintrag
 * @param subject   erste Zeile der Commit-Nachricht
 * @param millis    wann der Branch dorthin kam (beim Stand vor dem ältesten Eintrag: Zeit des Commits)
 * @param current   der Branch ist gerade dort
 */
public record ReflogPosition(
        @NonNull String commitId,
        @NonNull ReflogAction action,
        @NonNull String comment,
        @NonNull String subject,
        long millis,
        boolean current
) {

    public ReflogPosition {
        Objects.requireNonNull(commitId, "commitId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(comment, "comment");
        Objects.requireNonNull(subject, "subject");
    }
}
