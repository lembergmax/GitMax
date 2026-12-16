package de.lembergmax.gitmax.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CiLog;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.git.RepoStatusReader;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.ForgeClient;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.storage.AesTestCipher;
import de.lembergmax.gitmax.storage.JsonFileStore;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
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
import java.util.List;

/** Prüft, dass CI-Anfragen über das Konto des Repos laufen und ein abgelehnter Token am Konto vermerkt wird. */
public final class CiRepositoryTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private FakeServer server;
    private AccountRepository accounts;
    private CiRepository ci;
    private Account account;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        server.on("/user", FakeServer.Reply.ok("{\"username\":\"max\",\"id\":1}"));
        accounts = new AccountRepository(new MemoryKeyValueStore(),
                new SecretVault(new MemoryKeyValueStore(), new AesTestCipher()), ProviderClients::forProvider, () -> "konto");
        accounts.connect(new AccountEndpoint(ProviderType.GITLAB, "127.0.0.1", server.url()), "token");
        account = accounts.all().get(0);
        final RemoteRepoRepository remote = new RemoteRepoRepository(new JsonFileStore(folder.newFolder("cache")), accounts,
                ProviderClients::forProvider, () -> 1L);
        ci = new CiRepository(new ForgeRepository(accounts, remote,
                new LocalRepoRepository(new WorkspaceStore(new MemoryKeyValueStore()), new RepoStatusReader()),
                ForgeClient::forProvider));
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void theRemoteOfARepoNamesAccountAndProject() throws Exception {
        final File repo = folder.newFolder("app");
        try (Git git = Git.init().setDirectory(repo).call()) {
            git.remoteAdd().setName("origin").setUri(new URIish("http://127.0.0.1/gruppe/app.git")).call();
        }

        final CiRepository.Target target = ci.target(repo).orElseThrow();

        assertEquals(account.id(), target.accountId());
        assertEquals("gruppe/app", target.project().path());
        assertEquals(ProviderType.GITLAB, ci.provider(account.id()).orElseThrow());
        assertFalse(ci.target(folder.newFolder("leer")).isPresent());
    }

    @Test
    public void runsJobsLogAndRestartGoThroughTheAccount() throws Exception {
        final CiRepository.Target target = new CiRepository.Target(account.id(), new ForgeProject("gruppe/app", "7"));
        server.on("/projects/7/pipelines", FakeServer.Reply.ok("[{\"id\":1,\"status\":\"failed\"}]"));
        server.on("/projects/7/pipelines/1", FakeServer.Reply.ok("{\"id\":1,\"status\":\"failed\"}"));
        server.on("/projects/7/pipelines/1/jobs", FakeServer.Reply.ok("[{\"id\":2,\"status\":\"failed\"}]"));
        server.on("/projects/7/jobs/2/trace", FakeServer.Reply.ok("\u001B[31mrot\u001B[0m\n"));
        server.on("/projects/7/merge_requests/3/pipelines", FakeServer.Reply.ok("[{\"id\":4,\"status\":\"success\"}]"));
        server.on("POST /projects/7/pipelines/1/retry", FakeServer.Reply.status(201, "{}"));
        server.on("POST /projects/7/jobs/2/retry", FakeServer.Reply.status(201, "{}"));

        assertEquals(1L, ci.runs(target).get(0).id());
        assertEquals(1L, ci.failedRuns(target).get(0).id());
        assertEquals(1L, ci.run(target, 1L).id());
        assertEquals(2L, ci.jobs(target, 1L).get(0).id());
        assertEquals(List.of(new CiLog.Row("rot", false)), ci.log(target, 2L, () -> false).orElseThrow().rows());
        assertEquals(4L, ci.requestRuns(account.id(), new ForgeItem(true, "gruppe/app", "7", 3L, "", "", "", false, 0L, "", "",
                "", "", false)).get(0).id());
        ci.restartFailedJobs(target, 1L);
        ci.restartJob(target, 2L);

        assertEquals("POST", server.requests().get(server.requests().size() - 1).method());
        assertEquals("token", server.requests().get(server.requests().size() - 1).header("PRIVATE-TOKEN"));
    }

    @Test
    public void aRejectedTokenIsRememberedAndARemovedAccountIsNamed() {
        final CiRepository.Target target = new CiRepository.Target(account.id(), new ForgeProject("gruppe/app", "7"));
        server.on("/projects/7/pipelines", FakeServer.Reply.status(401, "{}"));

        assertEquals(ProviderException.Kind.UNAUTHORIZED, assertThrows(ProviderException.class, () -> ci.runs(target)).kind());
        assertEquals(Account.Status.TOKEN_REJECTED, accounts.find(account.id()).orElseThrow().status());

        final CiRepository.Target gone = new CiRepository.Target("weg", target.project());
        assertEquals(ProviderException.Kind.UNAUTHORIZED, assertThrows(ProviderException.class, () -> ci.runs(gone)).kind());
        assertFalse(ci.provider("weg").isPresent());
    }
}
