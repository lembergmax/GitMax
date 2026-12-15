package de.lembergmax.gitmax.ui.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;

import androidx.navigation.testing.TestNavHostController;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentWorkspaceBinding;
import de.lembergmax.gitmax.storage.WorkspaceStore;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.picker.FolderPickerFragment;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPopupMenu;

import java.io.File;

/** Prüft die Arbeitsordner: Leerzustand, Liste, Menü je Ordner (Standard, Entfernen mit Rückgängig), Hinzufügen und die Freigabe. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class WorkspaceFragmentTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private WorkspaceStore workspace;

    @Before
    public void setUp() {
        workspace = ServiceLocator.from(app).workspace();
    }

    @Test
    public void withoutAFolderTheEmptyStateShows() {
        Screens.launch(WorkspaceFragment.class).onFragment(fragment -> {
            final FragmentWorkspaceBinding binding = FragmentWorkspaceBinding.bind(fragment.requireView());

            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
        });
    }

    @Test
    public void everyFolderIsListed() throws Exception {
        workspace.addRoot(folder.newFolder("eins"));
        workspace.addRoot(folder.newFolder("zwei"));

        Screens.launch(WorkspaceFragment.class).onFragment(fragment -> {
            final FragmentWorkspaceBinding binding = FragmentWorkspaceBinding.bind(fragment.requireView());

            Screens.await(() -> binding.list.getAdapter().getItemCount() == 2);
            layOut(binding.list);
            assertEquals(View.GONE, binding.empty.getVisibility());
            assertEquals(2, binding.list.getChildCount());
        });
    }

    @Test
    public void theMenuCanMakeAFolderTheDefault() throws Exception {
        workspace.addRoot(folder.newFolder("eins"));
        final File second = folder.newFolder("zwei");
        workspace.addRoot(second);

        Screens.launch(WorkspaceFragment.class).onFragment(fragment -> {
            final FragmentWorkspaceBinding binding = FragmentWorkspaceBinding.bind(fragment.requireView());
            Screens.await(() -> binding.list.getAdapter().getItemCount() == 2);
            layOut(binding.list);

            clickMenuItem(binding.list.getChildAt(1), R.id.action_make_default);

            Screens.await(() -> workspace.defaultTarget().map(second.getAbsoluteFile()::equals).orElse(false));
        });
    }

    @Test
    public void removingAFolderOffersToUndo() throws Exception {
        final File only = folder.newFolder("eins");
        workspace.addRoot(only);

        Screens.launch(WorkspaceFragment.class).onFragment(fragment -> {
            final FragmentWorkspaceBinding binding = FragmentWorkspaceBinding.bind(fragment.requireView());
            Screens.await(() -> binding.list.getAdapter().getItemCount() == 1);
            layOut(binding.list);

            clickMenuItem(binding.list.getChildAt(0), R.id.action_remove);

            Screens.await(() -> workspace.roots().isEmpty());
            final View undo = fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_action);
            assertNotNull(undo);
            undo.performClick();
            Screens.await(() -> workspace.roots().contains(only.getAbsoluteFile()));
        });
    }

    @Test
    public void theAddButtonOpensTheFolderPicker() {
        Screens.launch(WorkspaceFragment.class).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.workspaceFragment);

            FragmentWorkspaceBinding.bind(fragment.requireView()).fabAdd.performClick();

            assertEquals(R.id.folderPickerFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void aFolderChosenInThePickerIsAdded() throws Exception {
        final File chosen = folder.newFolder("neu");

        Screens.launch(WorkspaceFragment.class).onFragment(fragment -> {
            choose(fragment, chosen);

            Screens.await(() -> workspace.roots().contains(chosen.getAbsoluteFile()));
        });
    }

    @Test
    public void addingAFolderTwiceTellsTheUser() throws Exception {
        final File chosen = folder.newFolder("doppelt");
        workspace.addRoot(chosen);

        Screens.launch(WorkspaceFragment.class).onFragment(fragment -> {
            choose(fragment, chosen);

            Screens.await(() -> fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text) != null);
        });
    }

    @Test
    public void withoutTheAllFilesGrantTheBannerShowsAndLeadsToTheSettings() {
        AllFilesAccessShadow.grant(false);

        Screens.launch(WorkspaceFragment.class).onFragment(fragment -> {
            final FragmentWorkspaceBinding binding = FragmentWorkspaceBinding.bind(fragment.requireView());
            assertEquals(View.VISIBLE, binding.permissionBanner.getVisibility());
            assertEquals(View.VISIBLE, binding.permissionAction.getVisibility());

            binding.permissionAction.performClick();

            final Intent started = shadowOf((Application) fragment.requireContext().getApplicationContext()).getNextStartedActivity();
            assertNotNull(started);
            assertEquals(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, started.getAction());
        });
    }

    @Test
    public void withTheGrantTheBannerStaysHidden() {
        AllFilesAccessShadow.grant(true);

        Screens.launch(WorkspaceFragment.class).onFragment(fragment -> {
            final FragmentWorkspaceBinding binding = FragmentWorkspaceBinding.bind(fragment.requireView());

            assertEquals(View.GONE, binding.permissionBanner.getVisibility());
            assertFalse(binding.permissionAction.getVisibility() == View.VISIBLE);
        });
    }

    private static void choose(
            final WorkspaceFragment fragment,
            final File chosen
    ) {
        final Bundle result = new Bundle();
        result.putString(FolderPickerFragment.RESULT_PATH, chosen.getAbsolutePath());
        fragment.getParentFragmentManager().setFragmentResult(FolderPickerFragment.RESULT_KEY, result);
    }

    private static void clickMenuItem(
            final View row,
            final int itemId
    ) {
        row.findViewById(R.id.more).performClick();
        final ShadowPopupMenu popup = shadowOf(ShadowPopupMenu.getLatestPopupMenu());
        assertNotNull(popup);
        popup.getOnMenuItemClickListener().onMenuItemClick(ShadowPopupMenu.getLatestPopupMenu().getMenu().findItem(itemId));
    }

    private static void layOut(
            final RecyclerView list
    ) {
        ShadowLooper.idleMainLooper();
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 2000);
    }
}
