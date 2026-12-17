package de.lembergmax.gitmax.storage;

import androidx.annotation.NonNull;

import java.util.Objects;

/** Eine Datei lässt sich nicht als Sicherung der Einstellungen lesen. */
public final class BackupFormatException extends Exception {

    /** Woran es liegt. */
    public enum Reason {
        NOT_A_BACKUP,
        NEWER_VERSION
    }

    private static final long serialVersionUID = 1L;

    private final Reason reason;

    public BackupFormatException(
            @NonNull final Reason reason,
            @NonNull final String message
    ) {
        super(message);
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    @NonNull
    public Reason reason() {
        return reason;
    }
}
