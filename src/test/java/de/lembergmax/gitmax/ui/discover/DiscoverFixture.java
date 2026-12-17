package de.lembergmax.gitmax.ui.discover;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;

import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.repository.AccountRepository;
import de.lembergmax.gitmax.repository.RemoteRepoRepository;
import de.lembergmax.gitmax.storage.JsonFileStore;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.SecretCipher;
import de.lembergmax.gitmax.storage.SecretVault;
import de.lembergmax.gitmax.storage.SharedPreferencesKeyValueStore;

import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Konten für „Entdecken“: Die Kontenliste steht dort, wo die App sie liest, die Token liegen unverschlüsselt im Speicher des
 * Tests, und die Repos kommen von einem Test-Server je Konto.
 */
final class DiscoverFixture implements AutoCloseable {

    final Application app = ApplicationProvider.getApplicationContext();
    final ServiceLocator services = ServiceLocator.from(app);
    final AccountRepository accounts;
    private final List<FakeServer> servers = new ArrayList<>();
    private int ids;

    DiscoverFixture(
            final TemporaryFolder folder
    ) throws IOException {
        accounts = new AccountRepository(new SharedPreferencesKeyValueStore(app, "gitmax_state"),
                new SecretVault(new MemoryKeyValueStore(), new PlainCipher()), ProviderClients::forProvider,
                () -> "konto" + (ids += 1));
        services.replaceRemoteRepos(new RemoteRepoRepository(new JsonFileStore(folder.newFolder("cache")), accounts,
                ProviderClients::forProvider, System::currentTimeMillis));
    }

    /**
     * Verknüpft ein GitHub-Konto mit eigenem Test-Server, der die Repos {@code repos} (JSON-Objekte) liefert.
     *
     * @return der Server, um seine Antworten zu ändern
     */
    FakeServer connect(
            final String login,
            final String... repos
    ) throws Exception {
        final FakeServer server = new FakeServer();
        servers.add(server);
        server.on("/user", FakeServer.Reply.ok("{\"login\":\"" + login + "\",\"id\":" + servers.size() + "}"));
        server.on("/user/repos", reply(repos));
        final String host = servers.size() == 1 ? "127.0.0.1" : "localhost";
        accounts.connect(new AccountEndpoint(ProviderType.GITHUB, host, server.url()), "token");
        return server;
    }

    Account account(
            final String login
    ) {
        return accounts.all().stream().filter(account -> account.login().equals(login)).findFirst().orElseThrow();
    }

    static FakeServer.Reply reply(
            final String... repos
    ) {
        return FakeServer.Reply.ok("[" + String.join(",", repos) + "]");
    }

    /** Ein Repo, wie GitHub es auflistet; {@code day} ordnet die letzte Aktivität. */
    static String repo(
            final int id,
            final String owner,
            final String name,
            final String description,
            final int day,
            final String... flags
    ) {
        final List<String> set = List.of(flags);
        return "{\"id\":" + id + ",\"name\":\"" + name + "\",\"full_name\":\"" + owner + "/" + name + "\","
                + "\"description\":\"" + description + "\",\"private\":" + set.contains("private")
                + ",\"archived\":" + set.contains("archived") + ",\"fork\":" + set.contains("fork")
                + ",\"default_branch\":\"main\",\"clone_url\":\"https://example.invalid/" + owner + "/" + name + ".git\","
                + "\"ssh_url\":\"git@example.invalid:" + owner + "/" + name + ".git\","
                + "\"html_url\":\"https://example.invalid/" + owner + "/" + name + "\","
                + "\"pushed_at\":\"2024-01-" + String.format("%02d", day) + "T00:00:00Z\"}";
    }

    @Override
    public void close() {
        servers.forEach(FakeServer::close);
    }

    /** Speichert unverschlüsselt: Unter Robolectric gibt es weder Keystore noch {@code KeyGenerator} für AES. */
    private static final class PlainCipher implements SecretCipher {

        @Override
        public byte[] encrypt(
                final byte[] plain,
                final byte[] aad
        ) {
            return plain.clone();
        }

        @Override
        public byte[] decrypt(
                final byte[] sealed,
                final byte[] aad
        ) {
            return sealed.clone();
        }
    }
}
