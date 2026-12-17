package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Eine Datei eines Releases.
 *
 * @param id       Kennung beim Anbieter, nur innerhalb des Repos eindeutig
 * @param label    Bezeichnung beim Anbieter: bei GitHub der Dateiname, bei GitLab der frei gewählte Name des Links
 * @param fileName vorgeschlagener Dateiname laut Antwort; er ist fremd und wird vor dem Speichern bereinigt
 * @param size     Größe in Bytes, {@link #UNKNOWN_SIZE} wenn der Anbieter keine nennt
 * @param url      Adresse laut Anbieter
 * @param sha256   vom Anbieter genannte Prüfsumme in Hexziffern, leer wenn er keine nennt
 */
public record ReleaseAsset(
        @NonNull String id,
        @NonNull String label,
        @NonNull String fileName,
        long size,
        @NonNull String url,
        @NonNull String sha256
) {

    /** Der Anbieter nennt keine Größe (GitLab). */
    public static final long UNKNOWN_SIZE = -1L;

    public ReleaseAsset {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(sha256, "sha256");
    }
}
