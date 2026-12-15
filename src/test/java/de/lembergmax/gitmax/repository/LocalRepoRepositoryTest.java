package de.lembergmax.gitmax.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.RepoNaming;
import de.lembergmax.gitmax.domain.model.LocalRepo;
import de.lembergmax.gitmax.domain.model.RepoStatus;
import de.lembergmax.gitmax.git.RepoStatusReader;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.WorkspaceStore;

import org.eclipse.jgit.api.Git;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/** Prüft die lokalen Repos eines Arbeitsordners: Suchen, Status, Herkunft und der Zustand eines Zielordners. */
public final class LocalRepoRepositoryTest {

    private static final String URL = "https://example.invalid/max/alpha.git";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private WorkspaceStore workspace;
    private LocalRepoRepository repository;
    private File root;

    @Before
    public void setUp() throws Exception {
        root = folder.newFolder("arbeitsordner");
        workspace = new WorkspaceStore(new MemoryKeyValueStore());
        workspace.addRoot(root);
        repository = new LocalRepoRepository(workspace, new RepoStatusReader());
    }

    @Test
    public void scanFindsTheReposUnderTheWorkspaceRoots() throws Exception {
        final File alpha = repo("alpha");
        repo("beta");
        Files.createDirectories(new File(root, "kein-repo").toPath());

        final List<LocalRepo> found = repository.scan(() -> false);

        assertEquals(2, found.size());
        assertTrue(found.stream().anyMatch(repo -> repo.directory().equals(alpha)));
    }

    @Test
    public void scanStopsWhenCancelled() throws Exception {
        repo("alpha");

        assertTrue(repository.scan(() -> true).isEmpty());
    }

    @Test
    public void quickAndFullStatusReadTheBranch() throws Exception {
        final File alpha = repo("alpha");
        final LocalRepo local = new LocalRepo(alpha, root);

        final RepoStatus quick = repository.quickStatus(local);
        final RepoStatus full = repository.fullStatus(local);

        assertEquals("main", quick.branch());
        assertEquals("main", full.branch());
        assertTrue(full.changesKnown());
        assertFalse(quick.changesKnown());
    }

    @Test
    public void originIsTheRemoteOfTheRepo() throws Exception {
        final File alpha = repo("alpha");
        try (Git git = Git.open(alpha)) {
            git.remoteAdd().setName("origin").setUri(new org.eclipse.jgit.transport.URIish(URL)).call();
        }

        assertEquals(RemoteUrl.parse(URL), repository.origin(new LocalRepo(alpha, root)));
    }

    @Test
    public void aRepoWithoutRemoteHasNoOrigin() throws Exception {
        assertTrue(repository.origin(new LocalRepo(repo("alpha"), root)).isEmpty());
    }

    @Test
    public void aMissingFolderIsMissing() {
        final RemoteUrl url = RemoteUrl.parse(URL).orElseThrow();

        assertEquals(RepoNaming.FolderState.MISSING, repository.inspectFolder(new File(root, "gibt-es-nicht"), url));
    }

    @Test
    public void aFolderOfAnotherRepoIsOther() throws Exception {
        final File alpha = repo("alpha");
        try (Git git = Git.open(alpha)) {
            git.remoteAdd().setName("origin").setUri(new org.eclipse.jgit.transport.URIish("https://example.invalid/max/beta.git")).call();
        }

        assertEquals(RepoNaming.FolderState.OTHER, repository.inspectFolder(alpha, RemoteUrl.parse(URL).orElseThrow()));
    }

    @Test
    public void aFolderWithoutGitIsOther() throws Exception {
        final File plain = folder.newFolder("arbeitsordner", "nur-dateien");

        assertEquals(RepoNaming.FolderState.OTHER, repository.inspectFolder(plain, RemoteUrl.parse(URL).orElseThrow()));
    }

    @Test
    public void aFolderOfTheSameRepoIsTheSameRepo() throws Exception {
        final File alpha = repo("alpha");
        try (Git git = Git.open(alpha)) {
            git.remoteAdd().setName("origin").setUri(new org.eclipse.jgit.transport.URIish(URL)).call();
        }

        assertEquals(RepoNaming.FolderState.SAME_REPO, repository.inspectFolder(alpha, RemoteUrl.parse(URL).orElseThrow()));
    }

    @Test
    public void anInterruptedCloneOfTheSameRepoIsUnfinished() throws Exception {
        final File alpha = repo("alpha");
        try (Git git = Git.open(alpha)) {
            git.remoteAdd().setName("origin").setUri(new org.eclipse.jgit.transport.URIish(URL)).call();
        }
        Files.write(new File(alpha, ".git/GITMAX_PARTIAL_CLONE").toPath(), new byte[0]);

        assertEquals(RepoNaming.FolderState.UNFINISHED_CLONE, repository.inspectFolder(alpha, RemoteUrl.parse(URL).orElseThrow()));
    }

    private File repo(
            final String name
    ) throws Exception {
        final File directory = new File(root, name);
        Git.init().setInitialBranch("main").setDirectory(directory).call().close();
        return directory;
    }
}
