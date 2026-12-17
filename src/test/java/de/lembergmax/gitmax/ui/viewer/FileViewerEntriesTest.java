package de.lembergmax.gitmax.ui.viewer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.widget.Toolbar;
import androidx.core.widget.NestedScrollView;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.advanced.HistoryFragment;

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
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Prüft die neuen Wege des Viewers: an einer Zeile öffnen und „Verlauf dieser Datei“. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class FileViewerEntriesTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private File repo;
    private String content;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        content = IntStream.rangeClosed(1, 300).mapToObj(line -> "Zeile " + line).collect(Collectors.joining("\n"));
        Files.createDirectories(new File(repo, "src").toPath());
        Files.write(new File(repo, "src/lang.txt").toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void aLineNumberOpensTheFileAtThatLine() {
        final Bundle arguments = arguments();
        arguments.putInt(FileViewerFragment.ARG_LINE, 200);

        Screens.launch(FileViewerFragment.class, arguments).onFragment(fragment -> {
            final View root = fragment.requireView();
            final EditText code = root.findViewById(R.id.code);
            final NestedScrollView scroll = root.findViewById(R.id.text_scroll);

            Screens.await(() -> code.getSelectionStart() == content.indexOf("Zeile 200\n"));
            // Nach den ersten 250 ms der Testuhr rollt die Ansicht weich, und ohne Zeichnen bewegt sich dabei nichts:
            // computeScroll übernimmt, was sonst das Zeichnen täte.
            Screens.await(() -> {
                ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS);
                scroll.computeScroll();
                return scroll.getScrollY() > 0;
            });
        });
    }

    @Test
    public void withoutALineTheFileStartsAtTheTop() {
        Screens.launch(FileViewerFragment.class, arguments()).onFragment(fragment -> {
            final View root = fragment.requireView();
            final EditText code = root.findViewById(R.id.code);

            Screens.await(() -> code.length() > 0);
            ShadowLooper.idleMainLooper();

            assertEquals(0, code.getSelectionStart());
        });
    }

    @Test
    public void aMarkdownFileOpenedAtALineShowsItsSource() throws Exception {
        Files.write(new File(repo, "src/notes.md").toPath(), content.getBytes(StandardCharsets.UTF_8));
        final Bundle arguments = arguments();
        arguments.putString(FileViewerFragment.ARG_PATH, "src/notes.md");
        arguments.putInt(FileViewerFragment.ARG_LINE, 200);

        Screens.launch(FileViewerFragment.class, arguments).onFragment(fragment -> {
            final View root = fragment.requireView();
            final EditText code = root.findViewById(R.id.code);

            Screens.await(() -> code.getSelectionStart() == content.indexOf("Zeile 200\n"));

            assertEquals(View.VISIBLE, root.findViewById(R.id.text_scroll).getVisibility());
            assertEquals(View.GONE, root.findViewById(R.id.preview).getVisibility());
        });
    }

    @Test
    public void theMenuLeadsToTheHistoryOfTheFileUnlessItIsBeingEdited() {
        Screens.launch(FileViewerFragment.class, arguments()).onFragment(fragment -> {
            final View root = fragment.requireView();
            final Toolbar toolbar = root.findViewById(R.id.toolbar);
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.fileViewerFragment);
            Screens.await(() -> toolbar.getMenu().findItem(R.id.action_edit).isVisible());
            assertTrue(toolbar.getMenu().findItem(R.id.action_history).isVisible());

            toolbar.getMenu().performIdentifierAction(R.id.action_edit, 0);
            assertFalse(toolbar.getMenu().findItem(R.id.action_history).isVisible());
            toolbar.getMenu().performIdentifierAction(R.id.action_done, 0);
            assertTrue(toolbar.getMenu().findItem(R.id.action_history).isVisible());

            toolbar.getMenu().performIdentifierAction(R.id.action_history, 0);

            assertEquals(R.id.historyFragment, navigation.getCurrentDestination().getId());
            final Bundle opened = navigation.getCurrentBackStackEntry().getArguments();
            assertEquals(repo.getAbsolutePath(), opened.getString(HistoryFragment.ARG_DIRECTORY));
            assertEquals("src/lang.txt", opened.getString(HistoryFragment.ARG_PATH));
        });
    }

    private Bundle arguments() {
        final Bundle arguments = new Bundle();
        arguments.putString(FileViewerFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(FileViewerFragment.ARG_PATH, "src/lang.txt");
        return arguments;
    }
}
