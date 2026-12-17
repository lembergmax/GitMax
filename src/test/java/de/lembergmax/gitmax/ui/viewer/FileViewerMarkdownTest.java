package de.lembergmax.gitmax.ui.viewer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.navigation.NavBackStackEntry;
import androidx.navigation.testing.TestNavHostController;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentFileViewerBinding;
import de.lembergmax.gitmax.domain.markdown.MarkdownParser;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Prüft die Markdown-Vorschau im Datei-Viewer: Umschalten, Bearbeiten, Links und den Erhalt der Stelle. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class FileViewerMarkdownTest {

    private static final String README = """
            # Titel

            Siehe [Seite](https://example.invalid/pfad?x=1) und [Anleitung](docs/guide.md).

            [Böse](javascript:alert(1)) [Raus](../geheim.txt) [Fehlt](fehlt.md)

            ![Logo](https://example.invalid/zaehlpixel.png)
            """;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        write("README.md", README);
        write("docs/guide.md", "Zurück zum [Anfang](../README.md)\n");
        write("notiz.txt", "# kein Markdown\n");
    }

    @Test
    public void aMarkdownFileOpensAsPreview() {
        open("README.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitPreview(fragment);

            assertEquals(View.VISIBLE, binding.mode.getVisibility());
            assertEquals(R.id.mode_preview, binding.mode.getCheckedButtonId());
            assertEquals(View.GONE, binding.textScroll.getVisibility());
            assertEquals("Titel", texts(binding).get(0));
            assertFalse(menuVisible(binding, R.id.action_find));
            assertFalse(menuVisible(binding, R.id.action_wrap));
            assertFalse(menuVisible(binding, R.id.action_goto_line));
            assertTrue(menuVisible(binding, R.id.action_edit));
            assertTrue(menuVisible(binding, R.id.action_blame));
        });
    }

    @Test
    public void imagesAreOnlyTheirAlternativeText() {
        open("README.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitPreview(fragment);

            final List<String> texts = texts(binding);
            assertTrue(texts.toString(), texts.contains("[Image: Logo]"));
            assertFalse(texts.toString().contains("zaehlpixel"));
        });
    }

    @Test
    public void theLastChoiceIsRemembered() {
        open("README.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitPreview(fragment);

            binding.modeSource.performClick();

            assertEquals(View.VISIBLE, binding.textScroll.getVisibility());
            assertEquals(View.GONE, binding.preview.getVisibility());
            assertEquals(README, String.valueOf(binding.code.getText()));
            assertTrue(menuVisible(binding, R.id.action_find));
            // Solange das Feld ausgeblendet war, hatte es kein Layout; die Färbung wird jetzt nachgeholt. Sie läuft verzögert,
            // deshalb muss die Testuhr dafür weiterlaufen.
            Screens.await(() -> {
                ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
                return binding.code.getText().getSpans(0, binding.code.length(), ForegroundColorSpan.class).length > 0;
            });
        });

        open("docs/guide.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertEquals(View.VISIBLE, binding.textScroll.getVisibility());
            assertEquals(R.id.mode_source, binding.mode.getCheckedButtonId());

            binding.modePreview.performClick();
            awaitPreview(fragment);
        });

        open("README.md").onFragment(this::awaitPreview);
    }

    @Test
    public void switchingToThePreviewClosesTheSearch() {
        open("README.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitPreview(fragment);
            binding.modeSource.performClick();
            clickMenu(binding, R.id.action_find);
            assertEquals(View.VISIBLE, binding.findBar.getVisibility());

            binding.modePreview.performClick();

            assertEquals(View.GONE, binding.findBar.getVisibility());
        });
    }

    @Test
    public void anLfsPointerIsNotRendered() throws Exception {
        write("gross.md", "version https://git-lfs.github.com/spec/v1\noid sha256:" + "a".repeat(64) + "\nsize 123\n");

        open("gross.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertEquals(View.GONE, binding.mode.getVisibility());
            assertEquals(View.VISIBLE, binding.textScroll.getVisibility());
            assertEquals(View.VISIBLE, binding.hint.getVisibility());
        });
    }

    @Test
    public void editingShowsTheSourceAndReturnsToThePreview() {
        open("README.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitPreview(fragment);

            clickMenu(binding, R.id.action_edit);

            assertEquals(View.VISIBLE, binding.textScroll.getVisibility());
            assertEquals(View.GONE, binding.preview.getVisibility());
            assertEquals(View.GONE, binding.mode.getVisibility());
            assertTrue(binding.code.isFocused());

            clickMenu(binding, R.id.action_done);

            assertEquals(View.VISIBLE, binding.preview.getVisibility());
            assertEquals(View.VISIBLE, binding.mode.getVisibility());
            assertEquals(R.id.mode_preview, binding.mode.getCheckedButtonId());
        });
    }

    @Test
    public void aSavedChangeShowsUpInThePreview() {
        open("README.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitPreview(fragment);
            clickMenu(binding, R.id.action_edit);
            binding.code.getText().replace(0, "# Titel".length(), "# Neuer Titel");

            clickMenu(binding, R.id.action_save);
            Screens.await(() -> !binding.toolbar.getMenu().findItem(R.id.action_save).isEnabled());
            clickMenu(binding, R.id.action_done);

            Screens.await(() -> "Neuer Titel".equals(texts(binding).stream().findFirst().orElse("")));
        });
    }

    @Test
    public void openingForEditingStartsInTheSource() {
        final Bundle arguments = arguments("README.md");
        arguments.putBoolean(FileViewerFragment.ARG_EDIT, true);

        Screens.launch(FileViewerFragment.class, arguments).onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertEquals(View.VISIBLE, binding.textScroll.getVisibility());
            assertEquals(View.GONE, binding.preview.getVisibility());
            assertTrue(menuVisible(binding, R.id.action_save));
        });
    }

    @Test
    public void otherFilesHaveNoPreview() {
        open("notiz.txt").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertEquals(View.GONE, binding.mode.getVisibility());
            assertEquals(View.VISIBLE, binding.textScroll.getVisibility());
            assertEquals(View.GONE, binding.preview.getVisibility());
            assertEquals(View.GONE, binding.hint.getVisibility());
        });
    }

    @Test
    public void aVeryLargeDocumentShowsOnlyItsSource() throws Exception {
        write("gross.md", "wort\n".repeat(MarkdownParser.MAX_CHARS / 5 + 1));

        open("gross.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertEquals(View.GONE, binding.mode.getVisibility());
            assertEquals(View.VISIBLE, binding.textScroll.getVisibility());
            assertEquals(View.VISIBLE, binding.hint.getVisibility());
            assertEquals(fragment.getString(R.string.markdown_too_large), binding.hint.getText().toString());
        });
    }

    @Test
    public void aDocumentTheParserRefusesShowsItsSource() throws Exception {
        write("bombe.md", "|a".repeat(500) + "|\n" + "|-".repeat(500) + "|\n" + "x\n".repeat(500));

        open("bombe.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);
            Screens.await(() -> binding.hint.getVisibility() == View.VISIBLE);

            assertEquals(fragment.getString(R.string.markdown_failed), binding.hint.getText().toString());
            assertEquals(View.VISIBLE, binding.textScroll.getVisibility());
            assertEquals(View.GONE, binding.mode.getVisibility());
        });
    }

    @Test
    public void aWebLinkOpensOnlyAfterShowingTheWholeAddress() {
        open("README.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitPreview(fragment);

            tap(binding, "Seite");

            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(dialog);
            assertEquals("https://example.invalid/pfad?x=1",
                    ((TextView) dialog.findViewById(android.R.id.message)).getText().toString());
            assertNull(shadowOf(app).getNextStartedActivity());

            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertNull(shadowOf(app).getNextStartedActivity());

            tap(binding, "Seite");
            ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();

            final Intent started = shadowOf(app).getNextStartedActivity();
            assertEquals(Intent.ACTION_VIEW, started.getAction());
            assertEquals(Uri.parse("https://example.invalid/pfad?x=1"), started.getData());
        });
    }

    @Test
    public void aRelativeLinkOpensTheFileInTheViewer() {
        open("README.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitPreview(fragment);
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.fileViewerFragment);

            tap(binding, "Anleitung");

            final NavBackStackEntry entry = navigation.getCurrentBackStackEntry();
            assertEquals(R.id.fileViewerFragment, entry.getDestination().getId());
            assertEquals("docs/guide.md", entry.getArguments().getString(FileViewerFragment.ARG_PATH));
            assertEquals(repo.getPath(), entry.getArguments().getString(FileViewerFragment.ARG_DIRECTORY));
        });
    }

    @Test
    public void forbiddenTargetsAreNoLinksAndMissingFilesSaySo() {
        open("README.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitPreview(fragment);

            assertEquals(List.of("Seite", "Anleitung", "Fehlt"), links(binding));

            tap(binding, "Fehlt");

            Screens.await(() -> fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text) != null);
            final TextView message = fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text);
            assertEquals(fragment.getString(R.string.markdown_link_missing, "fehlt.md"), message.getText().toString());
        });
    }

    @Test
    public void rotatingKeepsTheModeAndThePlace() throws Exception {
        write("lang.md", paragraphs(200));
        final FragmentScenario<FileViewerFragment> scenario = open("lang.md");
        scenario.onFragment(fragment -> scrollTo(awaitPreview(fragment), 60));

        scenario.recreate();

        scenario.onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitPreview(fragment);
            assertEquals(60, firstVisible(binding));
        });
    }

    @Test
    public void comingBackFromAnotherScreenKeepsTheModeAndThePlace() throws Exception {
        write("lang.md", paragraphs(200));
        final FragmentScenario<FileViewerFragment> scenario = open("lang.md");
        scenario.onFragment(fragment -> scrollTo(awaitPreview(fragment), 60));

        // Wie zu „Blame“ und zurück: Die Ansicht wird zerstört, das Fragment bleibt.
        final AtomicInteger container = new AtomicInteger();
        scenario.onFragment(fragment -> {
            final FragmentManager manager = fragment.getParentFragmentManager();
            container.set(((View) fragment.requireView().getParent()).getId());
            manager.beginTransaction().setReorderingAllowed(true).replace(container.get(), new Fragment())
                    .addToBackStack(null).commit();
            manager.executePendingTransactions();
            // Die Ansicht geht erst, wenn der Seitenwechsel zu Ende ist.
            Screens.await(() -> fragment.getView() == null);

            manager.popBackStackImmediate();
            Screens.await(() -> fragment.getView() != null);

            final FragmentFileViewerBinding binding = awaitPreview(fragment);
            assertEquals(60, firstVisible(binding));
        });
    }

    private FragmentScenario<FileViewerFragment> open(
            final String path
    ) {
        return Screens.launch(FileViewerFragment.class, arguments(path));
    }

    private Bundle arguments(
            final String path
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(FileViewerFragment.ARG_DIRECTORY, repo.getPath());
        arguments.putString(FileViewerFragment.ARG_PATH, path);
        return arguments;
    }

    private void write(
            final String path,
            final String content
    ) throws IOException {
        final File file = new File(repo, path);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String paragraphs(
            final int count
    ) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < count; index += 1) {
            text.append("Absatz ").append(index).append("\n\n");
        }
        return text.toString();
    }

    private static FragmentFileViewerBinding awaitText(
            final Fragment fragment
    ) {
        final FragmentFileViewerBinding binding = FragmentFileViewerBinding.bind(fragment.requireView());
        Screens.await(() -> binding.code.length() > 0);
        return binding;
    }

    private FragmentFileViewerBinding awaitPreview(
            final Fragment fragment
    ) {
        final FragmentFileViewerBinding binding = FragmentFileViewerBinding.bind(fragment.requireView());
        Screens.await(() -> binding.preview.getVisibility() == View.VISIBLE && binding.preview.getChildCount() > 0
                && !binding.preview.isLayoutRequested());
        return binding;
    }

    private static void scrollTo(
            final FragmentFileViewerBinding binding,
            final int position
    ) {
        ((LinearLayoutManager) binding.preview.getLayoutManager()).scrollToPositionWithOffset(position, 0);
        Screens.await(() -> firstVisible(binding) == position);
    }

    private static int firstVisible(
            final FragmentFileViewerBinding binding
    ) {
        return ((LinearLayoutManager) binding.preview.getLayoutManager()).findFirstVisibleItemPosition();
    }

    private static List<TextView> views(
            final FragmentFileViewerBinding binding
    ) {
        final List<TextView> views = new ArrayList<>();
        for (int index = 0; index < binding.preview.getChildCount(); index += 1) {
            final TextView text = binding.preview.getChildAt(index).findViewById(R.id.text);
            if (text != null) {
                views.add(text);
            }
        }
        return views;
    }

    private static List<String> texts(
            final FragmentFileViewerBinding binding
    ) {
        return views(binding).stream().map(view -> view.getText().toString()).toList();
    }

    private static List<String> links(
            final FragmentFileViewerBinding binding
    ) {
        final List<String> links = new ArrayList<>();
        for (final TextView view : views(binding)) {
            if (view.getText() instanceof final Spanned text) {
                for (final ClickableSpan span : text.getSpans(0, text.length(), ClickableSpan.class)) {
                    links.add(text.subSequence(text.getSpanStart(span), text.getSpanEnd(span)).toString());
                }
            }
        }
        return links;
    }

    private static void tap(
            final FragmentFileViewerBinding binding,
            final String label
    ) {
        for (final TextView view : views(binding)) {
            if (view.getText() instanceof final Spanned text) {
                for (final ClickableSpan span : text.getSpans(0, text.length(), ClickableSpan.class)) {
                    if (text.subSequence(text.getSpanStart(span), text.getSpanEnd(span)).toString().equals(label)) {
                        span.onClick(view);
                        ShadowLooper.idleMainLooper();
                        return;
                    }
                }
            }
        }
        throw new AssertionError("Kein Link „" + label + "“");
    }

    private static boolean menuVisible(
            final FragmentFileViewerBinding binding,
            final int item
    ) {
        return binding.toolbar.getMenu().findItem(item).isVisible();
    }

    private static void clickMenu(
            final FragmentFileViewerBinding binding,
            final int item
    ) {
        assertTrue(menuVisible(binding, item));
        binding.toolbar.getMenu().performIdentifierAction(item, 0);
        ShadowLooper.idleMainLooper();
    }
}
