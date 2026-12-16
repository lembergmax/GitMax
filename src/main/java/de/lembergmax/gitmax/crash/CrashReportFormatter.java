package de.lembergmax.gitmax.crash;

import androidx.annotation.NonNull;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Macht aus einem Fehler den Text des Protokolls: Kopf mit Zeit, App, Gerät und Thread, dann der Stapel samt Ursachen. Der Text
 * ist technisch und deshalb Englisch. Er ist geschwärzt ({@link CrashRedactor}) und höchstens {@link #MAX_LENGTH} Zeichen lang.
 */
final class CrashReportFormatter {

    static final int MAX_LENGTH = 20_000;

    private static final int MAX_MESSAGE_LENGTH = 2_000;
    private static final int MAX_CHAIN = 10;
    /** So viele Stapelzeilen teilen sich Fehler und Ursachen, damit auch die letzte Ursache noch in den Text passt. */
    private static final int FRAME_BUDGET = 120;
    private static final int MIN_FRAMES = 15;
    private static final String CUT_MARK = "\n… (cut)";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX", Locale.ROOT);

    private final CrashEnvironment environment;
    private final ZoneId zone;

    CrashReportFormatter(
            @NonNull final CrashEnvironment environment,
            @NonNull final ZoneId zone
    ) {
        this.environment = Objects.requireNonNull(environment, "environment");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    @NonNull
    String format(
            final long timeMillis,
            @NonNull final Thread thread,
            @NonNull final Throwable failure,
            final boolean fatal
    ) {
        final StringBuilder text = new StringBuilder();
        text.append("Time: ").append(TIME.format(Instant.ofEpochMilli(timeMillis).atZone(zone))).append('\n');
        text.append("App: GitMax ").append(environment.appVersion())
                .append(" (").append(environment.versionCode()).append(")\n");
        text.append("Android: ").append(environment.androidRelease())
                .append(" (API ").append(environment.apiLevel()).append(")\n");
        text.append("Device: ").append(environment.manufacturer()).append(' ').append(environment.model()).append('\n');
        text.append("Thread: ").append(thread.getName()).append('\n');
        text.append("Type: ").append(fatal ? "Crash (the app was closed)" : "Background error (the app kept running)")
                .append("\n\n");
        appendChain(text, failure);
        return cut(CrashRedactor.redact(text.toString()), MAX_LENGTH);
    }

    private static void appendChain(
            final StringBuilder text,
            final Throwable failure
    ) {
        final List<Throwable> chain = chainOf(failure);
        final int framesEach = Math.max(MIN_FRAMES, FRAME_BUDGET / chain.size());
        for (int index = 0; index < chain.size(); index += 1) {
            final Throwable current = chain.get(index);
            if (index > 0) {
                text.append("Caused by: ");
            }
            text.append(describe(current)).append('\n');
            final StackTraceElement[] frames = current.getStackTrace();
            for (int frame = 0; frame < Math.min(frames.length, framesEach); frame += 1) {
                text.append("    at ").append(frames[frame]).append('\n');
            }
            if (frames.length > framesEach) {
                text.append("    ... ").append(frames.length - framesEach).append(" more\n");
            }
        }
    }

    /** Der Fehler und seine Ursachen; eine Ursache, die im Kreis verweist, beendet die Kette. */
    private static List<Throwable> chainOf(
            final Throwable failure
    ) {
        final List<Throwable> chain = new ArrayList<>();
        final Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable current = failure; current != null && chain.size() < MAX_CHAIN && seen.add(current);
                current = current.getCause()) {
            chain.add(current);
        }
        return chain;
    }

    /**
     * Art und Meldung eines Fehlers. Geschwärzt wird vor dem Kürzen: Ein abgeschnittenes Geheimnis hätte keine erkennbare
     * Form mehr.
     */
    private static String describe(
            final Throwable failure
    ) {
        try {
            return cut(CrashRedactor.redact(String.valueOf(failure)), MAX_MESSAGE_LENGTH);
        } catch (final RuntimeException unprintable) {
            // Eine eigene getMessage() darf selbst scheitern; dann bleibt die Art des Fehlers.
            return failure.getClass().getName();
        }
    }

    private static String cut(
            final String text,
            final int limit
    ) {
        if (text.length() <= limit) {
            return text;
        }
        int end = limit - CUT_MARK.length();
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end -= 1;
        }
        return text.substring(0, end) + CUT_MARK;
    }
}
