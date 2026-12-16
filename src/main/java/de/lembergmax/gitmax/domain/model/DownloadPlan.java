package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Map;
import java.util.Objects;

/**
 * Alles, was zum Laden einer Datei nötig ist.
 *
 * @param url              erste Adresse
 * @param headers          Kopfzeilen, die jede Anfrage trägt
 * @param credentials      Kopfzeilen mit der Anmeldung; sie gehen nur an {@code credentialOrigin}
 * @param credentialOrigin Adresse der API des Kontos (Schema, Host und Port zählen), leer ohne Anmeldung. Nur sie darf
 *                         unverschlüsselt (HTTP) angesprochen werden, und nur, wenn sie selbst mit {@code http://} beginnt.
 * @param fileName         vorgeschlagener, noch nicht bereinigter Dateiname
 * @param size             erwartete Größe in Bytes, {@link ReleaseAsset#UNKNOWN_SIZE} wenn unbekannt
 * @param sha256           erwartete Prüfsumme, leer wenn keine bekannt ist
 */
public record DownloadPlan(
        @NonNull String url,
        @NonNull Map<String, String> headers,
        @NonNull Map<String, String> credentials,
        @NonNull String credentialOrigin,
        @NonNull String fileName,
        long size,
        @NonNull String sha256
) {

    public DownloadPlan {
        Objects.requireNonNull(url, "url");
        headers = Map.copyOf(headers);
        credentials = Map.copyOf(credentials);
        Objects.requireNonNull(credentialOrigin, "credentialOrigin");
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(sha256, "sha256");
    }

    /** Ohne Adresse und Kopfzeilen: Beide können Geheimnisse tragen und dürfen in kein Protokoll geraten. */
    @NonNull
    @Override
    public String toString() {
        return "DownloadPlan[fileName=" + fileName + ", size=" + size + "]";
    }
}
