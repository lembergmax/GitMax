package de.lembergmax.gitmax.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.BranchCleanup;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.MergeCommand;
import de.lembergmax.gitmax.domain.model.MergeMethod;
import de.lembergmax.gitmax.domain.model.NewChangeRequest;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.RemoteRepo;
import de.lembergmax.gitmax.git.RepoStatusReader;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.ForgeClient;
import de.lembergmax.gitmax.provider.ForgeRefusedException;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.provider.ProviderProfile;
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
import java.util.concurrent.atomic.AtomicInteger;

public final class ForgeRepositoryTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final FakeProviderClient provider = new FakeProviderClient();
    private final AtomicInteger ids = new AtomicInteger();
    private FakeServer server;
    private final WorkspaceStore workspace = new WorkspaceStore(new MemoryKeyValueStore());
    private AccountRepository accounts;
    private RemoteRepoRepository remoteRepos;
    private ForgeRepository forge;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        accounts = new AccountRepository(new MemoryKeyValueStore(),
                new SecretVault(new MemoryKeyValueStore(), new AesTestCipher()), type -> provider, () -> "konto-" + ids.incrementAndGet());
        remoteRepos = new RemoteRepoRepository(new JsonFileStore(folder.newFolder("cache")), accounts, type -> provider, () -> 1L);
        forge = new ForgeRepository(accounts, remoteRepos,
                new LocalRepoRepository(workspace, new RepoStatusReader()), ForgeClient::forProvider);
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void aRepoBelongsToTheAccountOfItsServerAndPrefersTheOwnersAccount() throws Exception {
        connect(ProviderType.GITHUB, "127.0.0.1", "fremd");
        final Account owner = connect(ProviderType.GITHUB, "127.0.0.1", "max");

        final ForgeRepository.Target https = forge.target(repo("a", "http://127.0.0.1/max/app.git")).orElseThrow();
        final ForgeRepository.Target ssh = forge.target(repo("b", "git@127.0.0.1:max/app.git")).orElseThrow();

        assertEquals(owner.id(), https.account().id());
        assertEquals("max/app", https.project().path());
        assertEquals("", https.project().id());
        assertEquals("max/app", ssh.project().path());
    }

    @Test
    public void withoutRemoteOrAccountThereIsNoTarget() throws Exception {
        connect(ProviderType.GITHUB, "127.0.0.1", "max");

        assertFalse(forge.target(repo("fremd", "https://example.invalid/max/app.git")).isPresent());
        assertFalse(forge.target(repo("ohne", null)).isPresent());
    }

    @Test
    public void theProjectNumberComesFromTheCachedList() throws Exception {
        final Account account = connect(ProviderType.GITLAB, "127.0.0.1", "max");
        provider.returnsRepos(List.of(new RemoteRepo(account.id(), "42", "app", "Gruppe/App", "", false, false, false, "main",
                "http://127.0.0.1/gruppe/app.git", "", "", 0L)));
        remoteRepos.refresh(account, de.lembergmax.gitmax.provider.GitProviderClient.ListListener.NONE);

        assertEquals("42", forge.target(repo("app", "http://127.0.0.1/gruppe/app.git")).orElseThrow().project().id());
    }

    @Test
    public void theOverviewKeepsWhatWorksAndNamesWhatDidNot() throws Exception {
        connect(ProviderType.GITHUB, "127.0.0.1", "max");
        final Account lab = connect(ProviderType.GITLAB, "127.0.0.1", "max");
        server.on("/search/issues", FakeServer.Reply.ok("{\"items\":[{\"number\":1,\"title\":\"Alt\",\"created_at\":\"2026-01-01T00:00:00Z\","
                + "\"html_url\":\"https://github.com/max/a/pull/1\",\"repository_url\":\"x/repos/max/a\"},"
                + "{\"number\":2,\"title\":\"Neu\",\"created_at\":\"2026-02-01T00:00:00Z\","
                + "\"html_url\":\"https://github.com/max/a/pull/2\",\"repository_url\":\"x/repos/max/a\"}]}"));
        server.on("/merge_requests", FakeServer.Reply.status(401, "{}"));

        final ForgeRepository.Overview overview = forge.mine();

        assertEquals(List.of("Neu", "Alt"), overview.entries().stream().map(entry -> entry.item().title()).toList());
        assertEquals(List.of(lab.id()), overview.failed().stream().map(Account::id).toList());
        assertEquals(Account.Status.TOKEN_REJECTED, accounts.find(lab.id()).orElseThrow().status());
    }

    @Test
    public void listsDetailsAndCommentsUseTheTokenOfTheAccount() throws Exception {
        final Account account = connect(ProviderType.GITHUB, "127.0.0.1", "max");
        server.on("/repos/max/app/pulls", FakeServer.Reply.ok("[{\"number\":5,\"title\":\"PR\"}]"));
        server.on("/repos/max/app/issues", FakeServer.Reply.ok("[{\"number\":6,\"title\":\"Bug\"}]"));
        server.on("/repos/max/app/pulls/5", FakeServer.Reply.ok("{\"number\":5,\"head\":{\"sha\":\"abc\",\"ref\":\"x\"}}"));
        server.on("/repos/max/app/commits/abc/check-runs", FakeServer.Reply.ok("{\"check_runs\":[]}"));
        server.on("/repos/max/app/commits/abc/status", FakeServer.Reply.ok("{\"total_count\":0}"));
        server.on("/repos/max/app/issues/6/comments", FakeServer.Reply.ok("[{\"body\":\"Ja\"}]"));
        final ForgeRepository.Target target = forge.target(repo("app", "http://127.0.0.1/max/app.git")).orElseThrow();

        final ForgeItem request = forge.changeRequests(target).get(0).item();
        final ForgeItem issue = forge.issues(target).get(0).item();

        assertEquals("x", forge.details(account.id(), request).item().sourceBranch());
        assertEquals("Ja", forge.comments(account.id(), issue).get(0).body());
        assertTrue(server.requests().stream().allMatch(sent -> "Bearer token".equals(sent.header("Authorization"))));
    }

    @Test
    public void theLocalCloneAndTheRefOfARequestFollowTheProvider() throws Exception {
        final Account github = connect(ProviderType.GITHUB, "127.0.0.1", "max");
        final Account gitlab = connect(ProviderType.GITLAB, "127.0.0.1", "max");
        final ForgeItem request = new ForgeItem(true, "max/app", "", 7L, "", "", "", false, 0L, "", "feature", "main", "abc", true);
        final File clone = repo("app", "http://127.0.0.1/Max/App.git");
        workspace.addRoot(folder.getRoot());

        assertEquals(clone.getAbsoluteFile(), forge.localClone(github.id(), request).orElseThrow().getAbsoluteFile());
        assertEquals("refs/pull/7/head", forge.checkout(github.id(), request, clone).orElseThrow().requestRef());
        assertEquals("refs/merge-requests/7/head", forge.checkout(gitlab.id(), request, clone).orElseThrow().requestRef());
        assertTrue(forge.checkout(github.id(), request, clone).orElseThrow().fromFork());
        assertFalse(forge.checkout("weg", request, clone).isPresent());
        assertFalse(forge.localClone("weg", request).isPresent());
        assertFalse(forge.checkout(github.id(),
                new ForgeItem(true, "max/app", "", 7L, "", "", "", false, 0L, "", "", "", "", false), clone).isPresent());
    }

    @Test
    public void aRemovedAccountIsReportedAsSuch() {
        assertEquals(ProviderException.Kind.UNAUTHORIZED, assertThrows(ProviderException.class, () ->
                forge.comments("weg", new ForgeItem(false, "a/b", "", 1L, "", "", "", false, 0L, "", "", "", "", false))).kind());
    }

    @Test
    public void theDefaultBranchComesFromTheCachedListWithoutAskingTheServer() throws Exception {
        final Account account = connect(ProviderType.GITHUB, "127.0.0.1", "max");
        final ForgeRepository.Target unknown = forge.target(repo("app", "http://127.0.0.1/max/app.git")).orElseThrow();
        assertFalse(forge.knownDefaultBranch(unknown).isPresent());

        provider.returnsRepos(List.of(new RemoteRepo(account.id(), "7", "app", "max/app", "", false, false, false, "develop",
                "http://127.0.0.1/max/app.git", "", "", 0L)));
        remoteRepos.refresh(account, de.lembergmax.gitmax.provider.GitProviderClient.ListListener.NONE);

        assertEquals("develop", forge.knownDefaultBranch(unknown).orElseThrow());
        assertTrue(server.requests().isEmpty());
    }

    @Test
    public void settingsBranchesAndCreationUseTheTargetOfTheRepo() throws Exception {
        final Account account = connect(ProviderType.GITHUB, "127.0.0.1", "max");
        server.on("/repos/max/app", FakeServer.Reply.ok("{\"default_branch\":\"main\"}"));
        server.on("/repos/max/app/branches", FakeServer.Reply.ok("[{\"name\":\"main\"}]"));
        server.on("/repos/max/app/git/ref/heads/feature", FakeServer.Reply.ok("{\"object\":{\"sha\":\"abc\"}}"));
        server.on("POST /repos/max/app/pulls", FakeServer.Reply.status(201, "{\"number\":8,\"title\":\"Neu\"}"));
        final ForgeRepository.Target target = forge.target(repo("app", "http://127.0.0.1/max/app.git")).orElseThrow();

        assertEquals("main", forge.settings(target).defaultBranch());
        assertEquals(List.of("main"), forge.branches(target));
        assertEquals("abc", forge.branchHead(target, "feature").orElseThrow());
        final ForgeRepository.Entry made = forge.create(target, new NewChangeRequest("Neu", "", "feature", "main", false));

        assertEquals(account.id(), made.accountId());
        assertEquals(8L, made.item().number());
        assertEquals("max/app", made.item().project());
        assertEquals("main", forge.settings(account.id(), made.item()).defaultBranch());
        assertEquals(ProviderType.GITHUB, forge.provider(account.id()).orElseThrow());
        assertFalse(forge.provider("weg").isPresent());
        assertTrue(server.requests().stream().allMatch(sent -> "Bearer token".equals(sent.header("Authorization"))));
    }

    @Test
    public void commentingAndMergingUseTheTokenOfTheAccount() throws Exception {
        final Account account = connect(ProviderType.GITHUB, "127.0.0.1", "max");
        server.on("POST /repos/max/app/issues/5/comments", FakeServer.Reply.status(201, "{}"));
        server.on("PUT /repos/max/app/pulls/5/merge", FakeServer.Reply.ok("{}"));
        final ForgeItem item = new ForgeItem(true, "max/app", "", 5L, "", "", "", false, 0L, "", "feature", "main", "abc", false);

        forge.comment(account.id(), item, "Hallo");
        assertEquals(BranchCleanup.NONE, forge.merge(account.id(), item, new MergeCommand(MergeMethod.MERGE, "abc", false)));

        assertEquals(2, server.requests().size());
        assertTrue(server.requests().stream().allMatch(sent -> "Bearer token".equals(sent.header("Authorization"))));
    }

    @Test
    public void aRefusedWriteKeepsTheAccountAndARejectedTokenMarksIt() throws Exception {
        final Account account = connect(ProviderType.GITLAB, "127.0.0.1", "max");
        final ForgeItem item = new ForgeItem(true, "max/app", "42", 5L, "", "", "", false, 0L, "", "feature", "main", "abc", false);
        final MergeCommand command = new MergeCommand(MergeMethod.MERGE, "abc", false);
        // GitLab sagt 401 auch, wenn nur das Recht zum Mergen fehlt: Das Konto darf deshalb nicht als „Token abgelehnt“ gelten.
        server.on("PUT /projects/42/merge_requests/5/merge", FakeServer.Reply.status(401, "{}"));
        server.on("/projects/42/merge_requests/5", FakeServer.Reply.ok("{\"iid\":5,\"state\":\"opened\"}"));

        assertEquals(ForgeRefusedException.Reason.NO_PERMISSION,
                assertThrows(ForgeRefusedException.class, () -> forge.merge(account.id(), item, command)).reason());
        assertEquals(Account.Status.ACTIVE, accounts.find(account.id()).orElseThrow().status());

        server.on("POST /projects/42/merge_requests/5/notes", FakeServer.Reply.status(401, "{}"));
        assertEquals(ProviderException.Kind.UNAUTHORIZED,
                assertThrows(ProviderException.class, () -> forge.comment(account.id(), item, "x")).kind());
        assertEquals(Account.Status.TOKEN_REJECTED, accounts.find(account.id()).orElseThrow().status());
    }

    private Account connect(
            final ProviderType type,
            final String host,
            final String login
    ) throws Exception {
        provider.returnsProfile(new ProviderProfile(login, ids.get() + 1L, login, login + "@example.org", List.of()));
        return accounts.connect(new AccountEndpoint(type, host, server.url()), "token");
    }

    private File repo(
            final String name,
            final String origin
    ) throws Exception {
        final File directory = folder.newFolder(name);
        try (Git git = Git.init().setDirectory(directory).call()) {
            if (origin != null) {
                git.remoteAdd().setName("origin").setUri(new URIish(origin)).call();
            }
        }
        return directory;
    }
}
