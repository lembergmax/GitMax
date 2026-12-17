package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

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

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.revwalk.RevWalk;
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
import java.util.Set;

/** Ein Commit im Detail: was er zeigt und was Auschecken, Übernehmen, Rückgängigmachen und Zurücksetzen im Repo hinterlassen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class CommitDetailActionsTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;
    private String first;
    private String second;

    @Before
    public void setUp() throws Exception {
        repo = AdvancedRepo.create(folder.newFolder("projekt"));
        first = AdvancedRepo.id(repo, "HEAD");
        AdvancedRepo.commit(repo, AdvancedRepo.FILE, "zwei\n", "Zweiter Stand");
        second = AdvancedRepo.id(repo, "HEAD");
        ServiceLocator.from(app).identities().choose(repo, new CommitIdentity("Max", "max@example.invalid"));
    }

    @Test
    public void theCommitShowsItsMessageAndFilesAndOpensTheirDiff() throws Exception {
        final File folderInRepo = new File(repo, "ordner");
        assertTrue(folderInRepo.mkdirs());
        SyncRepos.write(repo, "weg.txt", "a\nb\nc\nd\ne\nf\ng\n");
        SyncRepos.write(repo, "alt.txt", "1\n2\n3\n4\n5\n6\n7\n8\n9\n");
        SyncRepos.commitAll(repo, "Dateien");
        try (Git git = Git.open(repo)) {
            SyncRepos.write(repo, "ordner/neu.txt", "x\ny\n");
            SyncRepos.write(repo, "bild.bin", "a\0b");
            assertTrue(new File(repo, "alt.txt").renameTo(new File(repo, "umbenannt.txt")));
            git.add().addFilepattern("ordner/neu.txt").addFilepattern("bild.bin").addFilepattern("umbenannt.txt").call();
            git.rm().addFilepattern("weg.txt").addFilepattern("alt.txt").call();
            git.commit().setMessage("Aufräumen\n\nMit langer Beschreibung.").setSign(false)
                    .setAuthor("Ada", "ada@example.invalid").setCommitter("Ada", "ada@example.invalid").call();
        }
        final String head = AdvancedRepo.id(repo, "HEAD");

        open(head, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.commitDetailFragment);
            final View header = Taps.items(root, R.id.list).get(0);
            assertEquals("Aufräumen", Taps.text(header, R.id.subject));
            assertEquals("Mit langer Beschreibung.", Taps.text(header, R.id.body));
            assertTrue(Taps.text(header, R.id.author).contains("Ada"));
            assertTrue(Taps.text(header, R.id.commit_id).startsWith(head));
            assertEquals(app.getString(R.string.commit_signature_none), Taps.text(header, R.id.signature));
            assertEquals(app.getResources().getQuantityString(R.plurals.commit_files_title, 4, 4),
                    Taps.text(header, R.id.files_title));

            assertEquals(app.getString(R.string.commit_file_binary), Taps.text(file(root, "bild.bin"), R.id.counts));
            assertEquals("+2 −0", Taps.text(file(root, "neu.txt"), R.id.counts));
            assertEquals("ordner", Taps.text(file(root, "neu.txt"), R.id.folder));
            assertEquals("+0 −7", Taps.text(file(root, "weg.txt"), R.id.counts));
            assertEquals(View.GONE, file(root, "weg.txt").findViewById(R.id.folder).getVisibility());

            file(root, "neu.txt").performClick();

            assertEquals(R.id.diffFragment, navigation.getCurrentDestination().getId());
            final Bundle arguments = navigation.getCurrentBackStackEntry().getArguments();
            assertEquals(repo.getAbsolutePath(), arguments.getString(DiffFragment.ARG_DIRECTORY));
            assertEquals(DiffViewModel.Mode.COMMIT.name(), arguments.getString(DiffFragment.ARG_MODE));
            assertEquals(head, arguments.getString(DiffFragment.ARG_COMMIT));
            assertEquals("ordner/neu.txt", arguments.getString(DiffFragment.ARG_PATH));
        });
    }

    @Test
    public void aLaterCommitNamesItsParent() {
        open(second, (fragment, root) -> {
            final View header = Taps.items(root, R.id.list).get(0);
            assertTrue(Taps.text(header, R.id.commit_id).contains(app.getString(R.string.commit_parents, first.substring(0, 7))));
            assertEquals(View.GONE, header.findViewById(R.id.body).getVisibility());
        });
    }

    @Test
    public void theHashIsCopiedToTheClipboard() {
        open(first, (fragment, root) -> {
            menu(root, R.id.action_copy_hash);

            Taps.awaitSnackbar(fragment, text(R.string.commit_hash_copied));
            assertEquals(first, app.getSystemService(ClipboardManager.class).getPrimaryClip().getItemAt(0).getText().toString());
        });
    }

    @Test
    public void checkingOutAsksFirstAndDetachesHead() {
        open(first, (fragment, root) -> {
            menu(root, R.id.action_checkout);
            assertEquals(text(R.string.commit_checkout_body), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertEquals("zwei\n", read());

            menu(root, R.id.action_checkout);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.commit_checked_out));
            assertEquals("eins\n", read());
            assertEquals(first, AdvancedRepo.id(repo, "HEAD"));
            assertEquals(second, AdvancedRepo.id(repo, "main"));
        });
    }

    @Test
    public void aBranchCanStartAtTheCommitWithoutSwitchingToIt() {
        open(first, (fragment, root) -> {
            menu(root, R.id.action_branch_here);
            final AlertDialog dialog = Taps.dialog();
            Taps.fields(dialog).get(0).setText(" von-hier ");
            Taps.switches(dialog).get(0).setChecked(false);
            Taps.confirm(dialog);

            Taps.awaitSnackbar(fragment, text(R.string.commit_branch_created));
            assertEquals(first, AdvancedRepo.id(repo, "von-hier"));
            assertEquals(second, AdvancedRepo.id(repo, "HEAD"));
        });
    }

    @Test
    public void aTagCanBeSetOnTheCommitWithAMessage() {
        open(first, (fragment, root) -> {
            menu(root, R.id.action_tag_here);
            final AlertDialog dialog = Taps.dialog();
            Taps.fields(dialog).get(0).setText("v0");
            Taps.fields(dialog).get(1).setText("  Die erste  ");
            Taps.confirm(dialog);

            Taps.awaitSnackbar(fragment, text(R.string.commit_tag_created));
            assertEquals(first, AdvancedRepo.id(repo, "v0^{commit}"));
            assertEquals("Die erste", tagMessage("v0"));
        });
    }

    @Test
    public void aTagThatExistsIsNotReplaced() throws Exception {
        try (Git git = Git.open(repo)) {
            git.tag().setName("v0").setAnnotated(false).setSigned(false).call();
        }

        open(first, (fragment, root) -> {
            menu(root, R.id.action_tag_here);
            Taps.fields(Taps.dialog()).get(0).setText("v0");
            Taps.confirm(Taps.dialog());

            Screens.await(() -> fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text) != null);
            assertEquals(second, AdvancedRepo.id(repo, "v0^{commit}"));
        });
    }

    @Test
    public void cherryPickingAsksFirstAndCopiesTheCommit() throws Exception {
        AdvancedRepo.branch(repo, "seite", "seite.txt", "s\n", "Von der Seite");
        final String picked = AdvancedRepo.id(repo, "seite");

        open(picked, (fragment, root) -> {
            menu(root, R.id.action_cherry_pick);
            assertEquals(text(R.string.commit_cherry_pick_body), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertFalse(new File(repo, "seite.txt").exists());

            menu(root, R.id.action_cherry_pick);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.commit_cherry_picked));
            assertEquals("s\n", AdvancedRepo.read(repo, "seite.txt"));
            assertEquals(List.of("Von der Seite", "Zweiter Stand", "Erster Stand"), log());
        });
    }

    @Test
    public void aCherryPickConflictLeadsToTheConflictScreen() throws Exception {
        AdvancedRepo.branch(repo, "seite", AdvancedRepo.FILE, "Seite\n", "Von der Seite");
        final String picked = AdvancedRepo.id(repo, "seite");
        AdvancedRepo.commit(repo, AdvancedRepo.FILE, "drei\n", "Dritter Stand");

        open(picked, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.commitDetailFragment);
            menu(root, R.id.action_cherry_pick);
            Taps.confirm(Taps.dialog());

            Taps.snackbarAction(fragment, app.getResources().getQuantityString(R.plurals.op_failure_conflict_files, 1, 1));

            assertEquals(R.id.conflictsFragment, navigation.getCurrentDestination().getId());
            assertEquals(repo.getAbsolutePath(),
                    navigation.getCurrentBackStackEntry().getArguments().getString(ConflictsFragment.ARG_DIRECTORY));
            assertEquals(RepositoryState.CHERRY_PICKING, AdvancedRepo.state(repo));
        });
    }

    @Test
    public void cherryPickingIsRefusedWhileChangesAreNotCommitted() throws Exception {
        AdvancedRepo.branch(repo, "seite", "seite.txt", "s\n", "Von der Seite");
        final String picked = AdvancedRepo.id(repo, "seite");
        SyncRepos.write(repo, AdvancedRepo.FILE, "ungespeichert\n");

        open(picked, (fragment, root) -> {
            menu(root, R.id.action_cherry_pick);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, failure(GitFailureKind.DIRTY_TREE));
            assertEquals("ungespeichert\n", read());
            assertFalse(new File(repo, "seite.txt").exists());
        });
    }

    @Test
    public void revertingAsksFirstAndAddsACommitThatUndoesIt() {
        open(second, (fragment, root) -> {
            menu(root, R.id.action_revert);
            assertEquals(text(R.string.commit_revert_body), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertEquals("zwei\n", read());

            menu(root, R.id.action_revert);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.commit_reverted));
            assertEquals("eins\n", read());
            assertEquals(3, log().size());
        });
    }

    @Test
    public void aSoftResetMovesTheBranchAndKeepsTheChangesStaged() {
        open(first, (fragment, root) -> {
            menu(root, R.id.action_reset);
            assertEquals(app.getString(R.string.commit_reset_title, first.substring(0, 7)), Taps.title(Taps.dialog()));
            Taps.pick(Taps.dialog(), 0);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.commit_reset_done));
            assertEquals(first, AdvancedRepo.id(repo, "main"));
            assertEquals("zwei\n", read());
            assertTrue(staged().contains(AdvancedRepo.FILE));
        });
    }

    @Test
    public void theMixedResetIsTheDefaultAndUnstagesTheChanges() {
        open(first, (fragment, root) -> {
            menu(root, R.id.action_reset);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.commit_reset_done));
            assertEquals(first, AdvancedRepo.id(repo, "main"));
            assertEquals("zwei\n", read());
            assertFalse(staged().contains(AdvancedRepo.FILE));
        });
    }

    @Test
    public void aHardResetNeedsASecondConfirmationAndCancellingKeepsEverything() {
        open(first, (fragment, root) -> {
            menu(root, R.id.action_reset);
            Taps.cancel(Taps.dialog());

            menu(root, R.id.action_reset);
            Taps.pick(Taps.dialog(), 2);
            Taps.confirm(Taps.dialog());
            final AlertDialog second = Taps.awaitDialog(text(R.string.commit_reset_hard_title));
            assertEquals(text(R.string.commit_reset_hard_body), Taps.message(second));
            Taps.cancel(second);
            assertEquals("zwei\n", read());
            assertEquals(this.second, AdvancedRepo.id(repo, "main"));

            menu(root, R.id.action_reset);
            Taps.pick(Taps.dialog(), 2);
            Taps.confirm(Taps.dialog());
            Taps.confirm(Taps.awaitDialog(text(R.string.commit_reset_hard_title)));

            Taps.awaitSnackbar(fragment, text(R.string.commit_reset_done));
            assertEquals(first, AdvancedRepo.id(repo, "main"));
            assertEquals("eins\n", read());
        });
    }

    @Test
    public void aCommitThatDoesNotExistIsReported() {
        final Bundle arguments = arguments("0123456789012345678901234567890123456789");

        Screens.launch(CommitDetailFragment.class, arguments).onFragment(fragment -> {
            Taps.awaitSnackbar(fragment, failure(GitFailureKind.NOT_FOUND));
            assertEquals(View.INVISIBLE, fragment.requireView().findViewById(R.id.progress).getVisibility());
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    private void open(
            final String commit,
            final Taps.Screen test
    ) {
        Screens.launch(CommitDetailFragment.class, arguments(commit)).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> !Taps.items(root, R.id.list).isEmpty());
            Taps.run(test, fragment, root);
        });
    }

    private Bundle arguments(
            final String commit
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(CommitDetailFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(CommitDetailFragment.ARG_COMMIT, commit);
        return arguments;
    }

    private static void menu(
            final View root,
            final int action
    ) {
        ((Toolbar) root.findViewById(R.id.toolbar)).getMenu().performIdentifierAction(action, 0);
    }

    private static View file(
            final View root,
            final String name
    ) {
        return Taps.item(root, R.id.list, R.id.name, name);
    }

    private String read() {
        return AdvancedRepo.read(repo, AdvancedRepo.FILE);
    }

    private List<String> log() {
        try {
            return AdvancedRepo.log(repo);
        } catch (final Exception unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private Set<String> staged() {
        try (Git git = Git.open(repo)) {
            return git.status().call().getChanged();
        } catch (final Exception unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private String tagMessage(
            final String name
    ) {
        try (Git git = Git.open(repo);
             RevWalk walk = new RevWalk(git.getRepository())) {
            return walk.parseTag(git.getRepository().resolve("refs/tags/" + name)).getFullMessage().strip();
        } catch (final IOException unreadable) {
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
