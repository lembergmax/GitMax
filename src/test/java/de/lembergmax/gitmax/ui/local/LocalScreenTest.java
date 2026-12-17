package de.lembergmax.gitmax.ui.local;

import static de.lembergmax.gitmax.ui.local.LocalScreen.awaitNames;
import static de.lembergmax.gitmax.ui.local.LocalScreen.awaitRow;
import static de.lembergmax.gitmax.ui.local.LocalScreen.fact;
import static de.lembergmax.gitmax.ui.local.LocalScreen.menu;
import static de.lembergmax.gitmax.ui.local.LocalScreen.offers;
import static de.lembergmax.gitmax.ui.local.LocalScreen.row;
import static de.lembergmax.gitmax.ui.local.LocalScreen.title;
import static de.lembergmax.gitmax.ui.local.LocalScreen.toolbar;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.widget.SearchView;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.lifecycle.Lifecycle;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.chip.Chip;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Snackbars;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;
import de.lembergmax.gitmax.ui.picker.FolderPickerFragment;
import de.lembergmax.gitmax.ui.repo.RepoDetailFragment;

import org.eclipse.jgit.api.Git;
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
import java.util.List;

/** „Lokal“: die Leerzustände des ersten Starts, die Zeilen mit ihrem Zustand, Filter, Suche, Auswahl und Navigation. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class LocalScreenTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final LocalScreen screen = new LocalScreen(folder);

    @Before
    public void setUp() {
        screen.grantAccess();
    }

    @After
    public void tearDown() {
        AllFilesAccessShadow.grant(true);
        screen.stopOperations();
    }

    /* Erster Start --------------------------------------------------------------------------------- */

    @Test
    public void withoutFileAccessItLeadsToTheSystemSetting() {
        AllFilesAccessShadow.grant(false);

        screen.open((fragment, root) -> {
            awaitEmpty(root, fragment.getString(R.string.local_permission_title));
            assertEquals(fragment.getString(R.string.local_permission_body), Taps.text(root, R.id.empty_body));
            assertEquals(View.GONE, root.findViewById(R.id.empty_secondary).getVisibility());
            assertEquals(View.GONE, root.findViewById(R.id.filter_scroll).getVisibility());

            root.findViewById(R.id.empty_primary).performClick();

            final Intent started = shadowOf(screen.app).getNextStartedActivity();
            assertEquals(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, started.getAction());
            assertEquals("package:" + screen.app.getPackageName(), started.getDataString());
        });
    }

    @Test
    public void aDeviceWithoutTheAppScreenGetsTheGeneralOne() {
        AllFilesAccessShadow.grant(false);
        final ComponentName settings = new ComponentName("com.android.settings", "com.android.settings.AllFiles");
        shadowOf(screen.app.getPackageManager()).addActivityIfNotPresent(settings);
        final IntentFilter filter = new IntentFilter(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        shadowOf(screen.app.getPackageManager()).addIntentFilterForActivity(settings, filter);

        screen.open((fragment, root) -> {
            awaitEmpty(root, fragment.getString(R.string.local_permission_title));
            shadowOf(screen.app).checkActivities(true);

            root.findViewById(R.id.empty_primary).performClick();

            assertEquals(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION,
                    shadowOf(screen.app).getNextStartedActivity().getAction());
        });
    }

    @Test
    public void aDeviceWithoutAnySettingsScreenIsTold() {
        AllFilesAccessShadow.grant(false);

        screen.open((fragment, root) -> {
            awaitEmpty(root, fragment.getString(R.string.local_permission_title));
            shadowOf(screen.app).checkActivities(true);

            root.findViewById(R.id.empty_primary).performClick();

            Snackbars.await(fragment, fragment.getString(R.string.permission_settings_missing));
        });
    }

    @Test
    public void afterGrantingAccessTheReposAppear() throws Exception {
        screen.repo("projekt");
        AllFilesAccessShadow.grant(false);

        try (FragmentScenario<LocalFragment> scenario = Screens.launch(LocalFragment.class)) {
            scenario.onFragment(fragment -> awaitEmpty(fragment.requireView(),
                    fragment.getString(R.string.local_permission_title)));

            AllFilesAccessShadow.grant(true);
            scenario.moveToState(Lifecycle.State.STARTED);
            scenario.moveToState(Lifecycle.State.RESUMED);

            scenario.onFragment(fragment -> {
                awaitNames(fragment.requireView(), "projekt");
                assertEquals(View.GONE, fragment.requireView().findViewById(R.id.empty).getVisibility());
            });
        }
    }

    @Test
    public void theDefaultWorkspaceIsCreatedOnRequest() {
        final File folderGitMax = new File(Environment.getExternalStorageDirectory(), "GitMax");

        screen.open((fragment, root) -> {
            awaitEmpty(root, fragment.getString(R.string.local_workspace_title));
            assertEquals(fragment.getString(R.string.local_workspace_create_default), Taps.text(root, R.id.empty_primary));

            root.findViewById(R.id.empty_primary).performClick();

            awaitEmpty(root, fragment.getString(R.string.local_empty_title));
            assertTrue(folderGitMax.isDirectory());
            assertEquals(List.of(folderGitMax), screen.services.workspace().roots());
            assertEquals(fragment.getString(R.string.local_empty_body, folderGitMax.getAbsolutePath()),
                    Taps.text(root, R.id.empty_body));
        });
    }

    @Test
    public void aFolderThatCannotBeCreatedIsReported() throws Exception {
        final File inTheWay = new File(Environment.getExternalStorageDirectory(), "GitMax");
        Files.createDirectories(inTheWay.getParentFile().toPath());
        Files.write(inTheWay.toPath(), new byte[0]);

        screen.open((fragment, root) -> {
            awaitEmpty(root, fragment.getString(R.string.local_workspace_title));

            root.findViewById(R.id.empty_primary).performClick();

            Snackbars.await(fragment, fragment.getString(R.string.local_workspace_create_failed));
            assertTrue(screen.services.workspace().roots().isEmpty());
        });
    }

    @Test
    public void anotherFolderCanBeChosenAndIsUsed() throws Exception {
        final File chosen = folder.newFolder("eigener");
        SyncRepos.clone(folder.getRoot(), chosen, "projekt");

        screen.open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.localFragment);
            awaitEmpty(root, fragment.getString(R.string.local_workspace_title));
            assertEquals(fragment.getString(R.string.local_workspace_choose_other), Taps.text(root, R.id.empty_secondary));

            root.findViewById(R.id.empty_secondary).performClick();
            assertEquals(R.id.folderPickerFragment, navigation.getCurrentDestination().getId());
            final Bundle result = new Bundle();
            result.putString(FolderPickerFragment.RESULT_PATH, chosen.getAbsolutePath());
            fragment.getParentFragmentManager().setFragmentResult(FolderPickerFragment.RESULT_KEY, result);

            awaitNames(root, "projekt");
            assertEquals(List.of(chosen), screen.services.workspace().roots());
        });
    }

    @Test
    public void anEmptyWorkspaceOffersDiscoverAndALaterScanFindsNewRepos() throws Exception {
        screen.workspace();

        screen.open((fragment, root) -> {
            final BottomNavigationView tabs = LocalScreen.navigationBar(fragment);
            awaitEmpty(root, fragment.getString(R.string.local_empty_title));
            assertFalse(offers(root, R.id.action_update_all));
            assertFalse(offers(root, R.id.action_search));

            root.findViewById(R.id.empty_primary).performClick();
            assertEquals(R.id.discoverFragment, tabs.getSelectedItemId());

            screen.repo("spaeter");
            root.findViewById(R.id.empty_secondary).performClick();
            awaitNames(root, "spaeter");
        });
    }

    @Test
    public void theCloneButtonOpensDiscover() throws Exception {
        screen.repo("projekt");

        screen.open((fragment, root) -> {
            final BottomNavigationView tabs = LocalScreen.navigationBar(fragment);
            awaitNames(root, "projekt");

            root.findViewById(R.id.fab_clone).performClick();

            assertEquals(R.id.discoverFragment, tabs.getSelectedItemId());
        });
    }

    /* Zeilen --------------------------------------------------------------------------------------- */

    @Test
    public void everyRowShowsItsStateInWordsAndFigures() throws Exception {
        final File ahead = screen.clone("voraus");
        SyncRepos.write(ahead, "neu.txt", "n\n");
        SyncRepos.commitAll(ahead, "Lokal");
        final File behind = screen.clone("zurueck");
        screen.pushFromElsewhere("zurueck", "fern.txt", "f\n");
        try (Git git = Git.open(behind)) {
            git.fetch().call();
        }
        final File diverged = screen.clone("beides");
        screen.pushFromElsewhere("beides", "fern.txt", "f\n");
        SyncRepos.write(diverged, "hier.txt", "h\n");
        SyncRepos.commitAll(diverged, "Lokal");
        try (Git git = Git.open(diverged)) {
            git.fetch().call();
        }
        final File changed = screen.repo("geaendert");
        SyncRepos.write(changed, "datei.txt", "anders\n");
        conflict(screen.repo("konflikt"));
        final File detached = screen.repo("gruppe/los");
        try (Git git = Git.open(detached)) {
            git.checkout().setName(git.getRepository().resolve("HEAD").getName()).call();
        }
        Files.createDirectories(new File(screen.workspace(), "kaputt/.git").toPath());

        screen.open((fragment, root) -> {
            final android.content.res.Resources resources = fragment.getResources();
            Screens.await(() -> {
                final View row = row(root, "geaendert");
                return LocalScreen.names(root).size() == 7 && row != null && fact(row, R.id.changed).equals("1")
                        && !fact(row(root, "konflikt"), R.id.changed).isEmpty();
            });

            assertEquals("1", fact(row(root, "voraus"), R.id.ahead));
            assertEquals("", fact(row(root, "voraus"), R.id.behind));
            assertEquals("main", fact(row(root, "voraus"), R.id.branch));
            assertEquals("voraus, main, " + resources.getQuantityString(R.plurals.local_row_ahead, 1, 1),
                    description(root, "voraus"));
            assertEquals("beides, main, " + resources.getQuantityString(R.plurals.local_row_ahead, 1, 1) + ", "
                    + resources.getQuantityString(R.plurals.local_row_behind, 1, 1), description(root, "beides"));
            assertEquals("1", fact(row(root, "zurueck"), R.id.behind));
            assertEquals("zurueck, main, " + resources.getQuantityString(R.plurals.local_row_behind, 1, 1),
                    description(root, "zurueck"));
            assertEquals("geaendert, main, " + resources.getQuantityString(R.plurals.local_row_changed, 1, 1),
                    description(root, "geaendert"));
            assertTrue(description(root, "konflikt").contains(fragment.getString(R.string.local_row_conflict)));
            assertEquals(fragment.getString(R.string.local_row_detached, head(detached).substring(0, 7)),
                    fact(row(root, "los"), R.id.branch));
            // Ein Repo in einer Gruppe zeigt seinen Pfad, eines direkt im Arbeitsordner nicht.
            assertEquals(View.VISIBLE, row(root, "los").findViewById(R.id.path).getVisibility());
            assertEquals("gruppe/los", Taps.text(row(root, "los"), R.id.path));
            assertEquals(View.GONE, row(root, "voraus").findViewById(R.id.path).getVisibility());
            assertEquals(fragment.getString(R.string.local_row_unreadable), fact(row(root, "kaputt"), R.id.branch));
            assertEquals("kaputt, " + fragment.getString(R.string.local_row_unreadable), description(root, "kaputt"));
        });
    }

    @Test
    public void aCleanRepoIsCalledClean() throws Exception {
        screen.repo("sauber");

        screen.open((fragment, root) -> {
            final View row = awaitRow(root, "sauber");

            assertEquals("sauber, main, " + fragment.getString(R.string.local_row_clean),
                    row.getContentDescription().toString());
        });
    }

    @Test
    public void tappingARowOpensTheRepo() throws Exception {
        final File repo = screen.repo("projekt");

        screen.open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.localFragment);

            awaitRow(root, "projekt").performClick();

            assertEquals(R.id.repoDetailFragment, navigation.getCurrentDestination().getId());
            assertEquals(repo.getAbsolutePath(),
                    navigation.getCurrentBackStackEntry().getArguments().getString(RepoDetailFragment.ARG_DIRECTORY));
        });
    }

    /* Filter und Suche ----------------------------------------------------------------------------- */

    @Test
    public void theFilterChipsCountAndNarrowTheList() throws Exception {
        final File changed = screen.repo("geaendert");
        SyncRepos.write(changed, "datei.txt", "anders\n");
        screen.repo("sauber");
        final File ahead = screen.clone("voraus");
        SyncRepos.write(ahead, "neu.txt", "n\n");
        SyncRepos.commitAll(ahead, "Lokal");
        final File behind = screen.clone("zurueck");
        screen.pushFromElsewhere("zurueck", "fern.txt", "f\n");
        try (Git git = Git.open(behind)) {
            git.fetch().call();
        }
        conflict(screen.repo("konflikt"));

        screen.open((fragment, root) -> {
            final Chip changes = root.findViewById(R.id.filter_changed);
            final String counted = fragment.getString(R.string.local_filter_with_count,
                    fragment.getString(R.string.local_filter_changed), 2);
            Screens.await(() -> changes.getText().toString().equals(counted));
            assertEquals("„Alle“ zeigt keine Zahl", fragment.getString(R.string.local_filter_all),
                    Taps.text(root, R.id.filter_all));

            changes.performClick();
            awaitNames(root, "geaendert", "konflikt");

            root.findViewById(R.id.filter_ahead).performClick();
            awaitNames(root, "voraus");
            assertTrue(((Chip) root.findViewById(R.id.filter_ahead)).isChecked());

            root.findViewById(R.id.filter_behind).performClick();
            awaitNames(root, "zurueck");
            root.findViewById(R.id.filter_conflict).performClick();
            awaitNames(root, "konflikt");

            root.findViewById(R.id.filter_all).performClick();
            Screens.await(() -> LocalScreen.names(root).size() == 5);
        });
    }

    @Test
    public void aFilterWithoutMatchesOffersToShowEverythingAgain() throws Exception {
        screen.repo("sauber");

        screen.open((fragment, root) -> {
            awaitRow(root, "sauber");

            root.findViewById(R.id.filter_conflict).performClick();
            awaitEmpty(root, fragment.getString(R.string.local_no_match_title));
            assertEquals(View.GONE, root.findViewById(R.id.refresh).getVisibility());

            root.findViewById(R.id.empty_primary).performClick();
            awaitNames(root, "sauber");
            assertTrue(((Chip) root.findViewById(R.id.filter_all)).isChecked());
        });
    }

    @Test
    public void theWidgetCanAskForTheReposThatFellBehind() throws Exception {
        screen.repo("sauber");
        final File behind = screen.clone("zurueck");
        screen.pushFromElsewhere("zurueck", "fern.txt", "f\n");
        try (Git git = Git.open(behind)) {
            git.fetch().call();
        }

        screen.open((fragment, root) -> {
            Screens.await(() -> LocalScreen.names(root).size() == 2);

            fragment.getParentFragmentManager().setFragmentResult(LocalFragment.RESULT_SHOW_BEHIND, new Bundle());

            awaitNames(root, "zurueck");
            assertTrue(((Chip) root.findViewById(R.id.filter_behind)).isChecked());
        });
    }

    @Test
    public void theSearchNarrowsByPathAndClosingItShowsEverything() throws Exception {
        screen.repo("alpha");
        screen.repo("gruppe/beta");

        screen.open((fragment, root) -> {
            Screens.await(() -> LocalScreen.names(root).size() == 2);
            final MenuItem search = toolbar(root).getMenu().findItem(R.id.action_search);
            assertTrue(search.expandActionView());
            final SearchView field = (SearchView) search.getActionView();

            field.setQuery("GRUP", false);
            awaitNames(root, "beta");
            field.setQuery("nichts", true);
            awaitEmpty(root, fragment.getString(R.string.local_no_match_title));

            root.findViewById(R.id.empty_primary).performClick();
            Screens.await(() -> LocalScreen.names(root).size() == 2);
            assertFalse("„Alle anzeigen“ schließt auch die Suche", search.isActionViewExpanded());

            assertTrue(search.expandActionView());
            field.setQuery("alp", false);
            awaitNames(root, "alpha");
            search.collapseActionView();
            Screens.await(() -> LocalScreen.names(root).size() == 2);
        });
    }

    @Test
    public void afterComingBackTheListAndTheSearchFieldStillAgree() throws Exception {
        screen.repo("alpha");
        screen.repo("beta");

        screen.open((fragment, root) -> {
            Screens.await(() -> LocalScreen.names(root).size() == 2);
            final MenuItem search = toolbar(root).getMenu().findItem(R.id.action_search);
            assertTrue(search.expandActionView());
            ((SearchView) search.getActionView()).setQuery("alp", false);
            awaitNames(root, "alpha");

            // Wie beim Öffnen eines Repos und Zurückkommen: Die Ansicht entsteht neu, das ViewModel bleibt.
            fragment.getParentFragmentManager().beginTransaction().detach(fragment).commitNow();
            fragment.getParentFragmentManager().beginTransaction().attach(fragment).commitNow();
            ShadowLooper.idleMainLooper();

            final View again = fragment.requireView();
            Screens.await(() -> !LocalScreen.names(again).isEmpty());
            final MenuItem restored = toolbar(again).getMenu().findItem(R.id.action_search);
            final String shownQuery = restored.isActionViewExpanded()
                    ? ((SearchView) restored.getActionView()).getQuery().toString() : "";
            final List<String> expected = shownQuery.isEmpty() ? List.of("alpha", "beta") : List.of("alpha");
            awaitNames(again, expected.toArray(new String[0]));
        });
    }

    /* Auswahl -------------------------------------------------------------------------------------- */

    @Test
    public void aLongPressStartsASelectionThatTapsExtend() throws Exception {
        screen.repo("alpha");
        screen.repo("beta");

        screen.open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.localFragment);
            Screens.await(() -> LocalScreen.names(root).size() == 2);
            assertFalse(offers(root, R.id.action_update_selected));

            row(root, "alpha").performLongClick();
            awaitSelected(fragment, root, 1);
            assertEquals(fragment.getString(R.string.discover_row_selected),
                    ViewCompat.getStateDescription(row(root, "alpha")).toString());
            assertTrue(offers(root, R.id.action_update_selected));
            assertTrue(offers(root, R.id.action_push_selected));
            assertTrue(offers(root, R.id.action_fetch_selected));
            assertFalse(offers(root, R.id.action_update_all));
            assertFalse(offers(root, R.id.action_new_repo));

            row(root, "beta").performClick();
            awaitSelected(fragment, root, 2);
            assertEquals("Ein Tipp wählt aus, statt zu öffnen",
                    R.id.localFragment, navigation.getCurrentDestination().getId());
            row(root, "beta").performClick();
            awaitSelected(fragment, root, 1);

            menu(root, R.id.action_select_all);
            awaitSelected(fragment, root, 2);

            clickNavigationIcon(root);
            Screens.await(() -> title(root).equals(fragment.getString(R.string.local_title)));
            assertTrue(offers(root, R.id.action_new_repo));
        });
    }

    @Test
    public void theBackButtonEndsTheSelection() throws Exception {
        screen.repo("alpha");

        screen.open((fragment, root) -> {
            awaitRow(root, "alpha").performLongClick();
            awaitSelected(fragment, root, 1);

            ((FragmentActivity) fragment.requireActivity()).getOnBackPressedDispatcher().onBackPressed();

            Screens.await(() -> title(root).equals(fragment.getString(R.string.local_title)));
            assertFalse(offers(root, R.id.action_update_selected));
        });
    }

    @Test
    public void aDeletedRepoIsReported() throws Exception {
        screen.repo("alpha");

        screen.open((fragment, root) -> {
            awaitRow(root, "alpha");

            fragment.getParentFragmentManager().setFragmentResult(RepoDetailFragment.RESULT_DELETED_KEY, new Bundle());

            Snackbars.await(fragment, fragment.getString(R.string.repo_deleted));
        });
    }

    /* Hilfen --------------------------------------------------------------------------------------- */

    private static void awaitEmpty(
            final View root,
            final String title
    ) {
        Screens.await(() -> root.findViewById(R.id.empty).getVisibility() == View.VISIBLE
                && ((TextView) root.findViewById(R.id.empty_title)).getText().toString().equals(title));
    }

    /** Die Kopfleiste zeigt die Zahl sofort, die Zeilen werden erst nach dem Vergleich im Hintergrund neu gebunden. */
    private static void awaitSelected(
            final Fragment fragment,
            final View root,
            final int count
    ) {
        final String selected = fragment.getString(R.string.discover_row_selected);
        Screens.await(() -> title(root).equals(fragment.getString(R.string.local_selected_count, count))
                && Taps.items(root, R.id.list).stream()
                        .filter(item -> selected.contentEquals(String.valueOf(ViewCompat.getStateDescription(item)))).count() == count);
    }

    private static String description(
            final View root,
            final String name
    ) {
        final View row = row(root, name);
        assertNotNull(name, row);
        return row.getContentDescription().toString();
    }

    private static void clickNavigationIcon(
            final View root
    ) {
        final androidx.appcompat.widget.Toolbar bar = toolbar(root);
        for (int index = 0; index < bar.getChildCount(); index += 1) {
            if (bar.getChildAt(index) instanceof ImageButton button) {
                button.performClick();
                ShadowLooper.idleMainLooper();
                return;
            }
        }
        throw new AssertionError("Kein Schließen-Zeichen in der Kopfleiste");
    }

    private static String head(
            final File repo
    ) {
        try (Git git = Git.open(repo)) {
            return git.getRepository().resolve("HEAD").getName();
        } catch (final java.io.IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static void conflict(
            final File repo
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("feature").call();
        }
        SyncRepos.write(repo, "datei.txt", "dort\n");
        SyncRepos.commitAll(repo, "Dort");
        try (Git git = Git.open(repo)) {
            git.checkout().setName("main").call();
        }
        SyncRepos.write(repo, "datei.txt", "hier\n");
        SyncRepos.commitAll(repo, "Hier");
        try (Git git = Git.open(repo)) {
            git.merge().include(git.getRepository().exactRef("refs/heads/feature")).call();
        }
    }
}
