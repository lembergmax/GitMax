package de.lembergmax.gitmax.ui.viewer;

import static de.lembergmax.gitmax.ui.viewer.ViewerScreens.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;
import de.lembergmax.gitmax.ui.advanced.CommitDetailFragment;

import org.eclipse.jgit.api.Git;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.List;

/** Blame: zu jeder Zeile der Commit, der sie zuletzt geändert hat, und was steht, wenn es keinen gibt. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class BlameScreenTest {

    private static final String PATH = "datei.txt";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        Git.init().setInitialBranch("main").setDirectory(repo).call().close();
    }

    @Test
    public void everyGroupOfLinesNamesItsCommit() throws Exception {
        commit("eins\nzwei\n", "Erster Stand");
        commit("eins\nzwei\ndrei\n", "Dritte Zeile");

        open().onFragment(fragment -> {
            final View root = fragment.requireView();
            final List<View> rows = awaitRows(root, 5);
            final Toolbar toolbar = root.findViewById(R.id.toolbar);

            assertEquals("datei.txt", toolbar.getSubtitle().toString());
            assertEquals("Erster Stand", text(rows.get(0), R.id.subject));
            assertEquals(shortId("HEAD~1"), text(rows.get(0), R.id.commit));
            assertTrue(text(rows.get(0), R.id.who), text(rows.get(0), R.id.who).startsWith("T · "));
            assertEquals("1", text(rows.get(1), R.id.number));
            assertEquals("eins", text(rows.get(1), R.id.text));
            assertEquals("2", text(rows.get(2), R.id.number));
            assertEquals("Dritte Zeile", text(rows.get(3), R.id.subject));
            assertEquals("drei", text(rows.get(4), R.id.text));
            // Die Gruppen wechseln den Hintergrund, innerhalb einer Gruppe bleibt er gleich.
            assertEquals(background(rows.get(0)), background(rows.get(2)));
            assertEquals(background(rows.get(3)), background(rows.get(4)));
            assertNotEquals(background(rows.get(0)), background(rows.get(3)));
        });
    }

    @Test
    public void aHeaderOpensItsCommit() throws Exception {
        commit("eins\n", "Erster Stand");

        open().onFragment(fragment -> {
            final View root = fragment.requireView();
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.blameFragment);
            final List<View> rows = awaitRows(root, 2);
            assertEquals("Commit " + shortId("HEAD") + " by T: Erster Stand", rows.get(0).getContentDescription().toString());

            rows.get(0).performClick();

            assertEquals(R.id.commitDetailFragment, navigation.getCurrentDestination().getId());
            final Bundle opened = navigation.getCurrentBackStackEntry().getArguments();
            assertEquals(repo.getAbsolutePath(), opened.getString(CommitDetailFragment.ARG_DIRECTORY));
            assertEquals(id("HEAD"), opened.getString(CommitDetailFragment.ARG_COMMIT));
        });
    }

    @Test
    public void linesThatAreNotCommittedYetSayThatAndOpenNothing() throws Exception {
        commit("eins\n", "Erster Stand");
        write(repo, PATH, "eins\nneu\n");

        open().onFragment(fragment -> {
            final View root = fragment.requireView();
            final List<View> rows = awaitRows(root, 4);
            final View header = rows.get(2);

            assertEquals("Not committed yet", text(header, R.id.who));
            assertEquals("", text(header, R.id.commit));
            assertEquals(View.GONE, header.findViewById(R.id.subject).getVisibility());
            assertFalse(header.isClickable());
            assertEquals("neu", text(rows.get(3), R.id.text));
        });
    }

    @Test
    public void aFileThatIsNotInAnyCommitHasNoHistory() throws Exception {
        commit("eins\n", "Erster Stand");
        write(repo, "neu.txt", "neu\n");

        expectEmpty("neu.txt", "No history", "This file is not in any commit yet, so there is nothing to attribute.");
    }

    @Test
    public void aRepoWithoutACommitHasNoHistory() throws Exception {
        write(repo, PATH, "eins\n");

        expectEmpty(PATH, "No history", "This file is not in any commit yet, so there is nothing to attribute.");
    }

    @Test
    public void aFileWithTooManyLinesIsNotComputed() throws Exception {
        commit("x\n".repeat(20_001), "Viele Zeilen");

        expectEmpty(PATH, "File too long", "GitMax does not compute blame for files with more than 20,000 lines.");
    }

    @Test
    public void rotatingKeepsTheResult() throws Exception {
        commit("eins\n", "Erster Stand");
        final FragmentScenario<BlameFragment> scenario = open();
        scenario.onFragment(fragment -> awaitRows(fragment.requireView(), 2));

        scenario.recreate();

        scenario.onFragment(fragment -> assertEquals("eins", text(awaitRows(fragment.requireView(), 2).get(1), R.id.text)));
    }

    private void expectEmpty(
            final String path,
            final String title,
            final String body
    ) {
        open(path).onFragment(fragment -> {
            final View root = fragment.requireView();
            final View empty = root.findViewById(R.id.empty);
            Screens.await(() -> empty.getVisibility() == View.VISIBLE);

            assertEquals(title, text(root, R.id.empty_title));
            assertEquals(body, text(root, R.id.empty_body));
            assertEquals(View.GONE, root.findViewById(R.id.list).getVisibility());
        });
    }

    private FragmentScenario<BlameFragment> open() {
        return open(PATH);
    }

    private FragmentScenario<BlameFragment> open(
            final String path
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(BlameFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(BlameFragment.ARG_PATH, path);
        return Screens.launch(BlameFragment.class, arguments);
    }

    private static List<View> awaitRows(
            final View root,
            final int count
    ) {
        Screens.await(() -> Taps.items(root, R.id.list).size() == count);
        return Taps.items(root, R.id.list);
    }

    private void commit(
            final String content,
            final String message
    ) throws Exception {
        write(repo, PATH, content);
        SyncRepos.commitAll(repo, message);
    }

    private String id(
            final String revision
    ) {
        try (Git git = Git.open(repo)) {
            return git.getRepository().resolve(revision).getName();
        } catch (final java.io.IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private String shortId(
            final String revision
    ) {
        return id(revision).substring(0, 7);
    }

    private static String text(
            final View view,
            final int id
    ) {
        return ((TextView) view.findViewById(id)).getText().toString();
    }

    private static int background(
            final View row
    ) {
        return row.getBackground() instanceof final ColorDrawable color ? color.getColor() : 0;
    }
}
