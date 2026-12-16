package de.lembergmax.gitmax.ui.forge;

import android.app.Application;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.ForgeClient;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.repository.AccountRepository;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.repository.RemoteRepoRepository;
import de.lembergmax.gitmax.storage.JsonFileStore;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.SecretCipher;
import de.lembergmax.gitmax.storage.SecretVault;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.URIish;
import org.junit.rules.TemporaryFolder;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;

/** Gemeinsames der Tests zum Anlegen, Kommentieren und Mergen: ein Test-Konto gegen einen Test-Server und ein lokales Repo. */
final class ForgeFixture {

    static final String ORIGIN = "http://127.0.0.1/max/app.git";
    private static final PersonIdent AUTHOR = new PersonIdent("Test", "test@example.invalid");

    final Application app = ApplicationProvider.getApplicationContext();
    final ServiceLocator services = ServiceLocator.from(app);

    /** Verknüpft ein Konto „max“ beim Test-Server und lässt die App darüber sprechen. */
    void connect(
            final FakeServer server,
            final ProviderType provider,
            final TemporaryFolder folder
    ) throws Exception {
        server.on("/user", FakeServer.Reply.ok("{\"login\":\"max\",\"username\":\"max\",\"id\":1}"));
        final AccountRepository accounts = new AccountRepository(new MemoryKeyValueStore(),
                new SecretVault(new MemoryKeyValueStore(), new PlainCipher()), ProviderClients::forProvider, () -> "konto");
        accounts.connect(new AccountEndpoint(provider, "127.0.0.1", server.url()), "token");
        final RemoteRepoRepository remoteRepos = new RemoteRepoRepository(new JsonFileStore(folder.newFolder("cache")), accounts,
                ProviderClients::forProvider, System::currentTimeMillis);
        services.replaceForge(new ForgeRepository(accounts, remoteRepos, services.localRepos(), ForgeClient::forProvider));
    }

    /**
     * Ein Repo auf dem Branch {@code feature} mit einem Commit mehr als {@code main}. Das Remote {@code origin} sieht wie der
     * Server aus; JGit leitet es über {@code insteadOf} auf das Bare-Repo {@code remote} um, das nur {@code main} kennt.
     */
    static File featureRepo(
            final TemporaryFolder folder,
            final File remote
    ) throws Exception {
        final File repo = folder.newFolder("app");
        try (Git bare = Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call();
             Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            commit(git, "Initial commit");
            git.remoteAdd().setName("origin").setUri(new URIish(ORIGIN)).call();
            git.push().setRemote(remote.toURI().toString()).setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main")).call();
            git.checkout().setCreateBranch(true).setName("feature").call();
            commit(git, "Add the list\n\nWith details.");
        }
        redirect(repo, remote);
        return repo;
    }

    static void redirect(
            final File repo,
            final File remote
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            final StoredConfig config = git.getRepository().getConfig();
            config.setString("url", remote.toURI().toString(), "insteadOf", ORIGIN);
            config.save();
        }
    }

    static String head(
            final File repo,
            final String revision
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            return git.getRepository().resolve(revision).getName();
        }
    }

    static void checkout(
            final File repo,
            final String name
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setName(name).call();
        }
    }

    private static void commit(
            final Git git,
            final String message
    ) throws Exception {
        git.commit().setMessage(message).setAllowEmpty(true).setSign(false).setAuthor(AUTHOR).setCommitter(AUTHOR).call();
    }

    /** Die Zeile der Liste, nachdem sie gezeichnet wurde; {@code null}, solange es sie nicht gibt. */
    static View row(
            final RecyclerView list,
            final int position
    ) {
        ShadowLooper.idleMainLooper();
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
        final RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
        return holder == null ? null : holder.itemView;
    }

    static String text(
            final View view,
            final int id
    ) {
        return ((TextView) view.findViewById(id)).getText().toString();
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
