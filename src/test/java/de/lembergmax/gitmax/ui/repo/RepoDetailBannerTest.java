package de.lembergmax.gitmax.ui.repo;

import static de.lembergmax.gitmax.ui.repo.RepoScreen.awaitBanner;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.awaitHeader;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.bannerAction;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.bannerText;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.header;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.offers;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.progressindicator.LinearProgressIndicator;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationState;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Snackbars;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.Git;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Das Banner nach einem gescheiterten Vorgang: Welche Aktion es je Grund anbietet und was ein Tipp darauf im Repo, auf dem
 * Server oder in der Warteschlange bewirkt.
 */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class RepoDetailBannerTest {

    private static final String HOST = "git.example.org";
    private static final String LINES = "eins\nzwei\ndrei\nvier\nfünf\nsechs\nsieben\n";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final RepoScreen screen = new RepoScreen(folder);
    private final AtomicInteger runs = new AtomicInteger();

    @Before
    public void setUp() {
        screen.grantAccess();
    }

    @After
    public void tearDown() {
        screen.stopOperations();
    }

    @Test
    public void aRejectedPushOffersToUpdateAndThatBringsTheOtherCommit() throws Exception {
        final File repo = screen.clonedRepo();
        screen.pushFromElsewhere("fern.txt", "von dort\n");
        RepoScreen.write(repo, "hier.txt", "von hier\n");
        SyncRepos.commitAll(repo, "Hier");

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root).findViewById(R.id.action_push).performClick();

            awaitBanner(root);
            assertEquals(fragment.getString(R.string.op_failure_not_fast_forward), bannerText(root));
            assertEquals(fragment.getString(R.string.repo_banner_update), bannerAction(root));

            header(root).findViewById(R.id.failure_action).performClick();

            screen.awaitEntry(OperationKind.UPDATE, OperationState.SUCCEEDED);
            assertEquals("von dort\n", RepoScreen.read(repo, "fern.txt"));
            assertEquals("von hier\n", RepoScreen.read(repo, "hier.txt"));
            Screens.await(() -> header(root).findViewById(R.id.failure).getVisibility() == View.GONE);
        });
    }

    @Test
    public void changesInTheWayOfAnUpdateAreStashedAndComeBack() throws Exception {
        final File repo = screen.clonedRepo();
        RepoScreen.write(repo, "datei.txt", LINES);
        SyncRepos.commitAll(repo, "Zeilen");
        try (Git git = Git.open(repo)) {
            git.push().call();
        }
        screen.pushFromElsewhere("datei.txt", LINES.replace("eins", "EINS"));
        RepoScreen.write(repo, "datei.txt", LINES.replace("sieben", "SIEBEN"));

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root).findViewById(R.id.action_update).performClick();

            awaitBanner(root);
            assertEquals(fragment.getString(R.string.repo_banner_stash_update), bannerAction(root));
            assertEquals("Nichts ist angerührt", LINES.replace("sieben", "SIEBEN"), RepoScreen.read(repo, "datei.txt"));

            header(root).findViewById(R.id.failure_action).performClick();

            screen.awaitEntry(OperationKind.UPDATE, OperationState.SUCCEEDED);
            assertEquals(LINES.replace("eins", "EINS").replace("sieben", "SIEBEN"), RepoScreen.read(repo, "datei.txt"));
        });
    }

    @Test
    public void aConflictLeadsToTheConflictScreen() throws Exception {
        final File repo = conflictingClone();

        screen.open(repo, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            awaitHeader(root).findViewById(R.id.action_update).performClick();
            awaitBanner(root);

            assertEquals(fragment.getString(R.string.conflicts_open), bannerAction(root));
            header(root).findViewById(R.id.failure_action).performClick();

            assertEquals(R.id.conflictsFragment, navigation.getCurrentDestination().getId());
            assertEquals(repo.getAbsolutePath(), navigation.getCurrentBackStackEntry().getArguments().getString("directory"));
        });
    }

    @Test
    public void anOpenMergeIsOnlyAbortedAfterConfirmingAndTheBannerGoesWithIt() throws Exception {
        final File repo = conflictingClone();
        final File mergeHead = new File(repo, ".git/MERGE_HEAD");

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root).findViewById(R.id.action_update).performClick();
            awaitBanner(root);
            Screens.await(() -> offers(root, R.id.action_abort_merge));
            assertTrue(offers(root, R.id.action_resolve_conflicts));

            RepoScreen.menu(root, R.id.action_abort_merge);
            Taps.cancel(Taps.awaitDialog(fragment.getString(R.string.repo_abort_title)));

            assertTrue("„Merge behalten“ lässt den Merge offen", mergeHead.isFile());
            assertTrue(RepoScreen.read(repo, "datei.txt").contains("<<<<<<<"));

            RepoScreen.menu(root, R.id.action_abort_merge);
            final AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.repo_abort_title));
            assertEquals(fragment.getString(R.string.repo_abort_body), Taps.message(dialog));
            Taps.confirm(dialog);

            Screens.await(() -> !mergeHead.exists());
            Screens.await(() -> RepoScreen.read(repo, "datei.txt").equals("von hier\n"));
            Snackbars.await(fragment, fragment.getString(R.string.repo_aborted));
            // Den Konflikt gibt es nicht mehr; „Konflikte öffnen“ führte ins Leere.
            Screens.await(() -> header(root).findViewById(R.id.failure).getVisibility() == View.GONE);
            Screens.await(() -> !offers(root, R.id.action_abort_merge));
        });
    }

    @Test
    public void overMobileDataTheOperationRunsAgainOnRequest() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            fail(repo, OperationKind.FETCH, GitFailureKind.METERED_NETWORK, List.of());
            awaitBanner(root);
            assertEquals(fragment.getString(R.string.repo_banner_metered_retry), bannerAction(root));

            header(root).findViewById(R.id.failure_action).performClick();

            Screens.await(() -> runs.get() == 2);
        });
    }

    @Test
    public void aMissingSshKeyLeadsToTheKeys() throws Exception {
        assertLeadsToTheSshKeys(GitFailureKind.SSH_NO_KEY);
    }

    @Test
    public void aRejectedSshKeyLeadsToTheKeys() throws Exception {
        assertLeadsToTheSshKeys(GitFailureKind.SSH_REJECTED);
    }

    @Test
    public void anUnknownServerIsOnlyTrustedOnRequestAndThenTheOperationRunsAgain() throws Exception {
        final File repo = screen.localRepo();
        screen.services.knownHosts().evaluate(HOST, "ssh-ed25519", "AAAAneu", "SHA256:neu");

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            fail(repo, OperationKind.FETCH, GitFailureKind.HOST_KEY_UNKNOWN, List.of(HOST));
            awaitBanner(root);
            assertEquals(fragment.getString(R.string.repo_banner_check_server), bannerAction(root));

            header(root).findViewById(R.id.failure_action).performClick();
            Taps.cancel(Taps.awaitDialog(fragment.getString(R.string.hostkey_title_unknown, HOST)));

            assertTrue(screen.services.knownHosts().all().isEmpty());
            assertEquals("Ohne Vertrauen kein neuer Versuch", 1, runs.get());

            header(root).findViewById(R.id.failure_action).performClick();
            Taps.confirm(Taps.awaitDialog(fragment.getString(R.string.hostkey_title_unknown, HOST)));

            Screens.await(() -> runs.get() == 2);
            assertEquals("SHA256:neu", screen.services.knownHosts().forHost(HOST).get(0).fingerprint());
        });
    }

    @Test
    public void aServerQuestionThatIsGoneRepeatsTheOperationToAskAgain() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            // Ohne gemerkte Anfrage (etwa nach einem Neustart) und ohne genannten Server.
            fail(repo, OperationKind.FETCH, GitFailureKind.HOST_KEY_CHANGED, List.of());
            awaitBanner(root);

            header(root).findViewById(R.id.failure_action).performClick();

            Snackbars.await(fragment, fragment.getString(R.string.hostkey_gone));
            Screens.await(() -> runs.get() == 2);
        });
    }

    @Test
    public void aDismissedFailureStaysAwayAfterReloading() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            fail(repo, OperationKind.FETCH, GitFailureKind.AUTH, List.of());
            awaitBanner(root);
            assertEquals(fragment.getString(R.string.op_failure_auth), bannerText(root));
            assertEquals("Für diesen Grund gibt es keine Aktion", "", bannerAction(root));

            header(root).findViewById(R.id.failure_dismiss).performClick();
            Screens.await(() -> header(root).findViewById(R.id.failure).getVisibility() == View.GONE);
            new ViewModelProvider(fragment).get(RepoDetailViewModel.class).reload();
            awaitHeader(root);

            assertEquals(View.GONE, header(root).findViewById(R.id.failure).getVisibility());
        });
    }

    @Test
    public void aLaterSuccessClearsTheFailure() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            fail(repo, OperationKind.FETCH, GitFailureKind.NETWORK, List.of());
            awaitBanner(root);

            final CountDownLatch released = new CountDownLatch(1);
            released.countDown();
            screen.services.operations().enqueue(RepoScreen.blocking(repo, OperationKind.FETCH, 1f, released));

            Screens.await(() -> header(root).findViewById(R.id.failure).getVisibility() == View.GONE);
        });
    }

    @Test
    public void operationsOfOtherReposStayOutOfThisHeader() throws Exception {
        final File repo = screen.localRepo();
        final File other = folder.newFolder("anderes");

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);

            fail(other, OperationKind.FETCH, GitFailureKind.AUTH, List.of());
            screen.awaitEntry(OperationKind.FETCH, OperationState.FAILED);

            assertEquals(View.GONE, header(root).findViewById(R.id.failure).getVisibility());
            assertEquals(View.GONE, header(root).findViewById(R.id.operation).getVisibility());
        });
    }

    @Test
    public void aWaitingOperationAlreadyLocksTheActions() throws Exception {
        final File repo = screen.localRepo();
        final CountDownLatch release = new CountDownLatch(1);
        final File first = folder.newFolder("eins");
        final File second = folder.newFolder("zwei");

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            // Zwei laufen zugleich; der dritte Vorgang, der für dieses Repo, muss warten.
            for (final File busy : new File[] {first, second}) {
                screen.services.operations().enqueue(RepoScreen.blocking(busy, OperationKind.FETCH, 0.5f, release));
            }
            Screens.await(() -> screen.entries().stream()
                    .filter(entry -> entry.state() == OperationState.RUNNING).count() == 2);
            screen.services.operations().enqueue(RepoScreen.blocking(repo, OperationKind.FETCH, 0.5f, release));

            Screens.await(() -> screen.entries().size() == 3
                    && header(root).findViewById(R.id.operation).getVisibility() == View.VISIBLE);
            final OperationEntry waiting = screen.entries().get(2);
            assertEquals(OperationState.QUEUED, waiting.state());
            assertEquals(fragment.getString(R.string.repo_operation_running,
                            OperationTexts.kind(fragment.requireContext(), waiting.kind()),
                            OperationTexts.status(fragment.requireContext(), waiting)),
                    Taps.text(header(root), R.id.operation_text));
            assertFalse(header(root).findViewById(R.id.action_commit).isEnabled());

            release.countDown();
            awaitHeader(root);
        });
    }

    @Test
    public void aRunningOperationShowsItsProgressAndBlocksTheActions() throws Exception {
        final File repo = screen.localRepo();
        final CountDownLatch release = new CountDownLatch(1);

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            screen.services.operations().enqueue(RepoScreen.blocking(repo, OperationKind.FETCH, 0.42f, release));

            Screens.await(() -> header(root).findViewById(R.id.operation).getVisibility() == View.VISIBLE
                    && ((LinearProgressIndicator) header(root).findViewById(R.id.operation_progress)).getProgress() == 42);
            final OperationEntry running = screen.entries().get(0);
            assertEquals(fragment.getString(R.string.repo_operation_running,
                            OperationTexts.kind(fragment.requireContext(), running.kind()),
                            OperationTexts.status(fragment.requireContext(), running)),
                    Taps.text(header(root), R.id.operation_text));
            for (final int action : new int[] {R.id.action_update, R.id.action_commit, R.id.action_push, R.id.action_sync}) {
                assertFalse(header(root).findViewById(action).isEnabled());
            }
            assertFalse(header(root).findViewById(R.id.branch).isClickable());

            release.countDown();

            Screens.await(() -> header(root).findViewById(R.id.operation).getVisibility() == View.GONE);
            awaitHeader(root);
        });
    }

    @Test
    public void aRepoWithARunningOperationIsNotDeleted() throws Exception {
        final File repo = screen.clonedRepo();
        final CountDownLatch release = new CountDownLatch(1);

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            screen.services.operations().enqueue(
                    RepoScreen.blocking(repo, OperationKind.FETCH, de.lembergmax.gitmax.git.GitProgress.UNKNOWN, release));
            Screens.await(() -> header(root).findViewById(R.id.operation).getVisibility() == View.VISIBLE);
            assertTrue(((LinearProgressIndicator) header(root).findViewById(R.id.operation_progress)).isIndeterminate());

            RepoScreen.menu(root, R.id.action_delete_repo);
            final AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.repo_delete_title));
            ((android.widget.EditText) dialog.findViewById(R.id.name_input)).setText("projekt");
            Taps.confirm(dialog);

            Snackbars.await(fragment, fragment.getString(R.string.repo_delete_busy));
            assertTrue(new File(repo, "datei.txt").isFile());
            release.countDown();
        });
    }

    @Test
    public void afterARestartTheSameKindOfOperationIsStartedAgain() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            final RepoDetailViewModel viewModel = new ViewModelProvider(fragment).get(RepoDetailViewModel.class);

            // Einträge aus dem Verlauf kennt die Warteschlange nicht mehr; sie lassen sich nicht einfach wiederholen.
            for (final OperationKind kind : new OperationKind[] {
                    OperationKind.UPDATE, OperationKind.FETCH, OperationKind.PUSH, OperationKind.LFS}) {
                viewModel.retry(historic(repo, kind));

                Screens.await(() -> screen.entries().stream().anyMatch(entry -> entry.kind() == kind));
            }
            viewModel.retry(historic(repo, OperationKind.CLONE));
            Screens.await(() -> screen.entries().stream().allMatch(entry -> entry.state().isFinished()));

            assertEquals("Ein Klon wird von hier aus nicht neu begonnen", 4, screen.entries().size());
        });
    }

    private void assertLeadsToTheSshKeys(
            final GitFailureKind kind
    ) throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            awaitHeader(root);
            fail(repo, OperationKind.FETCH, kind, List.of());
            awaitBanner(root);
            assertEquals(fragment.getString(R.string.ssh_keys_title), bannerAction(root));

            header(root).findViewById(R.id.failure_action).performClick();

            assertEquals(R.id.sshKeysFragment, navigation.getCurrentDestination().getId());
        });
    }

    private void fail(
            final File repo,
            final OperationKind kind,
            final GitFailureKind failure,
            final List<String> paths
    ) {
        screen.services.operations().enqueue(RepoScreen.failing(repo, kind, failure, paths, runs));
    }

    /** Ein Klon, in dem dieselbe Datei hier und auf dem Server geändert wurde. */
    private File conflictingClone() throws Exception {
        final File repo = screen.clonedRepo();
        screen.pushFromElsewhere("datei.txt", "von dort\n");
        RepoScreen.write(repo, "datei.txt", "von hier\n");
        SyncRepos.commitAll(repo, "Hier");
        return repo;
    }

    private static OperationEntry historic(
            final File repo,
            final OperationKind kind
    ) {
        return new OperationEntry(9_000L + kind.ordinal(), kind, repo.getName(), repo.getAbsolutePath(), OperationState.FAILED,
                null, null, new OperationEntry.Failure(GitFailureKind.NETWORK, "Old failure", List.of()), 1L, 2L, 3L);
    }
}
