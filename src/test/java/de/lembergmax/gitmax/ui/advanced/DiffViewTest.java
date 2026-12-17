package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.Git;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.util.List;

/** Die Diff-Ansicht ohne Auswahl: nebeneinander oder untereinander, große Schrift und die Fälle ohne Zeilen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class DiffViewTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = AdvancedRepo.create(folder.newFolder("projekt"));
    }

    @Test
    @Config(qualifiers = "w800dp-h900dp")
    public void aWideWindowShowsBothSidesUntilTheyAreSwitchedOff() throws Exception {
        SyncRepos.write(repo, AdvancedRepo.FILE, "zwei\n");

        open(AdvancedRepo.FILE, DiffViewModel.Mode.WORKTREE, (fragment, root) -> {
            final Toolbar toolbar = root.findViewById(R.id.toolbar);
            assertTrue(toolbar.getMenu().findItem(R.id.action_side_by_side).isVisible());
            assertTrue(toolbar.getMenu().findItem(R.id.action_side_by_side).isChecked());
            Screens.await(() -> shows(root, R.id.right_text, "zwei"));
            assertEquals("+1 −1 · datei.txt", toolbar.getSubtitle().toString());

            toolbar.getMenu().performIdentifierAction(R.id.action_side_by_side, 0);

            Screens.await(() -> shows(root, R.id.text, "zwei") && !shows(root, R.id.right_text, "zwei"));

            toolbar.getMenu().performIdentifierAction(R.id.action_side_by_side, 0);
            Screens.await(() -> shows(root, R.id.right_text, "zwei"));
        });
    }

    @Test
    public void aNarrowWindowOffersNoSideBySideView() throws Exception {
        SyncRepos.write(repo, AdvancedRepo.FILE, "zwei\n");

        open(AdvancedRepo.FILE, DiffViewModel.Mode.WORKTREE, (fragment, root) -> {
            Screens.await(() -> shows(root, R.id.text, "zwei"));
            assertFalse(((Toolbar) root.findViewById(R.id.toolbar)).getMenu().findItem(R.id.action_side_by_side).isVisible());
        });
    }

    @Test
    public void withLargeTextTheHunkButtonMovesBelowTheHeader() throws Exception {
        SyncRepos.write(repo, AdvancedRepo.FILE, "zwei\n");
        RuntimeEnvironment.setFontScale(2.0f);

        open(AdvancedRepo.FILE, DiffViewModel.Mode.WORKTREE, (fragment, root) -> {
            Screens.await(() -> Taps.item(root, R.id.list, R.id.header, "@@ -1 +1 @@") != null);
            final View hunk = Taps.item(root, R.id.list, R.id.header, "@@ -1 +1 @@");
            assertEquals(LinearLayout.VERTICAL, ((LinearLayout) hunk).getOrientation());
        });
    }

    @Test
    public void aBinaryFileOfACommitIsOnlyNamed() throws Exception {
        AdvancedRepo.commit(repo, "bild.bin", "a\0b", "Bild");

        final Bundle arguments = arguments("bild.bin", DiffViewModel.Mode.COMMIT);
        arguments.putString(DiffFragment.ARG_COMMIT, AdvancedRepo.id(repo, "HEAD"));
        open(arguments, (fragment, root) -> {
            Screens.await(() -> root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.diff_binary_title), Taps.text(root, R.id.empty_title));
            assertEquals(View.GONE, root.findViewById(R.id.hint).getVisibility());
        });
    }

    @Test
    public void aStagedBinaryFileIsTakenOutAsAWhole() throws Exception {
        SyncRepos.write(repo, "bild.bin", "a\0b");
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern("bild.bin").call();
        }

        open("bild.bin", DiffViewModel.Mode.STAGED, (fragment, root) -> {
            Screens.await(() -> root.findViewById(R.id.hint).getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.diff_unstage_file), Taps.text(root, R.id.hint_action));

            root.findViewById(R.id.hint_action).performClick();

            Screens.await(() -> !staged("bild.bin"));
            assertEquals("a\0b", AdvancedRepo.read(repo, "bild.bin"));
        });
    }

    @Test
    public void aHugeFileIsNotCompared() throws Exception {
        SyncRepos.write(repo, AdvancedRepo.FILE, "x".repeat(1024 * 1024 + 1));

        open(AdvancedRepo.FILE, DiffViewModel.Mode.WORKTREE, (fragment, root) -> {
            Screens.await(() -> root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.diff_too_large_title), Taps.text(root, R.id.empty_title));
        });
    }

    @Test
    public void anUnchangedFileHasNoDifferences() throws Exception {
        open(AdvancedRepo.FILE, DiffViewModel.Mode.WORKTREE, (fragment, root) -> {
            Screens.await(() -> root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.diff_empty_title), Taps.text(root, R.id.empty_title));
            assertEquals("datei.txt", ((Toolbar) root.findViewById(R.id.toolbar)).getSubtitle().toString());
        });
    }

    @Test
    public void aFolderWithoutARepoIsReported() throws Exception {
        repo = folder.newFolder("ohne-git");

        open("datei.txt", DiffViewModel.Mode.WORKTREE, (fragment, root) -> {
            Taps.awaitSnackbar(fragment, OperationTexts.failure(fragment.requireContext(),
                    new OperationEntry.Failure(GitFailureKind.NOT_A_REPO, "", List.of())));
            assertEquals(View.INVISIBLE, root.findViewById(R.id.progress).getVisibility());
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    private Bundle arguments(
            final String path,
            final DiffViewModel.Mode mode
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(DiffFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(DiffFragment.ARG_MODE, mode.name());
        arguments.putString(DiffFragment.ARG_PATH, path);
        return arguments;
    }

    private void open(
            final String path,
            final DiffViewModel.Mode mode,
            final Taps.Screen test
    ) {
        open(arguments(path, mode), test);
    }

    private void open(
            final Bundle arguments,
            final Taps.Screen test
    ) {
        Screens.launch(DiffFragment.class, arguments)
                .onFragment(fragment -> Taps.run(test, fragment, fragment.requireView()));
    }

    private boolean staged(
            final String path
    ) {
        try (Git git = Git.open(repo)) {
            return git.getRepository().readDirCache().findEntry(path) >= 0;
        } catch (final IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static boolean shows(
            final View root,
            final int textId,
            final String text
    ) {
        for (final View item : Taps.items(root, R.id.list)) {
            final TextView view = item.findViewById(textId);
            if (view != null && view.getText().toString().equals(text)) {
                return true;
            }
        }
        return false;
    }
}
