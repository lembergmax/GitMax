package de.lembergmax.gitmax.ui.viewer;

import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitEditor;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.editorText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.enabled;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.menu;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.shows;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.textfield.TextInputEditText;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentFileViewerBinding;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Taps;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.util.function.Consumer;

/** Hilfen beim Bearbeiten: Einrückung, Tastenleiste, Rückgängig, Zeilensprung und Zeilenumbruch. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class FileViewerEditorTest {

    private static final String PATH = "code.txt";
    private static final String TEXT = "eins\n    zwei\ndrei\n";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        write(repo, PATH, TEXT);
    }

    @Test
    public void aNewLineTakesOverTheIndentOfTheLineBefore() {
        editing(binding -> {
            binding.code.getText().insert("eins\n    zwei".length(), "\n");

            assertEquals("eins\n    zwei\n    \ndrei\n", editorText(binding));
        });
    }

    @Test
    public void pastedTextAndANewLineInAnUnindentedLineAreLeftAlone() {
        editing(binding -> {
            binding.code.getText().insert("eins".length(), "\n");
            assertEquals("eins\n\n    zwei\ndrei\n", editorText(binding));

            binding.code.getText().insert(binding.code.length(), "a\nb");
            assertEquals("eins\n\n    zwei\ndrei\na\nb", editorText(binding));
        });
    }

    @Test
    public void undoRightAfterOpeningDoesNotEmptyTheFile() {
        editing(binding -> {
            menu(binding, R.id.action_undo);

            assertEquals(TEXT, editorText(binding));
            assertFalse(enabled(binding, R.id.action_save));
        });
    }

    @Test
    public void undoAndRedoTakeBackAndRepeatTheTyping() {
        editing(binding -> {
            binding.code.getText().append("vier\n");

            menu(binding, R.id.action_undo);
            assertEquals(TEXT, editorText(binding));

            menu(binding, R.id.action_redo);
            assertEquals(TEXT + "vier\n", editorText(binding));
        });
    }

    @Test
    public void theKeyBarAppearsWithTheKeyboardWhileEditing() {
        ViewerScreens.open(repo, PATH).onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);
            keyboard(binding, true);
            assertEquals(View.GONE, binding.keyBar.getVisibility());

            menu(binding, R.id.action_edit);
            keyboard(binding, true);
            assertEquals(View.VISIBLE, binding.keyBar.getVisibility());

            keyboard(binding, false);
            assertEquals(View.GONE, binding.keyBar.getVisibility());

            keyboard(binding, true);
            menu(binding, R.id.action_done);
            assertEquals(View.GONE, binding.keyBar.getVisibility());
        });
    }

    @Test
    public void aKeyReplacesTheSelectionAndTabIndentsWithSpaces() {
        editing(binding -> {
            binding.code.setSelection(4, 0);

            key(binding, "{").performClick();
            assertEquals("{\n    zwei\ndrei\n", editorText(binding));

            key(binding, "Tab").performClick();
            assertEquals("{    \n    zwei\ndrei\n", editorText(binding));
            assertTrue(enabled(binding, R.id.action_save));
        });
    }

    @Test
    public void tabUsesATabInAFileThatIsIndentedWithTabs() throws Exception {
        write(repo, PATH, "a\n\tb\n");

        editing(binding -> {
            binding.code.setSelection(1);

            key(binding, "Tab").performClick();

            assertEquals("a\t\n\tb\n", editorText(binding));
        });
    }

    @Test
    public void goingToALinePutsTheCursorAtItsStart() {
        reading(binding -> {
            goToLine(binding, "3");
            assertEquals(TEXT.indexOf("drei"), binding.code.getSelectionStart());

            goToLine(binding, "2");
            assertEquals(TEXT.indexOf("    zwei"), binding.code.getSelectionStart());

            // Keine Zahl und die Zeile 0: nichts ändert sich.
            goToLine(binding, "");
            goToLine(binding, "0");
            assertEquals(TEXT.indexOf("    zwei"), binding.code.getSelectionStart());

            // Hinter dem Ende: die letzte Zeile (die leere nach dem letzten Umbruch).
            goToLine(binding, "999");
            assertEquals(TEXT.length(), binding.code.getSelectionStart());
        });
    }

    @Test
    public void wordWrapCanBeSwitchedOffAndStaysOffForTheNextFile() {
        reading(binding -> {
            assertTrue(binding.toolbar.getMenu().findItem(R.id.action_wrap).isChecked());
            assertEquals(binding.textHolder, binding.code.getParent());

            menu(binding, R.id.action_wrap);

            assertFalse(binding.toolbar.getMenu().findItem(R.id.action_wrap).isChecked());
            assertTrue(binding.code.getParent() instanceof HorizontalScrollView);
            assertEquals(TEXT, editorText(binding));
        });

        reading(binding -> {
            assertTrue(binding.code.getParent() instanceof HorizontalScrollView);
            assertEquals(binding.textHolder, ((ViewGroup) binding.code.getParent()).getParent());

            menu(binding, R.id.action_wrap);

            assertEquals(binding.textHolder, binding.code.getParent());
        });
    }

    @Test
    public void switchingTheWrapWhileEditingKeepsTheUnsavedText() {
        editing(binding -> {
            binding.code.getText().append("vier\n");

            menu(binding, R.id.action_wrap);

            assertEquals(TEXT + "vier\n", editorText(binding));
            assertTrue(enabled(binding, R.id.action_save));
            assertTrue(shows(binding, R.id.action_done));
        });
    }

    private void reading(
            final Consumer<FragmentFileViewerBinding> test
    ) {
        ViewerScreens.open(repo, PATH).onFragment(fragment -> test.accept(awaitText(fragment)));
    }

    private void editing(
            final Consumer<FragmentFileViewerBinding> test
    ) {
        ViewerScreens.open(repo, PATH).onFragment(fragment -> test.accept(awaitEditor(fragment)));
    }

    /** Meldet der Ansicht, dass die Bildschirmtastatur offen bzw. geschlossen ist. */
    private static void keyboard(
            final FragmentFileViewerBinding binding,
            final boolean open
    ) {
        ViewCompat.dispatchApplyWindowInsets(binding.getRoot(), new WindowInsetsCompat.Builder()
                .setVisible(WindowInsetsCompat.Type.ime(), open)
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, open ? 600 : 0))
                .build());
        ShadowLooper.idleMainLooper();
    }

    private static TextView key(
            final FragmentFileViewerBinding binding,
            final String description
    ) {
        for (int index = 0; index < binding.keys.getChildCount(); index += 1) {
            final TextView key = (TextView) binding.keys.getChildAt(index);
            if (description.contentEquals(key.getContentDescription())) {
                return key;
            }
        }
        throw new AssertionError("Keine Taste " + description);
    }

    private static void goToLine(
            final FragmentFileViewerBinding binding,
            final String line
    ) {
        menu(binding, R.id.action_goto_line);
        final AlertDialog dialog = Taps.dialog();
        final TextInputEditText input = dialog.findViewById(R.id.name_input);
        input.setText(line);
        Taps.confirm(dialog);
    }
}
