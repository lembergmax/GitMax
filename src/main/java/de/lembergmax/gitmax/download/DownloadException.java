package de.lembergmax.gitmax.download;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/** Warum eine Datei nicht geladen wurde. Die Meldung ist technisch und enthält weder Token noch die Adresse mit ihren Anhängen. */
public final class DownloadException extends Exception {

    /** Die Art des Fehlers; die Oberfläche hat für jede einen Text. */
    public enum Kind {
        /** „Nur im WLAN“ und das Netz wird nach Volumen abgerechnet. */
        METERED,
        /** Keine Verbindung, Zeitüberschreitung, Abbruch durch den Server. */
        NETWORK,
        /** Anmeldung nötig oder Recht fehlt. */
        ACCESS,
        /** Die Datei gibt es nicht. */
        NOT_FOUND,
        /** Zu viele Anfragen. */
        RATE_LIMITED,
        /** Fehler beim Server. */
        SERVER,
        /** Unverschlüsselte oder unbrauchbare Adresse. */
        INSECURE,
        /** Statt der Datei kam eine Webseite, meist die Anmeldeseite. */
        NOT_A_FILE,
        /** Unvollständig oder größer als angekündigt. */
        DAMAGED,
        /** Die Prüfsumme stimmt nicht mit der des Anbieters. */
        CHECKSUM,
        /** Speichern nicht möglich, etwa weil der Speicher voll ist. */
        STORAGE,
        CANCELLED,
        /** Etwas Unerwartetes. */
        UNEXPECTED
    }

    private final Kind kind;

    public DownloadException(
            @NonNull final Kind kind,
            @NonNull final String message,
            @Nullable final Throwable cause
    ) {
        super(Objects.requireNonNull(message, "message"), cause);
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    public DownloadException(
            @NonNull final Kind kind,
            @NonNull final String message
    ) {
        this(kind, message, null);
    }

    @NonNull
    public Kind kind() {
        return kind;
    }
}
