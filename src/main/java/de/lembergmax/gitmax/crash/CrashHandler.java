package de.lembergmax.gitmax.crash;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/** Standard-Handler für unbehandelte Ausnahmen: hält den Absturz fest und übergibt ihn dem bisherigen Handler. */
final class CrashHandler implements Thread.UncaughtExceptionHandler {

    private final CrashRecorder recorder;
    private final Thread.UncaughtExceptionHandler next;

    CrashHandler(
            @NonNull final CrashRecorder recorder,
            @Nullable final Thread.UncaughtExceptionHandler next
    ) {
        this.recorder = Objects.requireNonNull(recorder, "recorder");
        this.next = next;
    }

    /** Der Handler, der vorher galt; unter Android der, der den Prozess beendet. */
    @Nullable
    Thread.UncaughtExceptionHandler next() {
        return next;
    }

    @Override
    public void uncaughtException(
            @NonNull final Thread thread,
            @NonNull final Throwable failure
    ) {
        try {
            recorder.record(thread, failure, true);
        } finally {
            // Immer weiterreichen: Ohne den bisherigen Handler bliebe der Prozess in einem kaputten Zustand stehen.
            if (next != null) {
                next.uncaughtException(thread, failure);
            }
        }
    }
}
