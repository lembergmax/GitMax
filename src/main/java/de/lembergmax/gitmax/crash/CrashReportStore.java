package de.lembergmax.gitmax.crash;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.storage.JsonFileStore;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;

/**
 * Bewahrt genau ein Protokoll in einer Datei im privaten Speicher der App auf. Nichts davon wird gesendet oder gesichert.
 */
public final class CrashReportStore {

    private static final String FILE = "last-crash.json";
    private static final String KEY_TIME = "time";
    private static final String KEY_FATAL = "fatal";
    private static final String KEY_ANNOUNCED = "announced";
    private static final String KEY_TEXT = "text";

    private final JsonFileStore files;

    CrashReportStore(
            @NonNull final File directory
    ) {
        this.files = new JsonFileStore(Objects.requireNonNull(directory, "directory"));
    }

    /** Das letzte Protokoll; leer, wenn es keines gibt oder die Datei unlesbar ist. */
    @NonNull
    public synchronized Optional<CrashReport> read() {
        return files.read(FILE).flatMap(CrashReportStore::parse);
    }

    /**
     * Ersetzt das bisherige Protokoll. Ein Hintergrundfehler ersetzt dabei keinen Absturz, von dem der Nutzer noch nichts
     * weiß: Sonst verschwände der Hinweis beim Start, etwa wenn schon das Aufräumen danach scheitert.
     */
    synchronized void record(
            @NonNull final CrashReport report
    ) throws IOException {
        Objects.requireNonNull(report, "report");
        if (!report.fatal() && unannouncedCrash().isPresent()) {
            return;
        }
        write(report);
    }

    /**
     * {@code true} genau einmal je Absturz: Der Aufrufer zeigt dann den Hinweis. Ein Hintergrundfehler zählt nicht, bei ihm
     * wurde die App nicht beendet.
     */
    public synchronized boolean claimAnnouncement() {
        final Optional<CrashReport> pending = unannouncedCrash();
        if (pending.isEmpty()) {
            return false;
        }
        final CrashReport report = pending.get();
        try {
            write(new CrashReport(report.timeMillis(), true, true, report.text()));
        } catch (final IOException notRemembered) {
            // Dann kommt der Hinweis beim nächsten Start noch einmal; das ist besser, als ihn zu verschlucken.
        }
        return true;
    }

    public synchronized void delete() {
        files.delete(FILE);
    }

    private Optional<CrashReport> unannouncedCrash() {
        return read().filter(report -> report.fatal() && !report.announced());
    }

    private void write(
            final CrashReport report
    ) throws IOException {
        try {
            files.write(FILE, new JSONObject()
                    .put(KEY_TIME, report.timeMillis())
                    .put(KEY_FATAL, report.fatal())
                    .put(KEY_ANNOUNCED, report.announced())
                    .put(KEY_TEXT, report.text())
                    .toString());
        } catch (final JSONException impossible) {
            throw new IOException("Could not encode the crash report", impossible);
        }
    }

    private static Optional<CrashReport> parse(
            final String json
    ) {
        try {
            final JSONObject object = new JSONObject(json);
            return Optional.of(new CrashReport(object.getLong(KEY_TIME), object.getBoolean(KEY_FATAL),
                    object.getBoolean(KEY_ANNOUNCED), object.getString(KEY_TEXT)));
        } catch (final JSONException damaged) {
            return Optional.empty();
        }
    }
}
