package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.View;

import androidx.fragment.app.Fragment;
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
import de.lembergmax.gitmax.ui.viewer.FileViewerFragment;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheBuilder;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryState;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Die Konfliktlösung: je Datei eine Seite wählen, fortsetzen, überspringen und abbrechen, für jeden Vorgang. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class ConflictsScreenTest {

    private static final String FILE = AdvancedRepo.FILE;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = AdvancedRepo.create(folder.newFolder("projekt"));
    }

    @Test
    public void everyConflictIsListedWithWhatHappenedAndContinuingWaits() throws Exception {
        mergeWithEveryKind();

        open((fragment, root) -> {
            assertEquals(text(R.string.conflicts_running_merge), Taps.text(root, R.id.status_title));
            assertEquals(app.getResources().getQuantityString(R.plurals.conflicts_open, 4, 4), Taps.text(root, R.id.status_body));
            assertEquals(text(R.string.conflicts_kind_both_modified) + " · " + text(R.string.conflicts_row_markers),
                    subtitle(root, "geaendert.txt"));
            assertEquals(text(R.string.conflicts_kind_both_added) + " · " + text(R.string.conflicts_row_markers),
                    subtitle(root, "neu.txt"));
            assertEquals(text(R.string.conflicts_kind_deleted_by_them), subtitle(root, "die-loeschen.txt"));
            assertEquals(text(R.string.conflicts_kind_deleted_by_us), subtitle(root, "wir-loeschen.txt"));
            assertFalse(root.findViewById(R.id.continue_button).isEnabled());
            assertEquals(View.GONE, root.findViewById(R.id.skip_button).getVisibility());
            assertEquals(View.VISIBLE, root.findViewById(R.id.abort_button).getVisibility());

            tap(root, "die-loeschen.txt");
            assertEquals(List.of(text(R.string.conflicts_take_mine), text(R.string.conflicts_take_theirs),
                    text(R.string.conflicts_mark_resolved)), Taps.menuLabels());
            tap(root, "geaendert.txt");
            assertEquals(List.of(text(R.string.conflicts_take_mine), text(R.string.conflicts_take_theirs),
                    text(R.string.conflicts_keep_both), text(R.string.conflicts_edit), text(R.string.conflicts_mark_resolved)),
                    Taps.menuLabels());
        });
    }

    @Test
    public void conflictsFromOtherToolsAreNamedToo() throws Exception {
        mergeSameFile();
        indexEntries("beide-weg.txt", DirCacheEntry.STAGE_1);
        indexEntries("nur-wir.txt", DirCacheEntry.STAGE_2);
        indexEntries("nur-die.txt", DirCacheEntry.STAGE_3);

        open((fragment, root) -> {
            assertEquals(text(R.string.conflicts_kind_both_deleted), subtitle(root, "beide-weg.txt"));
            assertEquals(text(R.string.conflicts_kind_added_by_us), subtitle(root, "nur-wir.txt"));
            assertEquals(text(R.string.conflicts_kind_added_by_them), subtitle(root, "nur-die.txt"));

            tap(root, "beide-weg.txt");

            assertEquals(List.of(text(R.string.conflicts_mark_resolved)), Taps.menuLabels());
        });
    }

    @Test
    public void takingASideResolvesTheFileAndTheLastOneEnablesContinuing() throws Exception {
        mergeWithEveryKind();

        open((fragment, root) -> {
            act(root, "geaendert.txt", R.string.conflicts_take_mine);
            awaitResolved(root, "geaendert.txt");
            assertEquals("hier\n", read("geaendert.txt"));

            act(root, "neu.txt", R.string.conflicts_take_theirs);
            awaitResolved(root, "neu.txt");
            assertEquals("von drüben\n", read("neu.txt"));

            act(root, "die-loeschen.txt", R.string.conflicts_take_theirs);
            awaitResolved(root, "die-loeschen.txt");
            assertFalse(new File(repo, "die-loeschen.txt").exists());

            act(root, "wir-loeschen.txt", R.string.conflicts_mark_resolved);
            awaitResolved(root, "wir-loeschen.txt");

            Screens.await(() -> root.findViewById(R.id.continue_button).isEnabled());
            assertEquals(text(R.string.conflicts_all_resolved), Taps.text(root, R.id.status_body));
        });
    }

    @Test
    public void keepingBothSidesRemovesOnlyTheMarkers() throws Exception {
        mergeSameFile();

        open((fragment, root) -> {
            act(root, FILE, R.string.conflicts_keep_both);

            awaitResolved(root, FILE);
            assertEquals("hier\ndrüben\n", read(FILE));
        });
    }

    @Test
    public void markingAFileWithMarkersAsResolvedAsksFirst() throws Exception {
        mergeSameFile();

        open((fragment, root) -> {
            act(root, FILE, R.string.conflicts_mark_resolved);
            assertEquals(app.getString(R.string.conflicts_markers_body, FILE), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertTrue(Taps.item(root, R.id.list, R.id.title, FILE) != null);

            act(root, FILE, R.string.conflicts_mark_resolved);
            Taps.confirm(Taps.dialog());

            awaitResolved(root, FILE);
            assertTrue(read(FILE).contains("<<<<<<<"));
        });
    }

    @Test
    public void editingByHandOpensTheFileInTheEditor() throws Exception {
        mergeSameFile();

        open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.conflictsFragment);
            act(root, FILE, R.string.conflicts_edit);

            assertEquals(R.id.fileViewerFragment, navigation.getCurrentDestination().getId());
            final Bundle arguments = navigation.getCurrentBackStackEntry().getArguments();
            assertEquals(repo.getAbsolutePath(), arguments.getString(FileViewerFragment.ARG_DIRECTORY));
            assertEquals(FILE, arguments.getString(FileViewerFragment.ARG_PATH));
            assertTrue(arguments.getBoolean(FileViewerFragment.ARG_EDIT));
        });
    }

    @Test
    public void continuingWithoutAnIdentityIsReportedAndCommitsNothing() throws Exception {
        mergeSameFile();
        final String head = AdvancedRepo.id(repo, "HEAD");

        open((fragment, root) -> {
            act(root, FILE, R.string.conflicts_take_mine);
            Screens.await(() -> root.findViewById(R.id.continue_button).isEnabled());

            root.findViewById(R.id.continue_button).performClick();

            Taps.awaitSnackbar(fragment, text(R.string.conflicts_error_identity));
            assertEquals(RepositoryState.MERGING_RESOLVED, AdvancedRepo.state(repo));
            assertEquals(head, AdvancedRepo.id(repo, "HEAD"));
        });
    }

    @Test
    public void continuingCommitsTheMergeAndReturnsToTheRepo() throws Exception {
        mergeSameFile();
        chooseIdentity();
        final List<String> results = new ArrayList<>();

        open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            navigation.navigate(R.id.conflictsFragment);
            listen(fragment, results);
            act(root, FILE, R.string.conflicts_take_theirs);
            Screens.await(() -> root.findViewById(R.id.continue_button).isEnabled());

            root.findViewById(R.id.continue_button).performClick();

            Screens.await(() -> !results.isEmpty());
            assertEquals(app.getString(R.string.conflicts_done_commit, AdvancedRepo.id(repo, "HEAD").substring(0, 7)),
                    results.get(0));
            assertEquals(R.id.repoDetailFragment, navigation.getCurrentDestination().getId());
            assertEquals(RepositoryState.SAFE, AdvancedRepo.state(repo));
            assertEquals("drüben\n", read(FILE));
            assertEquals("Merge", log().get(0).substring(0, 5));
        });
    }

    @Test
    public void abortingAsksFirstAndTakesTheMergeBack() throws Exception {
        mergeSameFile();
        final String head = AdvancedRepo.id(repo, "HEAD");
        final List<String> results = new ArrayList<>();

        open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.advancedFragment);
            navigation.navigate(R.id.conflictsFragment);
            listen(fragment, results);
            root.findViewById(R.id.abort_button).performClick();
            assertEquals(text(R.string.conflicts_abort_body), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertEquals(RepositoryState.MERGING, AdvancedRepo.state(repo));

            root.findViewById(R.id.abort_button).performClick();
            Taps.confirm(Taps.dialog());

            Screens.await(() -> !results.isEmpty());
            assertEquals(text(R.string.conflicts_aborted), results.get(0));
            assertEquals(R.id.advancedFragment, navigation.getCurrentDestination().getId());
            assertEquals(RepositoryState.SAFE, AdvancedRepo.state(repo));
            assertEquals(head, AdvancedRepo.id(repo, "HEAD"));
            assertEquals("hier\n", read(FILE));
        });
    }

    @Test
    public void abortingARebaseReturnsToTheBranchAsItWas() throws Exception {
        twoBranches();
        final String head = AdvancedRepo.id(repo, "main");
        rebaseOnto("andere");

        assertAbortRestores(head);
    }

    @Test
    public void abortingACherryPickReturnsToTheBranchAsItWas() throws Exception {
        twoBranches();
        final String head = AdvancedRepo.id(repo, "main");
        try (Git git = Git.open(repo)) {
            git.cherryPick().include(git.getRepository().resolve("andere")).call();
        }
        assertEquals(RepositoryState.CHERRY_PICKING, AdvancedRepo.state(repo));

        assertAbortRestores(head);
    }

    @Test
    public void abortingARevertReturnsToTheBranchAsItWas() throws Exception {
        AdvancedRepo.commit(repo, FILE, "zwei\n", "Zweiter Stand");
        final String second = AdvancedRepo.id(repo, "HEAD");
        AdvancedRepo.commit(repo, FILE, "hier\n", "Dritter Stand");
        final String head = AdvancedRepo.id(repo, "HEAD");
        try (Git git = Git.open(repo)) {
            git.revert().include(git.getRepository().resolve(second)).call();
        }
        assertEquals(RepositoryState.REVERTING, AdvancedRepo.state(repo));

        assertAbortRestores(head);
    }

    @Test
    public void duringARebaseTheSidesAreNamedByWhatTheyMean() throws Exception {
        twoBranches();
        rebaseOnto("andere");

        open((fragment, root) -> {
            assertEquals(text(R.string.conflicts_running_rebase), Taps.text(root, R.id.status_title));
            assertEquals(View.VISIBLE, root.findViewById(R.id.skip_button).getVisibility());

            tap(root, FILE);
            assertEquals(text(R.string.conflicts_take_target), Taps.menuLabels().get(0));
            assertEquals(text(R.string.conflicts_take_mine_rebase), Taps.menuLabels().get(1));

            // „ours“ ist beim Aufsetzen der Ziel-Branch: diese Wahl lässt dessen Fassung stehen.
            Taps.choose(text(R.string.conflicts_take_target));

            awaitResolved(root, FILE);
            assertEquals("drüben\n", read(FILE));
        });
    }

    @Test
    public void skippingACommitAsksFirstAndShowsTheNextOne() throws Exception {
        AdvancedRepo.branch(repo, "andere", FILE, "drüben\n", "Drüben");
        AdvancedRepo.commit(repo, FILE, "hier eins\n", "Hier eins");
        AdvancedRepo.commit(repo, FILE, "hier zwei\n", "Hier zwei");
        rebaseOnto("andere");
        chooseIdentity();

        open((fragment, root) -> {
            root.findViewById(R.id.skip_button).performClick();
            assertEquals(text(R.string.conflicts_skip_body), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertEquals(RepositoryState.REBASING_MERGE, AdvancedRepo.state(repo));

            root.findViewById(R.id.skip_button).performClick();
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.conflicts_next_step));
            Screens.await(() -> Taps.item(root, R.id.list, R.id.title, FILE) != null);
            assertTrue(AdvancedRepo.state(repo).isRebasing());
        });
    }

    @Test
    public void skippingTheOnlyCommitEndsTheRebase() throws Exception {
        twoBranches();
        rebaseOnto("andere");
        chooseIdentity();
        final List<String> results = new ArrayList<>();

        open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            navigation.navigate(R.id.conflictsFragment);
            listen(fragment, results);

            root.findViewById(R.id.skip_button).performClick();
            Taps.confirm(Taps.dialog());

            Screens.await(() -> !results.isEmpty());
            assertEquals(text(R.string.conflicts_done), results.get(0));
            assertEquals(RepositoryState.SAFE, AdvancedRepo.state(repo));
            assertEquals(AdvancedRepo.id(repo, "andere"), AdvancedRepo.id(repo, "main"));
        });
    }

    @Test
    public void continuingARebaseStopsAtTheNextConflict() throws Exception {
        AdvancedRepo.branch(repo, "andere", FILE, "drüben\n", "Drüben");
        AdvancedRepo.commit(repo, FILE, "hier eins\n", "Hier eins");
        AdvancedRepo.commit(repo, FILE, "hier zwei\n", "Hier zwei");
        rebaseOnto("andere");
        chooseIdentity();
        // Von Hand zu etwas Drittem aufgelöst: Der nächste Commit passt dann wieder nicht.
        SyncRepos.write(repo, FILE, "gemischt\n");

        open((fragment, root) -> {
            act(root, FILE, R.string.conflicts_mark_resolved);
            Screens.await(() -> root.findViewById(R.id.continue_button).isEnabled());

            root.findViewById(R.id.continue_button).performClick();

            Taps.awaitSnackbar(fragment, text(R.string.conflicts_next_step));
            Screens.await(() -> Taps.item(root, R.id.list, R.id.title, FILE) != null);
            assertTrue(AdvancedRepo.state(repo).isRebasing());
        });
    }

    @Test
    public void withoutAnOpenOperationThereIsNothingToDo() {
        open((fragment, root) -> {
            assertEquals(View.VISIBLE, root.findViewById(R.id.empty).getVisibility());
            assertEquals(View.GONE, root.findViewById(R.id.bar).getVisibility());
            assertEquals(View.GONE, root.findViewById(R.id.status_card).getVisibility());
        });
    }

    @Test
    public void aFolderWithoutARepoIsReported() throws Exception {
        repo = folder.newFolder("ohne-git");

        open((fragment, root) -> Taps.awaitSnackbar(fragment,
                OperationTexts.failure(app, new OperationEntry.Failure(GitFailureKind.NOT_A_REPO, "", List.of()))));
    }

    /* ------------------------------------------------------------------------------------------ */

    private void open(
            final Taps.Screen test
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(ConflictsFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        Screens.launch(ConflictsFragment.class, arguments).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
            Taps.run(test, fragment, root);
        });
    }

    private void assertAbortRestores(
            final String head
    ) {
        final List<String> results = new ArrayList<>();
        open((fragment, root) -> {
            Screens.navigation(fragment, R.id.conflictsFragment);
            listen(fragment, results);

            root.findViewById(R.id.abort_button).performClick();
            Taps.confirm(Taps.dialog());

            Screens.await(() -> !results.isEmpty());
            assertEquals(text(R.string.conflicts_aborted), results.get(0));
            assertEquals(RepositoryState.SAFE, AdvancedRepo.state(repo));
            assertEquals(head, AdvancedRepo.id(repo, "main"));
            assertEquals(head, AdvancedRepo.id(repo, "HEAD"));
            assertEquals("hier\n", read(FILE));
        });
    }

    private static void listen(
            final Fragment fragment,
            final List<String> results
    ) {
        fragment.getParentFragmentManager().setFragmentResultListener(ConflictsFragment.RESULT_KEY, fragment.requireActivity(),
                (key, result) -> results.add(result.getString(ConflictsFragment.RESULT_TEXT)));
    }

    /** {@code main} und {@code andere} ändern {@link #FILE} verschieden. */
    private void twoBranches() throws Exception {
        AdvancedRepo.branch(repo, "andere", FILE, "drüben\n", "Drüben");
        AdvancedRepo.commit(repo, FILE, "hier\n", "Hier");
    }

    private void mergeSameFile() throws Exception {
        twoBranches();
        merge("andere");
    }

    /** Ein Merge mit je einer beidseitig geänderten, beidseitig neuen und einseitig gelöschten Datei. */
    private void mergeWithEveryKind() throws Exception {
        SyncRepos.write(repo, "geaendert.txt", "alt\n");
        SyncRepos.write(repo, "die-loeschen.txt", "alt\n");
        SyncRepos.write(repo, "wir-loeschen.txt", "alt\n");
        SyncRepos.commitAll(repo, "Ausgang");
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("andere").call();
            SyncRepos.write(repo, "geaendert.txt", "drüben\n");
            SyncRepos.write(repo, "neu.txt", "von drüben\n");
            SyncRepos.write(repo, "wir-loeschen.txt", "drüben geändert\n");
            git.rm().addFilepattern("die-loeschen.txt").call();
        }
        SyncRepos.commitAll(repo, "Drüben");
        try (Git git = Git.open(repo)) {
            git.checkout().setName("main").call();
            SyncRepos.write(repo, "geaendert.txt", "hier\n");
            SyncRepos.write(repo, "neu.txt", "von hier\n");
            SyncRepos.write(repo, "die-loeschen.txt", "hier geändert\n");
            git.rm().addFilepattern("wir-loeschen.txt").call();
        }
        SyncRepos.commitAll(repo, "Hier");
        merge("andere");
    }

    private void merge(
            final String branch
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.merge().include(git.getRepository().resolve(branch)).call();
        }
        assertEquals(RepositoryState.MERGING, AdvancedRepo.state(repo));
    }

    private void rebaseOnto(
            final String branch
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.rebase().setUpstream(branch).call();
        }
        assertTrue(AdvancedRepo.state(repo).isRebasing());
    }

    /** Trägt einen Konflikt-Eintrag in den Index ein, wie ihn ein Umbenennungs-Konflikt von Git hinterlässt. */
    private void indexEntries(
            final String path,
            final int stage
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            final Repository repository = git.getRepository();
            final ObjectId blob;
            try (ObjectInserter inserter = repository.newObjectInserter()) {
                blob = inserter.insert(Constants.OBJ_BLOB, "x\n".getBytes(StandardCharsets.UTF_8));
                inserter.flush();
            }
            final DirCache cache = repository.lockDirCache();
            final DirCacheBuilder builder = cache.builder();
            for (int index = 0; index < cache.getEntryCount(); index += 1) {
                builder.add(cache.getEntry(index));
            }
            final DirCacheEntry entry = new DirCacheEntry(path, stage);
            entry.setFileMode(FileMode.REGULAR_FILE);
            entry.setObjectId(blob);
            builder.add(entry);
            builder.commit();
        }
    }

    private void chooseIdentity() {
        ServiceLocator.from(app).identities().choose(repo, new CommitIdentity("Max", "max@example.invalid"));
    }

    private static View row(
            final View root,
            final String path
    ) {
        Screens.await(() -> Taps.item(root, R.id.list, R.id.title, path) != null);
        return Taps.item(root, R.id.list, R.id.title, path);
    }

    private static void tap(
            final View root,
            final String path
    ) {
        row(root, path).findViewById(R.id.row).performClick();
    }

    private void act(
            final View root,
            final String path,
            final int action
    ) {
        tap(root, path);
        Taps.choose(text(action));
    }

    private static String subtitle(
            final View root,
            final String path
    ) {
        return Taps.text(row(root, path), R.id.subtitle);
    }

    private static void awaitResolved(
            final View root,
            final String path
    ) {
        Screens.await(() -> Taps.item(root, R.id.list, R.id.title, path) == null
                && root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
    }

    private String read(
            final String path
    ) {
        return AdvancedRepo.read(repo, path);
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
}
