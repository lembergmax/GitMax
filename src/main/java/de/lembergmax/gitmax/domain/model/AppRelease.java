package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.AppVersion;

import java.util.Objects;

/**
 * Eine veröffentlichte Version der App.
 *
 * @param version   Versionsnummer aus dem Tag
 * @param apkUrl    Adresse der APK
 * @param sizeBytes Größe der APK
 * @param sha256    Prüfsumme der APK in Hexziffern, leer wenn keine angegeben ist
 */
public record AppRelease(
        @NonNull AppVersion version,
        @NonNull String apkUrl,
        long sizeBytes,
        @NonNull String sha256
) {

    public AppRelease {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(apkUrl, "apkUrl");
        Objects.requireNonNull(sha256, "sha256");
    }
}
