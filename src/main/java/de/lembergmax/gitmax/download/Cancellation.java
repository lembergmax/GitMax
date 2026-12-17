package de.lembergmax.gitmax.download;

import androidx.annotation.NonNull;

import java.net.HttpURLConnection;
import java.util.Objects;

/** Der Abbruch eines Downloads: {@link #cancel()} merkt ihn, {@link #disconnect()} beendet ein hängendes Lesen. */
public final class Cancellation {

    private boolean cancelled;
    private HttpURLConnection connection;

    public synchronized void cancel() {
        cancelled = true;
    }

    public synchronized boolean isCancelled() {
        return cancelled;
    }

    /** Schließt die laufende Verbindung. Das spricht mit dem Netz und gehört nicht auf den Hauptthread. */
    public void disconnect() {
        final HttpURLConnection open;
        synchronized (this) {
            open = connection;
        }
        if (open != null) {
            open.disconnect();
        }
    }

    synchronized void attach(
            @NonNull final HttpURLConnection next
    ) {
        connection = Objects.requireNonNull(next, "next");
    }
}
