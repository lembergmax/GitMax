package de.lembergmax.gitmax.ui.files;

import static de.lembergmax.gitmax.ui.files.FilesScreens.awaitNames;
import static de.lembergmax.gitmax.ui.files.FilesScreens.row;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.AttrRes;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.lifecycle.Lifecycle;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.color.MaterialColors;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;
import de.lembergmax.gitmax.ui.viewer.FileViewerFragment;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeResult;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.file.Files;

/** Die Liste eines Ordners: Reihenfolge, Git-Markierungen, Filter, Leerzustände und die Wege hinein. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class FilesListingTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        Git.init().setInitialBranch("main").setDirectory(repo).call().close();
        write("zebra.txt", "z\n");
        write("Beta.txt", "b\n");
        write("src/App.java", "class App {}\n");
        write("Docs/lies.md", "# Lies\n");
        SyncRepos.commitAll(repo, "Start");
    }

    @Test
    public void foldersComeFirstNamesIgnoreTheCaseAndGitStaysHidden() {
        FilesScreens.open(repo, "").onFragment(fragment -> {
            final View root = fragment.requireView();

            awaitNames(root, "Docs", "src", "Beta.txt", "zebra.txt");
            assertEquals("Folder", detail(root, "src"));
            assertEquals("2 B", detail(root, "Beta.txt"));
            assertEquals("Beta.txt, 2 B", row(root, "Beta.txt").getContentDescription().toString());
            assertEquals("projekt", toolbar(root).getTitle().toString());
        });
    }

    @Test
    public void aSubfolderNamesItselfAndItsPath() {
        FilesScreens.open(repo, "src").onFragment(fragment -> {
            final View root = fragment.requireView();

            awaitNames(root, "App.java");
            assertEquals("src", toolbar(root).getTitle().toString());
            assertEquals("/src", toolbar(root).getSubtitle().toString());
        });
    }

    @Test
    public void changedEntriesAreMarkedInTextAndColor() throws Exception {
        write("zebra.txt", "anders\n");
        write("neu.txt", "n\n");
        write("gestaged.txt", "g\n");
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern("gestaged.txt").call();
            git.rm().setCached(true).addFilepattern("Beta.txt").call();
        }
        write("src/App.java", "class App { int x; }\n");

        FilesScreens.open(repo, "").onFragment(fragment -> {
            final View root = fragment.requireView();

            awaitDetail(root, "zebra.txt", "7 B · Changed");
            assertEquals("2 B · New", detail(root, "neu.txt"));
            assertEquals("2 B · Newly added", detail(root, "gestaged.txt"));
            assertEquals("2 B · Deleted", detail(root, "Beta.txt"));
            assertEquals("Folder · Contains changes", detail(root, "src"));
            assertEquals("Folder", detail(root, "Docs"));

            assertEquals(color(root, R.attr.colorGitModified), tint(root, "zebra.txt"));
            assertEquals(color(root, androidx.appcompat.R.attr.colorPrimary), tint(root, "neu.txt"));
            assertEquals(color(root, R.attr.colorGitAdded), tint(root, "gestaged.txt"));
            assertEquals(color(root, androidx.appcompat.R.attr.colorError), tint(root, "Beta.txt"));
            assertEquals(color(root, R.attr.colorGitModified), tint(root, "src"));
            assertEquals(color(root, androidx.appcompat.R.attr.colorPrimary), tint(root, "Docs"));
        });
    }

    @Test
    public void aConflictIsMarkedAsOne() throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("seite").call();
            write("zebra.txt", "von der Seite\n");
            SyncRepos.commitAll(repo, "Seite");
            git.checkout().setName("main").call();
            write("zebra.txt", "von main\n");
            SyncRepos.commitAll(repo, "Main");
            final MergeResult merge = git.merge().include(git.getRepository().resolve("seite")).call();
            assertEquals(MergeResult.MergeStatus.CONFLICTING, merge.getMergeStatus());
        }

        FilesScreens.open(repo, "").onFragment(fragment -> {
            final View root = fragment.requireView();

            Screens.await(() -> detail(root, "zebra.txt").endsWith("· Conflict"));
            assertEquals(color(root, R.attr.colorGitConflict), tint(root, "zebra.txt"));
        });
    }

    @Test
    public void outsideARepoThereAreNoMarks() throws Exception {
        final File plain = folder.newFolder("ohne-git");
        Files.write(new File(plain, "datei.txt").toPath(), new byte[] {'x'});

        FilesScreens.open(plain, "").onFragment(fragment -> {
            final View root = fragment.requireView();
            awaitNames(root, "datei.txt");
            settle();

            assertEquals("1 B", detail(root, "datei.txt"));
            assertEquals(color(root, com.google.android.material.R.attr.colorOnSurfaceVariant), tint(root, "datei.txt"));
        });
    }

    @Test
    public void theFilterNarrowsTheListAndClosingItShowsAllAgain() {
        FilesScreens.open(repo, "").onFragment(fragment -> {
            final View root = fragment.requireView();
            awaitNames(root, "Docs", "src", "Beta.txt", "zebra.txt");
            final MenuItem search = toolbar(root).getMenu().findItem(R.id.action_search);
            search.expandActionView();
            final SearchView view = (SearchView) search.getActionView();

            view.setQuery(" BET ", false);
            awaitNames(root, "Beta.txt");

            view.setQuery("gibt es nicht", true);
            awaitNames(root);
            assertEquals(View.VISIBLE, root.findViewById(R.id.empty).getVisibility());
            assertEquals("No entry matches the search text.", Taps.text(root, R.id.empty_title));
            assertEquals(View.GONE, root.findViewById(R.id.empty_body).getVisibility());

            search.collapseActionView();

            awaitNames(root, "Docs", "src", "Beta.txt", "zebra.txt");
            assertEquals(View.GONE, root.findViewById(R.id.empty).getVisibility());
        });
    }

    @Test
    public void anEmptyFolderSaysWhatToDo() throws Exception {
        Files.createDirectory(new File(repo, "leer").toPath());

        FilesScreens.open(repo, "leer").onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);

            assertEquals("Empty folder", Taps.text(root, R.id.empty_title));
            assertEquals(View.VISIBLE, root.findViewById(R.id.empty_body).getVisibility());
            assertEquals(View.GONE, root.findViewById(R.id.list).getVisibility());
        });
    }

    @Test
    public void aFolderOpensAsAListAndAFileInTheViewer() {
        FilesScreens.open(repo, "").onFragment(fragment -> {
            final View root = fragment.requireView();
            awaitNames(root, "Docs", "src", "Beta.txt", "zebra.txt");
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.filesFragment);

            row(root, "src").performClick();
            assertEquals(R.id.filesFragment, navigation.getCurrentDestination().getId());
            final Bundle subfolder = navigation.getCurrentBackStackEntry().getArguments();
            assertEquals("src", subfolder.getString(FilesFragment.ARG_PATH));
            assertEquals(repo.getAbsolutePath(), subfolder.getString(FilesFragment.ARG_DIRECTORY));

            navigation.setCurrentDestination(R.id.filesFragment);
            row(root, "Beta.txt").performClick();
            assertEquals(R.id.fileViewerFragment, navigation.getCurrentDestination().getId());
            assertEquals("Beta.txt", navigation.getCurrentBackStackEntry().getArguments().getString(FileViewerFragment.ARG_PATH));
        });
    }

    @Test
    public void aLongPressOpensTheMenuOfTheEntry() {
        FilesScreens.open(repo, "").onFragment(fragment -> {
            final View root = fragment.requireView();

            row(root, "zebra.txt").performLongClick();
            ShadowLooper.idleMainLooper();

            assertNotNull(Taps.menuLabels());
            assertEquals("Open in another app", Taps.menuLabels().get(0));
        });
    }

    @Test
    public void comingBackShowsWhatChangedInTheMeantime() {
        final FragmentScenario<FilesFragment> scenario = FilesScreens.open(repo, "src");
        scenario.onFragment(fragment -> awaitNames(fragment.requireView(), "App.java"));

        scenario.moveToState(Lifecycle.State.STARTED);
        scenario.onFragment(fragment -> {
            try {
                write("src/Neu.java", "class Neu {}\n");
            } catch (final Exception unwritable) {
                throw new IllegalStateException(unwritable);
            }
        });
        scenario.moveToState(Lifecycle.State.RESUMED);

        scenario.onFragment(fragment -> {
            final View root = fragment.requireView();
            awaitNames(root, "App.java", "Neu.java");
            awaitDetail(root, "Neu.java", "13 B · New");
        });
    }

    private static Toolbar toolbar(
            final View root
    ) {
        return root.findViewById(R.id.toolbar);
    }

    private static String detail(
            final View root,
            final String name
    ) {
        return Taps.text(row(root, name), R.id.detail);
    }

    /** Die Markierungen kommen nach den Zeilen; darum wird auf den Text gewartet. */
    private static void awaitDetail(
            final View root,
            final String name,
            final String expected
    ) {
        try {
            Screens.await(() -> detail(root, name).equals(expected));
        } catch (final AssertionError timeout) {
            throw new AssertionError("Erwartet „" + expected + "“, zu sehen „" + detail(root, name) + "“", timeout);
        }
    }

    private static int tint(
            final View root,
            final String name
    ) {
        return ((ImageView) row(root, name).findViewById(R.id.icon)).getImageTintList().getDefaultColor();
    }

    private static int color(
            final View root,
            @AttrRes final int attribute
    ) {
        return MaterialColors.getColor(root, attribute);
    }

    /** Lässt die nachgereichte Statusprüfung ankommen. */
    private static void settle() {
        final long end = System.currentTimeMillis() + 500L;
        Screens.await(() -> System.currentTimeMillis() > end);
    }

    private void write(
            final String path,
            final String content
    ) throws Exception {
        final File file = new File(repo, path);
        Files.createDirectories(file.getParentFile().toPath());
        SyncRepos.write(repo, path, content);
    }
}
