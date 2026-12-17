package de.lembergmax.gitmax.ui.repo;

import static de.lembergmax.gitmax.ui.repo.RepoScreen.awaitHeader;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.header;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.menu;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.offers;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationState;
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
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Was im Repo-Detail Arbeit verwerfen oder auf den Server wirken kann: Pushen und erzwungenes Pushen, Löschen vom Gerät,
 * Verwerfen mit Rückgängig und die Rückfragen davor.
 */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class RepoDetailActionsTest {

    /** Mehr, als sich beim Verwerfen sichern lässt (16 MiB je Datei). */
    private static final long TOO_LARGE_TO_SAVE = 17L * 1024 * 1024;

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

    /* Pushen --------------------------------------------------------------------------------------- */

    @Test
    public void withNothingNewThePushOnlySaysSo() throws Exception {
        final File repo = screen.clonedRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root).findViewById(R.id.action_push).performClick();

            Snackbars.await(fragment, fragment.getString(R.string.repo_nothing_to_push));
            assertTrue(screen.entries().isEmpty());
        });
    }

    @Test
    public void thePushSendsTheLocalCommitToTheServer() throws Exception {
        final File repo = screen.clonedRepo();
        RepoScreen.write(repo, "hier.txt", "h\n");
        SyncRepos.commitAll(repo, "Hier");

        screen.open(repo, (fragment, root) -> {
            RepoScreen.awaitSummary(root, fragment.getString(R.string.repo_status_ahead, 1));

            awaitHeader(root).findViewById(R.id.action_push).performClick();

            screen.awaitEntry(OperationKind.PUSH, OperationState.SUCCEEDED);
            assertEquals(SyncRepos.head(repo), SyncRepos.head(screen.server()));
            RepoScreen.awaitSummary(root, fragment.getString(R.string.repo_status_clean));
        });
    }

    @Test
    public void theForcePushNeedsTheTypedNameAndCancelingPushesNothing() throws Exception {
        final File repo = screen.clonedRepo();
        final String onServer = SyncRepos.head(screen.server());
        amend(repo, "Anders");

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            menu(root, R.id.action_force_push);
            final AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.repo_force_push_title));
            type(dialog, "projekt");

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Snackbars.await(fragment, fragment.getString(R.string.repo_force_push_started));
            screen.awaitEntry(OperationKind.PUSH, OperationState.SUCCEEDED);
            assertEquals(SyncRepos.head(repo), SyncRepos.head(screen.server()));
            assertEquals("Anders", SyncRepos.lastMessage(screen.server()));
        });
    }

    @Test
    public void theForcePushNeverOverwritesACommitNobodyHasSeen() throws Exception {
        final File repo = screen.clonedRepo();
        amend(repo, "Anders");
        screen.pushFromElsewhere("fern.txt", "f\n");
        final String theirs = SyncRepos.head(screen.server());

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            forcePush(fragment, root);

            RepoScreen.awaitBanner(root);
            assertEquals(theirs, SyncRepos.head(screen.server()));
            // „Aktualisieren“ führte genau die Commits zusammen, die ersetzt werden sollten; angeboten wird nur das Abrufen.
            assertEquals(fragment.getString(R.string.repo_menu_fetch), RepoScreen.bannerAction(root));

            header(root).findViewById(R.id.failure_action).performClick();

            screen.awaitEntry(OperationKind.FETCH, OperationState.SUCCEEDED);
            // Hier der geänderte Commit, dort der ursprüngliche und der fremde darauf.
            RepoScreen.awaitSummary(root, fragment.getString(R.string.repo_status_ahead, 1) + " · "
                    + fragment.getString(R.string.repo_status_behind, 2));
            assertEquals("Anders", SyncRepos.lastMessage(repo));
            assertEquals(theirs, SyncRepos.head(screen.server()));
        });
    }

    @Test
    public void fetchingFromTheMenuShowsWhatIsNewOnTheServer() throws Exception {
        final File repo = screen.clonedRepo();
        screen.pushFromElsewhere("fern.txt", "f\n");

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);

            menu(root, R.id.action_fetch);

            screen.awaitEntry(OperationKind.FETCH, OperationState.SUCCEEDED);
            RepoScreen.awaitSummary(root, fragment.getString(R.string.repo_status_behind, 1));
            assertFalse("Abrufen ändert die Arbeitskopie nicht", new File(repo, "fern.txt").exists());
        });
    }

    /* Vom Gerät löschen ---------------------------------------------------------------------------- */

    @Test
    public void deletingNeedsTheNameAndLeavesTheServerAlone() throws Exception {
        final File repo = screen.clonedRepo();
        final AtomicBoolean reported = new AtomicBoolean();

        screen.open(repo, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            fragment.getParentFragmentManager().setFragmentResultListener(RepoDetailFragment.RESULT_DELETED_KEY,
                    fragment.requireActivity(), (key, result) -> reported.set(true));
            awaitHeader(root);

            menu(root, R.id.action_delete_repo);
            AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.repo_delete_title));
            assertEquals(fragment.getString(R.string.repo_delete_body, "projekt"), Taps.message(dialog));
            assertFalse(dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
            type(dialog, "projekt");
            Taps.cancel(dialog);
            assertTrue(new File(repo, "datei.txt").isFile());

            menu(root, R.id.action_delete_repo);
            dialog = Taps.awaitDialog(fragment.getString(R.string.repo_delete_title));
            type(dialog, "projekt");
            Taps.confirm(dialog);

            Screens.await(() -> !repo.exists());
            Screens.await(reported::get);
            Screens.await(() -> navigation.getCurrentDestination().getId() == R.id.localFragment);
            assertTrue(screen.server().isDirectory());
        });
    }

    @Test
    public void aWorkspaceFolderIsNotDeletedEvenWhenItIsARepo() throws Exception {
        final File repo = screen.localRepo();
        screen.services.workspace().addRoot(repo);

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);

            delete(fragment, root);

            Snackbars.await(fragment, fragment.getString(R.string.repo_delete_root));
            assertTrue(new File(repo, "datei.txt").isFile());
        });
    }

    @Test
    public void aFolderThatStoppedBeingARepoIsNotDeletedAndShownAsUnreadable() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);
            menu(root, R.id.action_delete_repo);
            final AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.repo_delete_title));
            // Inzwischen hat jemand die Git-Daten entfernt: Es könnte jetzt ein beliebiger Ordner sein.
            deleteRecursively(new File(repo, ".git"));
            type(dialog, "projekt");

            Taps.confirm(dialog);

            Snackbars.await(fragment, fragment.getString(R.string.repo_delete_failed));
            assertTrue(new File(repo, "datei.txt").isFile());
            Screens.await(() -> root.findViewById(R.id.unreadable).getVisibility() == View.VISIBLE);
            assertEquals(View.GONE, root.findViewById(R.id.list).getVisibility());
        });
    }

    /* Verwerfen ------------------------------------------------------------------------------------ */

    @Test
    public void cancelingTheDiscardKeepsEveryChange() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");
        RepoScreen.write(repo, "neu.txt", "neu\n");

        screen.open(repo, (fragment, root) -> {
            RepoScreen.awaitRow(root, "neu.txt");

            menu(root, R.id.action_discard_all);
            final AlertDialog dialog = Taps.awaitDialog(
                    fragment.getResources().getQuantityString(R.plurals.repo_discard_title_count, 2, 2));
            assertEquals(String.join("\n\n",
                            fragment.getResources().getQuantityString(R.plurals.repo_discard_body_changed, 1, 1),
                            fragment.getResources().getQuantityString(R.plurals.repo_discard_body_created, 1, 1),
                            fragment.getString(R.string.repo_discard_body_undo)),
                    Taps.message(dialog));
            Taps.cancel(dialog);

            assertEquals("geändert\n", RepoScreen.read(repo, "datei.txt"));
            assertEquals("neu\n", RepoScreen.read(repo, "neu.txt"));
            assertFalse(offers(root, R.id.action_undo_discard));
        });
    }

    @Test
    public void aFileTooLargeToSaveIsNamedAndStaysGoneAfterUndoing() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");
        large(repo, "gross.bin");

        screen.open(repo, (fragment, root) -> {
            RepoScreen.awaitRow(root, "gross.bin");

            menu(root, R.id.action_discard_all);
            final AlertDialog dialog = Taps.awaitDialog(
                    fragment.getResources().getQuantityString(R.plurals.repo_discard_title_count, 2, 2));
            assertTrue(Taps.message(dialog).contains(
                    fragment.getResources().getQuantityString(R.plurals.repo_discard_body_unsaved, 1, 1, "gross.bin")));
            assertTrue("Für die andere Datei gibt es eine Sicherung",
                    Taps.message(dialog).contains(fragment.getString(R.string.repo_discard_body_undo)));
            Taps.confirm(dialog);

            Screens.await(() -> !new File(repo, "gross.bin").exists());
            Screens.await(() -> RepoScreen.read(repo, "datei.txt").equals("original\n"));
            Snackbars.tapAction(fragment, fragment.getResources().getQuantityString(R.plurals.repo_discarded, 2, 2));

            Screens.await(() -> RepoScreen.read(repo, "datei.txt").equals("geändert\n"));
            Snackbars.await(fragment, fragment.getResources().getQuantityString(R.plurals.repo_discard_undone, 1, 1));
            assertFalse(new File(repo, "gross.bin").exists());
        });
    }

    @Test
    public void manyUnsavedFilesAreAbbreviatedAndOfferNoUndo() throws Exception {
        final File repo = screen.localRepo();
        for (final String name : new String[] {"a.bin", "b.bin", "c.bin", "d.bin"}) {
            large(repo, name);
        }

        screen.open(repo, (fragment, root) -> {
            RepoScreen.awaitRow(root, "d.bin");

            menu(root, R.id.action_discard_all);
            final AlertDialog dialog = Taps.awaitDialog(
                    fragment.getResources().getQuantityString(R.plurals.repo_discard_title_count, 4, 4));
            final String message = Taps.message(dialog);
            assertTrue(message, message.contains("…"));
            assertEquals("Nur drei Namen werden genannt", 3,
                    Stream.of("a.bin", "b.bin", "c.bin", "d.bin").filter(message::contains).count());
            assertFalse("Nichts ist sicherbar, also kein Versprechen",
                    message.contains(fragment.getString(R.string.repo_discard_body_undo)));
            Taps.confirm(dialog);

            Screens.await(() -> !new File(repo, "a.bin").exists() && !new File(repo, "d.bin").exists());
            final String done = fragment.getResources().getQuantityString(R.plurals.repo_discarded, 4, 4);
            Snackbars.await(fragment, done);
            assertFalse(offers(root, R.id.action_undo_discard));
        });
    }

    @Test
    public void undoingNeverOverwritesNewerWork() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "erste Fassung\n");
        RepoScreen.write(repo, "neu.txt", "neu\n");

        screen.open(repo, (fragment, root) -> {
            RepoScreen.awaitRow(root, "neu.txt");
            discardAll(root);
            Screens.await(() -> RepoScreen.read(repo, "datei.txt").equals("original\n") && !new File(repo, "neu.txt").exists());
            Screens.await(() -> offers(root, R.id.action_undo_discard));
            RepoScreen.write(repo, "datei.txt", "zweite Fassung\n");

            menu(root, R.id.action_undo_discard);

            Screens.await(() -> RepoScreen.read(repo, "neu.txt").equals("neu\n"));
            Snackbars.await(fragment, fragment.getString(R.string.repo_discard_undone_skipped, 1, 1));
            assertEquals("zweite Fassung\n", RepoScreen.read(repo, "datei.txt"));
        });
    }

    @Test
    public void aBackupThatWasCleanedAwayIsReportedAsNothingToUndo() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");

        screen.open(repo, (fragment, root) -> {
            RepoScreen.awaitRow(root, "datei.txt");
            discardAll(root);
            Screens.await(() -> offers(root, R.id.action_undo_discard));
            // Wie nach einem Aufräumen der Git-Daten: Die Sicherung ohne Ref ist fort.
            final String backup = new String(Files.readAllBytes(new File(repo, ".git/GITMAX_DISCARDED").toPath()),
                    StandardCharsets.UTF_8).strip();
            final File object = new File(repo, ".git/objects/" + backup.substring(0, 2) + "/" + backup.substring(2));
            assertTrue(object.setWritable(true));
            assertTrue(object.delete());

            menu(root, R.id.action_undo_discard);

            Snackbars.await(fragment, fragment.getString(R.string.repo_discard_undo_empty));
            Screens.await(() -> !offers(root, R.id.action_undo_discard));
            assertEquals("original\n", RepoScreen.read(repo, "datei.txt"));
        });
    }

    /* Gesperrtes Repo ------------------------------------------------------------------------------ */

    @Test
    public void aLockedRepoIsReportedAndNothingIsStagedOrDiscarded() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");

        screen.open(repo, (fragment, root) -> {
            final View row = RepoScreen.awaitRow(root, "datei.txt");
            // Eine andere Git-App arbeitet gerade: Die Sperre ist jünger als GitMax.
            RepoScreen.write(repo, ".git/index.lock", "");
            final String locked = locked(fragment);

            row.findViewById(R.id.toggle).performClick();
            Snackbars.await(fragment, locked);
            awaitHeader(root);
            assertTrue(RepoScreen.section(root, fragment.getString(R.string.repo_section_title,
                    fragment.getString(R.string.repo_section_unstaged), 1)) != null);

            discardAll(root);
            awaitHeader(root);
            Snackbars.await(fragment, locked);
            assertEquals("geändert\n", RepoScreen.read(repo, "datei.txt"));
        });
    }

    @Test
    public void aRepoThatBrokeInTheMeantimeSaysSoInsteadOfActing() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");

        screen.open(repo, (fragment, root) -> {
            RepoScreen.awaitRow(root, "datei.txt");
            Screens.await(() -> header(root).findViewById(R.id.branch).isClickable());
            // Ohne HEAD ist der Ordner für Git kein Repo mehr.
            Files.delete(new File(repo, ".git/HEAD").toPath());
            final String broken = fragment.getString(R.string.op_failure_not_a_repo);

            menu(root, R.id.action_discard_all);
            Snackbars.await(fragment, broken);
            assertEquals("geändert\n", RepoScreen.read(repo, "datei.txt"));

            header(root).findViewById(R.id.branch).performClick();
            Snackbars.await(fragment, broken);
        });
    }

    @Test
    public void anIgnoreRuleThatCannotBeWrittenIsReported() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, ".gitignore", "*.tmp\n");
        RepoScreen.write(repo, "debug.log", "x\n");
        final File ignore = new File(repo, ".gitignore");
        assertTrue(ignore.setWritable(false));

        try {
            screen.open(repo, (fragment, root) -> {
                RepoScreen.awaitRow(root, "debug.log").performLongClick();
                Taps.choose(fragment.getString(R.string.repo_ignore));
                Taps.pick(Taps.awaitDialog(fragment.getString(R.string.repo_ignore_title)), 0);

                Snackbars.await(fragment, fragment.getString(R.string.repo_ignore_failed));
                assertEquals("*.tmp\n", RepoScreen.read(repo, ".gitignore"));
            });
        } finally {
            assertTrue(ignore.setWritable(true));
        }
    }

    /* Hilfen --------------------------------------------------------------------------------------- */

    private static String locked(
            final Fragment fragment
    ) {
        return de.lembergmax.gitmax.ops.OperationTexts.failure(fragment.requireContext(),
                new de.lembergmax.gitmax.ops.OperationEntry.Failure(GitFailureKind.LOCKED, "", java.util.List.of()));
    }

    private static void forcePush(
            final Fragment fragment,
            final View root
    ) {
        menu(root, R.id.action_force_push);
        final AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.repo_force_push_title));
        type(dialog, "projekt");
        Taps.confirm(dialog);
    }

    private static void delete(
            final Fragment fragment,
            final View root
    ) {
        menu(root, R.id.action_delete_repo);
        final AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.repo_delete_title));
        type(dialog, "projekt");
        Taps.confirm(dialog);
    }

    /** Verwirft alles über das Menü und bestätigt die Rückfrage. */
    private static void discardAll(
            final View root
    ) {
        final android.app.Dialog before = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        menu(root, R.id.action_discard_all);
        Screens.await(() -> {
            final android.app.Dialog latest = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            return latest != before && latest.isShowing();
        });
        Taps.confirm(Taps.dialog());
    }

    private static void type(
            final AlertDialog dialog,
            final String text
    ) {
        ((EditText) dialog.findViewById(R.id.name_input)).setText(text);
    }

    private static void amend(
            final File repo,
            final String message
    ) throws Exception {
        RepoScreen.write(repo, "datei.txt", message + "\n");
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern("datei.txt").call();
            git.commit().setAmend(true).setMessage(message).setAuthor("T", "t@example.invalid")
                    .setCommitter("T", "t@example.invalid").call();
        }
    }

    private static void large(
            final File repo,
            final String name
    ) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(new File(repo, name), "rw")) {
            file.setLength(TOO_LARGE_TO_SAVE);
        }
    }

    private static void deleteRecursively(
            final File file
    ) {
        final File[] children = file.listFiles();
        if (children != null) {
            for (final File child : children) {
                deleteRecursively(child);
            }
        }
        // Git legt seine Objekte schreibgeschützt an; unter Windows ließen sie sich sonst nicht löschen.
        file.setWritable(true);
        assertTrue(file.getPath(), file.delete());
    }
}
