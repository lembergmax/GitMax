package de.lembergmax.gitmax.crash;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

/** Prüft das Festhalten: der Text des Protokolls, der Weg zum bisherigen Handler und dass dabei nie etwas herausfliegt. */
public final class CrashRecorderTest {

    private static final CrashEnvironment ENVIRONMENT = new CrashEnvironment("0.5.0", 5, "15", 35, "Google", "Pixel 8");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final List<Object> forwarded = new ArrayList<>();
    private final Thread thread = new Thread("gitmax-test");
    private Thread.UncaughtExceptionHandler original;

    @Before
    public void rememberTheHandler() {
        original = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((failed, failure) -> {
            forwarded.add(failed);
            forwarded.add(failure);
        });
    }

    @After
    public void restoreTheHandler() {
        Thread.setDefaultUncaughtExceptionHandler(original);
    }

    @Test
    public void theReportNamesTimeAppDeviceThreadAndEveryCause() {
        final CrashRecorder recorder = recorder(() -> 0L);
        final Throwable failure = new IllegalStateException("außen", new IOException("innen"));

        recorder.record(thread, failure, true);

        final CrashReport report = recorder.reports().read().orElseThrow();
        assertTrue(report.fatal());
        assertFalse(report.announced());
        final String text = report.text();
        assertTrue(text, text.startsWith("Time: 1970-01-01 00:00:00 Z\n"
                + "App: GitMax 0.5.0 (5)\n"
                + "Android: 15 (API 35)\n"
                + "Device: Google Pixel 8\n"
                + "Thread: gitmax-test\n"
                + "Type: Crash (the app was closed)\n\n"
                + "java.lang.IllegalStateException: außen\n    at "));
        assertTrue(text, text.contains("Caused by: java.io.IOException: innen\n    at "));
        assertTrue(text, text.contains("CrashRecorderTest.theReportNamesTimeAppDeviceThreadAndEveryCause"));
    }

    @Test
    public void secretsNeverReachTheFile() {
        final CrashRecorder recorder = recorder(() -> 0L);
        final Throwable failure = new IllegalStateException("push https://max:geheim@example.com/repo",
                new IOException("Authorization: token ghp_Fake123"));

        recorder.record(thread, failure, true);

        final String text = recorder.reports().read().orElseThrow().text();
        assertFalse(text, text.contains("geheim"));
        assertFalse(text, text.contains("ghp_Fake123"));
        assertTrue(text, text.contains("https://***@example.com/repo"));
    }

    @Test
    public void aSecretThatCrossesTheLimitOfAMessageIsStillBlackedOut() {
        final CrashRecorder recorder = recorder(() -> 0L);

        // Das Kennwort liegt genau über der Grenze: Erst kürzen ließe seinen Anfang ohne das „@“ stehen.
        final String message = "x".repeat(1_934) + " https://max:geheimgeheimgeheim@example.com";

        recorder.record(thread, new IllegalStateException(message), true);

        assertFalse(recorder.reports().read().orElseThrow().text().contains("geheim"));
    }

    @Test
    public void longReportsAreCappedAndKeepTheLastCause() {
        final CrashRecorder recorder = recorder(() -> 0L);
        Throwable failure = deep(new IOException("Ursache ganz unten"), 500);
        for (int level = 0; level < 3; level += 1) {
            failure = deep(new IllegalStateException("m".repeat(50_000), failure), 500);
        }

        recorder.record(thread, failure, true);

        final String text = recorder.reports().read().orElseThrow().text();
        assertTrue(Integer.toString(text.length()), text.length() <= CrashReportFormatter.MAX_LENGTH);
        assertTrue(text, text.contains("Caused by: java.io.IOException: Ursache ganz unten"));
        assertTrue(text, text.contains("    ... 470 more"));
    }

    @Test
    public void aStackThatStillDoesNotFitIsCutAtTheLimit() {
        final CrashRecorder recorder = recorder(() -> 0L);
        final Throwable failure = new IllegalStateException("x");
        final StackTraceElement[] frames = new StackTraceElement[200];
        for (int index = 0; index < frames.length; index += 1) {
            frames[index] = new StackTraceElement("a.".repeat(200) + "Class", "method", "File.java", index);
        }
        failure.setStackTrace(frames);

        recorder.record(thread, failure, true);

        final String text = recorder.reports().read().orElseThrow().text();
        assertEquals(CrashReportFormatter.MAX_LENGTH, text.length());
        assertTrue(text.endsWith("\n… (cut)"));
    }

    @Test
    public void causesThatPointInACircleEndTheReport() {
        final CrashRecorder recorder = recorder(() -> 0L);
        final Exception first = new Exception("eins");
        final Exception second = new Exception("zwei", first);
        first.initCause(second);

        recorder.record(thread, first, false);

        final String text = recorder.reports().read().orElseThrow().text();
        assertEquals(text, 1, text.split("Caused by: ", -1).length - 1);
        assertTrue(text.contains("Type: Background error (the app kept running)"));
    }

    @Test
    public void aFailureThatCannotDescribeItselfStillGetsItsKind() {
        final CrashRecorder recorder = recorder(() -> 0L);
        final Throwable failure = new IllegalStateException() {
            @Override
            public String getMessage() {
                throw new UnsupportedOperationException("kaputt");
            }
        };

        recorder.record(thread, failure, true);

        assertTrue(recorder.reports().read().orElseThrow().text().contains(failure.getClass().getName()));
    }

    @Test
    public void theHandlerKeepsTheCrashAndPassesItOn() {
        final CrashRecorder recorder = recorder(() -> 0L);
        recorder.install();
        final Throwable failure = new OutOfMemoryError("voll");

        Thread.getDefaultUncaughtExceptionHandler().uncaughtException(thread, failure);

        assertEquals(List.of(thread, failure), forwarded);
        assertTrue(recorder.reports().read().orElseThrow().text().contains("java.lang.OutOfMemoryError: voll"));
    }

    @Test
    public void theHandlerPassesOnEvenWhenRecordingRunsOutOfMemory() {
        final CrashRecorder recorder = recorder(() -> {
            throw new OutOfMemoryError("beim Protokollieren");
        });
        recorder.install();
        final Throwable failure = new IllegalStateException();

        Thread.getDefaultUncaughtExceptionHandler().uncaughtException(thread, failure);

        assertEquals(List.of(thread, failure), forwarded);
        assertTrue(recorder.reports().read().isEmpty());
    }

    @Test
    public void theHandlerPassesOnWhenTheReportCannotBeWritten() throws IOException {
        final CrashRecorder recorder = new CrashRecorder(folder.newFile("belegt"), ENVIRONMENT, ZoneOffset.UTC, () -> 0L);
        recorder.install();
        final Throwable failure = new IllegalStateException();

        Thread.getDefaultUncaughtExceptionHandler().uncaughtException(thread, failure);

        assertEquals(List.of(thread, failure), forwarded);
    }

    @Test
    public void installingAgainDoesNotStackHandlers() {
        recorder(() -> 0L).install();
        final CrashRecorder second = recorder(() -> 0L);
        second.install();
        final Thread.UncaughtExceptionHandler installed = Thread.getDefaultUncaughtExceptionHandler();
        final Throwable failure = new IllegalStateException();

        installed.uncaughtException(thread, failure);

        assertEquals(List.of(thread, failure), forwarded);
        assertFalse(((CrashHandler) installed).next() instanceof CrashHandler);
    }

    @Test
    public void withoutAnEarlierHandlerNothingIsThrown() {
        Thread.setDefaultUncaughtExceptionHandler(null);
        final CrashRecorder recorder = recorder(() -> 0L);
        recorder.install();

        Thread.getDefaultUncaughtExceptionHandler().uncaughtException(thread, new IllegalStateException("allein"));

        assertTrue(recorder.reports().read().orElseThrow().text().contains("allein"));
    }

    @Test
    public void aBackgroundErrorIsNotPassedToTheHandlerThatEndsTheApp() {
        final CrashRecorder recorder = recorder(() -> 0L);
        recorder.install();

        recorder.recordBackground(thread, new IllegalStateException("leise"));

        assertTrue(forwarded.isEmpty());
        assertFalse(recorder.reports().read().orElseThrow().fatal());
    }

    private CrashRecorder recorder(
            final LongSupplier clock
    ) {
        return new CrashRecorder(new File(folder.getRoot(), "crash"), ENVIRONMENT, ZoneOffset.UTC, clock);
    }

    /** Gibt dem Fehler einen Stapel aus {@code depth} Zeilen, wie nach tiefer Rekursion. */
    private static <T extends Throwable> T deep(
            final T failure,
            final int depth
    ) {
        final StackTraceElement[] frames = new StackTraceElement[depth];
        for (int index = 0; index < depth; index += 1) {
            frames[index] = new StackTraceElement("de.example.Deep", "recurse", "Deep.java", index);
        }
        failure.setStackTrace(frames);
        return failure;
    }
}
