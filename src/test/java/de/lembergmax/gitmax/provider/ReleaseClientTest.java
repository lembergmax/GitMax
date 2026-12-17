package de.lembergmax.gitmax.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.DownloadPlan;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.Release;
import de.lembergmax.gitmax.domain.model.ReleaseAsset;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Prüft die Release-Clients gegen einen Test-Server: Lesen der Antworten und welche Adresse mit welcher Anmeldung geladen wird. */
public final class ReleaseClientTest {

    private static final String SUM = "a".repeat(64);
    private static final ForgeProject PROJECT = new ForgeProject("max/app", "");

    private FakeServer server;

    @Before
    public void setUp() throws IOException {
        server = new FakeServer();
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void githubReleasesWithTheirFiles() throws Exception {
        server.on("/repos/max/app/releases?per_page=50", FakeServer.Reply.ok("[{\"tag_name\":\"v2\",\"name\":\"Zwei\","
                + "\"body\":\"Neu:\\r\\n- alles\",\"prerelease\":true,\"draft\":false,"
                + "\"published_at\":\"2026-12-16T10:00:00Z\",\"assets\":["
                + "{\"id\":7,\"name\":\"app.apk\",\"size\":123,\"state\":\"uploaded\",\"digest\":\"sha256:" + SUM + "\","
                + "\"browser_download_url\":\"https://github.com/max/app/releases/download/v2/app.apk\"},"
                + "{\"id\":8,\"name\":\"halb.zip\",\"size\":1,\"state\":\"open\"},"
                + "{\"id\":9,\"name\":\"app.sha\",\"digest\":null},"
                + "{\"id\":10,\"name\":\"x\",\"digest\":\"sha512:abc\"},7]},"
                + "{\"tag_name\":\"v1\",\"name\":null,\"body\":null,\"draft\":true,\"created_at\":\"2026-01-01T00:00:00Z\"}]"));

        final List<Release> releases = client(ProviderType.GITHUB).releases(github(), "geheim", PROJECT);

        assertEquals(2, releases.size());
        final Release newest = releases.get(0);
        assertEquals("Zwei", newest.title());
        assertEquals("v2", newest.tag());
        assertEquals("Neu:\n- alles", newest.notes());
        assertEquals(Instant.parse("2026-12-16T10:00:00Z").toEpochMilli(), newest.publishedMillis());
        assertTrue(newest.prerelease());
        assertFalse(newest.draft());
        assertEquals(3, newest.assets().size());
        assertEquals(new ReleaseAsset("7", "app.apk", "app.apk", 123L,
                "https://github.com/max/app/releases/download/v2/app.apk", SUM), newest.assets().get(0));
        assertEquals("", newest.assets().get(1).sha256());
        assertEquals(ReleaseAsset.UNKNOWN_SIZE, newest.assets().get(1).size());
        assertEquals("", newest.assets().get(2).sha256());

        final Release draft = releases.get(1);
        assertEquals("v1", draft.title());
        assertTrue(draft.draft());
        assertEquals("", draft.notes());
        assertEquals(Instant.parse("2026-01-01T00:00:00Z").toEpochMilli(), draft.publishedMillis());
        assertTrue(draft.assets().isEmpty());
        assertEquals("Bearer geheim", server.requests().get(0).header("Authorization"));
    }

    @Test
    public void githubWithoutAccountSendsNoCredentials() throws Exception {
        server.on("/repos/max/app/releases", FakeServer.Reply.ok("[]"));

        assertTrue(client(ProviderType.GITHUB).releases(github(), "", PROJECT).isEmpty());

        assertNull(server.requests().get(0).header("Authorization"));
    }

    @Test
    public void veryLongNotesAreCut() throws Exception {
        server.on("/repos/max/app/releases", FakeServer.Reply.ok("[{\"tag_name\":\"v1\",\"body\":\""
                + "x".repeat(30_000) + "\"}]"));

        final String notes = client(ProviderType.GITHUB).releases(github(), "", PROJECT).get(0).notes();

        assertEquals(ReleaseJson.MAX_NOTES + 1, notes.length());
        assertTrue(notes.endsWith("…"));
    }

    @Test
    public void githubLoadsPrivateFilesThroughTheApi() {
        final ReleaseAsset asset = new ReleaseAsset("7", "app.apk", "app.apk", 123L, "https://github.com/dl/app.apk", SUM);

        final DownloadPlan plan = client(ProviderType.GITHUB).plan(github(), "geheim", PROJECT, asset);

        assertEquals(server.url() + "/repos/max/app/releases/assets/7", plan.url());
        assertEquals("application/octet-stream", plan.headers().get("Accept"));
        assertEquals(Map.of("Authorization", "Bearer geheim"), plan.credentials());
        assertEquals(server.url(), plan.credentialOrigin());
        assertEquals(123L, plan.size());
        assertEquals(SUM, plan.sha256());
    }

    @Test
    public void githubLoadsPublicFilesWithoutLogin() {
        final ReleaseAsset asset = new ReleaseAsset("7", "app.apk", "app.apk", 123L, "https://github.com/dl/app.apk", "");

        final DownloadPlan plan = client(ProviderType.GITHUB).plan(github(), "", PROJECT, asset);

        assertEquals("https://github.com/dl/app.apk", plan.url());
        assertTrue(plan.credentials().isEmpty());
        assertEquals("", plan.credentialOrigin());
    }

    @Test
    public void gitlabReleasesWithTheirLinks() throws Exception {
        server.on("/projects/42/releases", FakeServer.Reply.ok("[{\"tag_name\":\"v3\",\"name\":\"Drei\","
                + "\"description\":\"Text\",\"released_at\":\"2026-12-16T10:00:00Z\",\"upcoming_release\":true,"
                + "\"assets\":{\"links\":["
                + "{\"id\":1,\"name\":\"Linux-Build\",\"url\":\"https://files.example.org/a/app%20x.tar.gz?key=1\"},"
                + "{\"id\":2,\"name\":\"app.apk\",\"url\":\"/max/app/-/jobs/5/artifacts/download\"},"
                + "{\"id\":3,\"name\":\"Paket\",\"url\":\"https://files.example.org/get/latest\"},"
                + "{\"id\":4,\"name\":\"tool.jar\",\"url\":\"https://files.example.org/\"},"
                + "{\"id\":5,\"name\":\"kaputt.bin\",\"url\":\"https://files.example.org/a b\"}"
                + "],\"sources\":[{\"format\":\"zip\",\"url\":\"x\"}]}},"
                + "{\"tag_name\":\"v2\",\"created_at\":\"2026-01-01T00:00:00Z\"}]"));

        final List<Release> releases = client(ProviderType.GITLAB)
                .releases(gitlab(), "geheim", new ForgeProject("max/app", "42"));

        final Release newest = releases.get(0);
        assertTrue(newest.upcoming());
        assertFalse(newest.prerelease());
        assertEquals("Text", newest.notes());
        assertEquals("app x.tar.gz", newest.assets().get(0).fileName());
        assertEquals("Linux-Build", newest.assets().get(0).label());
        assertEquals(ReleaseAsset.UNKNOWN_SIZE, newest.assets().get(0).size());
        assertEquals("app.apk", newest.assets().get(1).fileName());
        assertEquals("http://127.0.0.1:" + port() + "/max/app/-/jobs/5/artifacts/download", newest.assets().get(1).url());
        assertEquals("latest", newest.assets().get(2).fileName());
        assertEquals("tool.jar", newest.assets().get(3).fileName());
        assertEquals("kaputt.bin", newest.assets().get(4).fileName());
        assertTrue(releases.get(1).assets().isEmpty());
        assertEquals("geheim", server.requests().get(0).header("PRIVATE-TOKEN"));
    }

    @Test
    public void gitlabWithoutAccountAsksByPath() throws Exception {
        server.on("/projects/max%2Fapp/releases", FakeServer.Reply.ok("[]"));

        assertTrue(client(ProviderType.GITLAB).releases(gitlab(), "", PROJECT).isEmpty());

        assertNull(server.requests().get(0).header("PRIVATE-TOKEN"));
    }

    @Test
    public void gitlabLinksFollowTheSchemeOfTheAccount() {
        final AccountEndpoint endpoint = AccountEndpoint.fromHostInput(ProviderType.GITLAB, "git.example.org").orElseThrow();
        final ReleaseAsset asset = new ReleaseAsset("1", "a", "a", ReleaseAsset.UNKNOWN_SIZE,
                "http://git.example.org/max/app/uploads/a", "");

        final DownloadPlan plan = client(ProviderType.GITLAB).plan(endpoint, "geheim", PROJECT, asset);

        assertEquals("https://git.example.org/max/app/uploads/a", plan.url());
        assertEquals(Map.of("PRIVATE-TOKEN", "geheim"), plan.credentials());
        assertEquals("https://git.example.org/api/v4", plan.credentialOrigin());
        final DownloadPlan anonymous = client(ProviderType.GITLAB).plan(endpoint, "", PROJECT, asset);
        assertTrue(anonymous.credentials().isEmpty());
        assertEquals("", anonymous.credentialOrigin());
    }

    @Test
    public void gitlabWebPagesThatTakeNoTokenAreLoadedThroughTheApi() {
        final AccountEndpoint endpoint = AccountEndpoint.fromHostInput(ProviderType.GITLAB, "git.example.org").orElseThrow();
        final String web = "https://git.example.org/";
        final String api = "https://git.example.org/api/v4/projects/";
        final String secret = "0123456789abcdef0123456789abcdef";
        final Map<String, String> expected = Map.of(
                web + "gruppe/unter/app/uploads/" + secret + "/app%20x.apk",
                api + "gruppe%2Funter%2Fapp/uploads/" + secret + "/app%20x.apk",
                web + "gruppe/app/-/uploads/" + secret + "/a.apk", api + "gruppe%2Fapp/uploads/" + secret + "/a.apk",
                web + "-/project/42/uploads/" + secret + "/a.apk", api + "42/uploads/" + secret + "/a.apk",
                web + "gruppe/app/-/jobs/5/artifacts/download", api + "gruppe%2Fapp/jobs/5/artifacts",
                web + "gruppe/app/-/jobs/5/artifacts/raw/out/app.apk", api + "gruppe%2Fapp/jobs/5/artifacts/out/app.apk",
                web + "gruppe/app/-/jobs/5/artifacts/file/out/app.apk?inline=false",
                api + "gruppe%2Fapp/jobs/5/artifacts/out/app.apk",
                web + "gruppe/app/-/jobs/artifacts/release%2F1.0/download?job=build",
                api + "gruppe%2Fapp/jobs/artifacts/release%2F1.0/download?job=build",
                web + "gruppe/app/-/jobs/artifacts/main/raw/out/app.apk?job=build",
                api + "gruppe%2Fapp/jobs/artifacts/main/raw/out/app.apk?job=build");

        expected.forEach((page, address) -> assertEquals(page, address, planFor(endpoint, "geheim", page).url()));
        for (final String unchanged : List.of(
                web + "gruppe/app/-/jobs/artifacts/main/download",
                web + "gruppe/app/-/releases/v1/downloads/app.apk",
                web + "api/v4/projects/1/packages/generic/app/1.0/app.apk",
                web + "gruppe/app/uploads/kurz/a.apk",
                "https://andere.example.org/gruppe/app/uploads/" + secret + "/a.apk",
                web + "a b")) {
            assertEquals(unchanged, planFor(endpoint, "geheim", unchanged).url());
        }
        // Ohne Anmeldung bleibt es bei der Seite: Öffentliche Projekte geben die Datei dort her.
        final String page = web + "gruppe/app/-/jobs/5/artifacts/download";
        assertEquals(page, planFor(endpoint, "", page).url());
    }

    private static DownloadPlan planFor(
            final AccountEndpoint endpoint,
            final String token,
            final String url
    ) {
        return client(ProviderType.GITLAB).plan(endpoint, token, PROJECT,
                new ReleaseAsset("1", "a", "a", ReleaseAsset.UNKNOWN_SIZE, url, ""));
    }

    @Test
    public void refusalsKeepTheirKind() {
        server.on("/repos/max/app/releases", FakeServer.Reply.status(403, "{}", Map.of("X-RateLimit-Remaining", "0")));

        final ProviderException limited = assertThrows(ProviderException.class,
                () -> client(ProviderType.GITHUB).releases(github(), "", PROJECT));
        assertEquals(ProviderException.Kind.RATE_LIMITED, limited.kind());

        final ProviderException missing = assertThrows(ProviderException.class,
                () -> client(ProviderType.GITLAB).releases(gitlab(), "", PROJECT));
        assertEquals(ProviderException.Kind.NOT_FOUND, missing.kind());

        server.on("/repos/max/app/releases", FakeServer.Reply.ok("<html>"));
        final ProviderException unreadable = assertThrows(ProviderException.class,
                () -> client(ProviderType.GITHUB).releases(github(), "", PROJECT));
        assertEquals(ProviderException.Kind.MALFORMED, unreadable.kind());
    }

    private static ReleaseClient client(
            final ProviderType provider
    ) {
        return ReleaseClient.forProvider(provider);
    }

    private AccountEndpoint github() {
        return new AccountEndpoint(ProviderType.GITHUB, "127.0.0.1", server.url());
    }

    private AccountEndpoint gitlab() {
        return new AccountEndpoint(ProviderType.GITLAB, "127.0.0.1:" + port(), server.url());
    }

    private String port() {
        return server.url().substring(server.url().lastIndexOf(':') + 1);
    }
}
