package de.lembergmax.gitmax.ui.viewer;

import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitInfo;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.awaitText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.bind;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.editorText;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.shows;
import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;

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
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;
import java.io.File;

/** Die Bildvorschau des Viewers; mit echter Bilddekodierung, damit auch ein nicht lesbares Bild so ankommt wie am Gerät. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class FileViewerImageTest {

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
    public void anImageIsShownInsteadOfText() throws Exception {
        write(repo, "logo.PNG", png(40, 20));

        ViewerScreens.open(repo, "logo.PNG").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = bind(fragment);
            Screens.await(() -> binding.image.getVisibility() == View.VISIBLE);

            assertEquals(40, shown(binding).getWidth());
            assertEquals(20, shown(binding).getHeight());
            assertTrue(binding.toolbar.getSubtitle().toString().endsWith("B"));
            assertEquals(View.GONE, binding.textScroll.getVisibility());
            assertFalse(shows(binding, R.id.action_edit));
            assertFalse(shows(binding, R.id.action_find));
            assertFalse(shows(binding, R.id.action_blame));
            assertTrue(shows(binding, R.id.action_history));
        });
    }

    @Test
    public void aHugeImageIsScaledDownWhileReading() throws Exception {
        write(repo, "breit.png", png(4096, 32));

        ViewerScreens.open(repo, "breit.png").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = bind(fragment);
            Screens.await(() -> binding.image.getVisibility() == View.VISIBLE);

            assertEquals(2048, shown(binding).getWidth());
            assertEquals(16, shown(binding).getHeight());
        });
    }

    @Test
    public void anImageThatIsStillAnLfsPointerSaysSo() throws Exception {
        final String pointer = "version https://git-lfs.github.com/spec/v1\noid sha256:" + "a".repeat(64) + "\nsize 5000000\n";
        write(repo, "foto.jpg", pointer);

        ViewerScreens.open(repo, "foto.jpg").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitText(fragment);

            assertEquals(View.VISIBLE, binding.textScroll.getVisibility());
            assertEquals(View.GONE, binding.image.getVisibility());
            assertTrue(binding.hint.getText().toString(), binding.hint.getText().toString().contains("LFS pointer"));
            assertEquals(pointer, editorText(binding));
        });
    }

    @Test
    public void aDamagedImageIsABinaryFileAndNotMissing() throws Exception {
        write(repo, "kaputt.png", new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 1});

        ViewerScreens.open(repo, "kaputt.png").onFragment(fragment -> {
            final FragmentFileViewerBinding binding = awaitInfo(fragment);

            assertEquals("Binary file", binding.infoTitle.getText().toString());
        });
    }

    private static Bitmap shown(
            final FragmentFileViewerBinding binding
    ) {
        return ((BitmapDrawable) binding.image.getDrawable()).getBitmap();
    }

    private static byte[] png(
            final int width,
            final int height
    ) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, bytes));
        return bytes.toByteArray();
    }
}
