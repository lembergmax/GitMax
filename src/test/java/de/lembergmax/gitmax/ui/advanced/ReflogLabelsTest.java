package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.View;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.ops.Operations;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.RefUpdate;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.List;
import java.util.stream.Collectors;

/** Die früheren Stände: Jede Art von Eintrag steht in Worten da, und Zurückgehen scheitert, wo es etwas kosten würde. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class ReflogLabelsTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;
    private String first;
    private String second;

    @Before
    public void setUp() throws Exception {
        repo = AdvancedRepo.create(folder.newFolder("projekt"));
        first = AdvancedRepo.id(repo, "HEAD");
        AdvancedRepo.commit(repo, AdvancedRepo.FILE, "zwei\n", "Zweiter Stand");
        second = AdvancedRepo.id(repo, "HEAD");
    }

    @Test
    public void everyKindOfEntryIsDescribedInWords() throws Exception {
        // In dieser Reihenfolge geschrieben; die Liste zeigt sie umgekehrt.
        final String[] messages = {
            "commit (amend): Besser", "merge seite: Fast-forward", "pull: Fast-forward", "reset: moving to HEAD~1",
            "rebase finished: refs/heads/main", "revert: Revert \"x\"", "cherry-pick: x", "clone: from somewhere",
            "checkout: moving from a to b", "branch: Created from HEAD"
        };
        AdvancedRepo.branch(repo, "seite", "seite.txt", "s\n", "Von der Seite");
        for (int index = 0; index < messages.length; index += 1) {
            move(index % 2 == 0 ? first : second, messages[index]);
        }
        // Der aktuelle Stand erscheint nur einmal, und zwar oben: Er bekommt die Meldung, die GitMax nicht kennt.
        move(AdvancedRepo.id(repo, "seite"), "etwas ganz anderes");
        final int[] labels = {
            R.string.reflog_action_amend, R.string.reflog_action_merge, R.string.reflog_action_pull,
            R.string.reflog_action_reset, R.string.reflog_action_rebase, R.string.reflog_action_revert,
            R.string.reflog_action_cherry_pick, R.string.reflog_action_clone, R.string.reflog_action_checkout,
            R.string.reflog_action_branch_created
        };

        open((fragment, root) -> {
            // Die Liste wird im Hintergrund verglichen: erst mit allen Zeilen ablesen.
            Screens.await(() -> subtitles(root).size() == messages.length + 3);
            final List<String> subtitles = subtitles(root);
            assertTrue(subtitles.get(0), subtitles.get(0).contains("etwas ganz anderes"));
            for (int index = 0; index < labels.length; index += 1) {
                // Der neueste Eintrag steht oben, darunter rückwärts bis zum ersten.
                final String subtitle = subtitles.get(messages.length - index);
                assertTrue(messages[index] + " -> " + subtitle, subtitle.contains(app.getString(labels[index])));
            }
            assertTrue(subtitles.get(messages.length + 1), subtitles.get(messages.length + 1)
                    .contains(app.getString(R.string.reflog_action_commit)));
            assertTrue(subtitles.get(messages.length + 2), subtitles.get(messages.length + 2)
                    .contains(app.getString(R.string.reflog_action_first_commit)));
        });
    }

    @Test
    public void goingBackIsRefusedWhileChangesAreNotCommitted() throws Exception {
        SyncRepos.write(repo, AdvancedRepo.FILE, "ungespeichert\n");

        open((fragment, root) -> {
            restore(root, 1);

            Taps.awaitSnackbar(fragment, failure(GitFailureKind.DIRTY_TREE));
            assertEquals(second, AdvancedRepo.id(repo, "HEAD"));
            assertEquals("ungespeichert\n", AdvancedRepo.read(repo, AdvancedRepo.FILE));
        });
    }

    @Test
    public void goingBackIsRefusedWhileAnOperationRuns() throws Exception {
        // Ein Server, der die Verbindung annimmt und schweigt: Der Abruf läuft, bis er abgebrochen wird.
        try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            try (Git git = Git.open(repo)) {
                git.getRepository().getConfig().setString("remote", "origin", "url",
                        "git://127.0.0.1:" + silent.getLocalPort() + "/app.git");
                git.getRepository().getConfig().setString("remote", "origin", "fetch", "+refs/heads/*:refs/remotes/origin/*");
                git.getRepository().getConfig().save();
            }
            final ServiceLocator services = ServiceLocator.from(app);
            services.operations().enqueue(Operations.fetch(repo));
            Screens.await(() -> services.operations().hasActive(repo));

            open((fragment, root) -> {
                restore(root, 1);

                Taps.awaitSnackbar(fragment, failure(GitFailureKind.LOCKED));
                assertEquals(second, AdvancedRepo.id(repo, "HEAD"));
            });
            services.operations().cancelAll();
            silent.close();
            Screens.await(() -> !services.operations().hasActive(repo));
        }
    }

    @Test
    public void aRepoWithoutCommitsHasNoEarlierStates() throws Exception {
        repo = folder.newFolder("leer");
        Git.init().setInitialBranch("main").setDirectory(repo).call().close();

        open((fragment, root) -> {
            assertEquals(View.VISIBLE, root.findViewById(R.id.empty).getVisibility());
            assertEquals(app.getString(R.string.reflog_empty_title), Taps.text(root, R.id.empty_title));
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    private void open(
            final Taps.Screen test
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(AdvancedListFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(AdvancedListFragment.ARG_KIND, ListSources.REFLOG);
        Screens.launch(AdvancedListFragment.class, arguments).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
            Taps.run(test, fragment, root);
        });
    }

    private void restore(
            final View root,
            final int position
    ) {
        Screens.await(() -> Taps.items(root, R.id.list).size() > position);
        Taps.items(root, R.id.list).get(position).findViewById(R.id.row).performClick();
        Taps.choose(app.getString(R.string.reflog_restore));
        Taps.confirm(Taps.dialog());
    }

    /** Setzt {@code main} auf den Commit und schreibt die Meldung ins Reflog, wie Git sie schreiben würde. */
    private void move(
            final String commit,
            final String message
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            final RefUpdate update = git.getRepository().updateRef("refs/heads/main");
            update.setNewObjectId(ObjectId.fromString(commit));
            update.setRefLogMessage(message, false);
            update.forceUpdate();
        }
    }

    private static List<String> subtitles(
            final View root
    ) {
        return Taps.items(root, R.id.list).stream().map(item -> Taps.text(item, R.id.subtitle)).collect(Collectors.toList());
    }

    private String failure(
            final GitFailureKind kind
    ) {
        return OperationTexts.failure(app, new OperationEntry.Failure(kind, "", List.of()));
    }
}
