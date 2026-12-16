package de.lembergmax.gitmax.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.DownloadPlan;
import de.lembergmax.gitmax.provider.ProviderException;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Prüft die Warteschlange der Downloads: „Nur im WLAN“, Abbruch, Fehler und was die Oberfläche davon erfährt. */
public final class ReleaseDownloadsTest {

    private static final byte[] CONTENT = new byte[10_000];

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    /** Die Aufträge des Arbeits-Threads; der Test führt sie selbst aus. */
    private final Queue<Runnable> work = new ArrayDeque<>();
    private final AtomicBoolean unmetered = new AtomicBoolean(true);
    private final AtomicInteger started = new AtomicInteger();
    private ByteServer server;
    private File target;
    private FolderSink sink;
    private ReleaseDownloads downloads;

    @Before
    public void setUp() throws IOException {
        server = new ByteServer();
        server.on("/app.apk", ByteServer.Reply.file(CONTENT));
        target = folder.newFolder("Download");
        sink = new FolderSink(target);
        downloads = new ReleaseDownloads(new AssetDownload(url -> true), sink, unmetered::get, work::add, Runnable::run,
                started::incrementAndGet);
    }

    @After
    public void tearDown() throws IOException {
        server.close();
    }

    @Test
    public void aDownloadGoesFromQueuedToDone() {
        final List<ReleaseDownloads.Phase> seen = new ArrayList<>();
        downloads.addListener(() -> downloads.status("a").ifPresent(status -> seen.add(status.phase())));

        downloads.enqueue(job("a", "/app.apk"), false);

        assertEquals(1, started.get());
        assertEquals(ReleaseDownloads.Phase.QUEUED, phase("a"));
        runAll();

        final ReleaseDownloads.Status done = downloads.status("a").orElseThrow();
        assertEquals(ReleaseDownloads.Phase.DONE, done.phase());
        assertEquals("app.apk", done.name());
        assertEquals(CONTENT.length, done.done());
        assertEquals(64, done.sha256().length());
        assertNull(done.failure());
        assertTrue(seen.contains(ReleaseDownloads.Phase.RUNNING));
        assertTrue(downloads.active().isEmpty());
        assertEquals(1, sink.interruptedDiscarded());
    }

    @Test
    public void theSameFileIsNotLoadedTwiceAtOnceButAgainLater() {
        downloads.enqueue(job("a", "/app.apk"), false);
        downloads.enqueue(job("a", "/app.apk"), false);
        assertEquals(1, started.get());
        runAll();

        downloads.enqueue(job("a", "/app.apk"), false);
        runAll();

        assertEquals("app (1).apk", downloads.status("a").orElseThrow().name());
    }

    @Test
    public void meteredNetworksAreRefusedUnlessAsked() {
        unmetered.set(false);

        downloads.enqueue(job("a", "/app.apk"), false);
        runAll();

        assertEquals(DownloadException.Kind.METERED, downloads.status("a").orElseThrow().failure());
        assertTrue(server.requests().isEmpty());

        downloads.enqueue(job("a", "/app.apk"), true);
        runAll();

        assertEquals(ReleaseDownloads.Phase.DONE, phase("a"));
    }

    @Test
    public void aWaitingDownloadCanBeCancelled() {
        downloads.enqueue(job("a", "/app.apk"), false);
        downloads.enqueue(job("b", "/app.apk"), false);
        assertEquals(2, downloads.active().size());

        downloads.cancel("b");
        downloads.cancel("unbekannt");
        runAll();

        assertEquals(ReleaseDownloads.Phase.DONE, phase("a"));
        assertEquals(ReleaseDownloads.Phase.CANCELLED, phase("b"));
        assertEquals(1, server.requests().size());
        downloads.cancel("a");
        assertEquals("ein fertiger Download bleibt fertig", ReleaseDownloads.Phase.DONE, phase("a"));
    }

    @Test
    public void cancellingARunningDownloadKeepsNothing() {
        downloads.addListener(() -> downloads.status("a")
                .filter(status -> status.phase() == ReleaseDownloads.Phase.RUNNING && status.done() > 0)
                .ifPresent(status -> downloads.cancelAll()));

        downloads.enqueue(job("a", "/app.apk"), false);
        runAll();

        assertEquals(ReleaseDownloads.Phase.CANCELLED, phase("a"));
        assertEquals(0, target.list().length);
    }

    @Test
    public void failuresKeepTheirReason() {
        downloads.enqueue(job("missing", "/nothing"), false);
        downloads.enqueue(new ReleaseDownloads.Job("token", "app.apk", () -> {
            throw new ProviderException(ProviderException.Kind.UNAUTHORIZED, "no token", null);
        }), false);
        runAll();

        assertEquals(DownloadException.Kind.NOT_FOUND, downloads.status("missing").orElseThrow().failure());
        assertEquals(DownloadException.Kind.ACCESS, downloads.status("token").orElseThrow().failure());
        for (final Map.Entry<ProviderException.Kind, DownloadException.Kind> expected : Map.of(
                ProviderException.Kind.FORBIDDEN, DownloadException.Kind.ACCESS,
                ProviderException.Kind.NOT_FOUND, DownloadException.Kind.NOT_FOUND,
                ProviderException.Kind.RATE_LIMITED, DownloadException.Kind.RATE_LIMITED,
                ProviderException.Kind.NETWORK, DownloadException.Kind.NETWORK,
                ProviderException.Kind.SERVER, DownloadException.Kind.SERVER,
                ProviderException.Kind.MALFORMED, DownloadException.Kind.UNEXPECTED).entrySet()) {
            downloads.enqueue(new ReleaseDownloads.Job("p", "app.apk", () -> {
                throw new ProviderException(expected.getKey(), "x", null);
            }), false);
            runAll();
            assertEquals(expected.getValue(), downloads.status("p").orElseThrow().failure());
        }
    }

    @Test
    public void anUnexpectedErrorDoesNotLeaveTheDownloadRunning() {
        downloads.enqueue(new ReleaseDownloads.Job("a", "app.apk", () -> {
            throw new IllegalStateException("kaputt");
        }), false);

        try {
            runAll();
        } catch (final IllegalStateException expected) {
            // In der App fängt ihn der Thread und hält ihn im Absturzprotokoll fest.
        }

        assertEquals(DownloadException.Kind.UNEXPECTED, downloads.status("a").orElseThrow().failure());
    }

    @Test
    public void finishedDownloadsAreTakenOnce() {
        final Runnable listener = () -> {
        };
        downloads.addListener(listener);
        downloads.removeListener(listener);
        downloads.enqueue(job("a", "/app.apk"), false);
        assertTrue(downloads.takeFinished().isEmpty());
        runAll();

        assertEquals(1, downloads.takeFinished().size());
        assertTrue(downloads.takeFinished().isEmpty());
        assertFalse(downloads.status("b").isPresent());
    }

    private ReleaseDownloads.Job job(
            final String key,
            final String path
    ) {
        return new ReleaseDownloads.Job(key, "app.apk",
                () -> new DownloadPlan(server.url() + path, Map.of(), Map.of(), "", "app.apk", CONTENT.length, ""));
    }

    private ReleaseDownloads.Phase phase(
            final String key
    ) {
        return downloads.status(key).orElseThrow().phase();
    }

    private void runAll() {
        for (Runnable next = work.poll(); next != null; next = work.poll()) {
            next.run();
        }
    }
}
