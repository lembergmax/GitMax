package de.lembergmax.gitmax.ui.repo;

import static de.lembergmax.gitmax.ui.repo.RepoScreen.awaitHeader;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.menu;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.offers;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.toolbar;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ClipboardManager;
import android.os.Bundle;
import android.view.View;

import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.ForgeClient;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.repository.RemoteRepoRepository;
import de.lembergmax.gitmax.storage.JsonFileStore;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SecretsFixture;
import de.lembergmax.gitmax.ui.Snackbars;
import de.lembergmax.gitmax.ui.advanced.ConflictsFragment;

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

import java.io.File;
import java.io.IOException;
import java.util.List;

/** Die Einträge des Repo-Menüs, die woandershin führen: Dateien, Erweitert, Anbieter, Releases, Browser und Pfad. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class RepoDetailMenuTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final RepoScreen screen = new RepoScreen(folder);

    @Before
    public void setUp() {
        screen.grantAccess();
    }

    @After
    public void tearDown() {
        screen.stopOperations();
    }

    @Test
    public void filesAndTheAdvancedAreaOpenForThisRepoAndItsPathCanBeCopied() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            awaitHeader(root);

            menu(root, R.id.action_files);
            assertDestination(navigation, R.id.filesFragment, repo);
            navigation.popBackStack();

            menu(root, R.id.action_advanced);
            assertDestination(navigation, R.id.advancedFragment, repo);
            navigation.popBackStack();

            menu(root, R.id.action_copy_path);
            Snackbars.await(fragment, fragment.getString(R.string.repo_path_copied));
            assertEquals(repo.getAbsolutePath(), screen.app.getSystemService(ClipboardManager.class)
                    .getPrimaryClip().getItemAt(0).getText().toString());
        });
    }

    @Test
    public void whatTheConflictScreenDidIsReportedHere() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            final Bundle result = new Bundle();
            result.putString(ConflictsFragment.RESULT_TEXT, "Fortgesetzt");

            fragment.getParentFragmentManager().setFragmentResult(ConflictsFragment.RESULT_KEY, result);

            Snackbars.await(fragment, "Fortgesetzt");
        });
    }

    @Test
    public void withoutARemoteNoProviderEntryIsOffered() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);

            for (final int item : new int[] {R.id.action_forge, R.id.action_new_request, R.id.action_ci,
                    R.id.action_ci_alert, R.id.action_releases, R.id.action_open_web, R.id.action_copy_link}) {
                assertFalse(offers(root, item));
            }
        });
    }

    @Test
    public void aPublicRepoOffersItsReleasesEvenWithoutAnAccount() throws Exception {
        final File repo = withOrigin("https://github.com/max/projekt.git");

        screen.open(repo, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            Screens.await(() -> offers(root, R.id.action_releases));
            assertFalse(offers(root, R.id.action_forge));

            menu(root, R.id.action_releases);

            assertEquals(R.id.releasesFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void onAnUnknownServerThereAreNoReleasesButThePageCanBeOpened() throws Exception {
        final File repo = withOrigin("https://git.example.org/max/projekt.git");

        screen.open(repo, (fragment, root) -> {
            Screens.await(() -> offers(root, R.id.action_open_web));

            assertFalse(offers(root, R.id.action_releases));
        });
    }

    @Test
    public void withoutABrowserTheUserIsTold() throws Exception {
        final File repo = withOrigin("https://github.com/max/projekt.git");

        screen.open(repo, (fragment, root) -> {
            Screens.await(() -> offers(root, R.id.action_open_web));
            shadowOf(screen.app).checkActivities(true);

            menu(root, R.id.action_open_web);

            Snackbars.await(fragment, fragment.getString(R.string.repo_web_no_browser));
            assertNull(shadowOf(screen.app).getNextStartedActivity());
        });
    }

    @Test
    public void aGithubAccountAddsRequestsAndOnAFeatureBranchANewOne() throws Exception {
        connect(ProviderType.GITHUB, "github.com");
        final File repo = withOrigin("https://github.com/max/projekt.git");

        screen.open(repo, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            Screens.await(() -> offers(root, R.id.action_forge));
            assertEquals(fragment.getString(R.string.forge_title_github), label(root, R.id.action_forge));
            assertFalse("Vom Standard-Branch aus gibt es nichts anzufragen", offers(root, R.id.action_new_request));

            menu(root, R.id.action_forge);

            assertDestination(navigation, R.id.forgeListFragment, repo);
        });

        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("feature").call();
        }
        screen.open(repo, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            Screens.await(() -> offers(root, R.id.action_new_request));
            assertEquals(fragment.getString(R.string.repo_menu_new_request_github), label(root, R.id.action_new_request));

            menu(root, R.id.action_new_request);

            assertDestination(navigation, R.id.forgeCreateFragment, repo);
        });
    }

    @Test
    public void aGitlabAccountNamesTheEntriesItsWay() throws Exception {
        connect(ProviderType.GITLAB, "gitlab.example.org");
        final File repo = withOrigin("https://gitlab.example.org/max/projekt.git");
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("feature").call();
        }

        screen.open(repo, (fragment, root) -> {
            Screens.await(() -> offers(root, R.id.action_new_request));

            assertEquals(fragment.getString(R.string.forge_title_gitlab), label(root, R.id.action_forge));
            assertEquals(fragment.getString(R.string.repo_menu_new_request_gitlab), label(root, R.id.action_new_request));
            assertEquals(fragment.getString(R.string.ci_title_gitlab), label(root, R.id.action_ci));
            assertTrue(offers(root, R.id.action_releases));
        });
    }

    @Test
    public void aDetachedCommitCannotBecomeARequest() throws Exception {
        connect(ProviderType.GITHUB, "github.com");
        final File repo = withOrigin("https://github.com/max/projekt.git");
        try (Git git = Git.open(repo)) {
            git.checkout().setName(git.getRepository().resolve("HEAD").getName()).call();
        }

        screen.open(repo, (fragment, root) -> {
            Screens.await(() -> offers(root, R.id.action_forge));

            assertFalse(offers(root, R.id.action_new_request));
        });
    }

    /* Hilfen --------------------------------------------------------------------------------------- */

    private File withOrigin(
            final String address
    ) throws Exception {
        final File repo = screen.localRepo();
        try (Git git = Git.open(repo)) {
            git.remoteAdd().setName("origin").setUri(new URIish(address)).call();
        }
        return repo;
    }

    /** Ein verknüpftes Konto „max“; die App fragt darüber nur, wohin ein Repo gehört, und greift nie ins Netz. */
    private void connect(
            final ProviderType provider,
            final String host
    ) throws IOException {
        final SecretsFixture secrets = new SecretsFixture();
        secrets.add(provider, host, "max", Account.Status.ACTIVE, List.of("repo"));
        final RemoteRepoRepository remoteRepos = new RemoteRepoRepository(new JsonFileStore(folder.newFolder("cache")),
                secrets.accounts, ProviderClients::forProvider, System::currentTimeMillis);
        screen.services.replaceForge(new ForgeRepository(secrets.accounts, remoteRepos, screen.services.localRepos(),
                ForgeClient::forProvider));
    }

    private static String label(
            final View root,
            final int itemId
    ) {
        return String.valueOf(toolbar(root).getMenu().findItem(itemId).getTitle());
    }

    private static void assertDestination(
            final TestNavHostController navigation,
            final int destination,
            final File repo
    ) {
        assertEquals(destination, navigation.getCurrentDestination().getId());
        assertEquals(repo.getAbsolutePath(), navigation.getCurrentBackStackEntry().getArguments().getString("directory"));
    }
}
