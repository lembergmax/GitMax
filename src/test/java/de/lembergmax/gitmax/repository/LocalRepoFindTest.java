package de.lembergmax.gitmax.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.git.RepoStatusReader;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.WorkspaceStore;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

/** Pfade von außen (Widget) gelten nur, wenn sie genau ein Repo der Arbeitsordner nennen. */
public final class LocalRepoFindTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private File workspace;
    private File repo;
    private LocalRepoRepository repos;

    @Before
    public void setUp() throws Exception {
        workspace = folder.newFolder("arbeit");
        repo = new File(workspace, "gruppe/projekt");
        assertTrue(new File(repo, ".git").mkdirs());
        final WorkspaceStore store = new WorkspaceStore(new MemoryKeyValueStore());
        store.addRoot(workspace);
        repos = new LocalRepoRepository(store, new RepoStatusReader());
    }

    @Test
    public void theExactPathOfAKnownRepoIsFound() {
        assertEquals(repo.getAbsolutePath(), repos.find(repo.getAbsolutePath()).orElseThrow().directory().getAbsolutePath());
    }

    @Test
    public void everythingElseIsNot() throws Exception {
        assertTrue(new File(folder.newFolder("anderswo"), "fremd/.git").mkdirs());

        assertTrue(repos.find(new File(folder.getRoot(), "anderswo/fremd").getAbsolutePath()).isEmpty());
        assertTrue(repos.find(workspace.getAbsolutePath()).isEmpty());
        assertTrue(repos.find(new File(repo, ".git").getAbsolutePath()).isEmpty());
        assertTrue(repos.find(workspace.getAbsolutePath() + "/gruppe/../gruppe/projekt").isEmpty());
        assertTrue(repos.find(repo.getAbsolutePath() + "/").isEmpty());
        assertTrue(repos.find("").isEmpty());
    }

    @Test
    public void anUnfinishedCloneIsNotOffered() throws Exception {
        assertTrue(new File(repo, ".git/GITMAX_PARTIAL_CLONE").createNewFile());

        assertTrue(repos.find(repo.getAbsolutePath()).isEmpty());
    }
}
