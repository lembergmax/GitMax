package de.lembergmax.gitmax.ui.ci;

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
import de.lembergmax.gitmax.repository.CiRepository;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.repository.RemoteRepoRepository;
import de.lembergmax.gitmax.storage.JsonFileStore;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.SecretCipher;
import de.lembergmax.gitmax.storage.SecretVault;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
import org.junit.rules.TemporaryFolder;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;

/** Ein Test-Konto gegen einen Test-Server und ein Repo in einem Arbeitsordner, dessen Remote zu dem Konto passt. */
final class CiFixture {

    final Application app = ApplicationProvider.getApplicationContext();
    final ServiceLocator services = ServiceLocator.from(app);
    File repo;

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

        final File root = folder.newFolder("arbeit");
        services.workspace().addRoot(root);
        repo = new File(root, "app");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            git.remoteAdd().setName("origin").setUri(new URIish("http://127.0.0.1/max/app.git")).call();
        }
    }

    CiRepository.Target target() {
        return services.ci().target(repo).orElseThrow();
    }

    /** Die Zeile der Liste, nachdem sie in {@code height} Pixel Höhe gezeichnet wurde; {@code null}, solange es sie nicht gibt. */
    static View row(
            final RecyclerView list,
            final int position
    ) {
        layout(list, 4000);
        final RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
        return holder == null ? null : holder.itemView;
    }

    static void layout(
            final RecyclerView list,
            final int height
    ) {
        ShadowLooper.idleMainLooper();
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, height);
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
