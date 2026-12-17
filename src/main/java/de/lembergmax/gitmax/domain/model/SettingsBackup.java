package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Eine gelesene Sicherung.
 *
 * @param installId     Kennung der Installation, die sie geschrieben hat
 * @param savedAtMillis wann sie geschrieben wurde
 * @param content       ihr Inhalt
 */
public record SettingsBackup(
        @NonNull String installId,
        long savedAtMillis,
        @NonNull SettingsSnapshot content
) {

    public SettingsBackup {
        Objects.requireNonNull(installId, "installId");
        Objects.requireNonNull(content, "content");
    }
}
