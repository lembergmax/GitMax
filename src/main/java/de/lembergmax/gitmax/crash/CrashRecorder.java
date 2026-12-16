package de.lembergmax.gitmax.crash;

import androidx.annotation.NonNull;

import java.io.File;
import java.time.ZoneId;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Hält unerwartete Fehler fest. {@link #install()} erfasst Abstürze, {@link #recordBackground} die Fehler der
 * Hintergrund-Threads, bei denen die App weiterläuft.
 */
public final class CrashRecorder {

    private final CrashReportStore reports;
    private final CrashReportFormatter formatter;
    private final LongSupplier clock;

    public CrashRecorder(
            @NonNull final File directory,
            @NonNull final CrashEnvironment environment,
            @NonNull final ZoneId zone,
            @NonNull final LongSupplier clock
    ) {
        this.reports = new CrashReportStore(directory);
        this.formatter = new CrashReportFormatter(environment, zone);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Das festgehaltene Protokoll. */
    @NonNull
    public CrashReportStore reports() {
        return reports;
    }

    /**
     * Wird zum Standard-Handler für unbehandelte Ausnahmen und reicht jede an den bisherigen weiter, damit Android die App
     * wie gewohnt beendet. Ein früher installierter Handler dieser Klasse wird ersetzt, nicht verschachtelt.
     */
    public void install() {
        final Thread.UncaughtExceptionHandler current = Thread.getDefaultUncaughtExceptionHandler();
        final Thread.UncaughtExceptionHandler next = current instanceof CrashHandler own ? own.next() : current;
        Thread.setDefaultUncaughtExceptionHandler(new CrashHandler(this, next));
    }

    /** Hält einen Fehler fest, nach dem die App weiterläuft. Wirft nie. */
    public void recordBackground(
            @NonNull final Thread thread,
            @NonNull final Throwable failure
    ) {
        record(thread, failure, false);
    }

    void record(
            @NonNull final Thread thread,
            @NonNull final Throwable failure,
            final boolean fatal
    ) {
        try {
            final long now = clock.getAsLong();
            reports.record(new CrashReport(now, fatal, false, formatter.format(now, thread, failure, fatal)));
        } catch (final Throwable unrecorded) {
            // Aus dem Protokollieren darf nichts herausfliegen, auch kein Speichermangel: Der eigentliche Fehler geht vor.
        }
    }
}
