package de.lembergmax.gitmax.crash;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Optional;

/** Prüft das Aufbewahren des einen Protokolls: Speichern, Lesen, Löschen und der einmalige Hinweis. */
public final class CrashReportStoreTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private File directory;
    private CrashReportStore store;

    @Before
    public void setUp() {
        directory = new File(folder.getRoot(), "crash");
        store = new CrashReportStore(directory);
    }

    @Test
    public void thereIsNoReportAtFirst() {
        assertEquals(Optional.empty(), store.read());
        assertFalse(store.claimAnnouncement());
    }

    @Test
    public void aReportIsReadBackAsItWasSavedByAnotherInstanceToo() throws IOException {
        final CrashReport report = new CrashReport(42L, true, false, "Zeile 1\n\"Zeile\" 2 💥");

        store.record(report);

        assertEquals(Optional.of(report), new CrashReportStore(directory).read());
    }

    @Test
    public void onlyTheLastReportStays() throws IOException {
        store.record(new CrashReport(1L, false, false, "erster"));
        store.record(new CrashReport(2L, false, false, "zweiter"));

        assertEquals("zweiter", store.read().orElseThrow().text());
        assertEquals(1, directory.listFiles().length);
    }

    @Test
    public void deletingRemovesTheReport() throws IOException {
        store.record(new CrashReport(1L, true, false, "weg"));

        store.delete();

        assertEquals(Optional.empty(), store.read());
    }

    @Test
    public void aCrashIsAnnouncedExactlyOnceAndStaysReadable() throws IOException {
        store.record(new CrashReport(7L, true, false, "Absturz"));

        assertTrue(store.claimAnnouncement());

        assertFalse(store.claimAnnouncement());
        assertFalse(new CrashReportStore(directory).claimAnnouncement());
        assertEquals(new CrashReport(7L, true, true, "Absturz"), store.read().orElseThrow());
    }

    @Test
    public void aBackgroundErrorIsNeverAnnounced() throws IOException {
        store.record(new CrashReport(7L, false, false, "Hintergrund"));

        assertFalse(store.claimAnnouncement());
    }

    @Test
    public void aBackgroundErrorDoesNotReplaceACrashNobodyHasHeardOf() throws IOException {
        store.record(new CrashReport(1L, true, false, "Absturz"));

        store.record(new CrashReport(2L, false, false, "Hintergrund"));

        assertEquals("Absturz", store.read().orElseThrow().text());
        assertTrue(store.claimAnnouncement());
        store.record(new CrashReport(3L, false, false, "später"));
        assertEquals("später", store.read().orElseThrow().text());
    }

    @Test
    public void aNewCrashReplacesTheOldOneAndIsAnnouncedAgain() throws IOException {
        store.record(new CrashReport(1L, true, false, "alt"));
        assertTrue(store.claimAnnouncement());

        store.record(new CrashReport(2L, true, false, "neu"));

        assertEquals("neu", store.read().orElseThrow().text());
        assertTrue(store.claimAnnouncement());
    }

    @Test
    public void aDamagedFileCountsAsNoReport() throws IOException {
        store.record(new CrashReport(1L, true, false, "x"));
        Files.write(new File(directory, "last-crash.json").toPath(), "{\"time\":".getBytes(StandardCharsets.UTF_8));

        assertEquals(Optional.empty(), store.read());
        assertFalse(store.claimAnnouncement());
    }
}
