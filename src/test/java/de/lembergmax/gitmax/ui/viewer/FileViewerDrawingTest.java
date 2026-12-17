package de.lembergmax.gitmax.ui.viewer;

import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitEditor;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.bind;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.menu;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.write;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.Layout;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.AttrRes;
import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.color.MaterialColors;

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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Was gezeichnet wird: Zeilennummern, die Färbung im sichtbaren Ausschnitt und die Zeilen der Markdown-Vorschau. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class FileViewerDrawingTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
    }

    @Test
    public void onlyTheFirstDisplayLineOfAWrappedLineIsNumbered() throws Exception {
        write(repo, "umbruch.txt", "kurz\n" + "lang ".repeat(120) + "\nletzte");

        ViewerScreens.open(repo, "umbruch.txt").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);
            Screens.await(() -> binding.code.getLayout() != null && binding.code.getLineCount() > 3);
            assertNumbersAt(binding, 0, 1, binding.code.getLineCount() - 1);

            menu(binding, R.id.action_wrap);
            Screens.await(() -> binding.code.getLayout() != null && binding.code.getLineCount() == 3);
            assertNumbersAt(binding, 0, 1, 2);
        });
    }

    @Test
    public void scrolledDownTheNumbersAreTheSameAsInTheWholeFile() throws Exception {
        write(repo, "lang.txt", "a\n".repeat(120));

        ViewerScreens.open(repo, "lang.txt").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);
            Screens.await(() -> binding.code.getLayout() != null && binding.code.getHeight() > 1000);
            final int width = binding.code.getWidth();
            final int height = binding.code.getHeight();
            final Bitmap whole = draw(binding.code, 0);

            final Bitmap lower = draw(binding.code, height / 2);

            // Die obersten Zeilen des Ausschnitts sind angeschnitten; verglichen wird darunter.
            final int from = height / 2 + 40;
            final int gutter = binding.code.getPaddingLeft();
            final int[] expected = new int[gutter * (height - from)];
            final int[] actual = new int[expected.length];
            assertTrue(width > gutter);
            whole.getPixels(expected, 0, gutter, 0, from, gutter, height - from);
            lower.getPixels(actual, 0, gutter, 0, from, gutter, height - from);
            assertArrayEquals(expected, actual);
        });
    }

    @Test
    public void theGutterGrowsWithTheNumberOfLines() throws Exception {
        write(repo, "zeilen.txt", "a\n".repeat(50));

        ViewerScreens.open(repo, "zeilen.txt").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            final int twoDigits = binding.code.getPaddingLeft();

            binding.code.getText().append("a\n".repeat(60));

            assertTrue(binding.code.getPaddingLeft() > twoDigits);
        });
    }

    @Test
    public void onlyTheLinesAroundTheVisibleOnesAreColored() throws Exception {
        write(repo, "Lang.java", "int wert = 1; // eins\n".repeat(1500));

        ViewerScreens.open(repo, "Lang.java").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);
            final int keyword = color(fragment.requireContext(), R.attr.colorSyntaxKeyword);
            Screens.await(() -> !colored(binding, keyword).isEmpty());
            final int lastAtTheTop = last(colored(binding, keyword));
            assertTrue("Die Färbung reicht bis " + lastAtTheTop, lastAtTheTop < binding.code.length() / 2);

            binding.textScroll.scrollTo(0, binding.code.getHeight());

            Screens.await(() -> {
                ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
                final List<Integer> starts = colored(binding, keyword);
                return !starts.isEmpty() && last(starts) > binding.code.length() - 100;
            });
            assertTrue("Oben ist nichts mehr gefärbt", colored(binding, keyword).get(0) > binding.code.length() / 2);
        });
    }

    @Test
    public void eachKindOfTokenHasItsColorFromTheTheme() throws Exception {
        write(repo, "a.java", "// Kommentar\nclass A { String s = \"x\"; int n = 42; }\n");
        write(repo, "a.xml", "<tag attr=\"v\"/>\n");
        write(repo, "a.json", "{\"key\": true}\n");
        write(repo, "a.yml", "name: wert\n");
        write(repo, "a.md", "# Titel\n");

        expectColors("a.java", R.attr.colorSyntaxKeyword, R.attr.colorSyntaxString, R.attr.colorSyntaxComment, R.attr.colorSyntaxNumber);
        expectColors("a.xml", R.attr.colorSyntaxTag, R.attr.colorSyntaxAttribute, R.attr.colorSyntaxString);
        expectColors("a.json", R.attr.colorSyntaxKey, R.attr.colorSyntaxLiteral);
        expectColors("a.yml", R.attr.colorSyntaxKey);
        final Bundle source = ViewerScreens.arguments(repo, "a.md");
        source.putInt(FileViewerFragment.ARG_LINE, 1);
        Screens.launch(FileViewerFragment.class, source).onFragment(fragment -> awaitColor(fragment, R.attr.colorSyntaxHeading));
    }

    @Test
    public void typingColorsTheNewTextShortlyAfterwards() throws Exception {
        write(repo, "B.java", "class B {}\n");

        ViewerScreens.open(repo, "B.java").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            final int comment = color(fragment.requireContext(), R.attr.colorSyntaxComment);

            binding.code.getText().append("// neu\n");

            Screens.await(() -> {
                ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
                return colored(binding, comment).contains("class B {}\n".length());
            });
        });
    }

    @Test
    public void thePreviewShowsListsTasksQuotesCodeAndRules() throws Exception {
        write(repo, "alles.md", """
                # Eins
                ## Zwei
                ### Drei
                #### Vier

                - Punkt
                  - Unterpunkt
                1. Erster
                - [ ] offen
                - [x] erledigt

                > Zitat
                > > Zitat im Zitat

                ```
                code
                ```

                ---

                **fett** *kursiv* ~~weg~~ `kurz`
                """);

        ViewerScreens.open(repo, "alles.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = bind(fragment);
            Screens.await(() -> binding.preview.getVisibility() == View.VISIBLE && binding.preview.getAdapter().getItemCount() > 10);
            layOut(binding.preview, 8000);

            final List<String> rows = rows(binding);
            assertEquals(List.of("Eins", "Zwei", "Drei", "Vier", "•|Punkt", "◦|Unterpunkt", "1.|Erster", "☐︎|offen",
                    "☑︎|erledigt", "Zitat", "Zitat im Zitat", "code", "—", "fett kursiv weg kurz"), rows);
            assertTrue(((TextView) binding.preview.getChildAt(0).findViewById(R.id.text)).isAccessibilityHeading());
            assertEquals(fragment.getString(R.string.markdown_task_open), binding.preview.getChildAt(7).findViewById(R.id.marker).getContentDescription().toString());
            assertEquals(fragment.getString(R.string.markdown_task_done), binding.preview.getChildAt(8).findViewById(R.id.marker).getContentDescription().toString());
            // Zitate sind eingerückt, das innere weiter als das äußere.
            assertTrue(binding.preview.getChildAt(10).getPaddingStart() > binding.preview.getChildAt(9).getPaddingStart());
            assertTrue(binding.preview.getChildAt(9).getPaddingStart() > binding.preview.getChildAt(0).getPaddingStart());

            // Vor jedem Zitat steht ein Strich je Ebene.
            final Bitmap drawn = draw(binding.preview, 0);
            final Resources resources = fragment.getResources();
            final int first = resources.getDimensionPixelSize(R.dimen.screen_gutter) + 1;
            final int second = first + resources.getDimensionPixelSize(R.dimen.space_3);
            final int bar = color(fragment.requireContext(), com.google.android.material.R.attr.colorOutlineVariant);
            assertEquals(bar, drawn.getPixel(first, middle(binding.preview.getChildAt(9))));
            assertNotEquals(bar, drawn.getPixel(second, middle(binding.preview.getChildAt(9))));
            assertEquals(bar, drawn.getPixel(first, middle(binding.preview.getChildAt(10))));
            assertEquals(bar, drawn.getPixel(second, middle(binding.preview.getChildAt(10))));
            assertNotEquals(bar, drawn.getPixel(first, middle(binding.preview.getChildAt(11))));
        });
    }

    @Test
    public void aSavedDocumentUpdatesThePreviewInPlace() throws Exception {
        write(repo, "kurz.md", "eins\n\nzwei\n\ndrei\n");

        ViewerScreens.open(repo, "kurz.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = bind(fragment);
            Screens.await(() -> binding.preview.getAdapter() != null && binding.preview.getAdapter().getItemCount() == 3);

            saveAndShow(binding, "eins\n");
            Screens.await(() -> binding.preview.getAdapter().getItemCount() == 1);

            saveAndShow(binding, "a\n\nb\n\nc\n\nd\n");
            Screens.await(() -> binding.preview.getAdapter().getItemCount() == 4);
            layOut(binding.preview, 2000);
            assertEquals(List.of("a", "b", "c", "d"), rows(binding));
        });
    }

    private static void saveAndShow(
            final FragmentFileViewerBinding binding,
            final String text
    ) {
        menu(binding, R.id.action_edit);
        ViewerScreens.type(binding, text);
        menu(binding, R.id.action_save);
        Screens.await(() -> !ViewerScreens.enabled(binding, R.id.action_save));
        menu(binding, R.id.action_done);
    }

    private void expectColors(
            final String path,
            final int... attributes
    ) {
        ViewerScreens.open(repo, path).onFragment(fragment -> {
            for (final int attribute : attributes) {
                awaitColor(fragment, attribute);
            }
        });
    }

    private static void awaitColor(
            final Fragment fragment,
            @AttrRes final int attribute
    ) {
        final FragmentFileViewerBinding binding = awaitText(fragment);
        final int expected = color(fragment.requireContext(), attribute);
        Screens.await(() -> {
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            return !colored(binding, expected).isEmpty();
        });
    }

    private static int color(
            final Context context,
            @AttrRes final int attribute
    ) {
        return MaterialColors.getColor(context, attribute, 0);
    }

    /** Die Anfänge aller in dieser Farbe gefärbten Stellen, aufsteigend. */
    private static List<Integer> colored(
            final FragmentFileViewerBinding binding,
            final int color
    ) {
        final Editable text = binding.code.getText();
        final List<Integer> starts = new ArrayList<>();
        for (final ForegroundColorSpan span : text.getSpans(0, text.length(), ForegroundColorSpan.class)) {
            if (span.getForegroundColor() == color) {
                starts.add(text.getSpanStart(span));
            }
        }
        starts.sort(null);
        return starts;
    }

    private static int last(
            final List<Integer> starts
    ) {
        return starts.get(starts.size() - 1);
    }

    /** Zeichnet die Ansicht ab der Höhe {@code from} in ein Bild. */
    private static Bitmap draw(
            final View view,
            final int from
    ) {
        final Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        canvas.clipRect(0, from, view.getWidth(), view.getHeight());
        view.draw(canvas);
        return bitmap;
    }

    private static int middle(
            final View row
    ) {
        return row.getTop() + row.getHeight() / 2;
    }

    /** Im Rand stehen genau so viele Zahlen wie angegeben, jede auf der Höhe ihrer Bildschirmzeile. */
    private static void assertNumbersAt(
            final FragmentFileViewerBinding binding,
            final int... displayLines
    ) {
        final Bitmap drawn = draw(binding.code, 0);
        final List<Integer> middles = new ArrayList<>();
        int top = -1;
        for (int y = 0; y <= drawn.getHeight(); y += 1) {
            boolean inked = false;
            for (int x = 0; y < drawn.getHeight() && x < binding.code.getPaddingLeft(); x += 1) {
                inked |= Color.alpha(drawn.getPixel(x, y)) > 0;
            }
            if (inked && top < 0) {
                top = y;
            } else if (!inked && top >= 0) {
                middles.add((top + y) / 2);
                top = -1;
            }
        }
        assertEquals("Zahlen im Rand auf den Höhen " + middles, displayLines.length, middles.size());
        final Layout layout = binding.code.getLayout();
        for (int index = 0; index < displayLines.length; index += 1) {
            final int lineTop = layout.getLineTop(displayLines[index]) + binding.code.getTotalPaddingTop();
            final int lineBottom = layout.getLineBottom(displayLines[index]) + binding.code.getTotalPaddingTop();
            assertTrue("Zahl " + (index + 1) + " steht bei " + middles.get(index),
                    middles.get(index) >= lineTop && middles.get(index) <= lineBottom);
        }
    }

    private static void layOut(
            final View view,
            final int height
    ) {
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 1080, height);
        ShadowLooper.idleMainLooper();
    }

    /** Je Zeile der Vorschau: das Zeichen davor und der Text, eine Trennlinie als Strich. */
    private static List<String> rows(
            final FragmentFileViewerBinding binding
    ) {
        final List<String> rows = new ArrayList<>();
        for (int index = 0; index < binding.preview.getChildCount(); index += 1) {
            final View row = binding.preview.getChildAt(index);
            final TextView text = row.findViewById(R.id.text);
            final TextView marker = row.findViewById(R.id.marker);
            if (text == null) {
                rows.add("—");
            } else if (marker != null && marker.getVisibility() == View.VISIBLE) {
                rows.add(marker.getText() + "|" + text.getText());
            } else {
                rows.add(text.getText().toString().strip());
            }
        }
        return rows;
    }
}
