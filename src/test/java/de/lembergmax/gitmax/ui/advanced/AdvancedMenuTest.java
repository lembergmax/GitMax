package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.os.Bundle;
import android.view.View;

import androidx.navigation.testing.TestNavHostController;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Taps;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** Der Bereich „Erweitert“: jeder Eintrag führt zu seinem Bildschirm und nimmt das Repo mit. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class AdvancedMenuTest {

    private static final String DIRECTORY = "/repos/projekt";

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();

    @Test
    public void everyEntryOpensItsScreenForTheRepo() {
        final Bundle arguments = new Bundle();
        arguments.putString(AdvancedFragment.ARG_DIRECTORY, DIRECTORY);

        Screens.launch(AdvancedFragment.class, arguments).onFragment(fragment -> {
            final View root = fragment.requireView();
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.advancedFragment);

            assertOpens(navigation, root, R.string.advanced_history, R.id.historyFragment, HistoryFragment.ARG_DIRECTORY, null);
            assertOpens(navigation, root, R.string.branches_title, R.id.advancedListFragment,
                    AdvancedListFragment.ARG_DIRECTORY, ListSources.BRANCHES);
            assertOpens(navigation, root, R.string.reflog_title, R.id.advancedListFragment,
                    AdvancedListFragment.ARG_DIRECTORY, ListSources.REFLOG);
            assertOpens(navigation, root, R.string.stash_title, R.id.advancedListFragment,
                    AdvancedListFragment.ARG_DIRECTORY, ListSources.STASH);
            assertOpens(navigation, root, R.string.tags_title, R.id.advancedListFragment,
                    AdvancedListFragment.ARG_DIRECTORY, ListSources.TAGS);
            assertOpens(navigation, root, R.string.remotes_title, R.id.advancedListFragment,
                    AdvancedListFragment.ARG_DIRECTORY, ListSources.REMOTES);
            assertOpens(navigation, root, R.string.conflicts_title, R.id.conflictsFragment, ConflictsFragment.ARG_DIRECTORY, null);
            assertOpens(navigation, root, R.string.tools_title, R.id.repoToolsFragment, RepoToolsFragment.ARG_DIRECTORY, null);
        });
    }

    private void assertOpens(
            final TestNavHostController navigation,
            final View root,
            final int title,
            final int destination,
            final String directoryKey,
            final String kind
    ) {
        navigation.setCurrentDestination(R.id.advancedFragment);

        Taps.item(root, R.id.list, R.id.title, app.getString(title)).findViewById(R.id.row).performClick();

        assertEquals(destination, navigation.getCurrentDestination().getId());
        final Bundle opened = navigation.getCurrentBackStackEntry().getArguments();
        assertEquals(DIRECTORY, opened.getString(directoryKey));
        assertEquals(kind, opened.getString(AdvancedListFragment.ARG_KIND));
    }
}
