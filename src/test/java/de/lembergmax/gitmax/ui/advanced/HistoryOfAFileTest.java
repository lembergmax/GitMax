package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;

import android.os.Bundle;
import android.view.View;

import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.CommitInfo;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.eclipse.jgit.api.Git;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** Prüft den Verlauf mit gesetztem Pfad: nur die Commits dieser Datei, und oben steht, welche es ist. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class HistoryOfAFileTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            commit(git, "src/a.txt", "eins\n", "a angelegt");
            commit(git, "b.txt", "eins\n", "b angelegt");
            commit(git, "src/a.txt", "zwei\n", "a geändert");
        }
    }

    @Test
    public void onlyTheCommitsOfTheFileAreListed() {
        final Bundle arguments = new Bundle();
        arguments.putString(HistoryFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(HistoryFragment.ARG_PATH, "src/a.txt");

        Screens.launch(HistoryFragment.class, arguments).onFragment(fragment -> {
            final View root = fragment.requireView();
            final RecyclerView list = root.findViewById(R.id.list);
            final CommitAdapter adapter = (CommitAdapter) list.getAdapter();

            Screens.await(() -> adapter.getCurrentList().size() == 2);

            assertEquals(List.of("a geändert", "a angelegt"), adapter.getCurrentList().stream().map(CommitInfo::subject).toList());
            assertEquals("a.txt · src", String.valueOf(((Toolbar) root.findViewById(R.id.toolbar)).getSubtitle()));
        });
    }

    private void commit(
            final Git git,
            final String path,
            final String content,
            final String message
    ) throws Exception {
        final File file = new File(repo, path);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
        git.add().addFilepattern(path).call();
        git.commit().setMessage(message).setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
    }
}
