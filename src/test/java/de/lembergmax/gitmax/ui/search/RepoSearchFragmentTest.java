package de.lembergmax.gitmax.ui.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.navigation.testing.TestNavHostController;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.viewer.FileViewerFragment;

import org.eclipse.jgit.api.Git;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

/** Prüft die Suche in Dateien: Eingabe, Schalter, Hinweise, Anhalten und den Sprung in den Viewer. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class RepoSearchFragmentTest {

    /** So viele Threads hat der Pool für Dateiarbeit. */
    private static final int IO_THREADS = 3;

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
        write("App.java", "class App {\n    int Nadel = 1;\n}\n");
        write("notizen.txt", "die nadel im heu\n");
    }

    @Test
    public void typingShowsTheHitsAfterAShortPauseAndATapOpensTheLine() {
        Screens.launch(RepoSearchFragment.class, arguments(repo)).onFragment(fragment -> {
            final View root = fragment.requireView();
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoSearchFragment);
            assertEquals(app.getString(R.string.search_files_idle_title), text(root, R.id.empty_title));

            type(root, "nadel");
            assertEquals(app.getString(R.string.search_files_searching), text(root, R.id.status));
            pause();
            Screens.await(() -> row(root, 1) != null);

            assertEquals("App.java:2", text(row(root, 0), R.id.location));
            assertEquals("int Nadel = 1;", text(row(root, 0), R.id.excerpt));
            assertEquals("notizen.txt:1", text(row(root, 1), R.id.location));
            assertEquals(matches(2), text(root, R.id.status));

            row(root, 0).performClick();

            assertEquals(R.id.fileViewerFragment, navigation.getCurrentDestination().getId());
            final Bundle opened = navigation.getCurrentBackStackEntry().getArguments();
            assertEquals(repo.getAbsolutePath(), opened.getString(FileViewerFragment.ARG_DIRECTORY));
            assertEquals("App.java", opened.getString(FileViewerFragment.ARG_PATH));
            assertEquals(2, opened.getInt(FileViewerFragment.ARG_LINE));
        });
    }

    @Test
    public void theCaseSwitchNarrowsTheSearchAndSkippedFilesAreNamed() throws Exception {
        Files.write(new File(repo, "bild.bin").toPath(), new byte[]{'n', 0, 1});
        write("gross.txt", "x".repeat(1024 * 1024 + 1));

        Screens.launch(RepoSearchFragment.class, arguments(repo)).onFragment(fragment -> {
            final View root = fragment.requireView();
            type(root, "nadel");
            pause();
            Screens.await(() -> row(root, 1) != null);

            ((CompoundButton) root.findViewById(R.id.match_case)).setChecked(true);
            pause();
            Screens.await(() -> rows(root) == 1 && !searching(root));

            assertEquals("notizen.txt:1", text(row(root, 0), R.id.location));
            final String skipped = app.getString(R.string.search_files_skipped,
                    app.getResources().getQuantityString(R.plurals.search_files_skipped_binary, 1, 1) + ", "
                            + app.getResources().getQuantityString(R.plurals.search_files_skipped_large, 1, 1));
            assertEquals(matches(1) + "\n" + skipped, text(root, R.id.status));
        });
    }

    @Test
    public void tooManyHitsAreAnnounced() throws Exception {
        write("viele.txt", "treffer\n".repeat(600));

        Screens.launch(RepoSearchFragment.class, arguments(repo)).onFragment(fragment -> {
            final View root = fragment.requireView();
            type(root, "treffer");
            pause();
            Screens.await(() -> rows(root) == 500);

            assertEquals(app.getString(R.string.search_files_truncated, 500), text(root, R.id.status));
        });
    }

    @Test
    public void theKeyboardSearchKeyDoesNotWaitForThePause() {
        Screens.launch(RepoSearchFragment.class, arguments(repo)).onFragment(fragment -> {
            final View root = fragment.requireView();
            type(root, "nadel");

            ((EditText) root.findViewById(R.id.search_input)).onEditorAction(EditorInfo.IME_ACTION_SEARCH);

            Screens.await(() -> rows(root) == 2);
        });
    }

    @Test
    public void noMatchIsSaidAndAnEmptyInputStartsOver() {
        Screens.launch(RepoSearchFragment.class, arguments(repo)).onFragment(fragment -> {
            final View root = fragment.requireView();
            type(root, "gibtsnicht");
            pause();
            Screens.await(() -> text(root, R.id.empty_title).equals(app.getString(R.string.search_files_none_title))
                    && root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);
            assertEquals(View.GONE, root.findViewById(R.id.status).getVisibility());

            type(root, "");

            assertEquals(app.getString(R.string.search_files_idle_title), text(root, R.id.empty_title));
            assertEquals(View.VISIBLE, root.findViewById(R.id.empty).getVisibility());
            assertEquals(View.INVISIBLE, root.findViewById(R.id.progress).getVisibility());
        });
    }

    @Test
    public void onlyTheLastInputDecidesWhatIsShown() throws Exception {
        final CountDownLatch release = occupyIo();
        Screens.launch(RepoSearchFragment.class, arguments(repo)).onFragment(fragment -> {
            final View root = fragment.requireView();
            type(root, "heu");
            pause();
            type(root, "int");
            pause();

            release.countDown();
            awaitIdleIo();

            Screens.await(() -> rows(root) == 1 && !searching(root));
            assertEquals("App.java:2", text(row(root, 0), R.id.location));
        });
    }

    @Test
    public void theStopButtonAbandonsARunningSearch() throws Exception {
        final CountDownLatch release = occupyIo();
        Screens.launch(RepoSearchFragment.class, arguments(repo)).onFragment(fragment -> {
            final View root = fragment.requireView();
            final Toolbar toolbar = root.findViewById(R.id.toolbar);
            assertTrue(!toolbar.getMenu().findItem(R.id.action_stop_search).isVisible());
            type(root, "nadel");
            pause();
            assertTrue(toolbar.getMenu().findItem(R.id.action_stop_search).isVisible());

            toolbar.getMenu().performIdentifierAction(R.id.action_stop_search, 0);
            release.countDown();
            awaitIdleIo();
            ShadowLooper.idleMainLooper();

            assertEquals(app.getString(R.string.search_files_stopped), text(root, R.id.status));
            assertEquals(app.getString(R.string.search_files_stopped), text(root, R.id.empty_title));
            assertEquals(View.INVISIBLE, root.findViewById(R.id.progress).getVisibility());
            assertEquals(0, rows(root));
        });
    }

    @Test
    public void aRecreatedViewKeepsInputAndHitsWithoutSearchingAgain() {
        final FragmentScenario<RepoSearchFragment> screen = Screens.launch(RepoSearchFragment.class, arguments(repo));
        screen.onFragment(fragment -> {
            final View root = fragment.requireView();
            ((CompoundButton) root.findViewById(R.id.match_case)).setChecked(true);
            type(root, "nadel");
            pause();
            Screens.await(() -> rows(root) == 1 && !searching(root));
        });

        screen.recreate();

        screen.onFragment(fragment -> {
            final View root = fragment.requireView();
            ShadowLooper.idleMainLooper();
            assertEquals("nadel", text(root, R.id.search_input));
            assertEquals("nadel".length(), ((EditText) root.findViewById(R.id.search_input)).getSelectionStart());
            assertTrue(((CompoundButton) root.findViewById(R.id.match_case)).isChecked());
            assertTrue(!searching(root));
            assertEquals("notizen.txt:1", text(row(root, 0), R.id.location));
        });
    }

    @Test
    public void aFolderWithoutARepoSaysThatTheSearchFailed() throws Exception {
        final File plain = folder.newFolder("ohne-git");

        Screens.launch(RepoSearchFragment.class, arguments(plain)).onFragment(fragment -> {
            final View root = fragment.requireView();
            type(root, "nadel");
            pause();

            Screens.await(() -> text(root, R.id.empty_title).equals(app.getString(R.string.search_files_failed_title)));
            assertEquals(View.VISIBLE, root.findViewById(R.id.empty_body).getVisibility());
        });
    }

    private Bundle arguments(
            final File directory
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(RepoSearchFragment.ARG_DIRECTORY, directory.getAbsolutePath());
        return arguments;
    }

    private String matches(
            final int count
    ) {
        return app.getResources().getQuantityString(R.plurals.search_files_matches, count, count);
    }

    /** Belegt alle Threads für Dateiarbeit, bis der Riegel aufgeht: So bleibt eine Suche sicher „laufend“. */
    private CountDownLatch occupyIo() {
        final CountDownLatch release = new CountDownLatch(1);
        for (int thread = 0; thread < IO_THREADS; thread += 1) {
            ServiceLocator.from(app).io().execute(() -> {
                try {
                    release.await();
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        return release;
    }

    /** Wartet, bis alle vorher eingereihten Aufgaben erledigt sind: Erst dann sind alle Threads gleichzeitig frei. */
    private void awaitIdleIo() {
        final CyclicBarrier allFree = new CyclicBarrier(IO_THREADS + 1);
        for (int thread = 0; thread < IO_THREADS; thread += 1) {
            ServiceLocator.from(app).io().execute(() -> meet(allFree));
        }
        meet(allFree);
    }

    private static void meet(
            final CyclicBarrier barrier
    ) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            throw new AssertionError("Die Threads wurden nicht frei", failure);
        }
    }

    private void write(
            final String name,
            final String content
    ) throws Exception {
        Files.write(new File(repo, name).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static void type(
            final View root,
            final String text
    ) {
        ((EditText) root.findViewById(R.id.search_input)).setText(text);
    }

    private static void pause() {
        ShadowLooper.idleMainLooper(RepoSearchViewModel.TYPING_PAUSE_MILLIS, TimeUnit.MILLISECONDS);
    }

    private static boolean searching(
            final View root
    ) {
        return root.findViewById(R.id.progress).getVisibility() == View.VISIBLE;
    }

    private static int rows(
            final View root
    ) {
        return ((RecyclerView) root.findViewById(R.id.list)).getAdapter().getItemCount();
    }

    private static View row(
            final View root,
            final int position
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = root.findViewById(R.id.list);
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
        final RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
        return holder == null ? null : holder.itemView;
    }

    private static String text(
            final View root,
            final int id
    ) {
        return ((TextView) root.findViewById(id)).getText().toString();
    }
}
