package de.lembergmax.gitmax.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.DownloadPlan;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.ReleaseAsset;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.provider.ReleaseClient;
import de.lembergmax.gitmax.storage.AesTestCipher;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.SecretVault;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Prüft, mit welchem Token und gegen welchen Server nach Releases gefragt wird. */
public final class ReleaseRepositoryTest {

    private static final ReleaseAsset ASSET = new ReleaseAsset("7", "app.apk", "app.apk", 1L,
            "https://github.com/max/app/releases/download/v1/app.apk", "");

    private final AesTestCipher cipher = new AesTestCipher();
    private final MemoryKeyValueStore secrets = new MemoryKeyValueStore();
    private FakeServer server;
    private AccountRepository accounts;
    private ReleaseRepository repository;
    private ReleaseRepository.Source own;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        server.on("/user", FakeServer.Reply.ok("{\"login\":\"max\",\"id\":1}"));
        server.on("/repos/max/app/releases", FakeServer.Reply.ok("[{\"tag_name\":\"v1\"}]"));
        accounts = new AccountRepository(new MemoryKeyValueStore(), new SecretVault(secrets, cipher),
                ProviderClients::forProvider, () -> "konto");
        accounts.connect(new AccountEndpoint(ProviderType.GITHUB, "127.0.0.1", server.url()), "geheim");
        repository = new ReleaseRepository(accounts, ReleaseClient::forProvider,
                type -> new AccountEndpoint(type, "127.0.0.1", server.url()));
        own = new ReleaseRepository.Source("konto", ProviderType.GITHUB, "max/app", "");
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void anAccountSendsItsToken() throws Exception {
        assertEquals("v1", repository.releases(own).get(0).tag());

        assertEquals("Bearer geheim", lastAuthorization());
        final DownloadPlan plan = repository.plan(own, ASSET);
        assertEquals(server.url(), plan.credentialOrigin());
        assertEquals("Bearer geheim", plan.credentials().get("Authorization"));
    }

    @Test
    public void aPublicRepoIsAskedWithoutAnyToken() throws Exception {
        final ReleaseRepository.Source open = ReleaseRepository.Source.anonymous(ProviderType.GITHUB, "max/app");

        assertEquals("v1", repository.releases(open).get(0).tag());

        assertNull(lastAuthorization());
        final DownloadPlan plan = repository.plan(open, ASSET);
        assertEquals(ASSET.url(), plan.url());
        assertTrue(plan.credentials().isEmpty());
    }

    @Test
    public void aRejectedTokenMarksTheAccountUntilItWorksAgain() throws Exception {
        server.on("/repos/max/app/releases", FakeServer.Reply.status(401, "{}"));

        final ProviderException failure = assertThrows(ProviderException.class, () -> repository.releases(own));

        assertEquals(ProviderException.Kind.UNAUTHORIZED, failure.kind());
        assertEquals(Account.Status.TOKEN_REJECTED, accounts.find("konto").orElseThrow().status());

        server.on("/repos/max/app/releases", FakeServer.Reply.ok("[]"));
        repository.releases(own);

        assertEquals(Account.Status.ACTIVE, accounts.find("konto").orElseThrow().status());
    }

    @Test
    public void otherRefusalsLeaveTheAccountAlone() {
        server.on("/repos/max/app/releases", FakeServer.Reply.status(404, "{}"));

        assertThrows(ProviderException.class, () -> repository.releases(own));
        assertThrows(ProviderException.class,
                () -> repository.releases(ReleaseRepository.Source.anonymous(ProviderType.GITHUB, "max/app")));

        assertEquals(Account.Status.ACTIVE, accounts.find("konto").orElseThrow().status());
    }

    @Test
    public void withoutAReadableTokenNothingIsAsked() {
        final int before = server.requests().size();

        cipher.makeUnavailable();
        assertUnauthorized(own);
        cipher.makeAvailable();
        secrets.raw().clear();
        assertUnauthorized(own);
        assertUnauthorized(new ReleaseRepository.Source("weg", ProviderType.GITHUB, "max/app", ""));

        assertEquals(before, server.requests().size());
    }

    private void assertUnauthorized(
            final ReleaseRepository.Source source
    ) {
        final ProviderException failure = assertThrows(ProviderException.class, () -> repository.plan(source, ASSET));
        assertEquals(ProviderException.Kind.UNAUTHORIZED, failure.kind());
    }

    private String lastAuthorization() {
        return server.requests().get(server.requests().size() - 1).header("Authorization");
    }
}
