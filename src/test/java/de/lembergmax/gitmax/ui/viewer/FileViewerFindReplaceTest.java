package de.lembergmax.gitmax.ui.viewer;

import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitEditor;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.disk;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.editorText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.enabled;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.menu;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.text.style.BackgroundColorSpan;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentFileViewerBinding;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Suchen und Ersetzen im Viewer und Editor: Zähler, Sprünge, Groß- und Kleinschreibung und was danach in der Datei steht. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class FileViewerFindReplaceTest {

    private static final String PATH = "text.txt";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        write(repo, PATH, "foo eins\nFoo zwei\nfoo drei\n");
    }

    @Test
    public void theCountFollowsTheStepsAndWrapsAround() {
        reading(binding -> {
            search(binding, "foo");
            assertEquals("1 of 3", count(binding));

            click(binding.findNext);
            assertEquals("2 of 3", count(binding));
            click(binding.findNext);
            click(binding.findNext);
            assertEquals("1 of 3", count(binding));
            click(binding.findPrevious);
            assertEquals("3 of 3", count(binding));

            binding.findInput.onEditorAction(EditorInfo.IME_ACTION_SEARCH);
            assertEquals("1 of 3", count(binding));
        });
    }

    @Test
    public void everyMatchIsMarkedAndClosingRemovesTheMarks() {
        reading(binding -> {
            search(binding, "foo");
            // Alle Treffer blass, der aktuelle zusätzlich kräftig.
            assertEquals(List.of(0, 0, 9, 18), marked(binding));

            click(binding.findClose);

            assertEquals(View.GONE, binding.findBar.getVisibility());
            assertTrue(marked(binding).isEmpty());
        });
    }

    @Test
    public void nothingFoundIsSaidAndAnEmptySearchSaysNothing() {
        reading(binding -> {
            search(binding, "gibt es nicht");
            assertEquals("No matches", count(binding));
            click(binding.findNext);
            assertEquals("No matches", count(binding));

            binding.findInput.setText("");

            assertEquals("", count(binding));
            assertTrue(marked(binding).isEmpty());
        });
    }

    @Test
    public void theSearchStartsAtTheCursor() {
        editing(binding -> {
            binding.code.setSelection(12);

            search(binding, "foo");

            assertEquals("3 of 3", count(binding));
        });
    }

    @Test
    public void replacingIsOnlyOfferedWhileEditing() {
        reading(binding -> {
            search(binding, "foo");
            assertEquals(View.GONE, binding.replaceRow.getVisibility());

            menu(binding, R.id.action_edit);

            assertEquals(View.VISIBLE, binding.replaceRow.getVisibility());
        });
    }

    @Test
    public void replacingOneByOneMovesOnToTheNextMatch() {
        editing(binding -> {
            search(binding, "foo");
            binding.replaceInput.setText("foobar");

            click(binding.replaceOne);
            click(binding.replaceOne);

            assertEquals("foobar eins\nfoobar zwei\nfoo drei\n", editorText(binding));
        });
    }

    @Test
    public void replacingAfterSteppingContinuesBehindThatPlaceAndThenAtTheTop() {
        editing(binding -> {
            search(binding, "foo");
            click(binding.findNext);
            click(binding.findNext);
            assertEquals("3 of 3", count(binding));
            binding.replaceInput.setText("x");

            click(binding.replaceOne);
            assertEquals("foo eins\nFoo zwei\nx drei\n", editorText(binding));
            assertEquals("1 of 2", count(binding));

            click(binding.replaceOne);
            click(binding.replaceOne);
            assertEquals("x eins\nx zwei\nx drei\n", editorText(binding));
            assertEquals("No matches", count(binding));
            // Ohne Treffer bleibt alles, wie es ist.
            click(binding.replaceOne);
            assertEquals("x eins\nx zwei\nx drei\n", editorText(binding));
        });
    }

    @Test
    public void replaceAllIgnoresTheCaseIsOneStepToUndoAndReachesTheFile() {
        editing(binding -> {
            search(binding, "FOO");
            binding.replaceInput.setText("$1\\");

            click(binding.replaceAll);

            assertEquals("$1\\ eins\n$1\\ zwei\n$1\\ drei\n", editorText(binding));
            assertEquals("No matches", count(binding));
            menu(binding, R.id.action_undo);
            assertEquals("foo eins\nFoo zwei\nfoo drei\n", editorText(binding));
            menu(binding, R.id.action_redo);
            menu(binding, R.id.action_save);
            Screens.await(() -> !enabled(binding, R.id.action_save));
            assertEquals("$1\\ eins\n$1\\ zwei\n$1\\ drei\n", disk(repo, PATH));
        });
    }

    @Test
    public void theSearchTextIsTakenLiterally() throws Exception {
        write(repo, PATH, "a.b (a+b) axb\n");

        editing(binding -> {
            search(binding, "a.b");
            binding.replaceInput.setText("y");

            click(binding.replaceAll);

            assertEquals("y (a+b) axb\n", editorText(binding));
        });
    }

    @Test
    public void lettersWhoseLowerCaseIsLongerDoNotShiftTheMatches() throws Exception {
        write(repo, PATH, "İİİ abc İİİ abc\n");

        editing(binding -> {
            search(binding, "ABC");
            binding.replaceInput.setText("xyz");

            click(binding.replaceAll);

            assertEquals("İİİ xyz İİİ xyz\n", editorText(binding));
        });
    }

    @Test
    public void replaceAllWithoutAMatchChangesNothing() {
        editing(binding -> {
            search(binding, "nichts");
            binding.replaceInput.setText("y");

            click(binding.replaceAll);
            binding.findInput.setText("");
            click(binding.replaceAll);

            assertEquals("foo eins\nFoo zwei\nfoo drei\n", editorText(binding));
            assertFalse(enabled(binding, R.id.action_save));
        });
    }

    @Test
    public void typingInTheTextForgetsTheOldPositions() {
        editing(binding -> {
            search(binding, "foo");
            binding.replaceInput.setText("y");

            binding.code.getText().delete(0, "foo eins\n".length());

            assertEquals("", count(binding));
            // Die alten Stellen wären jetzt falsch: Ersetzen tut nichts, der nächste Schritt sucht neu.
            click(binding.replaceOne);
            assertEquals("Foo zwei\nfoo drei\n", editorText(binding));
            click(binding.findNext);
            assertEquals("1 of 2", count(binding));
        });
    }

    /** Führt die Prüfung im Lesemodus mit geöffneter Suche aus. */
    private void reading(
            final Consumer<FragmentFileViewerBinding> test
    ) {
        ViewerScreens.open(repo, PATH).onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);
            menu(binding, R.id.action_find);
            test.accept(binding);
        });
    }

    /** Führt die Prüfung im Editor mit geöffneter Suche aus. */
    private void editing(
            final Consumer<FragmentFileViewerBinding> test
    ) {
        ViewerScreens.open(repo, PATH).onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            menu(binding, R.id.action_find);
            test.accept(binding);
        });
    }

    private static void search(
            final FragmentFileViewerBinding binding,
            final String needle
    ) {
        binding.findInput.setText(needle);
        ShadowLooper.idleMainLooper();
    }

    private static void click(
            final View view
    ) {
        view.performClick();
        ShadowLooper.idleMainLooper();
    }

    private static String count(
            final FragmentFileViewerBinding binding
    ) {
        return binding.findCount.getText().toString();
    }

    /** Die Anfänge der hervorgehobenen Stellen im Text, aufsteigend. */
    private static List<Integer> marked(
            final FragmentFileViewerBinding binding
    ) {
        final List<Integer> starts = new ArrayList<>();
        for (final BackgroundColorSpan span : binding.code.getText().getSpans(0, binding.code.length(), BackgroundColorSpan.class)) {
            starts.add(binding.code.getText().getSpanStart(span));
        }
        starts.sort(null);
        return starts;
    }
}
