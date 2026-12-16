package de.lembergmax.gitmax.crash;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Der letzte festgehaltene Fehler.
 *
 * @param timeMillis wann er auftrat
 * @param fatal      {@code true}, wenn er die App beendet hat; sonst ein Hintergrundfehler, bei dem sie weiterlief
 * @param announced  {@code true}, wenn der Hinweis beim Start dazu schon gezeigt wurde
 * @param text       das Protokoll, schon geschwärzt und gedeckelt
 */
public record CrashReport(
        long timeMillis,
        boolean fatal,
        boolean announced,
        @NonNull String text
) {

    public CrashReport {
        Objects.requireNonNull(text, "text");
    }
}
