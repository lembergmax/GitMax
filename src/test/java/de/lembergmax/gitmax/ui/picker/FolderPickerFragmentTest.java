package de.lembergmax.gitmax.ui.picker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.testing.TestNavHostController;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentFolderPickerBinding;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.util.List;
import java.util.stream.Collectors;

/** Prüft die Ordnerauswahl: Liste, Wechsel in Unterordner, Anlegen, Auswählen und die Leer- und Fehlerzustände. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class FolderPickerFragmentTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    @Test
    public void theFoldersAreListedSortedWithoutHiddenOnesAndReposAreMarked() throws Exception {
        final File root = folder.newFolder("wurzel");
        new File(root, "beta").mkdir();
        new File(root, "Alpha").mkdir();
        new File(root, ".versteckt").mkdir();
        new File(root, "repo/.git").mkdirs();

        Screens.launch(FolderPickerFragment.class, start(root)).onFragment(fragment -> {
            final FolderPickerViewModel viewModel = new ViewModelProvider(fragment).get(FolderPickerViewModel.class);

            Screens.await(() -> viewModel.listing().getValue() != null);
            final FolderPickerViewModel.Listing listing = viewModel.listing().getValue();
            assertEquals(root, listing.directory());
            assertEquals(FolderPickerViewModel.Type.UP, listing.entries().get(0).type());
            final List<String> names = listing.entries().stream()
                    .filter(entry -> entry.type() == FolderPickerViewModel.Type.FOLDER)
                    .map(FolderPickerViewModel.Entry::label)
                    .collect(Collectors.toList());
            assertEquals(List.of("Alpha", "beta", "repo"), names);
            assertTrue(listing.entries().stream().filter(FolderPickerViewModel.Entry::isRepo).map(FolderPickerViewModel.Entry::label)
                    .collect(Collectors.toList()).equals(List.of("repo")));
            assertEquals(root.getAbsolutePath(), FragmentFolderPickerBinding.bind(fragment.requireView()).toolbar.getSubtitle().toString());
        });
    }

    @Test
    public void aFolderWithoutSubfoldersShowsTheEmptyHint() throws Exception {
        final File root = folder.newFolder("leer");

        Screens.launch(FolderPickerFragment.class, start(root)).onFragment(fragment -> {
            final FragmentFolderPickerBinding binding = FragmentFolderPickerBinding.bind(fragment.requireView());

            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
        });
    }

    @Test
    public void tappingAFolderOpensItAndTheUpEntryGoesBack() throws Exception {
        final File root = folder.newFolder("wurzel");
        new File(root, "innen/tiefer").mkdirs();

        Screens.launch(FolderPickerFragment.class, start(root)).onFragment(fragment -> {
            final FragmentFolderPickerBinding binding = FragmentFolderPickerBinding.bind(fragment.requireView());
            final FolderPickerViewModel viewModel = new ViewModelProvider(fragment).get(FolderPickerViewModel.class);
            Screens.await(() -> viewModel.listing().getValue() != null);
            layOut(binding.list);

            // Zeile 0 ist „Nach oben“, Zeile 1 der Ordner „innen“.
            binding.list.getChildAt(1).performClick();
            Screens.await(() -> new File(root, "innen").equals(viewModel.listing().getValue().directory()));

            layOut(binding.list);
            binding.list.getChildAt(0).performClick();
            Screens.await(() -> root.equals(viewModel.listing().getValue().directory()));
        });
    }

    @Test
    public void selectingTheFolderReportsItsPathAndGoesBack() throws Exception {
        final File root = folder.newFolder("ziel");
        final String[] reported = new String[1];

        Screens.launch(FolderPickerFragment.class, start(root)).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.workspaceFragment);
            navigation.navigate(R.id.folderPickerFragment);
            fragment.getParentFragmentManager().setFragmentResultListener(FolderPickerFragment.RESULT_KEY, fragment.getViewLifecycleOwner(),
                    (key, result) -> reported[0] = result.getString(FolderPickerFragment.RESULT_PATH));
            final FragmentFolderPickerBinding binding = FragmentFolderPickerBinding.bind(fragment.requireView());
            final FolderPickerViewModel viewModel = new ViewModelProvider(fragment).get(FolderPickerViewModel.class);
            Screens.await(() -> viewModel.listing().getValue() != null);

            binding.select.performClick();

            assertEquals(root.getAbsolutePath(), reported[0]);
            assertEquals(R.id.workspaceFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void aValidNameCreatesTheFolderAndOpensIt() throws Exception {
        final File root = folder.newFolder("wurzel");

        Screens.launch(FolderPickerFragment.class, start(root)).onFragment(fragment -> {
            final FragmentFolderPickerBinding binding = FragmentFolderPickerBinding.bind(fragment.requireView());
            final FolderPickerViewModel viewModel = new ViewModelProvider(fragment).get(FolderPickerViewModel.class);
            Screens.await(() -> viewModel.listing().getValue() != null);

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_new_folder, 0);
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            ((EditText) dialog.findViewById(R.id.name_input)).setText("  neuer ordner  ");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> new File(root, "neuer ordner").equals(viewModel.listing().getValue().directory()));
            assertTrue(new File(root, "neuer ordner").isDirectory());
            assertFalse(dialog.isShowing());
        });
    }

    @Test
    public void anInvalidNameKeepsTheDialogOpenWithAnError() throws Exception {
        final File root = folder.newFolder("wurzel");

        Screens.launch(FolderPickerFragment.class, start(root)).onFragment(fragment -> {
            final FragmentFolderPickerBinding binding = FragmentFolderPickerBinding.bind(fragment.requireView());
            final FolderPickerViewModel viewModel = new ViewModelProvider(fragment).get(FolderPickerViewModel.class);
            Screens.await(() -> viewModel.listing().getValue() != null);

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_new_folder, 0);
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            ((EditText) dialog.findViewById(R.id.name_input)).setText("a/b");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            assertTrue(dialog.isShowing());
            assertNotNull(((com.google.android.material.textfield.TextInputLayout) dialog.findViewById(R.id.name_layout)).getError());
        });
    }

    @Test
    public void createFolderRefusesInvalidAndExistingNames() throws Exception {
        final File root = folder.newFolder("wurzel");
        new File(root, "da").mkdir();

        Screens.launch(FolderPickerFragment.class, start(root)).onFragment(fragment -> {
            final FolderPickerViewModel viewModel = new ViewModelProvider(fragment).get(FolderPickerViewModel.class);
            Screens.await(() -> viewModel.listing().getValue() != null);

            viewModel.createFolder("ungültig:name");
            Screens.await(() -> snackbarText(fragment).equals(fragment.getString(R.string.picker_error_name)));

            viewModel.createFolder("da");
            Screens.await(() -> snackbarText(fragment).equals(fragment.getString(R.string.picker_error_exists)));
        });
    }

    @Test
    public void anUnreadableFolderIsReported() {
        Screens.launch(FolderPickerFragment.class, start(folder.getRoot())).onFragment(fragment -> {
            final FolderPickerViewModel viewModel = new ViewModelProvider(fragment).get(FolderPickerViewModel.class);
            Screens.await(() -> viewModel.listing().getValue() != null);

            viewModel.open(new File(folder.getRoot(), "gibt-es-nicht"));

            Screens.await(() -> fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text) != null);
        });
    }

    @Test
    public void theVolumeListHasNoSelectableFolderAndNoNewFolderAction() {
        Screens.launch(FolderPickerFragment.class, start(folder.getRoot())).onFragment(fragment -> {
            final FragmentFolderPickerBinding binding = FragmentFolderPickerBinding.bind(fragment.requireView());
            final FolderPickerViewModel viewModel = new ViewModelProvider(fragment).get(FolderPickerViewModel.class);
            Screens.await(() -> viewModel.listing().getValue() != null);

            viewModel.showVolumes();
            ShadowLooper.idleMainLooper();

            assertNull(viewModel.listing().getValue().directory());
            assertFalse(binding.select.isEnabled());
            assertFalse(binding.toolbar.getMenu().findItem(R.id.action_new_folder).isVisible());
        });
    }

    private static String snackbarText(
            final FolderPickerFragment fragment
    ) {
        final android.widget.TextView text = fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text);
        return text == null ? "" : text.getText().toString();
    }

    private static Bundle start(
            final File directory
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(FolderPickerFragment.ARG_START_PATH, directory.getAbsolutePath());
        return arguments;
    }

    private static void layOut(
            final RecyclerView list
    ) {
        ShadowLooper.idleMainLooper();
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 2000);
    }
}
