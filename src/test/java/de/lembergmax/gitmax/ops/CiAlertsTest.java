package de.lembergmax.gitmax.ops;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.git.RepoStatusReader;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.ForgeClient;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.repository.AccountRepository;
import de.lembergmax.gitmax.repository.CiRepository;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.repository.LocalRepoRepository;
import de.lembergmax.gitmax.repository.RemoteRepoRepository;
import de.lembergmax.gitmax.storage.AesTestCipher;
import de.lembergmax.gitmax.storage.JsonFileStore;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.RepoSettingsStore;
import de.lembergmax.gitmax.storage.SecretVault;
import de.lembergmax.gitmax.storage.WorkspaceStore;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Prüft die Meldung über rote Läufe: nichts Altes, jeder neue Lauf einmal, Fehler bleiben still. */
public final class CiAlertsTest {

    private static final long SWITCHED_ON = Instant.parse("2026-12-16T12:00:00Z").toEpochMilli();
    private static final String RUNS = "/repos/max/app/actions/runs";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final WorkspaceStore workspace = new WorkspaceStore(new MemoryKeyValueStore());
    private final RepoSettingsStore settings = new RepoSettingsStore(new MemoryKeyValueStore());
    private final AtomicLong now = new AtomicLong(SWITCHED_ON);
    private final AtomicInteger ids = new AtomicInteger();
    /** Wie oft die Prüfung nach der CI gefragt hat: je Repo einmal fürs Konto und einmal für die Läufe. */
    private final AtomicInteger lookups = new AtomicInteger();
    /** Diese Nachfrage scheitert mit einem Programmfehler; 0: keine. */
    private int brokenLookup;
    private FakeServer server;
    private AccountRepository accounts;
    private CiAlerts alerts;
    private File root;
    private File repo;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        server.on("/user", FakeServer.Reply.ok("{\"login\":\"max\",\"id\":1}"));
        accounts = new AccountRepository(new MemoryKeyValueStore(),
                new SecretVault(new MemoryKeyValueStore(), new AesTestCipher()), ProviderClients::forProvider,
                () -> "konto-" + ids.incrementAndGet());
        accounts.connect(new AccountEndpoint(ProviderType.GITHUB, "127.0.0.1", server.url()), "token");
        final LocalRepoRepository local = new LocalRepoRepository(workspace, new RepoStatusReader());
        final RemoteRepoRepository remote = new RemoteRepoRepository(new JsonFileStore(folder.newFolder("cache")), accounts,
                ProviderClients::forProvider, () -> 1L);
        final ForgeRepository forge = new ForgeRepository(accounts, remote, local, ForgeClient::forProvider);
        alerts = new CiAlerts(local, settings, () -> {
            if (lookups.incrementAndGet() == brokenLookup) {
                throw new IllegalStateException("broken");
            }
            return new CiRepository(forge);
        }, now::get);
        root = folder.newFolder("arbeit");
        workspace.addRoot(root);
        repo = repo("app", "http://127.0.0.1/max/app.git");
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void nothingIsAskedWhileTheAlertIsOff() {
        assertTrue(alerts.check(() -> false).isEmpty());

        assertEquals(0, ciRequests());
        assertFalse(alerts.isEnabled(repo));
    }

    @Test
    public void whatHadAlreadyFailedIsNeverReported() {
        serve(run(1, "failure", "2026-12-16T11:00:00Z"), run(2, "failure", "2026-12-16T12:30:00Z"));
        alerts.enable(repo);
        // Lauf 2 liegt nach der Uhr des Geräts erst nach dem Einschalten, war beim Einschalten aber schon da.
        alerts.recordPresent(repo);

        assertTrue(alerts.isEnabled(repo));
        assertTrue(alerts.check(() -> false).isEmpty());
    }

    @Test
    public void withoutTheStateAtSwitchingOnTheTimeStillProtects() {
        server.on(RUNS, FakeServer.Reply.status(502, "{}"));
        alerts.enable(repo);
        alerts.recordPresent(repo);
        serve(run(1, "failure", "2026-12-16T11:00:00Z"), run(2, "failure", "2026-12-16T12:30:00Z"));

        final List<CiAlert> found = alerts.check(() -> false);

        assertEquals(1, found.size());
        assertEquals(1, found.get(0).runs().size());
        assertEquals(2L, found.get(0).runs().get(0).id());
        assertEquals(repo, found.get(0).repo());
    }

    @Test
    public void withTheStateAtSwitchingOnTheClocksDoNotMatter() {
        serve(run(1, "failure", "2026-12-16T11:00:00Z"));
        alerts.enable(repo);
        alerts.recordPresent(repo);
        // Lauf 2 scheitert nach der Uhr des Servers vor dem Einschalten, Lauf 3 nennt gar keine Zeit.
        serve(run(2, "failure", "2026-12-16T11:59:00Z"),
                "{\"id\":3,\"status\":\"completed\",\"conclusion\":\"failure\"}", run(1, "failure", "2026-12-16T11:00:00Z"));

        final List<CiAlert> found = alerts.check(() -> false);
        alerts.markReported(found.get(0));

        assertEquals(List.of(2L, 3L), found.get(0).runs().stream().map(CiRun::id).toList());
        assertEquals(SWITCHED_ON, found.get(0).since());
        assertTrue(alerts.check(() -> false).isEmpty());
    }

    @Test
    public void aRunThatFailsLaterIsReportedExactlyOnce() {
        serve(run(1, "success", "2026-12-16T11:00:00Z"));
        alerts.enable(repo);
        alerts.recordPresent(repo);
        serve(run(3, "failure", "2026-12-16T13:00:00Z"));

        final List<CiAlert> first = alerts.check(() -> false);
        // Solange die Meldung nicht abgeschickt ist, gilt der Lauf nicht als gemeldet.
        final List<CiAlert> again = alerts.check(() -> false);
        alerts.markReported(again.get(0));

        assertEquals(3L, first.get(0).runs().get(0).id());
        assertEquals(1, again.size());
        assertTrue(alerts.check(() -> false).isEmpty());
    }

    @Test
    public void switchingOffAndOnStartsAfresh() {
        alerts.enable(repo);
        alerts.disable(repo);
        serve(run(3, "failure", "2026-12-16T13:00:00Z"));

        assertTrue(alerts.check(() -> false).isEmpty());
        alerts.recordPresent(repo);
        assertEquals(0, ciRequests());

        now.set(Instant.parse("2026-12-16T14:00:00Z").toEpochMilli());
        alerts.enable(repo);
        assertTrue(alerts.check(() -> false).isEmpty());
    }

    @Test
    public void aReportThatComesAfterSwitchingOffLeavesNothingBehind() {
        serve(run(3, "failure", "2026-12-16T13:00:00Z"));
        alerts.enable(repo);
        final CiAlert alert = alerts.check(() -> false).get(0);

        alerts.disable(repo);
        alerts.markReported(alert);

        assertTrue(settings.seenCiRuns(repo).isEmpty());
    }

    @Test
    public void failuresOfTheServerStayQuiet() {
        alerts.enable(repo);
        server.on(RUNS, FakeServer.Reply.status(401, "{}"));

        assertTrue(alerts.check(() -> false).isEmpty());
    }

    @Test
    public void anUnreachableServerIsAskedOnlyOncePerPass() throws Exception {
        final File second = repo("beta", "http://127.0.0.1/max/beta.git");
        alerts.enable(repo);
        alerts.enable(second);
        server.close();

        assertTrue(alerts.check(() -> false).isEmpty());

        // Das zweite Repo wird nur noch zugeordnet, nicht mehr angefragt.
        assertEquals(3, lookups.get());
    }

    @Test
    public void aBrokenRepoDoesNotKeepTheOthersFromBeingChecked() throws Exception {
        final File second = repo("beta", "http://127.0.0.1/max/beta.git");
        server.on("/repos/max/beta/actions/runs",
                FakeServer.Reply.ok("{\"workflow_runs\":[" + run(8, "failure", "2026-12-16T13:00:00Z") + "]}"));
        serve(run(3, "failure", "2026-12-16T13:00:00Z"));
        alerts.enable(repo);
        alerts.enable(second);
        lookups.set(0);
        brokenLookup = 1;

        final List<CiAlert> found = alerts.check(() -> false);

        assertEquals(1, found.size());
    }

    @Test
    public void aRepoWithoutAccountIsSkippedAndStoppingEndsThePass() throws Exception {
        final File foreign = repo("fremd", "https://example.invalid/max/x.git");
        alerts.enable(foreign);
        alerts.recordPresent(foreign);
        alerts.enable(repo);
        serve(run(3, "failure", "2026-12-16T13:00:00Z"));

        final AtomicBoolean stopped = new AtomicBoolean(true);
        assertTrue(alerts.check(stopped::get).isEmpty());
        assertEquals(0, ciRequests());
        stopped.set(false);
        assertEquals(1, alerts.check(stopped::get).size());
    }

    /** Alle Anfragen außer der beim Verknüpfen des Kontos. */
    private long ciRequests() {
        return server.requests().stream().filter(request -> request.pathAndQuery().startsWith("/repos/")).count();
    }

    private void serve(
            final String... runs
    ) {
        server.on(RUNS, FakeServer.Reply.ok("{\"workflow_runs\":[" + String.join(",", runs) + "]}"));
    }

    private static String run(
            final long id,
            final String conclusion,
            final String updated
    ) {
        return "{\"id\":" + id + ",\"status\":\"completed\",\"conclusion\":\"" + conclusion + "\",\"updated_at\":\"" + updated + "\"}";
    }

    private File repo(
            final String name,
            final String origin
    ) throws Exception {
        final File directory = new File(root, name);
        try (Git git = Git.init().setInitialBranch("main").setDirectory(directory).call()) {
            git.remoteAdd().setName("origin").setUri(new URIish(origin)).call();
        }
        return directory;
    }
}
