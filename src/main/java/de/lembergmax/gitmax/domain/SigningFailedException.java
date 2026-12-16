package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.Objects;

/**
 * Ein Commit sollte signiert werden, aber es ging nicht (kein Schlüssel gewählt, Schlüssel gelöscht oder unlesbar, Fehler beim
 * Signieren). Eine {@link IOException}, weil sie mitten in einem JGit-Vorgang fliegt und JGit solche weiterreicht.
 */
public final class SigningFailedException extends IOException {

    public SigningFailedException(
            @NonNull final String message,
            @Nullable final Throwable cause
    ) {
        super(Objects.requireNonNull(message, "message"), cause);
    }
}
