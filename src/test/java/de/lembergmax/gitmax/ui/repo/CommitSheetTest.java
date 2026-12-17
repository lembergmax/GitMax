package de.lembergmax.gitmax.ui.repo;

import static de.lembergmax.gitmax.ui.repo.RepoScreen.awaitHeader;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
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
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Das Commit-Sheet: was es verlangt, was danach im Repo steht und wann es auf den Server geht. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class CommitSheetTest {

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
    public void withoutAMessageNothingIsCommitted() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");
        final String before = SyncRepos.head(repo);

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            assertEquals(fragment.getString(R.string.commit_identity, "Max", "max@example.invalid"),
                    Taps.text(sheet, R.id.identity));
            assertEquals(View.GONE, sheet.findViewById(R.id.lfs_note).getVisibility());
            message(sheet, "   ");

            sheet.findViewById(R.id.confirm).performClick();

            assertEquals(fragment.getString(R.string.commit_message_error), error(sheet));
            assertEquals(before, SyncRepos.head(repo));
        });
    }

    @Test
    public void withNothingStagedAllChangesAreOfferedAndCommittedIncludingDeletions() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "weg.txt", "x\n");
        SyncRepos.commitAll(repo, "Mit zweiter Datei");
        RepoScreen.write(repo, "datei.txt", "geändert\n");
        RepoScreen.write(repo, "neu.txt", "neu\n");
        Files.delete(new File(repo, "weg.txt").toPath());

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            final CompoundButton stageAll = sheet.findViewById(R.id.option_stage_all);
            assertEquals(View.VISIBLE, stageAll.getVisibility());
            assertTrue(stageAll.isChecked());
            assertEquals(View.VISIBLE, sheet.findViewById(R.id.stage_all_hint).getVisibility());
            assertEquals(View.GONE, sheet.findViewById(R.id.summary).getVisibility());
            message(sheet, "Alles auf einmal");

            sheet.findViewById(R.id.confirm).performClick();

            Screens.await(() -> sheet(fragment) == null);
            final String id = head(repo).getName();
            Snackbars.awaitStartingWith(fragment, fragment.getString(R.string.commit_done, id.substring(0, 7)));
            assertEquals("Alles auf einmal", SyncRepos.lastMessage(repo));
            assertTrue(isClean(repo));
            assertFalse(screen.entries().stream().anyMatch(entry -> entry.kind() == OperationKind.PUSH));
        });
    }

    @Test
    public void aNewSheetIsNotClosedByTheResultOfTheLastCommit() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "eins\n");

        screen.open(repo, (fragment, root) -> {
            View sheet = openSheet(fragment, root);
            message(sheet, "Eins");
            sheet.findViewById(R.id.confirm).performClick();
            Screens.await(() -> sheet(fragment) == null);
            RepoScreen.write(repo, "datei.txt", "zwei\n");

            sheet = openSheet(fragment, root);
            ShadowLooper.idleMainLooper();

            assertNotNull(sheet(fragment));
            assertEquals("", ((EditText) sheet.findViewById(R.id.message)).getText().toString());
            assertEquals("Eins", SyncRepos.lastMessage(repo));
        });
    }

    @Test
    public void uncheckingStageAllLeavesNothingToCommit() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");
        final String before = SyncRepos.head(repo);

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            ((CompoundButton) sheet.findViewById(R.id.option_stage_all)).setChecked(false);
            message(sheet, "Nichts");

            sheet.findViewById(R.id.confirm).performClick();

            assertEquals(fragment.getString(R.string.commit_nothing), error(sheet));
            assertEquals(before, SyncRepos.head(repo));
        });
    }

    @Test
    public void onlyTheStagedFilesAreCommitted() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");
        RepoScreen.write(repo, "vorgemerkt.txt", "v\n");
        stage(repo, "vorgemerkt.txt");

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            assertEquals(View.GONE, sheet.findViewById(R.id.option_stage_all).getVisibility());
            assertEquals(fragment.getResources().getQuantityString(R.plurals.commit_staged_count, 1, 1),
                    Taps.text(sheet, R.id.summary));
            message(sheet, "Nur das Vorgemerkte");

            sheet.findViewById(R.id.confirm).performClick();

            Screens.await(() -> sheet(fragment) == null);
            assertEquals("Nur das Vorgemerkte", SyncRepos.lastMessage(repo));
            try (Git git = Git.open(repo)) {
                assertEquals(java.util.Set.of("datei.txt"), git.status().call().getModified());
            }
        });
    }

    @Test
    public void commitAndPushAlsoUpdatesTheServer() throws Exception {
        final File repo = screen.clonedRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            message(sheet, "Und hoch damit");

            sheet.findViewById(R.id.confirm_push).performClick();

            screen.awaitEntry(OperationKind.PUSH, OperationState.SUCCEEDED);
            assertEquals(SyncRepos.head(repo), SyncRepos.head(screen.server()));
            assertEquals("Und hoch damit", SyncRepos.lastMessage(screen.server()));
        });
    }

    @Test
    public void openConflictsBlockTheCommit() throws Exception {
        final File repo = screen.localRepo();
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("feature").call();
        }
        RepoScreen.write(repo, "datei.txt", "dort\n");
        SyncRepos.commitAll(repo, "Dort");
        try (Git git = Git.open(repo)) {
            git.checkout().setName("main").call();
        }
        RepoScreen.write(repo, "datei.txt", "hier\n");
        SyncRepos.commitAll(repo, "Hier");
        try (Git git = Git.open(repo)) {
            git.merge().include(git.getRepository().exactRef("refs/heads/feature")).call();
        }
        final String before = SyncRepos.head(repo);

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            message(sheet, "Zu früh");

            sheet.findViewById(R.id.confirm).performClick();

            assertEquals(fragment.getString(R.string.commit_conflicts), error(sheet));
            assertEquals(before, SyncRepos.head(repo));
        });
    }

    @Test
    public void aFailingCommitIsExplainedAndCanBeTriedAgain() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");
        final String before = SyncRepos.head(repo);

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            message(sheet, "Gesperrt");
            // Eine andere Git-App arbeitet gerade am Repo.
            RepoScreen.write(repo, ".git/index.lock", "");

            sheet.findViewById(R.id.confirm).performClick();

            final String locked = OperationTexts.failure(fragment.requireContext(),
                    new OperationEntry.Failure(GitFailureKind.LOCKED, "", List.of()));
            Screens.await(() -> locked.equals(error(sheet)));
            Screens.await(() -> sheet.findViewById(R.id.confirm).isEnabled());
            assertTrue(sheet.findViewById(R.id.message).isEnabled());
            assertEquals(before, SyncRepos.head(repo));

            Files.delete(new File(repo, ".git/index.lock").toPath());
            sheet.findViewById(R.id.confirm).performClick();

            Screens.await(() -> sheet(fragment) == null);
            assertEquals("Gesperrt", SyncRepos.lastMessage(repo));
        });
    }

    @Test
    public void amendingReplacesTheLastCommitAndWarnsOnlyAfterItWasPushed() throws Exception {
        final File repo = screen.clonedRepo();
        final int commits = commits(repo).size();
        final String onServer = SyncRepos.head(screen.server());

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            final CompoundButton amend = sheet.findViewById(R.id.option_amend);
            assertEquals(View.GONE, sheet.findViewById(R.id.amend_hint).getVisibility());

            amend.setChecked(true);
            assertEquals("Der Commit ist schon gepusht", View.VISIBLE, sheet.findViewById(R.id.amend_hint).getVisibility());
            amend.setChecked(false);
            assertEquals(View.GONE, sheet.findViewById(R.id.amend_hint).getVisibility());
            amend.setChecked(true);
            message(sheet, "Neuer Titel");
            sheet.findViewById(R.id.confirm).performClick();

            Screens.await(() -> sheet(fragment) == null);
            assertEquals("Neuer Titel", SyncRepos.lastMessage(repo));
            assertEquals(commits, commits(repo).size());
            assertEquals("Ändern allein pusht nicht", onServer, SyncRepos.head(screen.server()));
        });
    }

    @Test
    public void amendingAnUnpushedCommitNeedsNoWarning() throws Exception {
        final File repo = screen.clonedRepo();
        RepoScreen.write(repo, "hier.txt", "h\n");
        SyncRepos.commitAll(repo, "Noch nicht oben");

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);

            ((CompoundButton) sheet.findViewById(R.id.option_amend)).setChecked(true);

            assertEquals(View.GONE, sheet.findViewById(R.id.amend_hint).getVisibility());
        });
    }

    @Test
    public void withoutAnIdentityItIsAskedForRememberedAndUsed() throws Exception {
        final File repo = folder.newFolder("ohne");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            RepoScreen.write(repo, "datei.txt", "x\n");
            SyncRepos.commitAll(repo, "Start");
        }
        RepoScreen.write(repo, "datei.txt", "geändert\n");

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            assertEquals(fragment.getString(R.string.commit_identity_missing), Taps.text(sheet, R.id.identity));
            assertEquals(fragment.getString(R.string.commit_identity_set), Taps.text(sheet, R.id.identity_change));
            message(sheet, "Mit neuer Identität");

            sheet.findViewById(R.id.confirm).performClick();

            final AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.identity_dialog_title));
            field(dialog, R.id.name_input).setText("  ");
            field(dialog, R.id.email_input).setText("keine-adresse");
            Taps.confirm(dialog);
            assertTrue("Mit unbrauchbaren Angaben bleibt der Dialog offen", dialog.isShowing());
            assertEquals(fragment.getString(R.string.account_detail_error_name),
                    String.valueOf(((TextInputLayout) dialog.findViewById(R.id.name_layout)).getError()));
            assertEquals(fragment.getString(R.string.account_detail_error_email),
                    String.valueOf(((TextInputLayout) dialog.findViewById(R.id.email_layout)).getError()));

            field(dialog, R.id.name_input).setText("Erika");
            field(dialog, R.id.email_input).setText("erika@example.invalid");
            Taps.confirm(dialog);

            Screens.await(() -> sheet(fragment) == null);
            final RevCommit commit = head(repo);
            assertEquals("Mit neuer Identität", commit.getFullMessage());
            assertEquals("Erika", commit.getAuthorIdent().getName());
            assertEquals("erika@example.invalid", commit.getAuthorIdent().getEmailAddress());
            assertEquals(new CommitIdentity("Erika", "erika@example.invalid"),
                    screen.services.identities().resolve(repo).orElseThrow());
        });
    }

    @Test
    public void theIdentityCanBeChangedBeforeCommitting() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            sheet.findViewById(R.id.identity_change).performClick();
            final AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.identity_dialog_title));
            assertEquals("Max", field(dialog, R.id.name_input).getText().toString());
            assertEquals("max@example.invalid", field(dialog, R.id.email_input).getText().toString());

            field(dialog, R.id.name_input).setText("Anderer Name");
            Taps.confirm(dialog);

            assertEquals(fragment.getString(R.string.commit_identity, "Anderer Name", "max@example.invalid"),
                    Taps.text(sheet, R.id.identity));
            assertEquals("Anderer Name", screen.services.identities().resolve(repo).orElseThrow().name());
        });
    }

    @Test
    public void aRepoWithLfsSaysSo() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, ".gitattributes", "*.bin filter=lfs diff=lfs merge=lfs -text\n");

        screen.open(repo, (fragment, root) -> {
            final View sheet = openSheet(fragment, root);

            assertEquals(View.VISIBLE, sheet.findViewById(R.id.lfs_note).getVisibility());
        });
    }

    @Test
    public void savingAndCommittingFromTheEditorCommitsOnlyThatFile() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "gespeichert\n");
        RepoScreen.write(repo, "unbeteiligt.txt", "u\n");

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            final Bundle result = new Bundle();
            result.putString(RepoDetailFragment.REQUEST_COMMIT_PATH, "datei.txt");

            fragment.getParentFragmentManager().setFragmentResult(RepoDetailFragment.REQUEST_COMMIT_KEY, result);

            final View sheet = awaitSheet(fragment);
            Screens.await(() -> sheet.findViewById(R.id.summary).getVisibility() == View.VISIBLE);
            assertEquals("Das Sheet bietet nie „alle vormerken“ an",
                    View.GONE, sheet.findViewById(R.id.option_stage_all).getVisibility());
            message(sheet, "Nur diese Datei");
            sheet.findViewById(R.id.confirm).performClick();

            Screens.await(() -> sheet(fragment) == null);
            assertEquals("Nur diese Datei", SyncRepos.lastMessage(repo));
            try (Git git = Git.open(repo)) {
                assertEquals(java.util.Set.of("unbeteiligt.txt"), git.status().call().getUntracked());
            }
        });
    }

    @Test
    public void aCommitRequestWithoutAFileOpensTheOrdinarySheet() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);

            fragment.getParentFragmentManager().setFragmentResult(RepoDetailFragment.REQUEST_COMMIT_KEY, new Bundle());

            final View sheet = awaitSheet(fragment);
            Screens.await(() -> sheet.findViewById(R.id.option_stage_all).getVisibility() == View.VISIBLE);
        });
    }

    /* Hilfen --------------------------------------------------------------------------------------- */

    private static View openSheet(
            final Fragment fragment,
            final View root
    ) {
        awaitHeader(root).findViewById(R.id.action_commit).performClick();
        return awaitSheet(fragment);
    }

    /** Das Sheet, sobald es den geladenen Stand zeigt und Committen möglich ist. */
    private static View awaitSheet(
            final Fragment fragment
    ) {
        Screens.await(() -> sheet(fragment) != null && sheet(fragment).findViewById(R.id.confirm).isEnabled());
        return sheet(fragment);
    }

    private static View sheet(
            final Fragment fragment
    ) {
        final Fragment found = fragment.getChildFragmentManager().findFragmentByTag("CommitSheet");
        return found instanceof DialogFragment ? found.getView() : null;
    }

    private static void message(
            final View sheet,
            final String text
    ) {
        ((EditText) sheet.findViewById(R.id.message)).setText(text);
    }

    private static String error(
            final View sheet
    ) {
        final CharSequence error = ((TextInputLayout) sheet.findViewById(R.id.message_layout)).getError();
        return error == null ? "" : error.toString();
    }

    private static EditText field(
            final AlertDialog dialog,
            final int id
    ) {
        return dialog.findViewById(id);
    }

    private static void stage(
            final File repo,
            final String path
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern(path).call();
        }
    }

    private static boolean isClean(
            final File repo
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            return git.status().call().isClean();
        }
    }

    private static RevCommit head(
            final File repo
    ) throws Exception {
        return commits(repo).get(0);
    }

    private static List<RevCommit> commits(
            final File repo
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            final List<RevCommit> commits = new ArrayList<>();
            git.log().call().forEach(commits::add);
            return commits;
        }
    }

}
