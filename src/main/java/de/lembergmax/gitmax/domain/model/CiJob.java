package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein Job eines CI-Laufs.
 *
 * @param id             Kennung beim Anbieter
 * @param name           Name, fremder Text
 * @param stage          Stufe der Pipeline (nur GitLab), sonst leer
 * @param status         Zustand
 * @param startedMillis  Beginn, 0 wenn er noch nicht läuft
 * @param finishedMillis Ende, 0 solange er nicht beendet ist
 * @param allowedToFail  sein Scheitern lässt den Lauf nicht scheitern (nur GitLab)
 * @param webUrl         Seite des Jobs, leer wenn unbekannt
 */
public record CiJob(
        long id,
        @NonNull String name,
        @NonNull String stage,
        @NonNull CiStatus status,
        long startedMillis,
        long finishedMillis,
        boolean allowedToFail,
        @NonNull String webUrl
) {

    public CiJob {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(webUrl, "webUrl");
    }
}
