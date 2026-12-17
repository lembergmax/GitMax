package de.lembergmax.gitmax.ui.files;

import static de.lembergmax.gitmax.ui.files.FilesScreens.awaitNames;
import static de.lembergmax.gitmax.ui.files.FilesScreens.menu;
import static de.lembergmax.gitmax.ui.files.FilesScreens.row;
import static de.lembergmax.gitmax.ui.files.FilesScreens.rowMenu;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ui.FileUriShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Snackbars;
import de.lembergmax.gitmax.ui.Taps;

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
import java.util.function.BiConsumer;

/** Anlegen, Umbenennen und Löschen in der Dateiansicht, samt allem, was dabei nicht erlaubt ist, und das Weitergeben. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = FileUriShadow.class)
public final class FilesChangesTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        Git.init().setInitialBranch("main").setDirectory(repo).call().close();
        write("notiz.txt", "hallo\n");
        write("src/App.java", "class App {}\n");
    }

    @Test
    public void aNewFileAppearsInTheFolderOnDisk() {
        inRoot((fragment, root) -> {
            menu(root, R.id.action_new_file);
            assertEquals("New file", Taps.title(Taps.dialog()));
            enter("  neu.txt ", "Create");

            awaitNames(root, "src", "neu.txt", "notiz.txt");
            assertTrue(file("neu.txt").isFile());
            assertEquals(0, file("neu.txt").length());
        });
    }

    @Test
    public void aNewFolderIsCreatedInTheOpenFolder() {
        in("src", (fragment, root) -> {
            menu(root, R.id.action_new_folder);
            enter("unter", "Create");

            awaitNames(root, "unter", "App.java");
            assertTrue(file("src/unter").isDirectory());
        });
    }

    @Test
    public void anEmptyNameKeepsTheDialogOpen() {
        inRoot((fragment, root) -> {
            menu(root, R.id.action_new_file);

            enter("   ", "Create");

            final AlertDialog dialog = Taps.dialog();
            final TextInputLayout layout = dialog.findViewById(R.id.name_layout);
            assertEquals(fragment.getString(R.string.files_error_invalid_name), String.valueOf(layout.getError()));
        });
    }

    @Test
    public void cancellingCreatesNothing() {
        inRoot((fragment, root) -> {
            menu(root, R.id.action_new_file);
            input().setText("neu.txt");

            Taps.cancel(Taps.dialog());

            assertFalse(file("neu.txt").exists());
        });
    }

    @Test
    public void namesTheStorageForbidsAreRefused() {
        inRoot((fragment, root) -> {
            for (final String name : new String[] {"a:b", ".git", ".GIT", "..", "unter/datei"}) {
                menu(root, R.id.action_new_folder);
                enter(name, "Create");
                Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_error_invalid_name));
            }
            awaitNames(root, "src", "notiz.txt");
            assertFalse(file("unter").exists());
        });
    }

    @Test
    public void anExistingNameIsNotOverwritten() {
        inRoot((fragment, root) -> {
            menu(root, R.id.action_new_file);
            enter("notiz.txt", "Create");

            Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_error_exists));
            assertEquals("hallo\n", content("notiz.txt"));
        });
    }

    @Test
    public void whatTheFileSystemRejectsIsReported() {
        inRoot((fragment, root) -> {
            menu(root, R.id.action_new_file);
            enter("x".repeat(300), "Create");

            Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_error_io));
        });
    }

    @Test
    public void renamingAFileKeepsItsContent() {
        inRoot((fragment, root) -> {
            rowMenu(root, "notiz.txt", "Rename");
            assertEquals("notiz.txt", String.valueOf(input().getText()));
            enter("merkzettel.txt", "Rename");

            awaitNames(root, "src", "merkzettel.txt");
            assertFalse(file("notiz.txt").exists());
            assertEquals("hallo\n", content("merkzettel.txt"));
        });
    }

    @Test
    public void renamingAFolderTakesItsContentAlong() {
        inRoot((fragment, root) -> {
            rowMenu(root, "src", "Rename");
            enter("quellen", "Rename");

            awaitNames(root, "quellen", "notiz.txt");
            assertEquals("class App {}\n", content("quellen/App.java"));
        });
    }

    @Test
    public void renamingOntoAnotherFileIsRefused() throws Exception {
        write("zweite.txt", "zwei\n");

        inRoot((fragment, root) -> {
            rowMenu(root, "zweite.txt", "Rename");
            enter("notiz.txt", "Rename");

            Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_error_exists));
            assertEquals("hallo\n", content("notiz.txt"));
            assertEquals("zwei\n", content("zweite.txt"));
        });
    }

    @Test
    public void renamingIntoTheGitDirectoryIsRefused() {
        inRoot((fragment, root) -> {
            rowMenu(root, "src", "Rename");
            enter(".git", "Rename");

            Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_error_invalid_name));
            assertTrue(file("src/App.java").isFile());
        });
    }

    @Test
    public void deletingAFileAsksAndCancelKeepsIt() {
        inRoot((fragment, root) -> {
            rowMenu(root, "notiz.txt", "Delete");
            final AlertDialog dialog = Taps.dialog();
            assertEquals(fragment.getString(R.string.files_delete_file_body, "notiz.txt"), Taps.message(dialog));
            Taps.cancel(dialog);
            assertTrue(file("notiz.txt").exists());

            rowMenu(root, "notiz.txt", "Delete");
            Taps.confirm(Taps.dialog());

            awaitNames(root, "src");
            assertFalse(file("notiz.txt").exists());
        });
    }

    @Test
    public void deletingAFolderRemovesWhatIsInIt() {
        inRoot((fragment, root) -> {
            rowMenu(root, "src", "Delete");
            final AlertDialog dialog = Taps.dialog();
            assertEquals(fragment.getString(R.string.files_delete_folder_body, "src"), Taps.message(dialog));
            Taps.confirm(dialog);

            awaitNames(root, "notiz.txt");
            assertFalse(file("src").exists());
            assertTrue("Das Repo selbst bleibt", file(".git").isDirectory());
        });
    }

    @Test
    public void deletingWhatIsAlreadyGoneSaysSo() {
        inRoot((fragment, root) -> {
            rowMenu(root, "notiz.txt", "Delete");
            assertTrue(file("notiz.txt").delete());

            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_error_not_found));
            awaitNames(root, "src");
        });
    }

    @Test
    public void renamingWhatIsAlreadyGoneSaysSo() {
        inRoot((fragment, root) -> {
            rowMenu(root, "notiz.txt", "Rename");
            assertTrue(file("notiz.txt").delete());

            enter("anders.txt", "Rename");

            Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_error_not_found));
            assertFalse(file("anders.txt").exists());
        });
    }

    @Test
    public void theGitDirectoryCannotBeListed() {
        in(".git", (fragment, root) -> {
            // Als erster Test eines Laufs ist er langsam: Snackbars sieht die Meldung auch, wenn sie gleich wieder verschwindet.
            Snackbars.await(fragment, fragment.getString(R.string.files_error_protected));
            assertEquals(View.VISIBLE, root.findViewById(R.id.empty).getVisibility());
            assertTrue(FilesScreens.names(root).isEmpty());
        });
    }

    @Test
    public void aFolderOutsideTheRepoCannotBeListed() {
        in("..", (fragment, root) -> {
            Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_error_protected));
            assertTrue(FilesScreens.names(root).isEmpty());
        });
    }

    @Test
    public void aFolderThatIsGoneSaysSo() {
        in("weg", (fragment, root) -> Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_error_not_found)));
    }

    @Test
    public void openingElsewhereAndSharingHandOverTheFile() {
        inRoot((fragment, root) -> {
            rowMenu(root, "notiz.txt", "Open in another app");
            final Intent view = chosen();
            assertEquals(Intent.ACTION_VIEW, view.getAction());
            assertEquals("notiz.txt", view.getData().getLastPathSegment());

            rowMenu(root, "notiz.txt", "Share");
            assertEquals(Intent.ACTION_SEND, chosen().getAction());
        });
    }

    @Test
    public void withoutAnAppForItOpeningAndSharingSaySo() {
        shadowOf(app).checkActivities(true);

        inRoot((fragment, root) -> {
            rowMenu(root, "notiz.txt", "Open in another app");
            Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_no_app));

            rowMenu(root, "notiz.txt", "Share");
            Taps.awaitSnackbar(fragment, fragment.getString(R.string.files_no_app));
            assertNull(shadowOf(app).getNextStartedActivity());
        });
    }

    @Test
    public void aFolderCannotBeSharedOrOpenedElsewhere() {
        inRoot((fragment, root) -> {
            row(root, "src").findViewById(R.id.more).performClick();

            assertArrayEquals(new String[] {"Rename", "Delete"}, Taps.menuLabels().toArray(new String[0]));
        });
    }

    private void inRoot(
            final BiConsumer<Fragment, View> test
    ) {
        in("", test);
    }

    /** Öffnet den Ordner, wartet auf seine Zeilen und führt die Prüfung aus. */
    private void in(
            final String path,
            final BiConsumer<Fragment, View> test
    ) {
        FilesScreens.open(repo, path).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() != View.VISIBLE);
            test.accept(fragment, root);
        });
    }

    /** Trägt den Namen in den offenen Dialog ein und bestätigt ihn. */
    private static void enter(
            final String name,
            final String button
    ) {
        final AlertDialog dialog = Taps.dialog();
        input().setText(name);
        assertEquals(button, dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        Taps.confirm(dialog);
    }

    private static TextInputEditText input() {
        ShadowLooper.idleMainLooper();
        return ((AlertDialog) ShadowDialog.getLatestDialog()).findViewById(R.id.name_input);
    }

    /** Die Absicht hinter der zuletzt gestarteten Auswahl. */
    private Intent chosen() {
        ShadowLooper.idleMainLooper();
        final Intent chooser = shadowOf(app).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        return chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
    }

    private File file(
            final String path
    ) {
        return new File(repo, path);
    }

    private String content(
            final String path
    ) {
        try {
            return new String(Files.readAllBytes(file(path).toPath()), StandardCharsets.UTF_8);
        } catch (final java.io.IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private void write(
            final String path,
            final String content
    ) throws Exception {
        Files.createDirectories(file(path).getParentFile().toPath());
        Files.write(file(path).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }
}
