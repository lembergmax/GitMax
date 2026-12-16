package de.lembergmax.gitmax.ui.releases;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.navigation.testing.TestNavHostController;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.button.MaterialButton;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentDiscoverBinding;
import de.lembergmax.gitmax.databinding.FragmentReleasesBinding;
import de.lembergmax.gitmax.databinding.FragmentRepoDetailBinding;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.download.AssetDownload;
import de.lembergmax.gitmax.download.FolderSink;
import de.lembergmax.gitmax.download.ReleaseDownloads;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.ForgeClient;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.provider.ReleaseClient;
import de.lembergmax.gitmax.repository.AccountRepository;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.repository.ReleaseRepository;
import de.lembergmax.gitmax.repository.RemoteRepoRepository;
import de.lembergmax.gitmax.storage.JsonFileStore;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.SecretCipher;
import de.lembergmax.gitmax.storage.SecretVault;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.discover.DiscoverFragment;
import de.lembergmax.gitmax.ui.repo.RepoDetailFragment;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Prüft die Release-Liste samt Laden und die Wege dorthin gegen einen Test-Server. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class ReleasesScreenTest {

    private static final String CONTENT = "Inhalt der Datei";
    private static final String NOTES = "Neu in dieser Version: " + "vieles. ".repeat(60);

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean unmetered = new AtomicBoolean(true);
    private AccountRepository accounts;
    private FakeServer server;
    private File target;

    @Before
    public void setUp() throws Exception {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        server = new FakeServer();
        server.on("/user", FakeServer.Reply.ok("{\"login\":\"max\",\"username\":\"max\",\"id\":1}"));
        server.on("/repos/max/app/releases", FakeServer.Reply.ok("[{\"tag_name\":\"v1.0\",\"name\":\"Erste\","
                + "\"prerelease\":true,\"body\":\"" + NOTES + "\",\"assets\":[{\"id\":7,\"name\":\"app.apk\",\"size\":"
                + CONTENT.length() + ",\"digest\":\"sha256:" + sha256(CONTENT) + "\",\"browser_download_url\":\""
                + server.url() + "/dl/app.apk\"}]},{\"tag_name\":\"v0.9\",\"assets\":[]}]"));
        server.on("/repos/max/app/releases/assets/7", FakeServer.Reply.ok(CONTENT));

        accounts = new AccountRepository(new MemoryKeyValueStore(),
                new SecretVault(new MemoryKeyValueStore(), new PlainCipher()), ProviderClients::forProvider, () -> "konto");
        accounts.connect(new AccountEndpoint(ProviderType.GITHUB, "127.0.0.1", server.url()), "token");
        services.replaceReleases(new ReleaseRepository(accounts, ReleaseClient::forProvider,
                type -> new AccountEndpoint(type, "127.0.0.1", server.url())));
        target = folder.newFolder("Download");
        services.replaceReleaseDownloads(new ReleaseDownloads(new AssetDownload(), new FolderSink(target), unmetered::get,
                worker, Runnable::run, () -> {
        }));
    }

    @After
    public void tearDown() {
        worker.shutdownNow();
        server.close();
    }

    @Test
    public void theListShowsNotesAndFilesAndSavesADownloadWithItsChecksum() {
        Screens.launch(ReleasesFragment.class, ownRepo()).onFragment(fragment -> {
            final FragmentReleasesBinding binding = FragmentReleasesBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding.list, 2) != null);
            assertEquals("max/app", binding.toolbar.getSubtitle().toString());
            assertEquals("Erste", text(row(binding.list, 0), R.id.title));
            assertTrue(text(row(binding.list, 0), R.id.meta).contains("v1.0"));
            assertTrue(text(row(binding.list, 0), R.id.meta).contains(fragment.getString(R.string.release_prerelease)));
            assertEquals("app.apk", text(row(binding.list, 2), R.id.name));
            assertEquals(fragment.getString(R.string.release_no_files), text(row(binding.list, 4), R.id.hint));

            final TextView notes = row(binding.list, 1).findViewById(R.id.notes);
            assertEquals(6, notes.getMaxLines());
            row(binding.list, 1).findViewById(R.id.toggle).performClick();
            Screens.await(() -> ((TextView) row(binding.list, 1).findViewById(R.id.notes)).getMaxLines() > 6);

            row(binding.list, 2).findViewById(R.id.download).performClick();

            Screens.await(() -> text(row(binding.list, 2), R.id.state)
                    .contains(fragment.getString(R.string.release_saved, "app.apk")));
            assertTrue(text(row(binding.list, 2), R.id.state).contains(fragment.getString(R.string.release_checksum_ok)));
            assertEquals(sha256(CONTENT), text(row(binding.list, 2), R.id.checksum));
            assertEquals(View.GONE, row(binding.list, 2).findViewById(R.id.progress).getVisibility());
            assertEquals(CONTENT, read(new File(target, "app.apk")));

            row(binding.list, 2).findViewById(R.id.action).performClick();
            assertEquals(sha256(CONTENT), app.getSystemService(ClipboardManager.class).getPrimaryClip()
                    .getItemAt(0).getText().toString());
        });
    }

    @Test
    public void onAMeteredNetworkTheDownloadWaitsForASecondYes() {
        unmetered.set(false);
        Screens.launch(ReleasesFragment.class, ownRepo()).onFragment(fragment -> {
            final FragmentReleasesBinding binding = FragmentReleasesBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding.list, 2) != null);

            row(binding.list, 2).findViewById(R.id.download).performClick();

            Screens.await(() -> text(row(binding.list, 2), R.id.state)
                    .equals(fragment.getString(R.string.release_error_metered)));
            assertEquals(0, target.list().length);
            final MaterialButton anyway = row(binding.list, 2).findViewById(R.id.action);
            assertEquals(fragment.getString(R.string.release_load_anyway), anyway.getText().toString());
            anyway.performClick();

            Screens.await(() -> new File(target, "app.apk").isFile());
        });
    }

    @Test
    public void aWaitingDownloadShowsACancelButton() {
        final java.util.concurrent.CountDownLatch block = new java.util.concurrent.CountDownLatch(1);
        worker.execute(() -> await(block));
        Screens.launch(ReleasesFragment.class, ownRepo()).onFragment(fragment -> {
            final FragmentReleasesBinding binding = FragmentReleasesBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding.list, 2) != null);

            row(binding.list, 2).findViewById(R.id.download).performClick();
            Screens.await(() -> text(row(binding.list, 2), R.id.state).equals(fragment.getString(R.string.release_waiting)));
            assertEquals(View.VISIBLE, row(binding.list, 2).findViewById(R.id.progress).getVisibility());
            assertEquals(fragment.getString(R.string.release_cancel_download, "app.apk"),
                    row(binding.list, 2).findViewById(R.id.download).getContentDescription().toString());

            row(binding.list, 2).findViewById(R.id.download).performClick();

            Screens.await(() -> text(row(binding.list, 2), R.id.state).equals(fragment.getString(R.string.release_cancelled)));
            block.countDown();
        });
    }

    @Test
    public void aClonedRepoFindsItsAccountByItsRemote() throws Exception {
        final RemoteRepoRepository remoteRepos = new RemoteRepoRepository(new JsonFileStore(folder.newFolder("cache")), accounts,
                ProviderClients::forProvider, System::currentTimeMillis);
        services.replaceForge(new ForgeRepository(accounts, remoteRepos, services.localRepos(), ForgeClient::forProvider));
        final File repo = repoWithOrigin("http://127.0.0.1/max/app.git");

        Screens.launch(ReleasesFragment.class, ReleaseArguments.forDirectory(repo)).onFragment(fragment -> {
            final FragmentReleasesBinding binding = FragmentReleasesBinding.bind(fragment.requireView());

            Screens.await(() -> row(binding.list, 0) != null);

            assertEquals("Erste", text(row(binding.list, 0), R.id.title));
        });
    }

    @Test
    public void aRepoOnAnUnknownServerSaysSo() throws Exception {
        final File repo = repoWithOrigin("https://git.example.org/max/app.git");

        Screens.launch(ReleasesFragment.class, ReleaseArguments.forDirectory(repo)).onFragment(fragment -> {
            final FragmentReleasesBinding binding = FragmentReleasesBinding.bind(fragment.requireView());

            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);

            assertEquals(fragment.getString(R.string.releases_no_repo), binding.emptyBody.getText().toString());
        });
    }

    @Test
    public void aMissingPublicRepoIsExplainedAndCanBeRetried() {
        final Bundle missing = ReleaseArguments.forAccountRepo("", ProviderType.GITHUB, "max/weg", "");

        Screens.launch(ReleasesFragment.class, missing).onFragment(fragment -> {
            final FragmentReleasesBinding binding = FragmentReleasesBinding.bind(fragment.requireView());
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.releases_failed_title), binding.emptyTitle.getText().toString());
            assertEquals(fragment.getString(R.string.releases_not_public), binding.emptyBody.getText().toString());
            server.on("/repos/max/weg/releases", FakeServer.Reply.ok("[]"));

            binding.retry.performClick();

            Screens.await(() -> binding.emptyTitle.getText().toString()
                    .equals(fragment.getString(R.string.releases_empty_title)));
            assertEquals(View.GONE, binding.retry.getVisibility());
        });
    }

    @Test
    public void gitlabLinksShowTheirNameServerAndUnknownSizeAndNeverLoadUnencrypted() throws Exception {
        server.on("/projects/max%2Fapp/releases", FakeServer.Reply.ok("[{\"tag_name\":\"v2\",\"upcoming_release\":true,"
                + "\"assets\":{\"links\":[{\"id\":1,\"name\":\"Linux-Build\","
                + "\"url\":\"http://files.example.org/get/app.tar.gz\"}]}}]"));
        accounts.remove("konto");
        accounts.connect(new AccountEndpoint(ProviderType.GITLAB, "127.0.0.1", server.url()), "token");

        Screens.launch(ReleasesFragment.class, ReleaseArguments.forAccountRepo("konto", ProviderType.GITLAB, "max/app", ""))
                .onFragment(fragment -> {
                    final FragmentReleasesBinding binding = FragmentReleasesBinding.bind(fragment.requireView());
                    Screens.await(() -> row(binding.list, 1) != null);
                    assertTrue(text(row(binding.list, 0), R.id.meta).contains(fragment.getString(R.string.release_upcoming)));
                    assertEquals("Linux-Build", text(row(binding.list, 1), R.id.name));
                    final String info = text(row(binding.list, 1), R.id.info);
                    assertTrue(info, info.startsWith("app.tar.gz · "));
                    assertTrue(info, info.contains(fragment.getString(R.string.release_size_unknown)));

                    row(binding.list, 1).findViewById(R.id.download).performClick();

                    Screens.await(() -> text(row(binding.list, 1), R.id.state)
                            .equals(fragment.getString(R.string.release_error_insecure)));
                    assertEquals(View.GONE, row(binding.list, 1).findViewById(R.id.action).getVisibility());
                    assertEquals(0, target.list().length);
                });
    }

    @Test
    public void aFullPageSaysThatOlderReleasesAreMissing() {
        final StringBuilder releases = new StringBuilder("[");
        for (int index = 0; index < ReleaseClient.PAGE; index += 1) {
            releases.append(index == 0 ? "" : ",").append("{\"tag_name\":\"v").append(index)
                    .append("\",\"draft\":true,\"published_at\":\"2026-12-16T10:00:00Z\"}");
        }
        server.on("/repos/max/app/releases", FakeServer.Reply.ok(releases.append(']').toString()));

        Screens.launch(ReleasesFragment.class, ownRepo()).onFragment(fragment -> {
            final FragmentReleasesBinding binding = FragmentReleasesBinding.bind(fragment.requireView());
            Screens.await(() -> binding.list.getAdapter().getItemCount() > 0);

            // Je Release ein Kopf und „keine Dateien“, danach der Hinweis.
            assertEquals(2 * ReleaseClient.PAGE + 1, binding.list.getAdapter().getItemCount());
            assertTrue(text(row(binding.list, 0), R.id.meta).contains(fragment.getString(R.string.release_draft)));
            binding.list.scrollToPosition(2 * ReleaseClient.PAGE);
            Screens.await(() -> text(row(binding.list, 2 * ReleaseClient.PAGE), R.id.hint)
                    .equals(fragment.getString(R.string.releases_truncated, ReleaseClient.PAGE)));
        });
    }

    @Test
    public void discoverAsksForAnAddressAndChecksIt() {
        Screens.launch(DiscoverFragment.class).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.discoverFragment);
            final FragmentDiscoverBinding binding = FragmentDiscoverBinding.bind(fragment.requireView());

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_releases_url, 0);
            ShadowLooper.idleMainLooper();
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            final TextView input = dialog.findViewById(R.id.url_input);

            input.setText("http://github.com/max/app");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertTrue(dialog.isShowing());
            assertEquals(R.id.discoverFragment, navigation.getCurrentDestination().getId());

            input.setText("https://github.com/max/app/releases");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            assertFalse(dialog.isShowing());
            assertEquals(R.id.releasesFragment, navigation.getCurrentDestination().getId());
            final Bundle arguments = navigation.getBackStackEntry(R.id.releasesFragment).getArguments();
            assertEquals("max/app", ReleaseArguments.source(arguments).orElseThrow().path());
            assertEquals("", ReleaseArguments.source(arguments).orElseThrow().accountId());
            assertFalse(ReleaseArguments.directory(arguments).isPresent());
        });
    }

    @Test
    public void theRepoMenuOffersReleasesForAPublicRepo() throws Exception {
        final File repo = repoWithOrigin("https://github.com/max/app.git");
        final Bundle arguments = new Bundle();
        arguments.putString(RepoDetailFragment.ARG_DIRECTORY, repo.getAbsolutePath());

        Screens.launch(RepoDetailFragment.class, arguments).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            Screens.await(() -> binding.toolbar.getMenu().findItem(R.id.action_releases).isVisible());

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_releases, 0);

            assertEquals(R.id.releasesFragment, navigation.getCurrentDestination().getId());
            assertEquals(repo, ReleaseArguments.directory(navigation.getBackStackEntry(R.id.releasesFragment).getArguments())
                    .orElseThrow());
        });
    }

    @Test
    public void aRepoWithoutRemoteOffersNoReleases() throws Exception {
        final File repo = folder.newFolder("lokal");
        Git.init().setDirectory(repo).call().close();
        final Bundle arguments = new Bundle();
        arguments.putString(RepoDetailFragment.ARG_DIRECTORY, repo.getAbsolutePath());

        Screens.launch(RepoDetailFragment.class, arguments).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            Screens.await(() -> binding.progress.getVisibility() != View.VISIBLE);

            assertFalse(binding.toolbar.getMenu().findItem(R.id.action_releases).isVisible());
        });
    }

    private Bundle ownRepo() {
        return ReleaseArguments.forAccountRepo("konto", ProviderType.GITHUB, "max/app", "");
    }

    private File repoWithOrigin(
            final String origin
    ) throws Exception {
        final File repo = folder.newFolder("app");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            git.remoteAdd().setName("origin").setUri(new URIish(origin)).call();
        }
        return repo;
    }

    /** Die Zeile der Liste, nachdem sie gezeichnet wurde; {@code null}, solange es sie nicht gibt. */
    private static View row(
            final RecyclerView list,
            final int position
    ) {
        ShadowLooper.idleMainLooper();
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(6000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 6000);
        final RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
        return holder == null ? null : holder.itemView;
    }

    private static String text(
            final View view,
            final int id
    ) {
        return view == null ? "" : ((TextView) view.findViewById(id)).getText().toString();
    }

    private static String read(
            final File file
    ) {
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (final java.io.IOException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void await(
            final java.util.concurrent.CountDownLatch latch
    ) {
        try {
            latch.await();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static String sha256(
            final String text
    ) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (final java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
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
