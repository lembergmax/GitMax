package de.lembergmax.gitmax.ui.viewer;

import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitInfo;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.editorText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.menu;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.shows;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentFileViewerBinding;
import de.lembergmax.gitmax.ui.FileUriShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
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
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.function.Consumer;

/**
 * Was der Viewer bei Dateien zeigt, die er nicht oder nur lesend öffnen kann, dazu der Schutz vor Pfaden außerhalb des Repos und
 * das Weitergeben an andere Apps.
 */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = FileUriShadow.class)
public final class FileViewerContentTest {

    private static final long MEBIBYTE = 1024L * 1024L;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        write(repo, "notiz.txt", "hallo\n");
    }

    @Test
    public void aBinaryFileIsNotShownAsText() throws Exception {
        write(repo, "daten.bin", new byte[] {1, 2, 0, 3});

        info("daten.bin", binding -> {
            assertEquals("Binary file", title(binding));
            assertEquals("This file does not contain text (4 B).", binding.infoBody.getText().toString());
            assertEquals(View.GONE, binding.textScroll.getVisibility());
            assertFalse(shows(binding, R.id.action_edit));
            assertFalse(shows(binding, R.id.action_find));
            assertTrue(shows(binding, R.id.action_history));
        });
    }

    @Test
    public void otherEncodingsAreNotShownSoNothingGetsLost() throws Exception {
        write(repo, "latin.txt", new byte[] {(byte) 0xC3, 0x28});

        info("latin.txt", binding -> {
            assertEquals("Not UTF-8 text", title(binding));
            assertFalse(shows(binding, R.id.action_edit));
        });
    }

    @Test
    public void mixedLineEndingsMakeTheFileReadOnlyEvenWhenOpenedForEditing() throws Exception {
        write(repo, "gemischt.txt", "eins\r\nzwei\n");
        final Bundle arguments = ViewerScreens.arguments(repo, "gemischt.txt");
        arguments.putBoolean(FileViewerFragment.ARG_EDIT, true);

        Screens.launch(FileViewerFragment.class, arguments).onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertEquals(View.VISIBLE, binding.hint.getVisibility());
            assertEquals(fragment.getString(R.string.viewer_read_only_mixed), binding.hint.getText().toString());
            assertTrue(binding.toolbar.getSubtitle().toString().endsWith("LF/CRLF"));
            assertFalse(shows(binding, R.id.action_edit));
            assertFalse(shows(binding, R.id.action_save));
        });
    }

    @Test
    public void aTextOverTheEditLimitIsShownReadOnly() throws Exception {
        write(repo, "lang.txt", ("x".repeat(999) + "\n").repeat(1100));

        ViewerScreens.open(repo, "lang.txt").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertEquals(fragment.getString(R.string.viewer_read_only_large), binding.hint.getText().toString());
            assertFalse(shows(binding, R.id.action_edit));
            assertTrue(shows(binding, R.id.action_find));
        });
    }

    @Test
    public void aLargeFileIsOnlyOpenedAfterAsking() throws Exception {
        // Über der Anzeigegrenze; das Nullbyte macht daraus nach dem Lesen eine Binärdatei, ohne 2 MB Text zu setzen.
        sized("gross.dat", 3 * MEBIBYTE);

        info("gross.dat", binding -> {
            assertEquals("Large file", title(binding));
            assertEquals(View.VISIBLE, binding.infoAction.getVisibility());
            assertEquals("Open anyway", binding.infoAction.getText().toString());

            binding.infoAction.performClick();

            Screens.await(() -> "Binary file".equals(title(binding)));
            assertEquals(View.GONE, binding.infoAction.getVisibility());
        });
    }

    @Test
    public void aFileTooLargeToOpenAtAllOffersNoButtonThatDoesNothing() throws Exception {
        sized("riesig.dat", 11 * MEBIBYTE);

        info("riesig.dat", binding -> {
            assertEquals("Large file", title(binding));
            assertEquals(View.GONE, binding.infoAction.getVisibility());
            assertEquals("This file is 12 MB in size. GitMax opens files up to 10 MB.", binding.infoBody.getText().toString());
        });
    }

    @Test
    public void anLfsPointerSaysThatTheContentIsMissing() throws Exception {
        write(repo, "video.txt", pointer(5_000_000));

        ViewerScreens.open(repo, "video.txt").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertEquals(View.VISIBLE, binding.hint.getVisibility());
            assertTrue(binding.hint.getText().toString(), binding.hint.getText().toString().contains("LFS pointer"));
            assertTrue(binding.hint.getText().toString().contains("5.0 MB"));
        });
    }

    @Test
    public void anEmptyFileCanBeEdited() throws Exception {
        write(repo, "leer.txt", "");

        ViewerScreens.open(repo, "leer.txt").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertEquals("0 lines · LF", binding.toolbar.getSubtitle().toString());
            assertTrue(shows(binding, R.id.action_edit));
        });
    }

    @Test
    public void aMissingFileSaysSo() {
        info("gibt/es/nicht.txt", binding -> {
            assertEquals("Not found.", title(binding));
            assertFalse(shows(binding, R.id.action_edit));
            assertFalse(shows(binding, R.id.action_history));
        });
    }

    @Test
    public void nothingOutsideTheRepoIsOpened() throws Exception {
        write(folder.getRoot(), "geheim.txt", "nicht zeigen\n");

        info("../geheim.txt", binding -> {
            assertEquals("Not found.", title(binding));
            assertEquals("", editorText(binding));
            assertFalse(shows(binding, R.id.action_edit));
        });
    }

    @Test
    public void theGitDirectoryIsNotOpened() throws Exception {
        write(repo, ".git/config", "[remote]\n");

        info(".git/config", binding -> {
            assertEquals("Not found.", title(binding));
            assertEquals("", editorText(binding));
            assertFalse(shows(binding, R.id.action_edit));
        });
    }

    @Test
    public void openingElsewhereHandsOverTheFileForReadingOnly() {
        ViewerScreens.open(repo, "notiz.txt").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            menu(binding, R.id.action_open_external);
            final Intent view = chosen();
            assertEquals(Intent.ACTION_VIEW, view.getAction());
            assertEquals("text/plain", view.getType());
            assertEquals("notiz.txt", view.getData().getLastPathSegment());
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, view.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION);
            assertEquals(0, view.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

            menu(binding, R.id.action_share);
            final Intent send = chosen();
            assertEquals(Intent.ACTION_SEND, send.getAction());
            assertEquals("notiz.txt", send.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class).getLastPathSegment());
        });
    }

    @Test
    public void withoutAnAppForItOpeningAndSharingSaySo() {
        shadowOf(app).checkActivities(true);

        ViewerScreens.open(repo, "notiz.txt").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            menu(binding, R.id.action_open_external);
            Taps.awaitSnackbar(fragment, "No app can open this file.");

            menu(binding, R.id.action_share);
            Taps.awaitSnackbar(fragment, "No app can open this file.");
            assertNull(shadowOf(app).getNextStartedActivity());
        });
    }

    @Test
    public void aWebLinkWithoutABrowserSaysSo() throws Exception {
        write(repo, "links.md", "[Seite](https://example.invalid/)\n");
        shadowOf(app).checkActivities(true);

        ViewerScreens.open(repo, "links.md").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = ViewerScreens.bind(fragment);
            Screens.await(() -> MarkdownViews.link(binding, "Seite") != null);

            MarkdownViews.tap(binding, "Seite");
            // Solange die Rückfrage offen ist, kommt keine zweite dazu.
            final AlertDialog first = Taps.dialog();
            MarkdownViews.tap(binding, "Seite");
            assertEquals(first, Taps.dialog());

            Taps.confirm(first);
            Taps.awaitSnackbar(fragment, fragment.getString(R.string.markdown_link_no_app));
        });
    }

    @Test
    public void theMenuLeadsToTheBlameOfTheFile() {
        ViewerScreens.open(repo, "notiz.txt").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.fileViewerFragment);

            menu(binding, R.id.action_blame);

            assertEquals(R.id.blameFragment, navigation.getCurrentDestination().getId());
            final Bundle opened = navigation.getCurrentBackStackEntry().getArguments();
            assertEquals(repo.getAbsolutePath(), opened.getString(BlameFragment.ARG_DIRECTORY));
            assertEquals("notiz.txt", opened.getString(BlameFragment.ARG_PATH));
        });
    }

    /** Die Absicht hinter der zuletzt gestarteten Auswahl. */
    private Intent chosen() {
        ShadowLooper.idleMainLooper();
        final Intent chooser = shadowOf(app).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        return chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
    }

    private void info(
            final String path,
            final Consumer<FragmentFileViewerBinding> test
    ) {
        ViewerScreens.open(repo, path).onFragment(fragment -> test.accept(awaitInfo(fragment)));
    }

    /** Legt eine Datei aus Nullbytes in dieser Größe an. */
    private void sized(
            final String path,
            final long size
    ) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(new File(repo, path), "rw")) {
            file.setLength(size);
        }
    }

    private static String title(
            final FragmentFileViewerBinding binding
    ) {
        return binding.infoTitle.getText().toString();
    }

    private static String pointer(
            final long size
    ) {
        return "version https://git-lfs.github.com/spec/v1\noid sha256:" + "a".repeat(64) + "\nsize " + size + "\n";
    }
}
