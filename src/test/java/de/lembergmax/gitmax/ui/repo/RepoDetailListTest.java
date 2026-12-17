package de.lembergmax.gitmax.ui.repo;

import static de.lembergmax.gitmax.ui.repo.RepoScreen.awaitHeader;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.awaitRow;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.awaitSection;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.awaitSummary;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.menu;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.offers;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.row;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.section;
import static de.lembergmax.gitmax.ui.repo.RepoScreen.toolbar;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;
import de.lembergmax.gitmax.ui.advanced.DiffViewModel;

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
import java.nio.file.Files;
import java.util.Set;

/** Die Änderungsliste: Abschnitte, Vormerken, Zeilen- und Abschnittsmenüs, die Mehrfachauswahl und der Kopf je nach Zustand. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class RepoDetailListTest {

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
    public void theSectionsNameEveryChangeWithItsKindAndFolder() throws Exception {
        final File repo = repoWithEveryKindOfChange();

        screen.open(repo, (fragment, root) -> {
            awaitSection(root, sectionTitle(fragment, R.string.repo_section_staged, 1));
            assertNotNull(section(root, sectionTitle(fragment, R.string.repo_section_unstaged, 2)));
            assertNotNull(section(root, sectionTitle(fragment, R.string.repo_section_untracked, 1)));

            assertEquals(fragment.getString(R.string.repo_kind_added), Taps.text(row(root, "vorgemerkt.txt"), R.id.detail));
            assertEquals(fragment.getString(R.string.repo_kind_modified), Taps.text(row(root, "datei.txt"), R.id.detail));
            assertEquals(fragment.getString(R.string.repo_kind_deleted), Taps.text(row(root, "weg.txt"), R.id.detail));
            assertEquals(fragment.getString(R.string.repo_kind_untracked) + " · unter",
                    Taps.text(row(root, "neu.txt"), R.id.detail));
            assertEquals(fragment.getString(R.string.repo_file_description, "unter/neu.txt",
                    fragment.getString(R.string.repo_kind_untracked)), row(root, "neu.txt").getContentDescription().toString());
            assertEquals(fragment.getString(R.string.repo_unstage),
                    row(root, "vorgemerkt.txt").findViewById(R.id.toggle).getContentDescription().toString());
            assertEquals(fragment.getString(R.string.repo_stage),
                    row(root, "datei.txt").findViewById(R.id.toggle).getContentDescription().toString());
            awaitSummary(root, fragment.getString(R.string.repo_status_changed, 4) + " · "
                    + fragment.getString(R.string.repo_status_no_upstream));
        });
    }

    @Test
    public void whatAnOperationChangedIsShownEvenIfItNeverAppearedRunning() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);

            screen.runUnseen(repo, () -> {
                RepoScreen.write(repo, "neu.txt", "n\n");
                return null;
            });

            awaitRow(root, "neu.txt");
        });
    }

    @Test
    public void aConflictFromAnOperationThatNeverAppearedRunningIsShown() throws Exception {
        final File repo = divergedBranches();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);

            screen.runUnseen(repo, () -> {
                merge(repo);
                throw new GitFailureException(GitFailureKind.CONFLICT, "Conflict", null);
            });

            // Am alten Stand gemessen, gäbe es keinen Konflikt, und das Banner bliebe aus.
            RepoScreen.awaitBanner(root);
            assertEquals(fragment.getString(R.string.conflicts_open), RepoScreen.bannerAction(root));
            awaitSection(root, sectionTitle(fragment, R.string.repo_section_conflicts, 1));
        });
    }

    @Test
    public void oneFileIsStagedAndUnstagedWithItsButtonOrByTappingIt() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");

        screen.open(repo, (fragment, root) -> {
            awaitRow(root, "datei.txt").findViewById(R.id.toggle).performClick();
            awaitSection(root, sectionTitle(fragment, R.string.repo_section_staged, 1));
            assertEquals(Set.of("datei.txt"), staged(repo));

            row(root, "datei.txt").findViewById(R.id.toggle).performClick();
            awaitSection(root, sectionTitle(fragment, R.string.repo_section_unstaged, 1));
            assertTrue(staged(repo).isEmpty());

            row(root, "datei.txt").performClick();
            awaitSection(root, sectionTitle(fragment, R.string.repo_section_staged, 1));
            assertEquals(Set.of("datei.txt"), staged(repo));

            row(root, "datei.txt").performClick();
            awaitSection(root, sectionTitle(fragment, R.string.repo_section_unstaged, 1));
            assertTrue(staged(repo).isEmpty());
        });
    }

    @Test
    public void aSectionStagesAndUnstagesAllItsFiles() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "eins.txt", "1\n");
        RepoScreen.write(repo, "zwei.txt", "2\n");

        screen.open(repo, (fragment, root) -> {
            final View untracked = awaitSection(root, sectionTitle(fragment, R.string.repo_section_untracked, 2));
            assertEquals(fragment.getString(R.string.repo_stage_all), Taps.text(untracked, R.id.action));

            untracked.findViewById(R.id.action).performClick();

            final View stagedSection = awaitSection(root, sectionTitle(fragment, R.string.repo_section_staged, 2));
            assertEquals(Set.of("eins.txt", "zwei.txt"), staged(repo));
            assertEquals(fragment.getString(R.string.repo_unstage_all), Taps.text(stagedSection, R.id.action));

            stagedSection.findViewById(R.id.action).performClick();

            awaitSection(root, sectionTitle(fragment, R.string.repo_section_untracked, 2));
            assertTrue(staged(repo).isEmpty());
        });
    }

    @Test
    public void aSectionDiscardsOnlyItsOwnFiles() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");
        RepoScreen.write(repo, "neu.txt", "neu\n");

        screen.open(repo, (fragment, root) -> {
            awaitSection(root, sectionTitle(fragment, R.string.repo_section_untracked, 1))
                    .findViewById(R.id.more).performClick();
            Taps.choose(fragment.getString(R.string.repo_discard_section));
            final AlertDialog dialog = Taps.awaitDialog(
                    fragment.getResources().getQuantityString(R.plurals.repo_discard_title_count, 1, 1));
            Taps.confirm(dialog);

            Screens.await(() -> !new File(repo, "neu.txt").exists());
            assertEquals("geändert\n", RepoScreen.read(repo, "datei.txt"));
        });
    }

    @Test
    public void theDifferenceOfAStagedFileAndOfAChangedOneOpenInTheirMode() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "vorgemerkt.txt", "v\n");
        stage(repo, "vorgemerkt.txt");
        RepoScreen.write(repo, "datei.txt", "geändert\n");

        screen.open(repo, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            awaitRow(root, "vorgemerkt.txt").performLongClick();
            Taps.choose(fragment.getString(R.string.repo_file_diff));
            assertDiff(navigation, "vorgemerkt.txt", DiffViewModel.Mode.STAGED);

            navigation.popBackStack();
            row(root, "datei.txt").performLongClick();
            Taps.choose(fragment.getString(R.string.repo_file_diff));
            assertDiff(navigation, "datei.txt", DiffViewModel.Mode.WORKTREE);
        });
    }

    @Test
    public void aNewFileCanBeIgnoredByItselfOrByItsFolder() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "geheim.txt", "g\n");
        RepoScreen.write(repo, "bau/ausgabe.txt", "a\n");

        screen.open(repo, (fragment, root) -> {
            awaitRow(root, "geheim.txt").performLongClick();
            Taps.choose(fragment.getString(R.string.repo_ignore));
            AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.repo_ignore_title));
            assertEquals(fragment.getString(R.string.repo_ignore_file, "geheim.txt"),
                    dialog.getListView().getAdapter().getItem(0).toString());
            Taps.pick(dialog, 0);
            Screens.await(() -> row(root, "geheim.txt") == null);

            awaitRow(root, "ausgabe.txt").performLongClick();
            Taps.choose(fragment.getString(R.string.repo_ignore));
            dialog = Taps.awaitDialog(fragment.getString(R.string.repo_ignore_title));
            assertEquals(fragment.getString(R.string.repo_ignore_folder, "bau/"),
                    dialog.getListView().getAdapter().getItem(1).toString());
            Taps.pick(dialog, 1);
            Screens.await(() -> row(root, "ausgabe.txt") == null);

            assertEquals("/geheim.txt\n/bau/\n", RepoScreen.read(repo, ".gitignore"));
        });
    }

    @Test
    public void theSelectionStagesUnstagesAndDiscardsOnlyWhatIsPicked() throws Exception {
        final File repo = repoWithEveryKindOfChange();

        screen.open(repo, (fragment, root) -> {
            awaitRow(root, "datei.txt").performLongClick();
            Taps.choose(fragment.getString(R.string.repo_file_select));
            awaitSelection(fragment, root, 1);
            assertEquals(fragment.getString(R.string.repo_selection_clear),
                    toolbar(root).getNavigationContentDescription().toString());
            assertEquals(fragment.getString(R.string.discover_row_selected),
                    ViewCompat.getStateDescription(row(root, "datei.txt")).toString());
            assertFalse("Während der Auswahl stehen die Repo-Aktionen nicht da", offers(root, R.id.action_delete_repo));
            assertFalse(offers(root, R.id.action_unstage_selected));
            assertTrue(offers(root, R.id.action_stage_selected));
            // Tippen auf eine Zeile oder ihr Zeichen wählt aus, statt vorzumerken.
            row(root, "vorgemerkt.txt").findViewById(R.id.toggle).performClick();
            awaitSelection(fragment, root, 2);
            row(root, "vorgemerkt.txt").performClick();
            awaitSelection(fragment, root, 1);
            assertNull(ViewCompat.getStateDescription(row(root, "vorgemerkt.txt")));
            assertEquals(Set.of("vorgemerkt.txt"), staged(repo));

            menu(root, R.id.action_select_all_changes);
            awaitSelection(fragment, root, 4);
            menu(root, R.id.action_unstage_selected);
            Screens.await(() -> staged(repo).isEmpty());
            awaitTitle(root, "projekt");
        });
    }

    @Test
    public void discardingTheSelectionAsksAndKeepsItOnCancel() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "datei.txt", "geändert\n");
        RepoScreen.write(repo, "neu.txt", "neu\n");

        screen.open(repo, (fragment, root) -> {
            awaitRow(root, "neu.txt").performLongClick();
            Taps.choose(fragment.getString(R.string.repo_file_select));
            awaitSelection(fragment, root, 1);
            final String title = fragment.getResources().getQuantityString(R.plurals.repo_discard_title_count, 1, 1);

            menu(root, R.id.action_discard_selected);
            Taps.cancel(Taps.awaitDialog(title));

            awaitSelection(fragment, root, 1);
            assertEquals("neu\n", RepoScreen.read(repo, "neu.txt"));

            menu(root, R.id.action_discard_selected);
            Taps.confirm(Taps.awaitDialog(title));

            Screens.await(() -> !new File(repo, "neu.txt").exists());
            awaitTitle(root, "projekt");
            assertEquals("Was nicht ausgewählt war, bleibt", "geändert\n", RepoScreen.read(repo, "datei.txt"));
        });
    }

    @Test
    public void theCrossAndTheBackButtonEndTheSelectionWithoutLeaving() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "neu.txt", "neu\n");

        screen.open(repo, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            select(fragment, root, "neu.txt");

            clickNavigationIcon(root);
            awaitTitle(root, "projekt");
            assertEquals(R.id.repoDetailFragment, navigation.getCurrentDestination().getId());

            select(fragment, root, "neu.txt");
            ((FragmentActivity) fragment.requireActivity()).getOnBackPressedDispatcher().onBackPressed();
            awaitTitle(root, "projekt");
            assertEquals(R.id.repoDetailFragment, navigation.getCurrentDestination().getId());

            // Ohne Auswahl führt der Pfeil zurück.
            clickNavigationIcon(root);
            assertEquals(R.id.localFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void aConflictedFileOffersNoStagingOnlyTheConflictScreen() throws Exception {
        final File repo = conflicted();

        screen.open(repo, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            final View conflicts = awaitSection(root, sectionTitle(fragment, R.string.repo_section_conflicts, 1));
            assertEquals(View.GONE, conflicts.findViewById(R.id.more).getVisibility());
            final View file = row(root, "datei.txt");
            assertEquals(View.GONE, file.findViewById(R.id.toggle).getVisibility());
            assertFalse(file.isClickable());
            assertEquals(fragment.getString(R.string.repo_kind_conflict), Taps.text(file, R.id.detail));
            awaitSummary(root, fragment.getString(R.string.repo_status_conflict) + " · "
                    + fragment.getString(R.string.repo_status_no_upstream));
            assertFalse(offers(root, R.id.action_discard_all));

            file.performLongClick();
            assertEquals(java.util.List.of(fragment.getString(R.string.repo_file_diff)), Taps.menuLabels());
            conflicts.findViewById(R.id.action).performClick();
            assertEquals(R.id.conflictsFragment, navigation.getCurrentDestination().getId());

            navigation.popBackStack();
            menu(root, R.id.action_resolve_conflicts);
            assertEquals(R.id.conflictsFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void theHeaderTellsAheadBehindAndAnOpenMerge() throws Exception {
        final File repo = screen.clonedRepo();
        screen.pushFromElsewhere("fern.txt", "f\n");
        RepoScreen.write(repo, "hier.txt", "h\n");
        SyncRepos.commitAll(repo, "Hier");
        try (Git git = Git.open(repo)) {
            git.fetch().call();
        }

        screen.open(repo, (fragment, root) -> awaitSummary(root, fragment.getString(R.string.repo_status_ahead, 1) + " · "
                + fragment.getString(R.string.repo_status_behind, 1)));

        try (Git git = Git.open(repo)) {
            git.merge().include(git.getRepository().exactRef("refs/remotes/origin/main")).setCommit(false).call();
        }
        screen.open(repo, (fragment, root) -> {
            Screens.await(() -> Taps.text(RepoScreen.header(root), R.id.summary)
                    .contains(fragment.getString(R.string.repo_status_in_progress)));
            assertTrue(offers(root, R.id.action_abort_merge));
            assertFalse(RepoScreen.header(root).findViewById(R.id.branch).isClickable());
        });
    }

    @Test
    public void aDetachedCommitIsNamedAsSuch() throws Exception {
        final File repo = screen.localRepo();
        try (Git git = Git.open(repo)) {
            git.checkout().setName(git.getRepository().resolve("HEAD").getName()).call();
        }

        screen.open(repo, (fragment, root) -> {
            awaitSummary(root, fragment.getString(R.string.repo_status_clean));
            assertTrue(Taps.text(RepoScreen.header(root), R.id.branch).startsWith(
                    fragment.getString(R.string.repo_status_detached, "")));
        });
    }

    @Test
    public void aCleanRepoSaysSoAndOffersNoDiscard() throws Exception {
        final File repo = screen.localRepo();

        screen.open(repo, (fragment, root) -> {
            awaitHeader(root);

            assertEquals(2, Taps.items(root, R.id.list).size());
            assertFalse(offers(root, R.id.action_discard_all));
            assertFalse(offers(root, R.id.action_resolve_conflicts));
            assertFalse(offers(root, R.id.action_abort_merge));
        });
    }

    @Test
    public void aFolderThatIsNoRepoIsShownAsUnreadable() throws Exception {
        final File broken = folder.newFolder("kaputt");
        Files.createDirectories(new File(broken, ".git").toPath());

        screen.open(broken, (fragment, root) -> {
            Screens.await(() -> root.findViewById(R.id.unreadable).getVisibility() == View.VISIBLE);

            assertEquals(View.GONE, root.findViewById(R.id.list).getVisibility());
        });
    }

    /* Hilfen --------------------------------------------------------------------------------------- */

    private File repoWithEveryKindOfChange() throws Exception {
        final File repo = screen.localRepo();
        RepoScreen.write(repo, "weg.txt", "x\n");
        SyncRepos.commitAll(repo, "Mit zweiter Datei");
        RepoScreen.write(repo, "datei.txt", "geändert\n");
        Files.delete(new File(repo, "weg.txt").toPath());
        RepoScreen.write(repo, "vorgemerkt.txt", "v\n");
        stage(repo, "vorgemerkt.txt");
        RepoScreen.write(repo, "unter/neu.txt", "n\n");
        return repo;
    }

    private File conflicted() throws Exception {
        final File repo = divergedBranches();
        merge(repo);
        return repo;
    }

    /** {@code main} (ausgecheckt) und {@code feature} haben dieselbe Zeile verschieden geändert. */
    private File divergedBranches() throws Exception {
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
        return repo;
    }

    private static void merge(
            final File repo
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.merge().include(git.getRepository().exactRef("refs/heads/feature")).call();
        }
    }

    private static void select(
            final Fragment fragment,
            final View root,
            final String name
    ) {
        awaitRow(root, name).performLongClick();
        Taps.choose(fragment.getString(R.string.repo_file_select));
        awaitSelection(fragment, root, 1);
    }

    private static void clickNavigationIcon(
            final View root
    ) {
        final androidx.appcompat.widget.Toolbar bar = toolbar(root);
        for (int index = 0; index < bar.getChildCount(); index += 1) {
            if (bar.getChildAt(index) instanceof android.widget.ImageButton button) {
                button.performClick();
                org.robolectric.shadows.ShadowLooper.idleMainLooper();
                return;
            }
        }
        throw new AssertionError("Kein Zurück-Zeichen in der Kopfleiste");
    }

    private static void awaitSelection(
            final Fragment fragment,
            final View root,
            final int count
    ) {
        awaitTitle(root, fragment.getString(R.string.repo_selected_count, count));
        // Die Kopfleiste zeigt die Zahl sofort, die Zeilen werden erst nach dem Vergleich im Hintergrund neu gebunden.
        final String selected = fragment.getString(R.string.discover_row_selected);
        Screens.await(() -> Taps.items(root, R.id.list).stream()
                .filter(item -> selected.contentEquals(String.valueOf(ViewCompat.getStateDescription(item)))).count() == count);
    }

    private static void awaitTitle(
            final View root,
            final String title
    ) {
        Screens.await(() -> String.valueOf(toolbar(root).getTitle()).equals(title));
    }

    private static void assertDiff(
            final TestNavHostController navigation,
            final String path,
            final DiffViewModel.Mode mode
    ) {
        assertEquals(R.id.diffFragment, navigation.getCurrentDestination().getId());
        final android.os.Bundle arguments = navigation.getCurrentBackStackEntry().getArguments();
        assertEquals(path, arguments.getString("path"));
        assertEquals(mode.name(), arguments.getString("mode"));
    }

    private static String sectionTitle(
            final Fragment fragment,
            final int section,
            final int count
    ) {
        return fragment.getString(R.string.repo_section_title, fragment.getString(section), count);
    }

    private static void stage(
            final File repo,
            final String path
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern(path).call();
        }
    }

    private static Set<String> staged(
            final File repo
    ) {
        try (Git git = Git.open(repo)) {
            final org.eclipse.jgit.api.Status status = git.status().call();
            final Set<String> staged = new java.util.HashSet<>(status.getAdded());
            staged.addAll(status.getChanged());
            staged.addAll(status.getRemoved());
            return staged;
        } catch (final Exception failure) {
            throw new IllegalStateException(failure);
        }
    }
}
