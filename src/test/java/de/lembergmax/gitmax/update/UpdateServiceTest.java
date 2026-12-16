package de.lembergmax.gitmax.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.AppRelease;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.GithubReleases;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/** Prüft Suche, Download und Prüfung einer neuen Version gegen einen Test-Server. */
public final class UpdateServiceTest {

    private static final String CERTIFICATE = "c0ffee";
    private static final String APP = "de.lembergmax.gitmax";
    private static final String CONTENT = "apk-bytes";
    private static final long DAY = 24L * 60L * 60L * 1000L;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final AppSettings settings = new AppSettings(new MemoryKeyValueStore());
    private final AtomicLong now = new AtomicLong(10L * DAY);
    private final Inspector inspector = new Inspector();
    private FakeServer server;
    private File directory;

    /** Was Android über App und Datei sagen würde. */
    private static final class Inspector implements ApkInspector {

        private Apk installed = new Apk(APP, 2L, Set.of(CERTIFICATE));
        private Apk file = new Apk(APP, 3L, Set.of(CERTIFICATE));

        @Override
        public Optional<Apk> installed() {
            return Optional.ofNullable(installed);
        }

        @Override
        public Optional<Apk> read(
                final File apk
        ) {
            return Optional.ofNullable(file);
        }
    }

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        directory = new File(folder.getRoot(), "updates");
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void aNewerReleaseIsOfferedWithItsApk() throws Exception {
        publish("v0.3.0", CONTENT.length(), sha256(CONTENT));

        final AppRelease release = service().search().orElseThrow();

        assertEquals("0.3.0", release.version().toString());
        assertEquals(server.url() + "/apk", release.apkUrl());
        assertEquals(CONTENT.length(), release.sizeBytes());
        assertEquals(sha256(CONTENT), release.sha256());
        assertEquals(now.get(), settings.lastUpdateCheckMillis());
        assertNull(server.requests().get(0).header("Authorization"));
    }

    @Test
    public void theInstalledOrAnOlderVersionIsNoUpdate() throws Exception {
        final UpdateService service = service();
        publish("v0.2.0", 1, "");
        assertFalse(service.search().isPresent());
        publish("v0.1.0", 1, "");
        assertFalse(service.search().isPresent());
        publish("nightly", 1, "");
        assertFalse(service.search().isPresent());
        assertFalse(service.found().isPresent());
    }

    @Test
    public void noReleaseOrNoApkIsNoUpdate() throws Exception {
        assertFalse(service().search().isPresent());

        server.on("/latest", FakeServer.Reply.ok("{\"tag_name\":\"v0.9.0\",\"assets\":[{\"name\":\"notes.txt\"}]}"));

        assertFalse(service().search().isPresent());
    }

    @Test
    public void refusalsAndBrokenAnswersSayWhy() {
        server.on("/latest", FakeServer.Reply.status(403, "{}"));
        assertEquals(UpdateException.Kind.RATE_LIMITED, assertThrows(UpdateException.class, () -> service().search()).kind());
        server.on("/latest", FakeServer.Reply.status(502, "{}"));
        assertEquals(UpdateException.Kind.NETWORK, assertThrows(UpdateException.class, () -> service().search()).kind());
        server.on("/latest", FakeServer.Reply.ok("<html>"));
        assertEquals(UpdateException.Kind.NETWORK, assertThrows(UpdateException.class, () -> service().search()).kind());
    }

    @Test
    public void theSearchOnStartRunsAtMostOnceADay() throws Exception {
        publish("v0.3.0", 1, "");
        final UpdateService service = service();

        assertTrue(service.searchOnStart().isPresent());
        now.addAndGet(DAY - 1);
        assertFalse(service.searchOnStart().isPresent());
        now.addAndGet(1);
        assertTrue(service.searchOnStart().isPresent());

        assertEquals(2, server.requests().size());
    }

    @Test
    public void theSearchOnStartStaysAwayWhenOffOrWhenTheAppCannotUpdateItself() throws Exception {
        publish("v0.3.0", 1, "");
        settings.setCheckForUpdates(false);
        assertFalse(service().searchOnStart().isPresent());

        settings.setCheckForUpdates(true);
        inspector.installed = new ApkInspector.Apk(APP, 2L, Set.of("debug"));
        assertFalse(service().searchOnStart().isPresent());
        assertFalse(service().canSelfUpdate());

        assertTrue(server.requests().isEmpty());
    }

    @Test
    public void aFailingSearchOnStartStaysQuiet() {
        server.on("/latest", FakeServer.Reply.status(502, "{}"));

        assertFalse(service().searchOnStart().isPresent());
    }

    @Test
    public void theApkIsDownloadedCheckedAndReplacesOlderDownloads() throws Exception {
        server.on("/apk", FakeServer.Reply.ok(CONTENT));
        assertTrue(directory.mkdirs());
        Files.write(new File(directory, "alt.apk").toPath(), new byte[1]);
        final List<Integer> percent = new ArrayList<>();

        final File apk = service().download(release("/apk", CONTENT.length(), sha256(CONTENT)), percent::add, () -> false);

        assertEquals(CONTENT, new String(Files.readAllBytes(apk.toPath()), StandardCharsets.UTF_8));
        assertEquals("GitMax-0.3.0.apk", apk.getName());
        assertEquals(1, directory.list().length);
        assertEquals(Integer.valueOf(100), percent.get(percent.size() - 1));
    }

    @Test
    public void aRedirectToAnAllowedHostIsFollowed() throws Exception {
        server.on("/moved", FakeServer.Reply.status(302, "", Map.of("Location", server.url() + "/apk")));
        server.on("/apk", FakeServer.Reply.ok(CONTENT));

        final File apk = service().download(release("/moved", CONTENT.length(), ""), percent -> { }, () -> false);

        assertTrue(apk.isFile());
    }

    @Test
    public void aRedirectToAnotherHostIsNotFollowed() throws Exception {
        server.on("/moved", FakeServer.Reply.status(302, "", Map.of("Location", "http://example.invalid/apk")));

        assertEquals(UpdateException.Kind.UNSUITABLE, kindOfDownload(release("/moved", 1, "")));
    }

    @Test
    public void damagedDownloadsAreNotKept() throws Exception {
        server.on("/apk", FakeServer.Reply.ok(CONTENT));

        assertEquals(UpdateException.Kind.DAMAGED, kindOfDownload(release("/apk", CONTENT.length(), sha256("anders"))));
        assertEquals(UpdateException.Kind.DAMAGED, kindOfDownload(release("/apk", CONTENT.length() + 1, "")));
        assertEquals(UpdateException.Kind.DAMAGED, kindOfDownload(release("/apk", CONTENT.length() - 1, "")));
        assertEquals(UpdateException.Kind.NETWORK, kindOfDownload(release("/fehlt", 1, "")));
        assertEquals(0, directory.list().length);
    }

    @Test
    public void aFileThatDoesNotFitThisAppIsDeleted() throws Exception {
        server.on("/apk", FakeServer.Reply.ok(CONTENT));
        final AppRelease release = release("/apk", CONTENT.length(), "");

        inspector.file = new ApkInspector.Apk("de.example.other", 3L, Set.of(CERTIFICATE));
        assertEquals(UpdateException.Kind.UNSUITABLE, kindOfDownload(release));
        inspector.file = new ApkInspector.Apk(APP, 2L, Set.of(CERTIFICATE));
        assertEquals(UpdateException.Kind.UNSUITABLE, kindOfDownload(release));
        inspector.file = new ApkInspector.Apk(APP, 3L, Set.of("fremd"));
        assertEquals(UpdateException.Kind.UNSUITABLE, kindOfDownload(release));
        inspector.file = null;
        assertEquals(UpdateException.Kind.UNSUITABLE, kindOfDownload(release));

        assertEquals(0, directory.list().length);
    }

    @Test
    public void aCancelledDownloadLeavesNothing() throws Exception {
        server.on("/apk", FakeServer.Reply.ok(CONTENT));

        final UpdateException stopped = assertThrows(UpdateException.class,
                () -> service().download(release("/apk", CONTENT.length(), ""), percent -> { }, () -> true));

        assertEquals(UpdateException.Kind.CANCELLED, stopped.kind());
        assertEquals(0, directory.list().length);
    }

    @Test
    public void onlyHttpsToGithubIsAllowedForTheRealDownload() throws Exception {
        assertTrue(ApkDownload.GITHUB_ONLY.test(new URL("https://github.com/lembergmax/GitMax/releases/download/v1/a.apk")));
        assertTrue(ApkDownload.GITHUB_ONLY.test(new URL("https://release-assets.githubusercontent.com/a")));
        assertFalse(ApkDownload.GITHUB_ONLY.test(new URL("http://github.com/a.apk")));
        assertFalse(ApkDownload.GITHUB_ONLY.test(new URL("https://github.com.example.invalid/a.apk")));
        assertFalse(ApkDownload.GITHUB_ONLY.test(new URL("https://githubusercontent.com.example.invalid/a.apk")));
    }

    private UpdateException.Kind kindOfDownload(
            final AppRelease release
    ) {
        return assertThrows(UpdateException.class, () -> service().download(release, percent -> { }, () -> false)).kind();
    }

    private UpdateService service() {
        return new UpdateService(new GithubReleases(server.url() + "/latest"),
                new ApkDownload(url -> url.getHost().equals("127.0.0.1")), inspector, settings, "0.2.0", CERTIFICATE, directory,
                now::get);
    }

    private AppRelease release(
            final String path,
            final long size,
            final String sha256
    ) {
        return new AppRelease(de.lembergmax.gitmax.domain.AppVersion.parse("0.3.0").orElseThrow(), server.url() + path, size,
                sha256);
    }

    private void publish(
            final String tag,
            final long size,
            final String sha256
    ) {
        server.on("/latest", FakeServer.Reply.ok("{\"tag_name\":\"" + tag + "\",\"assets\":[{\"name\":\"GitMax.apk\","
                + "\"browser_download_url\":\"" + server.url() + "/apk\",\"size\":" + size
                + ",\"digest\":" + (sha256.isEmpty() ? "null" : "\"sha256:" + sha256 + "\"") + "}]}"));
    }

    private static String sha256(
            final String text
    ) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }
}
