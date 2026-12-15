package de.lembergmax.gitmax.ui.repo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupWindow;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.appbar.MaterialToolbar;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentRepoDetailBinding;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.eclipse.jgit.api.Git;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Prüft die Änderungsliste eines Repos: Ignorieren, Verwerfen mit Rückgängig und die Mehrfachauswahl. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class RepoDetailChangesTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            write("datei.txt", "original\n");
            git.add().addFilepattern("datei.txt").call();
            git.commit().setMessage("Start").setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
        }
    }

    @Test
    public void ignoringAFileByItsTypeWritesTheGitignoreAndHidesTheFile() throws Exception {
        write("logs/debug.log", "x\n");

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final View row = awaitRow(binding, "debug.log");

            openFileMenu(row, 3);
            final AlertDialog dialog = awaitDialog();
            final ListView choices = dialog.getListView();
            // Datei, Ordner, Endung
            assertEquals(3, choices.getCount());
            choices.performItemClick(null, 2, 0L);

            Screens.await(() -> new File(repo, ".gitignore").isFile());
            assertEquals("*.log\n", read(".gitignore"));
            Screens.await(() -> findRow(binding, "debug.log") == null);
        });
    }

    @Test
    public void ignoringTheSameTypeTwiceDoesNotWriteItTwice() throws Exception {
        write("a.log", "x\n");
        write("b.log", "x\n");

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final RepoDetailViewModel viewModel = new androidx.lifecycle.ViewModelProvider(fragment).get(RepoDetailViewModel.class);

            viewModel.ignore("*.log");
            Screens.await(() -> new File(repo, ".gitignore").isFile());
            viewModel.ignore("*.log");
            Screens.await(() -> findRow(binding, "a.log") == null && findRow(binding, "b.log") == null);

            assertEquals("*.log\n", read(".gitignore"));
        });
    }

    @Test
    public void discardingAFileOffersToUndoIt() throws Exception {
        write("datei.txt", "geändert\n");

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final View row = awaitRow(binding, "datei.txt");

            openFileMenu(row, 1);
            final AlertDialog dialog = awaitDialog();
            assertTrue(((TextView) dialog.findViewById(android.R.id.message)).getText().toString().contains(fragment.getString(R.string.repo_discard_body_undo)));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> read("datei.txt").equals("original\n"));
            Screens.await(() -> fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_action) != null);
            fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_action).performClick();
            Screens.await(() -> read("datei.txt").equals("geändert\n"));
        });
    }

    @Test
    public void severalFilesCanBeSelectedAndStagedTogether() throws Exception {
        write("eins.txt", "1\n");
        write("zwei.txt", "2\n");

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final View first = awaitRow(binding, "eins.txt");

            openFileMenu(first, 2);
            final MaterialToolbar toolbar = binding.toolbar;
            Screens.await(() -> toolbar.getTitle().toString().equals(fragment.getString(R.string.repo_selected_count, 1)));
            findRow(binding, "zwei.txt").performClick();
            Screens.await(() -> toolbar.getTitle().toString().equals(fragment.getString(R.string.repo_selected_count, 2)));
            assertTrue(toolbar.getMenu().findItem(R.id.action_stage_selected).isVisible());
            assertFalse(toolbar.getMenu().findItem(R.id.action_unstage_selected).isVisible());

            toolbar.getMenu().performIdentifierAction(R.id.action_stage_selected, 0);

            Screens.await(() -> stagedCount() == 2);
            assertEquals(repo.getName(), toolbar.getTitle().toString());
        });
    }

    @Test
    public void discardingAllChangesFromTheMenuAsksFirstAndThenRestoresTheRepo() throws Exception {
        write("datei.txt", "geändert\n");
        write("neu.txt", "neu\n");

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            awaitRow(binding, "datei.txt");

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_discard_all, 0);
            final AlertDialog dialog = awaitDialog();
            assertNotNull(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> read("datei.txt").equals("original\n") && !new File(repo, "neu.txt").exists());
            Screens.await(() -> binding.toolbar.getMenu().findItem(R.id.action_undo_discard).isVisible());
            binding.toolbar.getMenu().performIdentifierAction(R.id.action_undo_discard, 0);
            Screens.await(() -> new File(repo, "neu.txt").exists());
        });
    }

    private static AlertDialog awaitDialog() {
        Screens.await(() -> ShadowDialog.getLatestDialog() != null);
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    @Test
    public void aRepoWithAnOriginCanBeOpenedInTheBrowserAndItsLinkCopied() throws Exception {
        try (Git git = Git.open(repo)) {
            git.remoteAdd().setName("origin").setUri(new org.eclipse.jgit.transport.URIish("https://github.com/max/projekt.git")).call();
        }

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            Screens.await(() -> binding.toolbar.getMenu().findItem(R.id.action_open_web).isVisible());
            assertTrue(binding.toolbar.getMenu().findItem(R.id.action_copy_link).isVisible());

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_open_web, 0);
            final android.content.Intent started = shadowOf(app).getNextStartedActivity();
            assertNotNull(started);
            assertEquals(android.content.Intent.ACTION_VIEW, started.getAction());
            assertEquals("https://github.com/max/projekt", started.getDataString());

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_copy_link, 0);
            final android.content.ClipboardManager clipboard = app.getSystemService(android.content.ClipboardManager.class);
            assertEquals("https://github.com/max/projekt", clipboard.getPrimaryClip().getItemAt(0).getText().toString());
        });
    }

    @Test
    public void aRepoWithoutAnOriginHasNoWebActions() throws Exception {
        write("neu.txt", "neu\n");

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            awaitRow(binding, "neu.txt");

            assertFalse(binding.toolbar.getMenu().findItem(R.id.action_open_web).isVisible());
            assertFalse(binding.toolbar.getMenu().findItem(R.id.action_copy_link).isVisible());
        });
    }

    private Bundle arguments() {
        final Bundle arguments = new Bundle();
        arguments.putString(RepoDetailFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        return arguments;
    }

    private int stagedCount() {
        try (Git git = Git.open(repo)) {
            return git.status().call().getAdded().size();
        } catch (final Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private View awaitRow(
            final FragmentRepoDetailBinding binding,
            final String name
    ) {
        Screens.await(() -> findRow(binding, name) != null);
        return findRow(binding, name);
    }

    private static View findRow(
            final FragmentRepoDetailBinding binding,
            final String name
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = binding.list;
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
        for (int index = 0; index < list.getChildCount(); index += 1) {
            final View row = list.getChildAt(index);
            final TextView title = row.findViewById(R.id.name);
            if (title != null && title.getText().toString().equals(name)) {
                return row;
            }
        }
        return null;
    }

    /** Öffnet das Menü einer Zeile (langes Drücken) und tippt den Eintrag an der Stelle {@code position} an. */
    private void openFileMenu(
            final View row,
            final int position
    ) {
        row.performLongClick();
        final PopupWindow popup = shadowOf(app).getLatestPopupWindow();
        assertNotNull(popup);
        final ListView list = findList(popup.getContentView());
        assertNotNull(list);
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 2000);
        list.performItemClick(list.getChildAt(position), position, list.getAdapter().getItemId(position));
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

    private void write(
            final String path,
            final String content
    ) throws Exception {
        final File file = new File(repo, path);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private String read(
            final String path
    ) {
        try {
            return new String(Files.readAllBytes(new File(repo, path).toPath()), StandardCharsets.UTF_8);
        } catch (final java.io.IOException unreadable) {
            return "";
        }
    }
}
