package de.lembergmax.gitmax;

import android.util.Log;

import androidx.annotation.NonNull;

import java.util.Objects;
import java.util.concurrent.ThreadFactory;

/**
 * Baut die Hintergrund-Threads der App.
 *
 * <p>Ein unerwarteter Fehler in einer Hintergrundaufgabe beendet auf Android sonst den ganzen Prozess, samt laufender
 * Git-Vorgänge und ungespeicherter Eingaben. Hier wird er nur protokolliert und festgehalten; der Pool ersetzt den Thread, und
 * die App läuft weiter. Aufgaben, die vorher eine Lade- oder Beschäftigt-Anzeige setzen, setzen sie im Fehlerfall selbst
 * zurück.</p>
 */
final class WorkerThreads {

    private static final String TAG = "GitMax";

    private WorkerThreads() {
    }

    /**
     * Daemon-Threads mit dem Namen {@code name}, die einen unerwarteten Fehler protokollieren und an {@code failures} geben,
     * statt die App zu beenden.
     */
    @NonNull
    static ThreadFactory named(
            @NonNull final String name,
            @NonNull final Thread.UncaughtExceptionHandler failures
    ) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(failures, "failures");
        return runnable -> {
            final Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            thread.setUncaughtExceptionHandler((failed, failure) -> report(failed, failure, failures));
            return thread;
        };
    }

    /** Meldungen tragen nie Token (siehe Fehlerabbildung der Anbieter); der Stapel hilft, den Fehler später zu finden. */
    private static void report(
            final Thread thread,
            final Throwable failure,
            final Thread.UncaughtExceptionHandler failures
    ) {
        failures.uncaughtException(thread, failure);
        Log.e(TAG, "Unexpected failure in background thread " + thread.getName(), failure);
    }
}
