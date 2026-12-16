package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentDiffBinding;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.dircache.DirCacheEntry;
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
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Das Vormerken und Herausnehmen von Abschnitten und Zeilen in der Diff-Ansicht. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class DiffStagingTest {

    private static final String FILE = "datei.txt";
    /** Zwischen den beiden Änderungen liegen mehr als sechs unveränderte Zeilen: So entstehen zwei Abschnitte. */
    private static final String ORIGINAL =
            lines("eins", "zwei", "drei", "vier", "fuenf", "sechs", "sieben", "acht", "a", "b", "neun", "zehn");
    private static final String CHANGED = ORIGINAL.replace("zwei\n", "ZWEI\n").replace("neun\n", "NEUN\n");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            write(FILE, ORIGINAL);
            git.add().addFilepattern(FILE).call();
            git.commit().setMessage("Start").setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
        }
        write(FILE, CHANGED);
    }

    @Test
    public void theHunkButtonStagesOnlyItsHunkAndTheViewReloads() {
        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> hunkButtons(binding).size() == 2);
            assertEquals(fragment.getString(R.string.diff_stage_hunk), hunkButtons(binding).get(1).getText().toString());

            hunkButtons(binding).get(1).performClick();

            Screens.await(() -> staged().equals(ORIGINAL.replace("neun", "NEUN")));
            Screens.await(() -> hunkButtons(binding).size() == 1);
            assertEquals(View.GONE, binding.hint.getVisibility());
            assertEquals(CHANGED, read(FILE));
        });
    }

    @Test
    public void selectedLinesShowABarAndAreStaged() {
        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding, "ZWEI") != null);
            assertEquals(View.GONE, binding.selectionBar.getVisibility());
            assertEquals(fragment.getString(R.string.diff_line_not_selected), row(binding, "ZWEI").getStateDescription().toString());

            row(binding, "zwei").performClick();
            row(binding, "ZWEI").performClick();

            Screens.await(() -> binding.selectionBar.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getResources().getQuantityString(R.plurals.diff_lines_selected, 2, 2),
                    binding.selectionCount.getText().toString());
            assertEquals(fragment.getString(R.string.diff_stage_selection), binding.selectionApply.getText().toString());
            assertEquals(fragment.getString(R.string.diff_line_selected), row(binding, "ZWEI").getStateDescription().toString());
            // Kontextzeilen lassen sich nicht wählen.
            assertFalse(row(binding, "drei").isClickable());

            binding.selectionApply.performClick();

            Screens.await(() -> staged().equals(ORIGINAL.replace("zwei", "ZWEI")));
            Screens.await(() -> binding.selectionBar.getVisibility() == View.GONE);
            assertEquals(CHANGED, read(FILE));
        });
    }

    @Test
    public void aSecondTapAndClearTakeTheSelectionBack() {
        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding, "ZWEI") != null);

            row(binding, "ZWEI").performClick();
            Screens.await(() -> binding.selectionBar.getVisibility() == View.VISIBLE);
            row(binding, "ZWEI").performClick();
            Screens.await(() -> binding.selectionBar.getVisibility() == View.GONE);

            row(binding, "NEUN").performClick();
            Screens.await(() -> binding.selectionBar.getVisibility() == View.VISIBLE);
            binding.selectionClear.performClick();
            Screens.await(() -> binding.selectionBar.getVisibility() == View.GONE);
            assertEquals(ORIGINAL, staged());
        });
    }

    @Test
    public void theSelectionSurvivesARecreation() {
        final androidx.fragment.app.testing.FragmentScenario<DiffFragment> scenario =
                Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE));
        scenario.onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding, "ZWEI") != null);
            row(binding, "ZWEI").performClick();
            Screens.await(() -> binding.selectionBar.getVisibility() == View.VISIBLE);
        });

        scenario.recreate();

        scenario.onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> binding.selectionBar.getVisibility() == View.VISIBLE && row(binding, "ZWEI") != null);
            assertEquals(fragment.getString(R.string.diff_line_selected), row(binding, "ZWEI").getStateDescription().toString());
        });
    }

    @Test
    public void stagedChangesCanBeTakenOutAgain() throws Exception {
        add(FILE);

        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.STAGED)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> hunkButtons(binding).size() == 2);
            assertEquals(fragment.getString(R.string.diff_unstage_hunk), hunkButtons(binding).get(0).getText().toString());
            row(binding, "ZWEI").performClick();
            Screens.await(() -> binding.selectionBar.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.diff_unstage_selection), binding.selectionApply.getText().toString());
            binding.selectionClear.performClick();

            hunkButtons(binding).get(0).performClick();

            Screens.await(() -> staged().equals(ORIGINAL.replace("neun", "NEUN")));
            Screens.await(() -> hunkButtons(binding).size() == 1);
            assertEquals(CHANGED, read(FILE));
        });
    }

    @Test
    public void aFileChangedSinceTheDisplayIsNotStagedButShownAgain() {
        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> hunkButtons(binding).size() == 2);
            write(FILE, CHANGED.replace("zehn", "ZEHN"));

            hunkButtons(binding).get(0).performClick();

            Screens.await(() -> row(binding, "ZEHN") != null);
            Screens.await(() -> fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text) != null);
            final TextView message = fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text);
            assertEquals(fragment.getString(R.string.diff_stage_outdated), message.getText().toString());
            assertEquals(ORIGINAL, staged());
        });
    }

    @Test
    public void aLockedIndexIsReportedAndTheSelectionStays() throws Exception {
        assertTrue(new File(repo, ".git/index.lock").createNewFile());

        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding, "ZWEI") != null);
            row(binding, "ZWEI").performClick();
            Screens.await(() -> binding.selectionBar.getVisibility() == View.VISIBLE);

            binding.selectionApply.performClick();

            Screens.await(() -> fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text) != null);
            Screens.await(() -> binding.selectionApply.isEnabled());
            assertEquals(View.VISIBLE, binding.selectionBar.getVisibility());
            assertEquals(ORIGINAL, staged());
        });
    }

    @Test
    public void aBinaryFileOnlyWorksAsAWhole() throws Exception {
        write("bild.bin", "a\0b");

        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE, "bild.bin")).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> binding.hint.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.diff_whole_binary), binding.hintText.getText().toString());
            assertEquals(fragment.getString(R.string.diff_stage_file), binding.hintAction.getText().toString());
            assertTrue(hunkButtons(binding).isEmpty());

            binding.hintAction.performClick();

            Screens.await(() -> entry("bild.bin") != null);
            Screens.await(() -> binding.hint.getVisibility() == View.GONE);
        });
    }

    @Test
    public void anEmptyNewFileIsOfferedAsAWhole() {
        write("leer.txt", "");

        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE, "leer.txt")).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> binding.hint.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.diff_whole_no_lines), binding.hintText.getText().toString());

            binding.hintAction.performClick();

            Screens.await(() -> entry("leer.txt") != null);
            Screens.await(() -> binding.hint.getVisibility() == View.GONE);
        });
    }

    @Test
    public void aDeletedFileCanBeStagedAsAWhole() {
        assertTrue(new File(repo, FILE).delete());

        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> binding.hint.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.diff_whole_deleted), binding.hintText.getText().toString());
            assertTrue(hunkButtons(binding).stream().allMatch(button -> button.getVisibility() == View.GONE));

            binding.hintAction.performClick();

            Screens.await(() -> entry(FILE) == null);
        });
    }

    @Test
    public void aConflictOffersNoButton() throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("seite").call();
            git.add().addFilepattern(FILE).call();
            git.commit().setMessage("Seite").setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
            git.checkout().setName("main").call();
            write(FILE, ORIGINAL.replace("zwei", "ANDERS"));
            git.add().addFilepattern(FILE).call();
            git.commit().setMessage("Haupt").setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
            git.merge().include(git.getRepository().resolve("seite")).call();
        }

        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> binding.hint.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.diff_whole_conflict), binding.hintText.getText().toString());
            assertEquals(View.GONE, binding.hintAction.getVisibility());
        });
    }

    @Test
    public void ignoringWhitespaceTurnsTheSelectionOff() {
        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> hunkButtons(binding).size() == 2);

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_ignore_whitespace, 0);

            Screens.await(() -> binding.hint.getVisibility() == View.VISIBLE && row(binding, "ZWEI") != null
                    && !row(binding, "ZWEI").isClickable());
            assertEquals(fragment.getString(R.string.diff_whole_whitespace), binding.hintText.getText().toString());
            assertEquals(View.GONE, binding.hintAction.getVisibility());
            assertTrue(hunkButtons(binding).stream().allMatch(button -> button.getVisibility() == View.GONE));
        });
    }

    @Test
    public void aCommitDiffHasNothingToSelect() throws Exception {
        final String head;
        try (Git git = Git.open(repo)) {
            head = git.getRepository().resolve("HEAD").getName();
        }
        final Bundle arguments = arguments(DiffViewModel.Mode.COMMIT);
        arguments.putString(DiffFragment.ARG_COMMIT, head);

        Screens.launch(DiffFragment.class, arguments).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding, "zehn") != null);
            assertFalse(row(binding, "zehn").isClickable());
            assertEquals(View.GONE, row(binding, "zehn").findViewById(R.id.mark).getVisibility());
            assertEquals(View.GONE, binding.hint.getVisibility());
            assertTrue(hunkButtons(binding).stream().allMatch(button -> button.getVisibility() == View.GONE));
        });
    }

    @Test
    public void differingLineEndingsAreNamed() throws Exception {
        write(FILE, ORIGINAL.replace("zwei\n", "zwei\r\n"));

        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> row(binding, "zwei  CRLF") != null);
            Screens.await(() -> row(binding, "zwei  LF") != null);
        });
    }

    @Test
    @Config(qualifiers = "w800dp-h900dp")
    public void sideBySideHalvesCanBeSelected() {
        Screens.launch(DiffFragment.class, arguments(DiffViewModel.Mode.WORKTREE)).onFragment(fragment -> {
            final FragmentDiffBinding binding = FragmentDiffBinding.bind(fragment.requireView());
            Screens.await(() -> half(binding, R.id.right, R.id.right_text, "ZWEI") != null);

            half(binding, R.id.left, R.id.left_text, "zwei").performClick();
            half(binding, R.id.right, R.id.right_text, "ZWEI").performClick();
            Screens.await(() -> binding.selectionBar.getVisibility() == View.VISIBLE);
            binding.selectionApply.performClick();

            Screens.await(() -> staged().equals(ORIGINAL.replace("zwei", "ZWEI")));
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    private Bundle arguments(
            final DiffViewModel.Mode mode
    ) {
        return arguments(mode, FILE);
    }

    private Bundle arguments(
            final DiffViewModel.Mode mode,
            final String path
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(DiffFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(DiffFragment.ARG_MODE, mode.name());
        arguments.putString(DiffFragment.ARG_PATH, path);
        return arguments;
    }

    private static List<View> rows(
            final FragmentDiffBinding binding
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = binding.list;
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(8000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 8000);
        return IntStream.range(0, list.getChildCount()).mapToObj(list::getChildAt).collect(Collectors.toList());
    }

    private static List<TextView> hunkButtons(
            final FragmentDiffBinding binding
    ) {
        final List<TextView> buttons = new ArrayList<>();
        for (final View row : rows(binding)) {
            final TextView button = row.findViewById(R.id.action);
            if (button != null) {
                buttons.add(button);
            }
        }
        return buttons;
    }

    /** Die Zeile mit genau diesem Text, oder {@code null}. */
    private static View row(
            final FragmentDiffBinding binding,
            final String text
    ) {
        for (final View row : rows(binding)) {
            final TextView view = row.findViewById(R.id.text);
            if (view != null && view.getText().toString().equals(text)) {
                return row;
            }
        }
        return null;
    }

    private static View half(
            final FragmentDiffBinding binding,
            final int side,
            final int textView,
            final String text
    ) {
        for (final View row : rows(binding)) {
            final TextView view = row.findViewById(textView);
            if (view != null && view.getText().toString().equals(text)) {
                return row.findViewById(side);
            }
        }
        return null;
    }

    private String staged() {
        try (Git git = Git.open(repo)) {
            final DirCacheEntry entry = git.getRepository().readDirCache().getEntry(FILE);
            return new String(git.getRepository().open(entry.getObjectId()).getBytes(), StandardCharsets.UTF_8);
        } catch (final Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private DirCacheEntry entry(
            final String path
    ) {
        try (Git git = Git.open(repo)) {
            return git.getRepository().readDirCache().getEntry(path);
        } catch (final Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private void add(
            final String path
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern(path).call();
        }
    }

    private void write(
            final String path,
            final String content
    ) {
        try {
            Files.write(new File(repo, path).toPath(), content.getBytes(StandardCharsets.UTF_8));
        } catch (final java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private String read(
            final String path
    ) {
        try {
            return new String(Files.readAllBytes(new File(repo, path).toPath()), StandardCharsets.UTF_8);
        } catch (final java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static String lines(
            final String... lines
    ) {
        return String.join("\n", lines) + "\n";
    }
}
