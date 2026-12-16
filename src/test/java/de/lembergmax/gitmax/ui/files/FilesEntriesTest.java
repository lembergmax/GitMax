package de.lembergmax.gitmax.ui.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;
import androidx.navigation.testing.TestNavHostController;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.advanced.HistoryFragment;
import de.lembergmax.gitmax.ui.search.RepoSearchFragment;

import org.eclipse.jgit.api.Git;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Prüft die Wege aus der Dateiansicht: „In Dateien suchen“ und „Verlauf dieser Datei“. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class FilesEntriesTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        Git.init().setInitialBranch("main").setDirectory(repo).call().close();
        Files.createDirectories(new File(repo, "src").toPath());
        Files.write(new File(repo, "src/App.java").toPath(), "class App {}\n".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void searchInFilesOpensTheSearchForTheWholeRepo() {
        Screens.launch(FilesFragment.class, arguments("src")).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.filesFragment);
            final Toolbar toolbar = fragment.requireView().findViewById(R.id.toolbar);

            toolbar.getMenu().performIdentifierAction(R.id.action_search_content, 0);

            assertEquals(R.id.repoSearchFragment, navigation.getCurrentDestination().getId());
            assertEquals(repo.getAbsolutePath(),
                    navigation.getCurrentBackStackEntry().getArguments().getString(RepoSearchFragment.ARG_DIRECTORY));
        });
    }

    @Test
    public void theMenuOfAFileLeadsToItsHistory() {
        Screens.launch(FilesFragment.class, arguments("src")).onFragment(fragment -> {
            final View root = fragment.requireView();
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.filesFragment);
            Screens.await(() -> row(root, "App.java") != null);

            row(root, "App.java").findViewById(R.id.more).performClick();
            final ListView menu = openMenu();
            final int history = position(menu, R.id.item_history);
            assertTrue(history >= 0);
            menu.performItemClick(menu.getChildAt(history), history, menu.getAdapter().getItemId(history));
            ShadowLooper.idleMainLooper();

            assertEquals(R.id.historyFragment, navigation.getCurrentDestination().getId());
            final Bundle opened = navigation.getCurrentBackStackEntry().getArguments();
            assertEquals(repo.getAbsolutePath(), opened.getString(HistoryFragment.ARG_DIRECTORY));
            assertEquals("src/App.java", opened.getString(HistoryFragment.ARG_PATH));
        });
    }

    @Test
    public void aFolderOffersNoFileHistory() {
        Screens.launch(FilesFragment.class, arguments("")).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> row(root, "src") != null);

            row(root, "src").findViewById(R.id.more).performClick();

            final ListView menu = openMenu();
            assertFalse(position(menu, R.id.item_history) >= 0);
            assertTrue(position(menu, R.id.item_delete) >= 0);
        });
    }

    private Bundle arguments(
            final String path
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(FilesFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(FilesFragment.ARG_PATH, path);
        return arguments;
    }

    private ListView openMenu() {
        final PopupWindow popup = shadowOf(app).getLatestPopupWindow();
        assertNotNull(popup);
        final ListView menu = findList(popup.getContentView());
        menu.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        menu.layout(0, 0, 1080, 2000);
        return menu;
    }

    private static int position(
            final ListView menu,
            final int item
    ) {
        for (int index = 0; index < menu.getAdapter().getCount(); index += 1) {
            if (((MenuItem) menu.getAdapter().getItem(index)).getItemId() == item) {
                return index;
            }
        }
        return -1;
    }

    private static ListView findList(
            final View view
    ) {
        if (view instanceof ListView list) {
            return list;
        }
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index += 1) {
                final ListView found = findList(group.getChildAt(index));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static View row(
            final View root,
            final String name
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = root.findViewById(R.id.list);
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
        for (int index = 0; index < list.getChildCount(); index += 1) {
            final View row = list.getChildAt(index);
            if (((TextView) row.findViewById(R.id.name)).getText().toString().equals(name)) {
                return row;
            }
        }
        return null;
    }
}
