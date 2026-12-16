package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNoException;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.SearchHit;
import de.lembergmax.gitmax.domain.model.SearchResult;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Prüft die Suche im Arbeitsbaum: was durchsucht wird, was übersprungen wird und wo sie anhält. */
public final class WorkingTreeSearchTest {

    private static final String NEEDLE = "nadel";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final WorkingTreeSearch search = new WorkingTreeSearch();
    private SystemReader originalReader;
    private TestRepo repo;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        repo = TestRepo.init(folder.newFolder("repo"));
    }

    @After
    public void tearDown() {
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void trackedAndNewFilesAreSearchedInPathOrder() throws Exception {
        repo.commit("src/main/App.java", "class App {\n  String nadel;\n}\n", "Anfang", TestRepo.ANNA);
        repo.write("README.md", "Die Nadel im Heu\n");
        repo.write("leer.txt", "");

        final SearchResult result = run(NEEDLE);

        assertEquals(List.of("README.md:1", "src/main/App.java:2"), places(result));
        assertEquals("String nadel;", result.hits().get(1).excerpt());
        assertFalse(result.truncated());
        assertEquals(0, result.skippedBinary() + result.skippedLarge() + result.skippedUnreadable());
    }

    @Test
    public void theCaseSwitchNarrowsTheSearch() throws Exception {
        repo.write("a.txt", "Nadel\nnadel\n");

        assertEquals(2, run(NEEDLE).hits().size());
        assertEquals(List.of("a.txt:2"), places(search.search(repo.directory(), NEEDLE, true, () -> false)));
    }

    @Test
    public void theGitFolderIsNeverSearched() throws Exception {
        repo.commit("a.txt", "x\n", "Die nadel steht nur in der Nachricht", TestRepo.ANNA);

        assertTrue(run("ref: refs/heads").hits().isEmpty());
        assertTrue(run("repositoryformatversion").hits().isEmpty());
    }

    @Test
    public void ignoredFilesAreSkipped() throws Exception {
        repo.write(".gitignore", "*.log\nbuild/\n/nur-oben.txt\n!wichtig.log\n");
        repo.write("sub/.gitignore", "lokal.txt\n");
        repo.write("spur.log", NEEDLE);
        repo.write("wichtig.log", NEEDLE);
        repo.write("build/aus.txt", NEEDLE);
        repo.write("nur-oben.txt", NEEDLE);
        repo.write("sub/nur-oben.txt", NEEDLE);
        repo.write("sub/lokal.txt", NEEDLE);
        repo.write("sub/tief/build/aus.txt", NEEDLE);
        write(".git/info/exclude", "geheim.txt\n");
        repo.write("geheim.txt", NEEDLE);

        assertEquals(List.of("sub/nur-oben.txt:1", "wichtig.log:1"), places(run(NEEDLE)));
    }

    @Test
    public void aTrackedFileCountsEvenIfItMatchesAnIgnoreRule() throws Exception {
        repo.commit("build/fest.txt", NEEDLE + "\n", "Trotz Regel verfolgt", TestRepo.ANNA);
        repo.commit("fest.log", NEEDLE + "\n", "Auch", TestRepo.ANNA);
        repo.write(".gitignore", "build/\n*.log\n");
        repo.write("build/neu.txt", NEEDLE);
        repo.write("build/tief/neu.txt", NEEDLE);
        repo.write("buildx.txt", NEEDLE);

        assertEquals(List.of("build/fest.txt:1", "buildx.txt:1", "fest.log:1"), places(run(NEEDLE)));
    }

    @Test
    public void aFileInConflictIsSearchedOnce() throws Exception {
        repo.commit("a.txt", "Anfang\n", "Anfang", TestRepo.ANNA);
        repo.createBranch("neben");
        repo.commit("a.txt", "nadel links\n", "Neben", TestRepo.ANNA);
        repo.checkout("main");
        repo.commit("a.txt", "nadel rechts\n", "Haupt", TestRepo.BERND);
        try (Git git = repo.open()) {
            git.merge().include(git.getRepository().resolve("neben")).call();
        }

        assertEquals(List.of("a.txt:2", "a.txt:4"), places(run(NEEDLE)));
    }

    @Test
    public void aDeletedFileIsNotSearched() throws Exception {
        repo.commit("weg.txt", NEEDLE + "\n", "Anfang", TestRepo.ANNA);
        Files.delete(new File(repo.directory(), "weg.txt").toPath());

        assertTrue(run(NEEDLE).hits().isEmpty());
    }

    @Test
    public void nestedReposAreLeftAlone() throws Exception {
        final File nested = new File(repo.directory(), "lib");
        Git.init().setDirectory(nested).call().close();
        Files.write(new File(nested, "innen.txt").toPath(), NEEDLE.getBytes(StandardCharsets.UTF_8));
        repo.write("aussen.txt", NEEDLE);

        assertEquals(List.of("aussen.txt:1"), places(run(NEEDLE)));
    }

    @Test
    public void binaryAndLargeFilesAreCounted() throws Exception {
        writeBytes("bild.bin", new byte[]{'n', 'a', 'd', 'e', 'l', 0, 1});
        writeBytes("zweites.bin", new byte[]{0});
        repo.write("gross.txt", NEEDLE + "\n" + "x".repeat((int) WorkingTreeSearch.MAX_FILE_BYTES));
        repo.write("grenze.txt", NEEDLE + "x".repeat((int) WorkingTreeSearch.MAX_FILE_BYTES - NEEDLE.length()));

        final SearchResult result = run(NEEDLE);

        assertEquals(List.of("grenze.txt:1"), places(result));
        assertEquals(2, result.skippedBinary());
        assertEquals(1, result.skippedLarge());
        assertEquals(0, result.skippedUnreadable());
    }

    @Test
    public void filesThatAreNotUtf8AreSearchedToo() throws Exception {
        writeBytes("alt.txt", "Übung mit der Nadel\n".getBytes(StandardCharsets.ISO_8859_1));

        final SearchResult result = run("Übung");

        assertEquals(List.of("alt.txt:1"), places(result));
        assertEquals("Übung mit der Nadel", result.hits().get(0).excerpt());
    }

    @Test
    public void thereAreAtMostFiveHundredHits() throws Exception {
        repo.write("a.txt", (NEEDLE + "\n").repeat(300));
        repo.write("b.txt", (NEEDLE + "\n").repeat(201));
        repo.write("c.txt", NEEDLE);

        final SearchResult result = run(NEEDLE);

        assertEquals(WorkingTreeSearch.MAX_HITS, result.hits().size());
        assertTrue(result.truncated());
        assertEquals("b.txt:200", places(result).get(WorkingTreeSearch.MAX_HITS - 1));
    }

    @Test
    public void exactlyFiveHundredHitsAreNotCutOff() throws Exception {
        repo.write("a.txt", (NEEDLE + "\n").repeat(WorkingTreeSearch.MAX_HITS));
        repo.write("b.txt", "nichts");

        final SearchResult result = run(NEEDLE);

        assertEquals(WorkingTreeSearch.MAX_HITS, result.hits().size());
        assertFalse(result.truncated());
    }

    @Test
    public void aCancelledSearchStopsAtTheNextEntry() throws Exception {
        repo.write("a.txt", NEEDLE);
        repo.write("b.txt", NEEDLE);
        repo.write("c.txt", NEEDLE);
        final AtomicInteger asked = new AtomicInteger();

        final SearchResult result = search.search(repo.directory(), NEEDLE, false, () -> asked.incrementAndGet() > 2);

        assertEquals(List.of("a.txt:1", "b.txt:1"), places(result));
        assertTrue(search.search(repo.directory(), NEEDLE, false, () -> true).hits().isEmpty());
    }

    @Test
    public void symbolicLinksAreNotFollowed() throws Exception {
        final File outside = folder.newFolder("aussen");
        Files.write(new File(outside, "fremd.txt").toPath(), NEEDLE.getBytes(StandardCharsets.UTF_8));
        link("ordner-link", outside);
        link("datei-link.txt", new File(outside, "fremd.txt"));
        repo.write("eigen.txt", NEEDLE);

        assertEquals(List.of("eigen.txt:1"), places(run(NEEDLE)));
    }

    @Test
    public void aFolderWithoutARepoFails() throws Exception {
        final File plain = folder.newFolder("ohne-git");

        final GitFailureException failure = assertThrows(GitFailureException.class,
                () -> search.search(plain, NEEDLE, false, () -> false));

        assertEquals(GitFailureKind.NOT_A_REPO, failure.kind());
    }

    private SearchResult run(
            final String needle
    ) throws GitFailureException {
        return search.search(repo.directory(), needle, false, () -> false);
    }

    private static List<String> places(
            final SearchResult result
    ) {
        return result.hits().stream().map((final SearchHit hit) -> hit.path() + ":" + hit.line()).toList();
    }

    private void write(
            final String path,
            final String content
    ) throws Exception {
        writeBytes(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private void writeBytes(
            final String path,
            final byte[] content
    ) throws IOException {
        final File file = new File(repo.directory(), path);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), content);
    }

    /** Verknüpfungen darf unter Windows nicht jeder anlegen; dann entfällt der Test. */
    private void link(
            final String name,
            final File target
    ) throws IOException {
        try {
            Files.createSymbolicLink(new File(repo.directory(), name).toPath(), target.toPath());
        } catch (final FileSystemException | UnsupportedOperationException notAllowed) {
            assumeNoException(notAllowed);
        }
    }
}
