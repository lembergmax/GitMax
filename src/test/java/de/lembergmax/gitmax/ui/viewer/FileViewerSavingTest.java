package de.lembergmax.gitmax.ui.viewer;

import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitEditor;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.bytes;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.disk;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.editorText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.enabled;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.menu;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.shows;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.tap;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.type;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.write;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.navigation.Navigation;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentFileViewerBinding;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Taps;
import de.lembergmax.gitmax.ui.repo.RepoDetailFragment;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Speichern im Editor: Zeilenenden und BOM bleiben, Änderungen von außen werden nicht still überschrieben, und was noch nicht
 * auf der Platte steht, gilt weiter als ungespeichert, auch über Drehung, Verlassen und „Speichern und committen“.
 */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class FileViewerSavingTest {

    private static final String PATH = "src/notiz.txt";
    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        write(repo, PATH, "eins\nzwei\n");
    }

    @Test
    public void aWindowsFileKeepsItsLineEndingsAndItsByteOrderMark() throws Exception {
        write(repo, PATH, withBom("eins\r\nzwei\r\n"));

        open().onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);
            assertTrue(binding.toolbar.getSubtitle().toString(), binding.toolbar.getSubtitle().toString().endsWith("CRLF"));
            assertEquals("eins\nzwei\n", editorText(binding));

            menu(binding, R.id.action_edit);
            type(binding, "eins\nneu\nzwei\n");
            save(binding);

            assertArrayEquals(withBom("eins\r\nneu\r\nzwei\r\n"), bytes(repo, PATH));
        });
    }

    @Test
    public void aUnixFileStaysWithoutCarriageReturnsAndByteOrderMark() {
        open().onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);

            type(binding, "eins\nzwei\ndrei\n");
            save(binding);

            assertArrayEquals("eins\nzwei\ndrei\n".getBytes(StandardCharsets.UTF_8), bytes(repo, PATH));
            assertEquals("3 lines · LF", binding.toolbar.getSubtitle().toString());
        });
    }

    @Test
    public void savingIsOnlyOfferedOnceSomethingWasTyped() {
        open().onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);

            assertTrue(shows(binding, R.id.action_save));
            assertFalse(enabled(binding, R.id.action_save));
            type(binding, "anders\n");
            assertTrue(enabled(binding, R.id.action_save));

            save(binding);

            assertFalse(enabled(binding, R.id.action_save));
            Taps.awaitSnackbar(fragment, fragment.getString(R.string.viewer_saved));
        });
    }

    @Test
    public void doneWithoutChangesReturnsToReading() {
        open().onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);

            menu(binding, R.id.action_done);

            assertTrue(shows(binding, R.id.action_edit));
            assertFalse(shows(binding, R.id.action_save));
            assertEquals("eins\nzwei\n", disk(repo, PATH));
        });
    }

    @Test
    public void aChangeFromOutsideIsNotOverwrittenWithoutAsking() {
        open().onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            writeFromOutside("von einer anderen App geschrieben\n");

            type(binding, "mein Text\n");
            tap(binding, R.id.action_save);
            final AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.viewer_changed_title));
            Taps.cancel(dialog);

            assertEquals("von einer anderen App geschrieben\n", disk(repo, PATH));
            assertEquals("mein Text\n", editorText(binding));
            assertTrue(enabled(binding, R.id.action_save));
        });
    }

    @Test
    public void overwritingAfterTheWarningWritesTheTextOfTheEditor() {
        open().onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            writeFromOutside("von einer anderen App geschrieben\n");

            type(binding, "mein Text\n");
            tap(binding, R.id.action_save);
            Taps.confirm(Taps.awaitDialog(fragment.getString(R.string.viewer_changed_title)));

            Screens.await(() -> !enabled(binding, R.id.action_save));
            assertEquals("mein Text\n", disk(repo, PATH));
        });
    }

    @Test
    public void aFailedSaveSaysSoKeepsTheTextAndCanBeRepeated() throws Exception {
        // Ein Ordner mit Inhalt an der Stelle der Zwischendatei lässt das Schreiben scheitern.
        final File obstacle = new File(repo, "src/.notiz.txt.gitmax-tmp/im-weg");
        Files.createDirectories(obstacle.toPath());

        open().onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);

            type(binding, "mein Text\n");
            tap(binding, R.id.action_save);
            Taps.awaitSnackbar(fragment, fragment.getString(R.string.viewer_save_failed));

            assertEquals("eins\nzwei\n", disk(repo, PATH));
            assertEquals("mein Text\n", editorText(binding));
            assertTrue(enabled(binding, R.id.action_save));

            assertTrue(obstacle.delete());
            assertTrue(obstacle.getParentFile().delete());
            save(binding);

            assertEquals("mein Text\n", disk(repo, PATH));
        });
    }

    @Test
    public void savingAgainBeforeTheFirstSaveIsDoneKeepsTheNewerTextUnsaved() {
        open().onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            type(binding, "erste Fassung\n");
            tap(binding, R.id.action_save);

            // Das Ergebnis des ersten Speicherns ist noch unterwegs; weitergetippt und noch einmal gespeichert.
            type(binding, "erste Fassung\nnachgetippt\n");
            tap(binding, R.id.action_save);
            Taps.awaitSnackbar(fragment, fragment.getString(R.string.viewer_saved));

            assertEquals("erste Fassung\n", disk(repo, PATH));
            assertTrue("Der nachgetippte Text steht nicht auf der Platte", enabled(binding, R.id.action_save));
            back(fragment);
            assertEquals(fragment.getString(R.string.viewer_unsaved_title), Taps.title(Taps.dialog()));
        });
    }

    @Test
    public void saveAndCommitWritesTheFileAndHandsItToTheRepo() {
        open().onFragment(fragment -> {
            final TestNavHostController navigation = navigationBelowTheRepo(fragment);
            final AtomicReference<String> handedOver = commitRequests(fragment);
            final FragmentFileViewerBinding binding = awaitEditor(fragment);

            type(binding, "fertig\n");
            menu(binding, R.id.action_save_and_commit);

            Screens.await(() -> PATH.equals(handedOver.get()));
            assertEquals("fertig\n", disk(repo, PATH));
            assertEquals(R.id.repoDetailFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void saveAndCommitStaysIfSomethingWasTypedMeanwhile() {
        open().onFragment(fragment -> {
            final TestNavHostController navigation = navigationBelowTheRepo(fragment);
            final AtomicReference<String> handedOver = commitRequests(fragment);
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            type(binding, "erste Fassung\n");
            tap(binding, R.id.action_save_and_commit);

            type(binding, "erste Fassung\nnachgetippt\n");
            Taps.awaitSnackbar(fragment, fragment.getString(R.string.viewer_saved));

            assertEquals(R.id.fileViewerFragment, navigation.getCurrentDestination().getId());
            assertEquals(null, handedOver.get());
            assertTrue(enabled(binding, R.id.action_save));
        });
    }

    @Test
    public void saveAndCommitTappedDuringASaveStillLeadsToTheCommit() {
        open().onFragment(fragment -> {
            final TestNavHostController navigation = navigationBelowTheRepo(fragment);
            final AtomicReference<String> handedOver = commitRequests(fragment);
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            type(binding, "fertig\n");

            tap(binding, R.id.action_save);
            tap(binding, R.id.action_save_and_commit);

            Screens.await(() -> PATH.equals(handedOver.get()));
            assertEquals("fertig\n", disk(repo, PATH));
            assertEquals(R.id.repoDetailFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void aPlainSaveDuringSaveAndCommitDoesNotCancelTheCommit() {
        open().onFragment(fragment -> {
            final TestNavHostController navigation = navigationBelowTheRepo(fragment);
            final AtomicReference<String> handedOver = commitRequests(fragment);
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            type(binding, "fertig\n");

            tap(binding, R.id.action_save_and_commit);
            tap(binding, R.id.action_save);

            Screens.await(() -> PATH.equals(handedOver.get()));
            assertEquals("fertig\n", disk(repo, PATH));
            assertEquals(R.id.repoDetailFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void saveAndCommitAfterTheWarningStillLeadsToTheCommit() {
        open().onFragment(fragment -> {
            final TestNavHostController navigation = navigationBelowTheRepo(fragment);
            final AtomicReference<String> handedOver = commitRequests(fragment);
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            writeFromOutside("von einer anderen App geschrieben\n");

            type(binding, "fertig\n");
            tap(binding, R.id.action_save_and_commit);
            Taps.confirm(Taps.awaitDialog(fragment.getString(R.string.viewer_changed_title)));

            Screens.await(() -> PATH.equals(handedOver.get()));
            assertEquals("fertig\n", disk(repo, PATH));
            assertEquals(R.id.repoDetailFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void unsavedInputSurvivesARotation() {
        final FragmentScenario<FileViewerFragment> scenario = open();
        scenario.onFragment(fragment -> type(awaitEditor(fragment), "halb getippt\n"));

        scenario.recreate();

        scenario.onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);
            assertEquals("halb getippt\n", editorText(binding));
            assertTrue(enabled(binding, R.id.action_save));
            assertEquals("eins\nzwei\n", disk(repo, PATH));

            back(fragment);
            Taps.confirm(Taps.dialog());

            Screens.await(() -> !enabled(binding, R.id.action_save));
            assertEquals("halb getippt\n", disk(repo, PATH));
        });
    }

    @Test
    public void aSavedChangeIsNotRolledBackAfterARotation() {
        final FragmentScenario<FileViewerFragment> scenario = open();
        scenario.onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            type(binding, "gespeichert\n");
            save(binding);
            menu(binding, R.id.action_done);
        });

        scenario.recreate();

        scenario.onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);
            assertEquals("gespeichert\n", editorText(binding));

            menu(binding, R.id.action_edit);
            binding.code.getText().append("noch mehr\n");
            save(binding);

            assertEquals("gespeichert\nnoch mehr\n", disk(repo, PATH));
        });
    }

    @Test
    public void afterARestartWithoutTheDraftTheUntouchedFileIsShown() {
        open().onFragment(fragment -> {
            type(awaitEditor(fragment), "halb getippt\n");
            final FragmentManager manager = fragment.getParentFragmentManager();
            final int container = ((View) fragment.requireView().getParent()).getId();
            // Wie nach dem Ende des Prozesses: Der Zustand der Ansicht ist gesichert, das ViewModel mit dem Entwurf ist neu.
            final Fragment.SavedState saved = manager.saveFragmentInstanceState(fragment);
            final FileViewerFragment restarted = new FileViewerFragment();
            restarted.setArguments(fragment.requireArguments());
            restarted.setInitialSavedState(saved);

            manager.beginTransaction().replace(container, restarted).commitNow();

            final FragmentFileViewerBinding binding = awaitText(restarted);
            assertEquals("eins\nzwei\n", editorText(binding));
            assertTrue(shows(binding, R.id.action_save));
            assertFalse("Nichts ist geändert", enabled(binding, R.id.action_save));
        });
    }

    @Test
    public void leavingWithChangesAsksAndKeepEditingStays() {
        final FragmentScenario<FileViewerFragment> scenario = open();
        scenario.onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            type(binding, "halb getippt\n");

            back(fragment);
            final AlertDialog dialog = Taps.dialog();
            assertEquals(fragment.getString(R.string.viewer_unsaved_title), Taps.title(dialog));
            Taps.press(dialog, AlertDialog.BUTTON_NEUTRAL);

            assertFalse(fragment.requireActivity().isFinishing());
            assertEquals("halb getippt\n", editorText(binding));
            assertTrue(enabled(binding, R.id.action_save));
        });
    }

    @Test
    public void discardingLeavesTheFileAsItWas() {
        final FragmentScenario<FileViewerFragment> scenario = open();
        final AtomicReference<FragmentActivity> screen = new AtomicReference<>();
        scenario.onFragment(fragment -> {
            screen.set(fragment.requireActivity());
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            type(binding, "halb getippt\n");

            back(fragment);
            Taps.cancel(Taps.dialog());
        });

        ShadowLooper.idleMainLooper();
        // Ohne Navigation führt Zurück aus der Activity hinaus.
        assertTrue(screen.get().isFinishing());
        assertEquals("eins\nzwei\n", disk(repo, PATH));
    }

    @Test
    public void doneWithChangesOffersToSaveThem() {
        open().onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitEditor(fragment);
            type(binding, "doch fertig\n");

            menu(binding, R.id.action_done);
            Taps.confirm(Taps.dialog());

            Screens.await(() -> !enabled(binding, R.id.action_save));
            assertEquals("doch fertig\n", disk(repo, PATH));
        });
    }

    @Test
    public void openingForEditingStartsInTheEditor() {
        final Bundle arguments = ViewerScreens.arguments(repo, PATH);
        arguments.putBoolean(FileViewerFragment.ARG_EDIT, true);

        Screens.launch(FileViewerFragment.class, arguments).onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertTrue(shows(binding, R.id.action_save));
            assertTrue(binding.code.isFocused());
            assertFalse(shows(binding, R.id.action_edit));
        });
    }

    private FragmentScenario<FileViewerFragment> open() {
        return ViewerScreens.open(repo, PATH);
    }

    private static void save(
            final FragmentFileViewerBinding binding
    ) {
        menu(binding, R.id.action_save);
        Screens.await(() -> !enabled(binding, R.id.action_save));
    }

    private static void back(
            final Fragment fragment
    ) {
        fragment.requireActivity().getOnBackPressedDispatcher().onBackPressed();
        ShadowLooper.idleMainLooper();
    }

    private void writeFromOutside(
            final String content
    ) {
        try {
            write(repo, PATH, content);
        } catch (final IOException unwritable) {
            throw new IllegalStateException(unwritable);
        }
    }

    /** Wie in der App: Die Datei wurde vom Repo aus geöffnet, das Repo liegt also darunter im Stapel. */
    private TestNavHostController navigationBelowTheRepo(
            final Fragment fragment
    ) {
        final TestNavHostController navigation = new TestNavHostController(fragment.requireContext());
        navigation.setGraph(R.navigation.nav_main);
        navigation.navigate(R.id.repoDetailFragment);
        navigation.navigate(R.id.fileViewerFragment, ViewerScreens.arguments(repo, PATH));
        Navigation.setViewNavController(fragment.requireView(), navigation);
        return navigation;
    }

    /** Was der Viewer dem Repo-Detail zum Vormerken und Committen übergibt. */
    private static AtomicReference<String> commitRequests(
            final Fragment fragment
    ) {
        final AtomicReference<String> path = new AtomicReference<>();
        fragment.getParentFragmentManager().setFragmentResultListener(RepoDetailFragment.REQUEST_COMMIT_KEY, fragment.requireActivity(),
                (key, result) -> path.set(result.getString(RepoDetailFragment.REQUEST_COMMIT_PATH)));
        return path;
    }

    private static byte[] withBom(
            final String content
    ) {
        final byte[] text = content.getBytes(StandardCharsets.UTF_8);
        final byte[] bytes = Arrays.copyOf(BOM, BOM.length + text.length);
        System.arraycopy(text, 0, bytes, BOM.length, text.length);
        return bytes;
    }
}
