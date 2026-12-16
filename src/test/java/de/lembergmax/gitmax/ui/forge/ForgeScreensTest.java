package de.lembergmax.gitmax.ui.forge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import androidx.navigation.testing.TestNavHostController;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.tabs.TabLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentForgeListBinding;
import de.lembergmax.gitmax.databinding.FragmentRepoDetailBinding;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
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
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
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
import java.util.List;

/** Prüft Listen und Detailansicht für Pull-Requests und Issues gegen einen Test-Server. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class ForgeScreensTest {

    private static final String PULL = "{\"number\":5,\"title\":\"Neue Liste\",\"body\":\"Macht alles schneller.\","
            + "\"html_url\":\"https://github.com/max/app/pull/5\",\"created_at\":\"2026-12-16T10:00:00Z\",\"user\":{\"login\":\"anna\"},"
            + "\"head\":{\"ref\":\"feature\",\"sha\":\"abc\",\"repo\":{\"full_name\":\"max/app\"}},"
            + "\"base\":{\"ref\":\"main\",\"repo\":{\"full_name\":\"max/app\"}}}";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);
    private FakeServer server;
    private File repo;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        server.on("/user", FakeServer.Reply.ok("{\"login\":\"max\",\"id\":1}"));
        server.on("/repos/max/app/pulls", FakeServer.Reply.ok("[" + PULL + "]"));
        server.on("/repos/max/app/pulls/5", FakeServer.Reply.ok(PULL));
        server.on("/repos/max/app/issues", FakeServer.Reply.ok("[{\"number\":9,\"title\":\"Absturz\"}]"));
        server.on("/repos/max/app/commits/abc/check-runs",
                FakeServer.Reply.ok("{\"check_runs\":[{\"status\":\"completed\",\"conclusion\":\"success\"}]}"));
        server.on("/repos/max/app/commits/abc/status", FakeServer.Reply.ok("{\"total_count\":0}"));
        server.on("/repos/max/app/issues/5/comments",
                FakeServer.Reply.ok("[{\"body\":\"Sieht gut aus\",\"user\":{\"login\":\"ben\"}}]"));
        server.on("/repos/max/app/pulls/5/reviews", FakeServer.Reply.ok("[]"));
        server.on("/repos/max/app/pulls/5/comments", FakeServer.Reply.ok("[]"));
        server.on("/search/issues", FakeServer.Reply.ok("{\"items\":[{\"number\":5,\"title\":\"Neue Liste\","
                + "\"html_url\":\"https://github.com/max/app/pull/5\",\"repository_url\":\"x/repos/max/app\"}]}"));

        final AccountRepository accounts = new AccountRepository(new MemoryKeyValueStore(),
                new SecretVault(new MemoryKeyValueStore(), new PlainCipher()), ProviderClients::forProvider, () -> "konto");
        accounts.connect(new AccountEndpoint(ProviderType.GITHUB, "127.0.0.1", server.url()), "token");
        final RemoteRepoRepository remoteRepos = new RemoteRepoRepository(new JsonFileStore(folder.newFolder("cache")), accounts,
                ProviderClients::forProvider, System::currentTimeMillis);
        services.replaceForge(new ForgeRepository(accounts, remoteRepos, services.localRepos(), ForgeClient::forProvider));

        repo = folder.newFolder("app");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            git.remoteAdd().setName("origin").setUri(new URIish("http://127.0.0.1/max/app.git")).call();
        }
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void theListOfARepoShowsRequestsWithBranchesAndChecksAndSwitchesToIssues() {
        Screens.launch(ForgeListFragment.class, repoArguments()).onFragment(fragment -> {
            final FragmentForgeListBinding binding = FragmentForgeListBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding.list, 0) != null && text(row(binding.list, 0), R.id.meta).contains("feature → main"));
            Screens.await(() -> row(binding.list, 0).findViewById(R.id.ci).getVisibility() == View.VISIBLE);
            assertEquals("Neue Liste", text(row(binding.list, 0), R.id.title));
            assertEquals(View.GONE, row(binding.list, 0).findViewById(R.id.project).getVisibility());
            assertEquals(fragment.getString(R.string.forge_title_github), binding.toolbar.getTitle().toString());

            final TabLayout.Tab issues = binding.tabs.getTabAt(1);
            issues.select();

            Screens.await(() -> row(binding.list, 0) != null && text(row(binding.list, 0), R.id.title).equals("Absturz"));
        });
    }

    @Test
    public void theOverviewNamesTheProjectAndOpensTheDetails() {
        Screens.launch(ForgeListFragment.class).onFragment(fragment -> {
            final FragmentForgeListBinding binding = FragmentForgeListBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding.list, 0) != null);
            assertEquals(View.GONE, binding.tabs.getVisibility());
            assertEquals("max/app", text(row(binding.list, 0), R.id.project));
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.forgeListFragment);

            row(binding.list, 0).performClick();

            assertEquals(R.id.forgeDetailFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void theDetailsShowDescriptionChecksAndTheConversation() {
        final Bundle arguments = new Bundle();
        arguments.putString("account", "konto");
        arguments.putBoolean("request", true);
        arguments.putString("project", "max/app");
        arguments.putLong("number", 5L);
        arguments.putString("title", "Neue Liste");

        Screens.launch(ForgeDetailFragment.class, arguments).onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> row(list, 1) != null);

            assertEquals("Macht alles schneller.", text(row(list, 0), R.id.body));
            assertEquals(fragment.getString(R.string.forge_ci_passed), text(row(list, 0), R.id.ci));
            assertEquals("Sieht gut aus", text(row(list, 1), R.id.body));
            assertTrue(text(row(list, 1), R.id.author).startsWith("ben"));
        });
    }

    @Test
    public void aClonedRepoCanCheckOutTheBranchAfterAConfirmation() {
        services.workspace().addRoot(folder.getRoot());
        final Bundle arguments = new Bundle();
        arguments.putString("account", "konto");
        arguments.putBoolean("request", true);
        arguments.putString("project", "max/app");
        arguments.putLong("number", 5L);

        Screens.launch(ForgeDetailFragment.class, arguments).onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> row(list, 0) != null && row(list, 0).findViewById(R.id.checkout).getVisibility() == View.VISIBLE);
            assertEquals(View.GONE, row(list, 0).findViewById(R.id.checkout_note).getVisibility());

            row(list, 0).findViewById(R.id.checkout).performClick();
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertTrue(((TextView) dialog.findViewById(android.R.id.message)).getText().toString().contains("feature"));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> {
                final List<OperationEntry> entries = services.operations().entries().getValue();
                return entries != null && entries.stream().anyMatch(entry -> entry.kind() == OperationKind.CHECKOUT);
            });
        });
    }

    @Test
    public void withoutAClonedRepoThereIsOnlyTheHint() {
        final Bundle arguments = new Bundle();
        arguments.putString("account", "konto");
        arguments.putBoolean("request", true);
        arguments.putString("project", "max/app");
        arguments.putLong("number", 5L);

        Screens.launch(ForgeDetailFragment.class, arguments).onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> row(list, 1) != null);

            assertEquals(View.GONE, row(list, 0).findViewById(R.id.checkout).getVisibility());
            assertEquals(View.VISIBLE, row(list, 0).findViewById(R.id.checkout_note).getVisibility());
        });
    }

    @Test
    public void aFailedLoadSaysWhyAndCanBeRepeated() {
        server.on("/repos/max/app/pulls", FakeServer.Reply.status(401, "{}"));

        Screens.launch(ForgeListFragment.class, repoArguments()).onFragment(fragment -> {
            final FragmentForgeListBinding binding = FragmentForgeListBinding.bind(fragment.requireView());
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.error_unauthorized), binding.emptyBody.getText().toString());
            server.on("/repos/max/app/pulls", FakeServer.Reply.ok("[" + PULL + "]"));

            binding.retry.performClick();

            Screens.await(() -> row(binding.list, 0) != null);
        });
    }

    @Test
    public void theRepoMenuOffersTheRequestsWhenAnAccountFits() {
        final Bundle arguments = new Bundle();
        arguments.putString(RepoDetailFragment.ARG_DIRECTORY, repo.getAbsolutePath());

        Screens.launch(RepoDetailFragment.class, arguments).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            Screens.await(() -> binding.toolbar.getMenu().findItem(R.id.action_forge).isVisible());
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_forge, 0);

            assertNotNull(navigation.getCurrentDestination());
            assertEquals(R.id.forgeListFragment, navigation.getCurrentDestination().getId());
        });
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

    private Bundle repoArguments() {
        final Bundle arguments = new Bundle();
        arguments.putString(ForgeListFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        return arguments;
    }

    private static View row(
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

    private static String text(
            final View row,
            final int id
    ) {
        return ((TextView) row.findViewById(id)).getText().toString();
    }
}
