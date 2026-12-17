package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.navigation.testing.TestNavHostController;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.LogQuery;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.List;
import java.util.stream.Collectors;

/** Der Verlauf: Zeilen, Suche, Filter, alle Branches, Nachladen und der Weg zum Commit. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class HistoryScreenTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = AdvancedRepo.create(folder.newFolder("projekt"));
        AdvancedRepo.commit(repo, "liste.txt", "a\n", "Liste angelegt");
    }

    @Test
    public void theCommitsAreListedWithAuthorAndMarksAndATapOpensTheDetail() throws Exception {
        AdvancedRepo.branch(repo, "seite", "seite.txt", "s\n", "Seitenweg");
        AdvancedRepo.commit(repo, "liste.txt", "b\n", "Liste ergänzt");
        try (Git git = Git.open(repo)) {
            git.tag().setName("v1").setAnnotated(false).setSigned(false).call();
            git.merge().include(git.getRepository().resolve("seite"))
                    .setFastForward(MergeCommand.FastForwardMode.NO_FF).setMessage("Zusammen").call();
        }

        open(null, (fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.historyFragment);
            final View merge = row(root, "Zusammen");
            assertTrue(Taps.text(merge, R.id.meta).endsWith(text(R.string.history_merge)));
            assertEquals("⌂ v1", Taps.text(row(root, "Liste ergänzt"), R.id.refs));
            assertTrue(Taps.text(row(root, "Liste angelegt"), R.id.meta).startsWith("T · "));
            assertEquals(View.GONE, row(root, "Erster Stand").findViewById(R.id.refs).getVisibility());

            row(root, "Liste angelegt").performClick();

            assertEquals(R.id.commitDetailFragment, navigation.getCurrentDestination().getId());
            final Bundle arguments = navigation.getCurrentBackStackEntry().getArguments();
            assertEquals(repo.getAbsolutePath(), arguments.getString(CommitDetailFragment.ARG_DIRECTORY));
            assertEquals(AdvancedRepo.id(repo, "HEAD^1^"), arguments.getString(CommitDetailFragment.ARG_COMMIT));
        });
    }

    @Test
    public void theSearchNarrowsTheListUntilItIsClosed() {
        open(null, (fragment, root) -> {
            final MenuItem search = toolbar(root).getMenu().findItem(R.id.action_search);
            assertTrue(search.expandActionView());
            final SearchView view = (SearchView) search.getActionView();

            view.setQuery("Liste", false);
            view.setQuery("Liste", true);

            Screens.await(() -> subjects(root).equals(List.of("Liste angelegt")));
            assertTrue(search.collapseActionView());
            Screens.await(() -> subjects(root).equals(List.of("Liste angelegt", "Erster Stand")));
        });
    }

    @Test
    public void theFilterByAuthorAndPathCanBeSetAndTakenBack() throws Exception {
        try (Git git = Git.open(repo)) {
            SyncRepos.write(repo, "ordner-datei.txt", "x\n");
            git.add().addFilepattern("ordner-datei.txt").call();
            git.commit().setMessage("Von Ada").setSign(false).setAuthor("Ada", "ada@example.invalid")
                    .setCommitter("T", "t@example.invalid").call();
        }

        open(null, (fragment, root) -> {
            AlertDialog dialog = filterDialog(root);
            Taps.fields(dialog).get(0).setText(" Ada ");
            Taps.confirm(dialog);
            Screens.await(() -> subjects(root).equals(List.of("Von Ada")));

            dialog = filterDialog(root);
            assertEquals("Ada", Taps.fields(dialog).get(0).getText().toString());
            Taps.fields(dialog).get(0).setText("");
            Taps.fields(dialog).get(1).setText("liste.txt");
            Taps.confirm(dialog);
            Screens.await(() -> subjects(root).equals(List.of("Liste angelegt")));
            assertEquals("liste.txt", toolbar(root).getSubtitle().toString());

            dialog = filterDialog(root);
            assertEquals("liste.txt", Taps.fields(dialog).get(1).getText().toString());
            Taps.fields(dialog).get(1).setText("");
            Taps.confirm(dialog);
            Screens.await(() -> subjects(root).size() == 3 && toolbar(root).getSubtitle() == null);
        });
    }

    @Test
    public void aPathFromTheCallerLimitsTheHistoryAndIsNamedWithItsFolderBehind() throws Exception {
        assertTrue(new File(repo, "a/b").mkdirs());
        AdvancedRepo.commit(repo, "a/b/tief.txt", "x\n", "Tief unten");

        open("a/b/tief.txt", (fragment, root) -> {
            Screens.await(() -> subjects(root).equals(List.of("Tief unten")));
            assertEquals("tief.txt · a/b", toolbar(root).getSubtitle().toString());
        });
    }

    @Test
    public void allBranchesAlsoShowsCommitsThatAreNotOnTheCurrentOne() throws Exception {
        AdvancedRepo.branch(repo, "seite", "seite.txt", "s\n", "Seitenweg");

        open(null, (fragment, root) -> {
            final MenuItem all = toolbar(root).getMenu().findItem(R.id.action_all_branches);
            assertFalse(all.isChecked());
            Screens.await(() -> subjects(root).contains("Erster Stand"));
            assertFalse(subjects(root).contains("Seitenweg"));

            toolbar(root).getMenu().performIdentifierAction(R.id.action_all_branches, 0);

            Screens.await(() -> subjects(root).contains("Seitenweg"));
            assertTrue(toolbar(root).getMenu().findItem(R.id.action_all_branches).isChecked());

            toolbar(root).getMenu().performIdentifierAction(R.id.action_all_branches, 0);
            Screens.await(() -> !subjects(root).contains("Seitenweg"));
        });
    }

    @Test
    public void moreCommitsArriveWhenTheEndIsReached() throws Exception {
        try (Git git = Git.open(repo)) {
            for (int index = 0; index < LogQuery.PAGE_SIZE + 5; index += 1) {
                git.commit().setMessage("Commit " + index).setAllowEmpty(true).setSign(false)
                        .setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
            }
        }

        open(null, (fragment, root) -> Screens.await(() -> {
            // Das Zeichnen meldet den Stand des Scrollens: Ist das Ende sichtbar, holt die Liste die nächste Seite.
            Taps.items(root, R.id.list);
            return count(root) == LogQuery.PAGE_SIZE + 7;
        }));
    }

    @Test
    public void aRepoWithoutCommitsShowsTheEmptyState() throws Exception {
        repo = folder.newFolder("leer");
        Git.init().setInitialBranch("main").setDirectory(repo).call().close();

        open(null, (fragment, root) -> {
            assertEquals(View.VISIBLE, root.findViewById(R.id.empty).getVisibility());
            assertEquals(text(R.string.history_empty_title), Taps.text(root, R.id.empty_title));
            assertNull(toolbar(root).getSubtitle());
        });
    }

    @Test
    public void aFolderWithoutARepoIsReported() throws Exception {
        repo = folder.newFolder("ohne-git");

        open(null, (fragment, root) -> Taps.awaitSnackbar(fragment,
                OperationTexts.failure(app, new OperationEntry.Failure(GitFailureKind.NOT_A_REPO, "", List.of()))));
    }

    /* ------------------------------------------------------------------------------------------ */

    private void open(
            final String path,
            final Taps.Screen test
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(HistoryFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        if (path != null) {
            arguments.putString(HistoryFragment.ARG_PATH, path);
        }
        Screens.launch(HistoryFragment.class, arguments).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
            Taps.run(test, fragment, root);
        });
    }

    private static Toolbar toolbar(
            final View root
    ) {
        return root.findViewById(R.id.toolbar);
    }

    private static AlertDialog filterDialog(
            final View root
    ) {
        toolbar(root).getMenu().performIdentifierAction(R.id.action_filter, 0);
        return Taps.dialog();
    }

    private static List<String> subjects(
            final View root
    ) {
        return Taps.items(root, R.id.list).stream().map(item -> Taps.text(item, R.id.subject)).collect(Collectors.toList());
    }

    private static int count(
            final View root
    ) {
        return ((RecyclerView) root.findViewById(R.id.list)).getAdapter().getItemCount();
    }

    private static View row(
            final View root,
            final String subject
    ) {
        Screens.await(() -> Taps.item(root, R.id.list, R.id.subject, subject) != null);
        return Taps.item(root, R.id.list, R.id.subject, subject);
    }

    private String text(
            final int id
    ) {
        return app.getString(id);
    }
}
