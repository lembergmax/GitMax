package de.lembergmax.gitmax.update;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/** Warum eine Suche oder ein Download nicht geklappt hat. */
public final class UpdateException extends Exception {

    /** Die Art des Fehlers; die Oberfläche hat für jede einen Text. */
    public enum Kind {
        /** GitHub nicht erreichbar oder unerwartete Antwort. */
        NETWORK,
        /** Zu viele Anfragen von dieser Adresse. */
        RATE_LIMITED,
        /** Unvollständig, zu groß oder mit falscher Prüfsumme. */
        DAMAGED,
        /** Anderes Paket, keine höhere Version oder andere Signatur. */
        UNSUITABLE,
        CANCELLED
    }

    private final Kind kind;

    UpdateException(
            @NonNull final Kind kind,
            @NonNull final String message,
            @Nullable final Throwable cause
    ) {
        super(message, cause);
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    @NonNull
    public Kind kind() {
        return kind;
    }
}
