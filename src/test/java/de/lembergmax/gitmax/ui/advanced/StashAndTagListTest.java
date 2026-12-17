package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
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
import de.lembergmax.gitmax.ui.Snackbars;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.List;

/** Die Listen „Stash“ und „Tags“: Anlegen, Anwenden, Löschen, Auschecken und das Pushen an den Server. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class StashAndTagListTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = AdvancedRepo.create(folder.newFolder("projekt"));
        ServiceLocator.from(app).identities().choose(repo, new CommitIdentity("Max", "max@example.invalid"));
    }

    @Test
    public void stashingFromTheToolbarPutsTheChangesAsideAndOnlyTakesNewFilesWhenAsked() throws Exception {
        SyncRepos.write(repo, AdvancedRepo.FILE, "halb\n");
        SyncRepos.write(repo, "neu.txt", "n\n");

        open(ListSources.STASH, (fragment, root) -> {
            AlertDialog dialog = create(root);
            assertFalse(Taps.switches(dialog).get(0).isChecked());
            Taps.fields(dialog).get(0).setText("Halbfertig");
            Taps.confirm(dialog);

            row(root, "Halbfertig");
            assertEquals("eins\n", read(AdvancedRepo.FILE));
            assertTrue(new File(repo, "neu.txt").exists());

            dialog = create(root);
            Taps.fields(dialog).get(0).setText("Mit neuer Datei");
            Taps.switches(dialog).get(0).setChecked(true);
            Taps.confirm(dialog);

            row(root, "Mit neuer Datei");
            assertFalse(new File(repo, "neu.txt").exists());
            assertTrue(Taps.text(row(root, "Mit neuer Datei"), R.id.subtitle).startsWith("stash@{0}"));
            assertTrue(Taps.text(row(root, "Halbfertig"), R.id.subtitle).startsWith("stash@{1}"));
        });
    }

    @Test
    public void stashingWithoutAnyChangeIsReported() {
        open(ListSources.STASH, (fragment, root) -> {
            Taps.confirm(create(root));

            Taps.awaitSnackbar(fragment, failure(GitFailureKind.NOTHING_TO_COMMIT));
            Screens.await(() -> root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);
            assertEquals(text(R.string.stash_empty_title), Taps.text(root, R.id.empty_title));
        });
    }

    @Test
    public void applyingKeepsTheStashAndPoppingRemovesIt() throws Exception {
        stash("A");

        open(ListSources.STASH, (fragment, root) -> {
            act(root, "A", R.string.stash_apply);
            Taps.awaitSnackbar(fragment, text(R.string.stash_applied));
            assertEquals("A\n", read(AdvancedRepo.FILE));
            row(root, "A");

            SyncRepos.write(repo, AdvancedRepo.FILE, "eins\n");
            act(root, "A", R.string.stash_pop);

            Screens.await(() -> Taps.item(root, R.id.list, R.id.title, "A") == null && "A\n".equals(read(AdvancedRepo.FILE)));
        });
    }

    @Test
    public void droppingAStashAsksFirst() throws Exception {
        stash("Weg damit");

        open(ListSources.STASH, (fragment, root) -> {
            act(root, "Weg damit", R.string.stash_drop);
            assertEquals(text(R.string.stash_drop_body), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertEquals(1, stashCount());

            act(root, "Weg damit", R.string.stash_drop);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.stash_dropped));
            assertEquals(0, stashCount());
            assertEquals("eins\n", read(AdvancedRepo.FILE));
        });
    }

    @Test
    public void aStashThatNoLongerFitsKeepsItAndOffersTheConflictScreen() throws Exception {
        stash("Alt");
        AdvancedRepo.commit(repo, AdvancedRepo.FILE, "inzwischen anders\n", "Anders");

        open(ListSources.STASH, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.advancedListFragment);
            act(root, "Alt", R.string.stash_pop);

            Taps.snackbarAction(fragment, failure(GitFailureKind.CONFLICT));

            assertEquals(R.id.conflictsFragment, navigation.getCurrentDestination().getId());
            assertEquals(1, stashCount());
        });
    }

    @Test
    public void aTagWithAMessageIsAnnotatedAndOneWithoutIsNot() {
        open(ListSources.TAGS, (fragment, root) -> {
            assertEquals(text(R.string.tags_empty_title), Taps.text(root, R.id.empty_title));
            AlertDialog dialog = create(root);
            Taps.fields(dialog).get(0).setText("v1");
            Taps.fields(dialog).get(1).setText("Erste Fassung\nmit Details");
            Taps.confirm(dialog);
            row(root, "v1");

            dialog = create(root);
            Taps.fields(dialog).get(0).setText("v2");
            Taps.confirm(dialog);
            row(root, "v2");

            final String annotated = Taps.text(row(root, "v1"), R.id.subtitle);
            assertTrue(annotated, annotated.startsWith(text(R.string.tags_annotated)));
            assertTrue(annotated, annotated.endsWith("Erste Fassung"));
            assertTrue(Taps.text(row(root, "v2"), R.id.subtitle).startsWith(text(R.string.tags_lightweight)));
        });
    }

    @Test
    public void aTagWithAnInvalidNameIsNotCreated() {
        open(ListSources.TAGS, (fragment, root) -> {
            final AlertDialog dialog = create(root);
            Taps.fields(dialog).get(0).setText("mit leerzeichen");
            Taps.confirm(dialog);

            Taps.awaitSnackbar(fragment, failure(GitFailureKind.INVALID_NAME));
            assertFalse(AdvancedRepo.exists(repo, "refs/tags/mit leerzeichen"));
        });
    }

    @Test
    public void checkingOutATagDetachesHeadAtItsCommit() throws Exception {
        tag("v1");
        final String tagged = AdvancedRepo.id(repo, "HEAD");
        AdvancedRepo.commit(repo, AdvancedRepo.FILE, "zwei\n", "Zweiter Stand");

        open(ListSources.TAGS, (fragment, root) -> {
            act(root, "v1", R.string.tags_checkout);

            Taps.awaitSnackbar(fragment, text(R.string.tags_checked_out));
            assertEquals("eins\n", read(AdvancedRepo.FILE));
            assertEquals(tagged, AdvancedRepo.id(repo, "HEAD"));
        });
    }

    @Test
    public void deletingATagAsksFirst() throws Exception {
        tag("v1");

        open(ListSources.TAGS, (fragment, root) -> {
            act(root, "v1", R.string.tags_delete);
            assertEquals(app.getString(R.string.tags_delete_body, "v1"), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertTrue(AdvancedRepo.exists(repo, "refs/tags/v1"));

            act(root, "v1", R.string.tags_delete);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.tags_deleted));
            assertFalse(AdvancedRepo.exists(repo, "refs/tags/v1"));
        });
    }

    @Test
    public void pushingOrDeletingOnTheServerNeedsARemote() throws Exception {
        tag("v1");

        open(ListSources.TAGS, (fragment, root) -> {
            act(root, "v1", R.string.tags_push);
            Taps.awaitSnackbar(fragment, failure(GitFailureKind.NO_UPSTREAM));

            act(root, "v1", R.string.tags_delete_remote);
            assertEquals(app.getString(R.string.tags_delete_remote_body, "v1"), Taps.message(Taps.dialog()));
            Taps.confirm(Taps.dialog());
            Taps.awaitSnackbar(fragment, failure(GitFailureKind.NO_UPSTREAM));
            assertTrue(ServiceLocator.from(app).operations().entries().getValue().isEmpty());
        });
    }

    @Test
    public void aTagIsPushedToOriginAndDeletedThereAfterConfirmation() throws Exception {
        tag("v1");
        final File server = remote("origin");

        open(ListSources.TAGS, (fragment, root) -> {
            act(root, "v1", R.string.tags_push);
            Snackbars.await(fragment, text(R.string.tags_push_started));
            awaitOnServer(server, true);

            act(root, "v1", R.string.tags_delete_remote);
            Taps.cancel(Taps.dialog());
            assertTrue(AdvancedRepo.exists(server, "refs/tags/v1"));

            act(root, "v1", R.string.tags_delete_remote);
            Taps.confirm(Taps.dialog());
            Snackbars.await(fragment, text(R.string.tags_delete_remote_started));
            awaitOnServer(server, false);
            assertTrue(AdvancedRepo.exists(repo, "refs/tags/v1"));
        });
    }

    @Test
    public void withoutOriginTheFirstRemoteIsUsed() throws Exception {
        tag("v1");
        final File server = remote("sicherung");

        open(ListSources.TAGS, (fragment, root) -> {
            act(root, "v1", R.string.tags_push);

            awaitOnServer(server, true);
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    private void open(
            final String kind,
            final Taps.Screen test
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(AdvancedListFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(AdvancedListFragment.ARG_KIND, kind);
        Screens.launch(AdvancedListFragment.class, arguments).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
            Taps.run(test, fragment, root);
        });
    }

    private static AlertDialog create(
            final View root
    ) {
        ((Toolbar) root.findViewById(R.id.toolbar)).getMenu().performIdentifierAction(R.id.action_create, 0);
        return Taps.dialog();
    }

    private static View row(
            final View root,
            final String title
    ) {
        Screens.await(() -> Taps.item(root, R.id.list, R.id.title, title) != null);
        return Taps.item(root, R.id.list, R.id.title, title);
    }

    private void act(
            final View root,
            final String title,
            final int action
    ) {
        row(root, title).findViewById(R.id.row).performClick();
        Taps.choose(text(action));
    }

    private void stash(
            final String message
    ) throws Exception {
        SyncRepos.write(repo, AdvancedRepo.FILE, message + "\n");
        try (Git git = Git.open(repo)) {
            git.stashCreate().setWorkingDirectoryMessage(message).call();
        }
    }

    private int stashCount() {
        try (Git git = Git.open(repo)) {
            return git.stashList().call().size();
        } catch (final Exception unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private void tag(
            final String name
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.tag().setName(name).setAnnotated(false).setSigned(false).call();
        }
    }

    /** Ein Bare-Repo, das unter diesem Namen als Remote eingetragen ist. */
    private File remote(
            final String name
    ) throws Exception {
        final File server = folder.newFolder("server.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(server).call().close();
        try (Git git = Git.open(repo)) {
            git.remoteAdd().setName(name).setUri(new URIish(server.getAbsolutePath())).call();
        }
        return server;
    }

    private void awaitOnServer(
            final File server,
            final boolean present
    ) {
        Screens.await(() -> AdvancedRepo.exists(server, "refs/tags/v1") == present
                && !ServiceLocator.from(app).operations().hasActive(repo));
    }

    private String read(
            final String path
    ) {
        return AdvancedRepo.read(repo, path);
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
