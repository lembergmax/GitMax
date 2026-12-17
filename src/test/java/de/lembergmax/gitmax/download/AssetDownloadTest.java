package de.lembergmax.gitmax.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.DownloadPlan;
import de.lembergmax.gitmax.domain.model.ReleaseAsset;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Prüft das Laden: Anmeldung nur beim Server des Kontos, Prüfsumme, Größe, Abbruch und dass nichts Halbes liegen bleibt. */
public final class AssetDownloadTest {

    private static final Map<String, String> TOKEN = Map.of("Authorization", "Bearer geheim");
    private static final byte[] CONTENT = content(200_000);

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private ByteServer account;
    private ByteServer other;
    private File downloads;
    private FolderSink sink;
    /** Lädt wie die App, nur dass die Test-Server auf dem eigenen Rechner unverschlüsselt angesprochen werden dürfen. */
    private final AssetDownload download = new AssetDownload(url -> url.getHost().equals("127.0.0.1"));

    @Before
    public void setUp() throws IOException {
        account = new ByteServer();
        other = new ByteServer();
        downloads = folder.newFolder("Download");
        sink = new FolderSink(downloads);
    }

    @After
    public void tearDown() throws IOException {
        account.close();
        other.close();
    }

    @Test
    public void aMatchingChecksumIsReportedAsVerified() throws Exception {
        account.on("/app.apk", ByteServer.Reply.file(CONTENT));
        final List<Long> progress = new ArrayList<>();

        final AssetDownload.Result result = download.fetch(plan("/app.apk", CONTENT.length, sha256(CONTENT).toUpperCase()), sink,
                (done, total) -> {
                    progress.add(done);
                    assertEquals(CONTENT.length, total);
                }, new Cancellation());

        assertEquals("app.apk", result.fileName());
        assertTrue(result.verified());
        assertEquals(sha256(CONTENT), result.sha256());
        assertEquals(CONTENT.length, result.bytes());
        assertArrayEquals(CONTENT, Files.readAllBytes(new File(downloads, "app.apk").toPath()));
        assertEquals(Long.valueOf(CONTENT.length), progress.get(progress.size() - 1));
    }

    @Test
    public void withoutANamedChecksumTheComputedOneIsReturnedAndNothingIsOverwritten() throws Exception {
        account.on("/app.apk", ByteServer.Reply.file(CONTENT));
        Files.write(new File(downloads, "app.apk").toPath(), "alt".getBytes(StandardCharsets.UTF_8));

        final AssetDownload.Result result = fetch(plan("/app.apk", ReleaseAsset.UNKNOWN_SIZE, ""));

        assertFalse(result.verified());
        assertEquals(sha256(CONTENT), result.sha256());
        assertEquals("app (1).apk", result.fileName());
        assertArrayEquals("alt".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(new File(downloads, "app.apk").toPath()));
    }

    @Test
    public void theFileNameFromTheNetworkLosesItsPath() throws Exception {
        account.on("/app.apk", ByteServer.Reply.file(CONTENT));

        final AssetDownload.Result result = fetch(new DownloadPlan(account.url() + "/app.apk", Map.of(), Map.of(), "",
                "../../böse:datei.apk", CONTENT.length, ""));

        assertEquals("böse_datei.apk", result.fileName());
        assertTrue(new File(downloads, "böse_datei.apk").isFile());
    }

    @Test
    public void aWrongChecksumDeletesTheFile() {
        account.on("/app.apk", ByteServer.Reply.file(CONTENT));

        assertFailure(DownloadException.Kind.CHECKSUM, plan("/app.apk", CONTENT.length, "0".repeat(64)));
    }

    @Test
    public void moreThanAnnouncedIsNotKept() {
        account.on("/app.apk", ByteServer.Reply.file(CONTENT));

        assertFailure(DownloadException.Kind.DAMAGED, plan("/app.apk", 1_000L, ""));
    }

    @Test
    public void lessThanTheAssetSizeIsNotKept() {
        account.on("/app.apk", ByteServer.Reply.file(CONTENT));

        assertFailure(DownloadException.Kind.DAMAGED, plan("/app.apk", CONTENT.length + 1L, ""));
    }

    @Test
    public void aConnectionThatEndsEarlyKeepsNothing() {
        account.on("/app.apk", new ByteServer.Reply(200, content(1_000), Map.of(), 5_000L));

        final DownloadException failure = assertThrows(DownloadException.class,
                () -> fetch(plan("/app.apk", ReleaseAsset.UNKNOWN_SIZE, "")));

        // Je nach HTTP-Stapel fällt es beim Lesen (NETWORK) oder erst beim Zählen (DAMAGED) auf.
        assertTrue(failure.kind() == DownloadException.Kind.NETWORK || failure.kind() == DownloadException.Kind.DAMAGED);
        assertNothingLeft();
    }

    @Test
    public void theTokenNeverGoesToAnotherHostAndNotBackAgain() throws Exception {
        account.on("/asset", ByteServer.Reply.redirect(other.url() + "/signed?sig=1"));
        other.on("/signed?sig=1", ByteServer.Reply.redirect(account.url() + "/back"));
        account.on("/back", ByteServer.Reply.file(CONTENT));

        fetch(plan("/asset", CONTENT.length, ""));

        assertEquals("Bearer geheim", account.requests().get(0).get("authorization"));
        assertNull(other.requests().get(0).get("authorization"));
        assertNull("einmal verlassen, bleibt er weg", account.requests().get(1).get("authorization"));
        assertEquals("identity", account.requests().get(0).get("accept-encoding"));
    }

    @Test
    public void aRedirectOnTheSameServerKeepsTheToken() throws Exception {
        account.on("/asset", ByteServer.Reply.redirect("/moved"));
        account.on("/moved", ByteServer.Reply.file(CONTENT));

        fetch(plan("/asset", CONTENT.length, ""));

        assertEquals("Bearer geheim", account.requests().get(1).get("authorization"));
    }

    @Test
    public void aForeignFirstAddressGetsNoToken() throws Exception {
        other.on("/link.apk", ByteServer.Reply.file(CONTENT));

        fetch(new DownloadPlan(other.url() + "/link.apk", Map.of(), TOKEN, account.url() + "/api/v4", "link.apk",
                CONTENT.length, ""));

        assertNull(other.requests().get(0).get("authorization"));
        assertTrue(account.requests().isEmpty());
    }

    @Test
    public void unencryptedAddressesAreRefusedExceptForTheAccountsOwnServer() throws Exception {
        final AssetDownload strict = new AssetDownload();
        account.on("/app.apk", ByteServer.Reply.file(CONTENT));
        other.on("/app.apk", ByteServer.Reply.file(CONTENT));
        account.on("/away", ByteServer.Reply.redirect(other.url() + "/app.apk"));

        // Der Server des unverschlüsselt verknüpften Kontos darf über HTTP antworten.
        strict.fetch(plan("/app.apk", CONTENT.length, ""), sink, (done, total) -> {
        }, new Cancellation());

        for (final DownloadPlan plan : List.of(
                new DownloadPlan(other.url() + "/app.apk", Map.of(), TOKEN, account.url(), "app.apk", -1L, ""),
                new DownloadPlan(account.url() + "/app.apk", Map.of(), Map.of(), "", "app.apk", -1L, ""),
                plan("/away", -1L, ""),
                new DownloadPlan("file:///etc/passwd", Map.of(), Map.of(), "", "passwd", -1L, ""),
                new DownloadPlan("keine adresse", Map.of(), Map.of(), "", "x", -1L, ""))) {
            final DownloadException failure = assertThrows(DownloadException.class, () -> strict.fetch(plan, sink,
                    (done, total) -> {
                    }, new Cancellation()));
            assertEquals(DownloadException.Kind.INSECURE, failure.kind());
        }
        assertTrue("an den fremden Server ging keine Anfrage", other.requests().isEmpty());
    }

    @Test
    public void aSignInPageIsNotSavedAsTheFile() {
        account.on("/asset", ByteServer.Reply.redirect("/users/sign_in"));
        account.on("/page.apk", new ByteServer.Reply(200, "<html>Sign in</html>".getBytes(StandardCharsets.UTF_8),
                Map.of("Content-Type", "text/html; charset=utf-8"), -1L));

        assertFailure(DownloadException.Kind.ACCESS, plan("/asset", -1L, ""));
        assertFailure(DownloadException.Kind.NOT_A_FILE, plan("/page.apk", -1L, ""));
    }

    @Test
    public void aWebPageAskedForAsAWebPageIsSaved() throws Exception {
        account.on("/report", new ByteServer.Reply(200, "<html></html>".getBytes(StandardCharsets.UTF_8),
                Map.of("Content-Type", "text/html"), 13L));

        assertEquals("report.html", fetch(new DownloadPlan(account.url() + "/report", Map.of(), Map.of(), "", "report.html",
                13L, "")).fileName());
    }

    @Test
    public void refusalsNameTheirReason() {
        account.on("/401", ByteServer.Reply.status(401, Map.of()));
        account.on("/403", ByteServer.Reply.status(403, Map.of()));
        account.on("/limit", ByteServer.Reply.status(403, Map.of("X-RateLimit-Remaining", "0")));
        account.on("/429", ByteServer.Reply.status(429, Map.of()));
        account.on("/410", ByteServer.Reply.status(410, Map.of()));
        account.on("/500", ByteServer.Reply.status(500, Map.of()));
        account.on("/303-nowhere", ByteServer.Reply.status(303, Map.of()));
        account.on("/loop", ByteServer.Reply.redirect("/loop"));
        account.on("/broken", ByteServer.Reply.redirect("nonsense://x"));

        assertFailure(DownloadException.Kind.ACCESS, plan("/401", -1L, ""));
        assertFailure(DownloadException.Kind.ACCESS, plan("/403", -1L, ""));
        assertFailure(DownloadException.Kind.RATE_LIMITED, plan("/limit", -1L, ""));
        assertFailure(DownloadException.Kind.RATE_LIMITED, plan("/429", -1L, ""));
        assertFailure(DownloadException.Kind.NOT_FOUND, plan("/missing", -1L, ""));
        assertFailure(DownloadException.Kind.NOT_FOUND, plan("/410", -1L, ""));
        assertFailure(DownloadException.Kind.SERVER, plan("/500", -1L, ""));
        assertFailure(DownloadException.Kind.SERVER, plan("/303-nowhere", -1L, ""));
        assertFailure(DownloadException.Kind.SERVER, plan("/loop", -1L, ""));
        assertFailure(DownloadException.Kind.SERVER, plan("/broken", -1L, ""));
    }

    @Test
    public void anUnreachableServerIsANetworkFailureWithoutTheAddressInItsMessage() throws IOException {
        final String gone = account.url();
        account.close();

        final DownloadException failure = assertThrows(DownloadException.class,
                () -> fetch(new DownloadPlan(gone + "/asset?token=geheim", Map.of(), Map.of(), "", "a.apk", -1L, "")));

        assertEquals(DownloadException.Kind.NETWORK, failure.kind());
        assertFalse(failure.getMessage().contains("geheim"));
        assertNull(failure.getCause());
    }

    @Test
    public void cancellingWhileLoadingLeavesNothing() {
        account.on("/app.apk", ByteServer.Reply.file(CONTENT));
        final Cancellation cancellation = new Cancellation();

        final DownloadException failure = assertThrows(DownloadException.class,
                () -> download.fetch(plan("/app.apk", CONTENT.length, ""), sink, (done, total) -> {
                    cancellation.cancel();
                    cancellation.disconnect();
                }, cancellation));

        assertEquals(DownloadException.Kind.CANCELLED, failure.kind());
        assertNothingLeft();
    }

    @Test
    public void cancelledBeforeTheFirstRequestAsksNobody() {
        final Cancellation cancellation = new Cancellation();
        cancellation.cancel();
        cancellation.disconnect();

        final DownloadException failure = assertThrows(DownloadException.class,
                () -> download.fetch(plan("/app.apk", -1L, ""), sink, (done, total) -> {
                }, cancellation));

        assertEquals(DownloadException.Kind.CANCELLED, failure.kind());
        assertTrue(account.requests().isEmpty());
    }

    @Test
    public void aFullStorageIsReportedAndCleanedUp() {
        account.on("/app.apk", ByteServer.Reply.file(CONTENT));

        for (final FolderSink.Failure where : List.of(FolderSink.Failure.CREATE, FolderSink.Failure.WRITE,
                FolderSink.Failure.PUBLISH)) {
            sink.fail(where);

            assertFailure(DownloadException.Kind.STORAGE, plan("/app.apk", CONTENT.length, ""));
        }
    }

    @Test
    public void thePlanDoesNotPrintItsSecrets() {
        final DownloadPlan plan = new DownloadPlan("https://example.invalid/a?sig=geheim", Map.of(), TOKEN,
                "https://example.invalid", "a.apk", 1L, "");

        assertFalse(plan.toString().contains("geheim"));
    }

    private DownloadPlan plan(
            final String path,
            final long size,
            final String sha256
    ) {
        return new DownloadPlan(account.url() + path, Map.of("Accept", "application/octet-stream"), TOKEN,
                account.url() + "/api/v3", "app.apk", size, sha256);
    }

    private AssetDownload.Result fetch(
            final DownloadPlan plan
    ) throws DownloadException {
        return download.fetch(plan, sink, (done, total) -> {
        }, new Cancellation());
    }

    private void assertFailure(
            final DownloadException.Kind expected,
            final DownloadPlan plan
    ) {
        final DownloadException failure = assertThrows(DownloadException.class, () -> fetch(plan));
        assertEquals(failure.getMessage(), expected, failure.kind());
        assertNothingLeft();
    }

    /** Weder die Datei noch eine unfertige bleibt liegen. */
    private void assertNothingLeft() {
        assertArrayEquals(new String[0], downloads.list());
    }

    private static byte[] content(
            final int length
    ) {
        final byte[] bytes = new byte[length];
        new Random(42L).nextBytes(bytes);
        return bytes;
    }

    private static String sha256(
            final byte[] bytes
    ) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
