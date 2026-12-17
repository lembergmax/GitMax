package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.CreateBranchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.URIish;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.IOException;
import java.util.List;

/** Die Branch-Liste: was das Menü anbietet, was jede Aktion im Repo hinterlässt und was Abbrechen und Fehler tun. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class BranchListTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = AdvancedRepo.create(folder.newFolder("projekt"));
        AdvancedRepo.branch(repo, "feature", "feature.txt", "f\n", "Feature-Stand");
        ServiceLocator.from(app).identities().choose(repo, new CommitIdentity("Max", "max@example.invalid"));
    }

    @Test
    public void eachBranchOffersOnlyWhatFitsIt() throws Exception {
        connectOrigin("fern");

        open((fragment, root) -> {
            tap(root, "main");
            assertEquals(List.of(text(R.string.branches_rename)), Taps.menuLabels());

            tap(root, "feature");
            assertEquals(List.of(text(R.string.branches_checkout), text(R.string.branches_merge), text(R.string.branches_rebase),
                    text(R.string.branches_rename), text(R.string.branches_delete)), Taps.menuLabels());

            tap(root, "origin/fern");
            assertEquals(List.of(text(R.string.branches_checkout), text(R.string.branches_merge), text(R.string.branches_rebase),
                    text(R.string.branches_delete_remote)), Taps.menuLabels());
        });
    }

    @Test
    public void checkingOutMovesHeadToTheBranch() {
        open((fragment, root) -> {
            act(root, "feature", R.string.branches_checkout);

            Taps.awaitSnackbar(fragment, text(R.string.branches_checked_out));
            assertEquals("feature", current());
            assertEquals("f\n", AdvancedRepo.read(repo, "feature.txt"));
        });
    }

    @Test
    public void checkingOutARemoteBranchStartsALocalOneThatFollowsIt() throws Exception {
        connectOrigin("fern");

        open((fragment, root) -> {
            act(root, "origin/fern", R.string.branches_checkout);

            Taps.awaitSnackbar(fragment, text(R.string.branches_checked_out));
            assertEquals("fern", current());
            Screens.await(() -> subtitle(root, "fern").contains(app.getString(R.string.branches_follows, "origin/fern")));
        });
    }

    @Test
    public void aBranchSaysHowFarItIsAheadOfAndBehindTheServer() throws Exception {
        connectOrigin("fern");
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("fern").setStartPoint("origin/fern")
                    .setUpstreamMode(CreateBranchCommand.SetupUpstreamMode.TRACK).call();
        }
        AdvancedRepo.commit(repo, "fern.txt", "f\n", "Noch nicht gepusht");
        AdvancedRepo.checkout(repo, "main");

        open((fragment, root) -> {
            row(root, "fern");
            Screens.await(() -> subtitle(root, "fern").startsWith("↑1 ↓0"));
        });
    }

    @Test
    public void deletingAsksFirstAndCancellingKeepsTheBranch() throws Exception {
        try (Git git = Git.open(repo)) {
            git.branchCreate().setName("alt").call();
        }

        open((fragment, root) -> {
            act(root, "alt", R.string.branches_delete);
            assertEquals(app.getString(R.string.branches_delete_body, "alt"), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertTrue(AdvancedRepo.branchExists(repo, "alt"));

            act(root, "alt", R.string.branches_delete);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.branches_deleted));
            assertFalse(AdvancedRepo.branchExists(repo, "alt"));
        });
    }

    @Test
    public void anUnmergedBranchIsOnlyDeletedAfterASecondQuestion() {
        open((fragment, root) -> {
            act(root, "feature", R.string.branches_delete);
            Taps.confirm(Taps.dialog());

            Screens.await(() -> latestPositive().equals(text(R.string.branches_delete_anyway)));
            assertEquals(failure(GitFailureKind.NOT_MERGED), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertTrue(AdvancedRepo.branchExists(repo, "feature"));

            act(root, "feature", R.string.branches_delete);
            Taps.confirm(Taps.dialog());
            Screens.await(() -> latestPositive().equals(text(R.string.branches_delete_anyway)));
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.branches_deleted));
            assertFalse(AdvancedRepo.branchExists(repo, "feature"));
        });
    }

    @Test
    public void mergingAsksFirstFastForwardsAndSaysWhenNothingIsLeft() {
        open((fragment, root) -> {
            act(root, "feature", R.string.branches_merge);
            assertEquals(app.getString(R.string.branches_merge_body, "feature", "main"), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertFalse(new File(repo, "feature.txt").exists());

            act(root, "feature", R.string.branches_merge);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.branches_merged));
            assertEquals(AdvancedRepo.id(repo, "feature"), AdvancedRepo.id(repo, "main"));

            act(root, "feature", R.string.branches_merge);
            Taps.confirm(Taps.dialog());
            Taps.awaitSnackbar(fragment, text(R.string.branches_merge_nothing));
        });
    }

    @Test
    public void aMergeConflictLeadsToTheConflictScreen() throws Exception {
        divergeTheSameFile("andere");

        open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.advancedListFragment);
            act(root, "andere", R.string.branches_merge);
            Taps.confirm(Taps.dialog());

            Taps.snackbarAction(fragment, app.getResources().getQuantityString(R.plurals.op_failure_conflict_files, 1, 1));

            assertEquals(R.id.conflictsFragment, navigation.getCurrentDestination().getId());
            assertEquals(repo.getAbsolutePath(),
                    navigation.getCurrentBackStackEntry().getArguments().getString(ConflictsFragment.ARG_DIRECTORY));
            assertEquals(RepositoryState.MERGING, AdvancedRepo.state(repo));
        });
    }

    @Test
    public void aMergeIsRefusedWhileChangesAreNotCommitted() throws Exception {
        AdvancedRepo.commit(repo, "haupt.txt", "h\n", "Haupt");
        SyncRepos.write(repo, AdvancedRepo.FILE, "ungespeichert\n");
        final String head = AdvancedRepo.id(repo, "HEAD");

        open((fragment, root) -> {
            act(root, "feature", R.string.branches_merge);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, failure(GitFailureKind.DIRTY_TREE));
            assertEquals("ungespeichert\n", AdvancedRepo.read(repo, AdvancedRepo.FILE));
            assertEquals(head, AdvancedRepo.id(repo, "HEAD"));
            assertEquals(RepositoryState.SAFE, AdvancedRepo.state(repo));
        });
    }

    @Test
    public void rebasingAsksFirstAndPutsTheOwnCommitOnTop() throws Exception {
        AdvancedRepo.commit(repo, "haupt.txt", "h\n", "Haupt");

        open((fragment, root) -> {
            act(root, "feature", R.string.branches_rebase);
            assertEquals(app.getString(R.string.branches_rebase_body, "main", "feature"), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertEquals(List.of("Haupt", "Erster Stand"), log());

            act(root, "feature", R.string.branches_rebase);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.branches_rebased));
            assertEquals(List.of("Haupt", "Feature-Stand", "Erster Stand"), log());
        });
    }

    @Test
    public void renamingNeedsANameAndKeepsTheCommit() {
        final String tip = AdvancedRepo.id(repo, "feature");

        open((fragment, root) -> {
            act(root, "feature", R.string.branches_rename);
            final AlertDialog dialog = Taps.dialog();
            assertEquals("feature", Taps.fields(dialog).get(0).getText().toString());

            Taps.fields(dialog).get(0).setText("  ");
            Taps.confirm(dialog);
            assertTrue(dialog.isShowing());
            assertNotNull(error(dialog, 0));

            Taps.fields(dialog).get(0).setText("neu");
            Taps.confirm(dialog);

            Taps.awaitSnackbar(fragment, text(R.string.branches_renamed));
            assertFalse(AdvancedRepo.branchExists(repo, "feature"));
            assertEquals(tip, AdvancedRepo.id(repo, "neu"));
        });
    }

    @Test
    public void theAddButtonCreatesABranchAtTheChosenStart() {
        open((fragment, root) -> {
            final Toolbar toolbar = root.findViewById(R.id.toolbar);
            toolbar.getMenu().performIdentifierAction(R.id.action_create, 0);
            AlertDialog dialog = Taps.dialog();
            assertTrue(Taps.switches(dialog).get(0).isChecked());

            Taps.confirm(dialog);
            assertTrue(dialog.isShowing());
            assertNotNull(error(dialog, 0));

            Taps.fields(dialog).get(0).setText("neu");
            Taps.fields(dialog).get(1).setText("feature");
            Taps.switches(dialog).get(0).setChecked(false);
            Taps.confirm(dialog);

            row(root, "neu");
            assertEquals(AdvancedRepo.id(repo, "feature"), AdvancedRepo.id(repo, "neu"));
            assertEquals("main", current());

            toolbar.getMenu().performIdentifierAction(R.id.action_create, 0);
            dialog = Taps.dialog();
            Taps.fields(dialog).get(0).setText("weiter");
            Taps.confirm(dialog);

            Screens.await(() -> current().equals("weiter"));
            assertEquals(AdvancedRepo.id(repo, "main"), AdvancedRepo.id(repo, "weiter"));
        });
    }

    @Test
    public void anInvalidNameIsReportedAndNothingIsCreated() {
        open((fragment, root) -> {
            final Toolbar toolbar = root.findViewById(R.id.toolbar);
            toolbar.getMenu().performIdentifierAction(R.id.action_create, 0);
            Taps.fields(Taps.dialog()).get(0).setText("mit leerzeichen");
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, failure(GitFailureKind.INVALID_NAME));
            assertFalse(AdvancedRepo.branchExists(repo, "mit leerzeichen"));
        });
    }

    @Test
    public void deletingOnTheServerAsksFirstAndRunsAsAnOperation() throws Exception {
        final File server = connectOrigin("fern");

        open((fragment, root) -> {
            act(root, "origin/fern", R.string.branches_delete_remote);
            assertEquals(app.getString(R.string.branches_delete_remote_body, "origin/fern"), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertTrue(AdvancedRepo.exists(server, "refs/heads/fern"));
            assertTrue(ServiceLocator.from(app).operations().entries().getValue().isEmpty());

            act(root, "origin/fern", R.string.branches_delete_remote);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.branches_delete_remote_started));
            Screens.await(() -> !AdvancedRepo.exists(server, "refs/heads/fern")
                    && !ServiceLocator.from(app).operations().hasActive(repo));
            assertTrue(AdvancedRepo.exists(server, "refs/heads/main"));
        });
    }

    @Test
    public void aFolderWithoutARepoIsReported() throws Exception {
        repo = folder.newFolder("ohne-git");

        Screens.launch(AdvancedListFragment.class, arguments()).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);
            assertEquals(text(R.string.branches_empty_title), Taps.text(root, R.id.empty_title));
            Screens.await(() -> fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text) != null);
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    /** Startet die Liste und wartet, bis die eigenen Branches da sind. */
    private void open(
            final Taps.Screen test
    ) {
        Screens.launch(AdvancedListFragment.class, arguments()).onFragment(fragment -> {
            final View root = fragment.requireView();
            row(root, "main");
            Taps.run(test, fragment, root);
        });
    }

    private Bundle arguments() {
        final Bundle arguments = new Bundle();
        arguments.putString(AdvancedListFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(AdvancedListFragment.ARG_KIND, ListSources.BRANCHES);
        return arguments;
    }

    /** Ein Bare-Repo als {@code origin}, das {@code main} und den zusätzlichen Branch kennt, samt Abruf. */
    private File connectOrigin(
            final String remoteBranch
    ) throws Exception {
        final File server = folder.newFolder("server.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(server).call().close();
        try (Git git = Git.open(repo)) {
            git.remoteAdd().setName("origin").setUri(new URIish(server.getAbsolutePath())).call();
            git.push().setRemote("origin")
                    .setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main"),
                            new RefSpec("refs/heads/main:refs/heads/" + remoteBranch))
                    .call();
            git.fetch().setRemote("origin").call();
        }
        return server;
    }

    /** Legt {@code name} und {@code main} mit verschiedenen Änderungen derselben Datei an. */
    private void divergeTheSameFile(
            final String name
    ) throws Exception {
        AdvancedRepo.branch(repo, name, AdvancedRepo.FILE, "von drüben\n", "Drüben");
        AdvancedRepo.commit(repo, AdvancedRepo.FILE, "von hier\n", "Hier");
    }

    private static View row(
            final View root,
            final String name
    ) {
        Screens.await(() -> Taps.item(root, R.id.list, R.id.title, name) != null);
        return Taps.item(root, R.id.list, R.id.title, name);
    }

    private static void tap(
            final View root,
            final String name
    ) {
        row(root, name).findViewById(R.id.row).performClick();
    }

    private void act(
            final View root,
            final String name,
            final int action
    ) {
        tap(root, name);
        Taps.choose(text(action));
    }

    private static String subtitle(
            final View root,
            final String name
    ) {
        final View row = Taps.item(root, R.id.list, R.id.title, name);
        return row == null ? "" : Taps.text(row, R.id.subtitle);
    }

    private static String error(
            final AlertDialog dialog,
            final int field
    ) {
        final View input = Taps.fields(dialog).get(field);
        final TextInputLayout layout = (TextInputLayout) input.getParent().getParent();
        return layout.getError() == null ? null : layout.getError().toString();
    }

    private static String latestPositive() {
        final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        return dialog != null && dialog.isShowing()
                ? dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString() : "";
    }

    private String current() {
        try {
            return AdvancedRepo.currentBranch(repo);
        } catch (final IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private List<String> log() {
        try {
            return AdvancedRepo.log(repo);
        } catch (final Exception unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private String text(
            final int id
    ) {
        return app.getString(id);
    }

    private String failure(
            final GitFailureKind kind
    ) {
        return OperationTexts.failure(app, new OperationEntry.Failure(kind, "", List.of()));
    }
}
