package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.CommitRequest;
import de.lembergmax.gitmax.domain.model.LogQuery;
import de.lembergmax.gitmax.domain.model.ResetMode;
import de.lembergmax.gitmax.domain.model.Resolution;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Lässt jede Operation der Engine gegen Repos laufen, in denen JGit an etwas Unerwartetem scheitert (kein Commit vorhanden,
 * Objekte fehlen). Die Engine übersetzt jeden Fehler in eine {@link GitFailureException}; keine rohe Ausnahme darf nach außen
 * dringen, denn die Oberfläche kennt nur diese eine Fehlerart.
 */
public final class JgitFailureInjectionTest {

    private static final CommitIdentity IDENTITY = new CommitIdentity("Max", "max@example.invalid");
    private static final String URL = "https://example.invalid/max/alpha.git";

    /** Eine Operation der Engine, die scheitern darf. */
    private interface Call {

        void run() throws Exception;
    }

    private record Named(String name, Call call) {
    }

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final JgitAdvanced advanced = new JgitAdvanced();
    private JgitEngine engine;
    private SystemReader originalReader;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        engine = new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, IdentitySource.NONE);
    }

    @After
    public void tearDown() {
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void aRepoWithoutAnyCommitNeverLeaksARawException() throws Exception {
        final File repo = folder.newFolder("unborn");
        Git.init().setInitialBranch("main").setDirectory(repo).call().close();

        final int failures = runAll(repo);

        assertTrue("Im Repo ohne Commit hätte etwas scheitern müssen", failures > 10);
    }

    @Test
    public void aRepoWhoseObjectsAreGoneNeverLeaksARawException() throws Exception {
        final TestRepo repo = TestRepo.init(folder.newFolder("hollow"));
        repo.commit("datei.txt", "eins\n", "Erste Datei", TestRepo.ANNA);
        repo.commit("datei.txt", "eins\nzwei\n", "Zweite Zeile", TestRepo.ANNA);
        deleteObjects(repo.directory());

        final int failures = runAll(repo.directory());

        assertTrue("Im Repo ohne Objekte hätte etwas scheitern müssen", failures > 20);
    }

    @Test
    public void aRepoWhoseConfigCannotBeWrittenNeverLeaksARawException() throws Exception {
        final TestRepo repo = TestRepo.init(folder.newFolder("locked"));
        repo.commit("datei.txt", "eins\n", "Erste Datei", TestRepo.ANNA);
        // Eine Ordner an der Stelle der Datei: Lesen und Schreiben der Konfiguration scheitern mit einer IOException.
        final File config = new File(repo.directory(), ".git/config");
        Files.delete(config.toPath());
        assertTrue(config.mkdir());

        final int failures = runAll(repo.directory());

        assertTrue("Mit unlesbarer Konfiguration hätte etwas scheitern müssen", failures > 0);
    }

    private int runAll(
            final File repo
    ) {
        int failures = 0;
        for (final Named named : calls(repo)) {
            try {
                named.call().run();
            } catch (final GitFailureException expected) {
                failures += 1;
            } catch (final Throwable raw) {
                fail(named.name() + " gab eine rohe Ausnahme heraus: " + raw);
            }
        }
        return failures;
    }

    private List<Named> calls(
            final File repo
    ) {
        final List<Named> calls = new ArrayList<>();
        calls.add(new Named("status", () -> engine.status(repo)));
        calls.add(new Named("stage", () -> engine.stage(repo, List.of("datei.txt"))));
        calls.add(new Named("unstage", () -> engine.unstage(repo, List.of("datei.txt"))));
        calls.add(new Named("discard", () -> engine.discard(repo, List.of("datei.txt"))));
        calls.add(new Named("unsavedByDiscard", () -> engine.unsavedByDiscard(repo, List.of("datei.txt"))));
        calls.add(new Named("undoDiscard", () -> engine.undoDiscard(repo)));
        calls.add(new Named("canUndoDiscard", () -> engine.canUndoDiscard(repo)));
        calls.add(new Named("commit", () -> engine.commit(new CommitRequest(repo, "Test", IDENTITY, false))));
        calls.add(new Named("amend", () -> engine.commit(new CommitRequest(repo, "Test", IDENTITY, true))));
        calls.add(new Named("abortMerge", () -> engine.abortMerge(repo)));

        calls.add(new Named("log", () -> advanced.log(repo, LogQuery.head())));
        calls.add(new Named("commitDetail", () -> advanced.commit(repo, "HEAD")));
        calls.add(new Named("diffCommit", () -> advanced.diffCommit(repo, "HEAD", "datei.txt", false)));
        calls.add(new Named("diffWorktree", () -> advanced.diffWorkingTree(repo, "datei.txt", GitAdvanced.DiffBase.WORKTREE_VS_INDEX, true)));
        calls.add(new Named("diffIndex", () -> advanced.diffWorkingTree(repo, "datei.txt", GitAdvanced.DiffBase.INDEX_VS_HEAD, false)));
        calls.add(new Named("blame", () -> advanced.blame(repo, "datei.txt")));

        calls.add(new Named("branches", () -> advanced.branches(repo)));
        calls.add(new Named("createBranch", () -> advanced.createBranch(repo, "neu", null, false)));
        calls.add(new Named("createBranchAt", () -> advanced.createBranch(repo, "neu2", "HEAD", true)));
        calls.add(new Named("renameBranch", () -> advanced.renameBranch(repo, "main", "anders")));
        calls.add(new Named("deleteBranch", () -> advanced.deleteBranch(repo, "main", true)));
        calls.add(new Named("checkoutBranch", () -> advanced.checkoutBranch(repo, "main")));
        calls.add(new Named("checkoutRemoteBranch", () -> advanced.checkoutRemoteBranch(repo, "origin/main")));
        calls.add(new Named("checkoutCommit", () -> advanced.checkoutCommit(repo, "HEAD")));
        calls.add(new Named("merge", () -> advanced.merge(repo, "main")));
        calls.add(new Named("rebase", () -> advanced.rebase(repo, "main")));

        calls.add(new Named("stashes", () -> advanced.stashes(repo)));
        calls.add(new Named("stash", () -> advanced.stash(repo, "Test", true)));
        calls.add(new Named("applyStash", () -> advanced.applyStash(repo, "0123456789012345678901234567890123456789", true)));
        calls.add(new Named("dropStash", () -> advanced.dropStash(repo, "0123456789012345678901234567890123456789")));

        calls.add(new Named("tags", () -> advanced.tags(repo)));
        calls.add(new Named("createTag", () -> advanced.createTag(repo, "v1", null, "Test", IDENTITY)));
        calls.add(new Named("createLightTag", () -> advanced.createTag(repo, "v2", "HEAD", null, IDENTITY)));
        calls.add(new Named("deleteTag", () -> advanced.deleteTag(repo, "v1")));

        calls.add(new Named("remotes", () -> advanced.remotes(repo)));
        calls.add(new Named("addRemote", () -> advanced.addRemote(repo, "extra", URL)));
        calls.add(new Named("setRemoteUrl", () -> advanced.setRemoteUrl(repo, "origin", URL)));
        calls.add(new Named("renameRemote", () -> advanced.renameRemote(repo, "origin", "anders")));
        calls.add(new Named("removeRemote", () -> advanced.removeRemote(repo, "origin")));

        calls.add(new Named("runningOperation", () -> advanced.runningOperation(repo)));
        calls.add(new Named("conflicts", () -> advanced.conflicts(repo)));
        calls.add(new Named("resolveConflict", () -> advanced.resolveConflict(repo, "datei.txt", Resolution.OURS)));
        calls.add(new Named("markResolved", () -> advanced.markResolved(repo, "datei.txt")));
        calls.add(new Named("continueOperation", () -> advanced.continueOperation(repo, IDENTITY)));
        calls.add(new Named("skipRebase", () -> advanced.skipRebase(repo)));

        for (final ResetMode mode : ResetMode.values()) {
            calls.add(new Named("reset " + mode, () -> advanced.reset(repo, "HEAD", mode)));
        }
        calls.add(new Named("revert", () -> advanced.revert(repo, "HEAD")));
        calls.add(new Named("cherryPick", () -> advanced.cherryPick(repo, "HEAD")));

        calls.add(new Named("cleanPreview", () -> advanced.cleanPreview(repo)));
        calls.add(new Named("clean", () -> advanced.clean(repo, List.of("neu.txt"))));
        calls.add(new Named("stats", () -> advanced.stats(repo)));
        calls.add(new Named("collectGarbage", () -> advanced.collectGarbage(repo)));
        calls.add(new Named("readExclude", () -> advanced.readExclude(repo)));
        calls.add(new Named("writeExclude", () -> advanced.writeExclude(repo, "*.log\n")));
        calls.add(new Named("submodules", () -> advanced.submodules(repo)));
        calls.add(new Named("pruneOnFetch", () -> advanced.pruneOnFetch(repo)));
        calls.add(new Named("setPruneOnFetch", () -> advanced.setPruneOnFetch(repo, true)));
        return calls;
    }

    /** Löscht alle Objekte (lose und gepackt), lässt Verweise und Konfiguration stehen. */
    private static void deleteObjects(
            final File repo
    ) throws IOException {
        final Path objects = new File(repo, ".git/objects").toPath();
        try (Stream<Path> walk = Files.walk(objects)) {
            final List<Path> files = walk.sorted(Comparator.reverseOrder()).toList();
            for (final Path path : files) {
                if (path.equals(objects) || path.endsWith("info") || path.endsWith("pack")) {
                    continue;
                }
                path.toFile().setWritable(true);
                Files.delete(path);
            }
        }
    }
}
