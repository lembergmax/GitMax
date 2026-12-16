package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.model.CloneRequest;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.Reflog;
import de.lembergmax.gitmax.domain.model.ReflogAction;
import de.lembergmax.gitmax.domain.model.ReflogPosition;
import de.lembergmax.gitmax.domain.model.ResetMode;
import de.lembergmax.gitmax.domain.model.UpdateRequest;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;

/** Prüft die früheren Stände eines Branches und das Zurückgehen dorthin. */
public final class JgitReflogTest {

    private static final PersonIdent AUTHOR = new PersonIdent("T", "t@example.invalid");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final JgitAdvanced advanced = new JgitAdvanced();
    private SystemReader originalReader;
    private File repo;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        repo = folder.newFolder("repo");
        Git.init().setInitialBranch("main").setDirectory(repo).call().close();
        commit("datei.txt", "eins\n", "Erster");
        commit("datei.txt", "zwei\n", "Zweiter");
    }

    @After
    public void tearDown() {
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void theStatesAreListedNewestFirstAndTheCurrentOneIsMarked() throws Exception {
        final Reflog reflog = advanced.reflog(repo);

        assertEquals("main", reflog.branch());
        assertEquals(List.of("Zweiter", "Erster"), reflog.positions().stream().map(ReflogPosition::subject).toList());
        assertEquals(List.of(ReflogAction.COMMIT, ReflogAction.FIRST_COMMIT),
                reflog.positions().stream().map(ReflogPosition::action).toList());
        assertEquals(List.of(true, false), reflog.positions().stream().map(ReflogPosition::current).toList());
    }

    @Test
    public void theCurrentStateIsListedOnlyOnce() throws Exception {
        advanced.reset(repo, state("Erster").commitId(), ResetMode.HARD);

        final List<ReflogPosition> positions = advanced.reflog(repo).positions();

        assertEquals(List.of("Erster", "Zweiter"), positions.stream().map(ReflogPosition::subject).toList());
        assertEquals(List.of(true, false), positions.stream().map(ReflogPosition::current).toList());
    }

    @Test
    public void aCommitDroppedByAHardResetComesBackAndGoingBackAgainUndoesThat() throws Exception {
        final String second = head();
        advanced.reset(repo, state("Erster").commitId(), ResetMode.HARD);
        assertEquals("eins\n", read("datei.txt"));
        assertEquals(ReflogAction.RESET, advanced.reflog(repo).positions().get(0).action());

        advanced.restore(repo, second);

        assertEquals(second, head());
        assertEquals("zwei\n", read("datei.txt"));
        // Auch das Zurückgehen steht im Reflog: Von dort geht es wieder zum Stand davor.
        advanced.restore(repo, state("Erster").commitId());
        assertEquals("eins\n", read("datei.txt"));
    }

    @Test
    public void goingBackAfterAnAmendRestoresTheOldMessage() throws Exception {
        try (Git git = Git.open(repo)) {
            git.commit().setAmend(true).setMessage("Umgeschrieben").setAuthor(AUTHOR).setCommitter(AUTHOR).call();
        }
        assertEquals(ReflogAction.AMEND, advanced.reflog(repo).positions().get(0).action());

        advanced.restore(repo, state("Zweiter").commitId());

        assertEquals("Zweiter", subjectOfHead());
    }

    @Test
    public void goingBackAfterARebaseRestoresTheTipFromBefore() throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("basis").setStartPoint("HEAD~1").call();
        }
        commit("basis.txt", "b\n", "Basis");
        try (Git git = Git.open(repo)) {
            git.checkout().setName("main").call();
        }
        final String before = head();
        advanced.rebase(repo, "basis");
        assertEquals(ReflogAction.REBASE, advanced.reflog(repo).positions().get(0).action());
        assertTrue(new File(repo, "basis.txt").exists());

        advanced.restore(repo, before);

        assertEquals(before, head());
        assertFalse(new File(repo, "basis.txt").exists());
    }

    @Test
    public void uncommittedChangesStopIt() throws Exception {
        write("datei.txt", "ungesichert\n");

        assertEquals(GitFailureKind.DIRTY_TREE, kindOfRestore(state("Erster")));

        assertEquals("ungesichert\n", read("datei.txt"));
        assertEquals("Zweiter", subjectOfHead());
    }

    @Test
    public void untrackedFilesThatAreNotInTheWaySurvive() throws Exception {
        write("neu.txt", "neu\n");

        advanced.restore(repo, state("Erster").commitId());

        assertEquals("neu\n", read("neu.txt"));
        assertEquals("Erster", subjectOfHead());
    }

    @Test
    public void anUntrackedFileThatWouldBeOverwrittenStopsIt() throws Exception {
        commit("weg.txt", "aus dem Verlauf\n", "Mit Datei");
        final String withFile = head();
        advanced.reset(repo, state("Zweiter").commitId(), ResetMode.HARD);
        write("weg.txt", "nur auf diesem Handy\n");

        final GitFailureException failure = assertThrows(GitFailureException.class, () -> advanced.restore(repo, withFile));

        assertEquals(GitFailureKind.DIRTY_TREE, failure.kind());
        assertEquals(List.of("weg.txt"), failure.paths());
        assertEquals("nur auf diesem Handy\n", read("weg.txt"));
    }

    @Test
    public void anIgnoredFileOrFolderInTheWayStopsItToo() throws Exception {
        commit("ordner/drin.txt", "x\n", "Mit Ordner");
        final String withFolder = head();
        advanced.reset(repo, state("Zweiter").commitId(), ResetMode.HARD);
        commit(".gitignore", "ordner\n", "Ignorieren");
        write("ordner", "eine Datei, wo ein Ordner hinsoll\n");

        final GitFailureException failure = assertThrows(GitFailureException.class, () -> advanced.restore(repo, withFolder));

        assertEquals(List.of("ordner"), failure.paths());
        assertEquals("eine Datei, wo ein Ordner hinsoll\n", read("ordner"));
    }

    @Test
    public void aFolderWithUntrackedContentWhereAFileBelongsStopsIt() throws Exception {
        commit("ding", "Datei\n", "Als Datei");
        final String asFile = head();
        advanced.reset(repo, state("Zweiter").commitId(), ResetMode.HARD);
        write("ding/inhalt.txt", "nicht verfolgt\n");

        final GitFailureException failure = assertThrows(GitFailureException.class, () -> advanced.restore(repo, asFile));

        assertEquals(List.of("ding"), failure.paths());
        assertEquals("nicht verfolgt\n", read("ding/inhalt.txt"));
    }

    @Test
    public void anOpenMergeStopsIt() throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("feature").setStartPoint("HEAD~1").call();
        }
        commit("datei.txt", "anders\n", "Feature");
        try (Git git = Git.open(repo)) {
            git.checkout().setName("main").call();
            git.merge().include(git.getRepository().exactRef("refs/heads/feature")).call();
        }

        assertEquals(GitFailureKind.DIRTY_TREE, kindOfRestore(state("Erster")));
    }

    @Test
    public void aDetachedHeadUsesItsOwnReflog() throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setName(state("Erster").commitId()).call();
        }

        final Reflog reflog = advanced.reflog(repo);

        assertEquals("HEAD", reflog.branch());
        assertEquals(ReflogAction.CHECKOUT, reflog.positions().get(0).action());
        assertEquals("Erster", reflog.positions().get(0).subject());
    }

    @Test
    public void anEntryForACommitThatIsGoneIsSkipped() throws Exception {
        final File log = new File(repo, ".git/logs/refs/heads/main");
        final String gone = "1234567890123456789012345678901234567890";
        Files.write(log.toPath(), (head() + " " + gone + " T <t@example.invalid> 1760000000 +0000\tcommit: weg\n")
                .getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);

        final List<String> subjects = advanced.reflog(repo).positions().stream().map(ReflogPosition::subject).toList();

        assertEquals(List.of("Zweiter", "Erster"), subjects);
    }

    @Test
    public void theStatesSurviveCompactingTheGitData() throws Exception {
        final String second = head();
        advanced.reset(repo, state("Erster").commitId(), ResetMode.HARD);
        advanced.collectGarbage(repo);

        advanced.restore(repo, second);

        assertEquals("zwei\n", read("datei.txt"));
    }

    @Test
    public void aRepoWithoutACommitHasNoStates() throws Exception {
        final File empty = folder.newFolder("leer");
        Git.init().setInitialBranch("main").setDirectory(empty).call().close();

        assertTrue(advanced.reflog(empty).positions().isEmpty());
    }

    @Test
    public void afterACloneAndAnUpdateTheClonedStateCanBeRestored() throws Exception {
        final File remote = folder.newFolder("remote.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call().close();
        try (Git git = Git.open(repo)) {
            git.push().setRemote(remote.getAbsolutePath()).add("main").call();
        }
        final JgitEngine engine = new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, IdentitySource.NONE,
                ignored -> remote.getAbsolutePath());
        final File work = new File(folder.getRoot(), "work");
        engine.cloneRepository(new CloneRequest(RemoteUrl.parse("https://example.invalid/max/alpha.git").orElseThrow(),
                work, null, false, false), GitProgress.NONE);
        commit("datei.txt", "drei\n", "Dritter");
        try (Git git = Git.open(repo)) {
            git.push().setRemote(remote.getAbsolutePath()).add("main").call();
        }
        engine.update(new UpdateRequest(work, UpdateRequest.Strategy.MERGE, UpdateRequest.ConflictPolicy.LEAVE, false),
                GitProgress.NONE);

        final Reflog reflog = advanced.reflog(work);
        advanced.restore(work, reflog.positions().stream().filter(position -> position.subject().equals("Zweiter"))
                .findFirst().orElseThrow().commitId());

        assertEquals("zwei\n", new String(Files.readAllBytes(new File(work, "datei.txt").toPath()), StandardCharsets.UTF_8));
    }

    private ReflogPosition state(
            final String subject
    ) throws GitFailureException {
        return advanced.reflog(repo).positions().stream()
                .filter(position -> position.subject().equals(subject))
                .findFirst()
                .orElseThrow();
    }

    private GitFailureKind kindOfRestore(
            final ReflogPosition position
    ) {
        return assertThrows(GitFailureException.class, () -> advanced.restore(repo, position.commitId())).kind();
    }

    private String head() throws Exception {
        try (Git git = Git.open(repo)) {
            return git.getRepository().resolve("HEAD").getName();
        }
    }

    private String subjectOfHead() throws Exception {
        try (Git git = Git.open(repo)) {
            return git.log().setMaxCount(1).call().iterator().next().getShortMessage();
        }
    }

    private void commit(
            final String path,
            final String content,
            final String message
    ) throws Exception {
        write(path, content);
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern(path).call();
            git.commit().setMessage(message).setAuthor(AUTHOR).setCommitter(AUTHOR).call();
        }
    }

    private void write(
            final String path,
            final String content
    ) throws Exception {
        final File file = new File(repo, path);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private String read(
            final String path
    ) throws Exception {
        return new String(Files.readAllBytes(new File(repo, path).toPath()), StandardCharsets.UTF_8);
    }
}
