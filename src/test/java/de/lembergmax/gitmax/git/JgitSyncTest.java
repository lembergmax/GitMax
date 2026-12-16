package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.CommitRequest;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.UpdateRequest;
import de.lembergmax.gitmax.ops.Operation;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationHistory;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationOutcome;
import de.lembergmax.gitmax.ops.OperationQueue;
import de.lembergmax.gitmax.ops.OperationState;
import de.lembergmax.gitmax.ops.Operations;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

/** „Synchronisieren“ gegen lokale Bare-Repos: alles committen, aktualisieren, pushen, und was dabei schiefgehen kann. */
public final class JgitSyncTest {

    private static final CommitIdentity IDENTITY = new CommitIdentity("Max", "max@example.invalid");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    /** Die Vorgänge der Warteschlange laufen erst mit {@link #runQueued()}, auf dem Test-Thread. */
    private final Deque<Runnable> queued = new ArrayDeque<>();
    private SystemReader originalReader;
    private JgitEngine engine;
    private OperationQueue queue;
    private File remote;
    private TestRepo work;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        remote = new File(folder.getRoot(), "remote.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call().close();
        final TestRepo seed = TestRepo.init(folder.newFolder("seed"));
        seed.commit("datei.txt", "eins\n", "Datei", TestRepo.ANNA);
        seed.commit("weg.txt", "weg\n", "Zum Löschen", TestRepo.ANNA);
        seed.commit(".gitignore", "*.log\n", "Ignorieren", TestRepo.ANNA);
        try (Git git = seed.open()) {
            git.push().setRemote(remote.getAbsolutePath()).add("main").call();
        }
        work = cloneRemote("work");
        engine = new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, repo -> Optional.of(IDENTITY));
        queue = new OperationQueue(engine, queued::add, System::currentTimeMillis,
                new OperationHistory(new MemoryKeyValueStore()));
    }

    @After
    public void tearDown() {
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void allChangesAndNewFilesAreCommittedAndPushedButIgnoredOnesAreNot() throws Exception {
        work.write("datei.txt", "geändert\n");
        work.write("neu/inhalt.txt", "neu\n");
        work.write("protokoll.log", "bleibt hier\n");
        Files.delete(new File(work.directory(), "weg.txt").toPath());

        assertEquals(OperationOutcome.SYNCED, sync(commitAll("Update 3 files")));

        assertEquals(work.head(), remoteHead("main"));
        assertEquals(List.of(".gitignore", "datei.txt", "neu/inhalt.txt"), filesOf(remote, "main"));
        try (Git git = work.open()) {
            final RevCommit head = git.log().setMaxCount(1).call().iterator().next();
            assertEquals("Update 3 files", head.getFullMessage());
            assertEquals(IDENTITY.email(), head.getAuthorIdent().getEmailAddress());
            assertTrue(git.status().call().isClean());
        }
        assertTrue(work.exists("protokoll.log"));
    }

    @Test
    public void stagedAndUnstagedChangesOfTheSameFileGoIntoOneCommit() throws Exception {
        work.write("datei.txt", "erste Fassung\n");
        engine.stage(work.directory(), List.of("datei.txt"));
        work.write("datei.txt", "zweite Fassung\n");
        final int before = commitCount(remote);

        sync(commitAll("Update 1 file"));

        assertEquals(before + 1, commitCount(remote));
        try (Git git = work.open()) {
            assertTrue(git.status().call().isClean());
        }
    }

    @Test
    public void newRemoteCommitsAreMergedBeforeThePush() throws Exception {
        work.write("lokal.txt", "lokal\n");
        pushFromOther("fern.txt", "fern\n", "Fern");

        assertEquals(OperationOutcome.SYNCED, sync(commitAll("Update 1 file")));

        assertEquals(work.head(), remoteHead("main"));
        assertTrue(filesOf(remote, "main").containsAll(List.of("lokal.txt", "fern.txt")));
        try (Git git = work.open()) {
            final RevCommit head = git.log().setMaxCount(1).call().iterator().next();
            assertEquals(2, head.getParentCount());
            assertEquals(IDENTITY.email(), head.getAuthorIdent().getEmailAddress());
        }
    }

    @Test
    public void aFastForwardOnlyRepoThatDivergedIsExplainedAndNothingIsPushed() throws Exception {
        work.write("lokal.txt", "lokal\n");
        pushFromOther("fern.txt", "fern\n", "Fern");
        final String remoteBefore = remoteHead("main");

        final GitFailureException failure = assertThrows(GitFailureException.class, () -> run(Operations.sync(
                work.directory(), UpdateRequest.Strategy.FAST_FORWARD_ONLY, commitAll("Update 1 file"))));

        assertEquals(GitFailureKind.DIVERGED_FAST_FORWARD_ONLY, failure.kind());
        assertEquals(remoteBefore, remoteHead("main"));
    }

    @Test
    public void theRebaseStrategyKeepsTheHistoryLinear() throws Exception {
        work.write("lokal.txt", "lokal\n");
        pushFromOther("fern.txt", "fern\n", "Fern");

        run(Operations.sync(work.directory(), UpdateRequest.Strategy.REBASE, commitAll("Update 1 file")));

        assertEquals(work.head(), remoteHead("main"));
        try (Git git = work.open()) {
            final List<String> messages = new ArrayList<>();
            for (final RevCommit commit : git.log().setMaxCount(2).call()) {
                assertEquals(1, commit.getParentCount());
                messages.add(commit.getShortMessage());
            }
            assertEquals(List.of("Update 1 file", "Fern"), messages);
        }
    }

    @Test
    public void withoutChangesExistingCommitsArePushedAndNothingIsCommitted() throws Exception {
        work.commit("lokal.txt", "lokal\n", "Schon committet", TestRepo.BERND);
        final String head = work.head();

        assertEquals(OperationOutcome.SYNCED, sync(null));

        assertEquals(head, work.head());
        assertEquals(head, remoteHead("main"));
    }

    @Test
    public void withNothingToDoNothingIsPushed() throws Exception {
        // Ein Push schlüge an dieser Adresse fehl; dass der Sync gelingt, belegt, dass keiner versucht wurde.
        breakPush();

        assertEquals(OperationOutcome.UP_TO_DATE, sync(null));
    }

    @Test
    public void aRepoThatIsOnlyBehindIsUpdatedWithoutAPush() throws Exception {
        pushFromOther("fern.txt", "fern\n", "Fern");
        breakPush();

        assertEquals(OperationOutcome.SYNCED, sync(null));

        assertTrue(work.exists("fern.txt"));
    }

    @Test
    public void aConflictStaysOpenAndNothingIsPushed() throws Exception {
        work.write("datei.txt", "lokal\n");
        pushFromOther("datei.txt", "fern\n", "Fern ändert");
        final String remoteBefore = remoteHead("main");

        final GitFailureException failure = assertThrows(GitFailureException.class, () ->
                sync(commitAll("Update 1 file")));

        assertEquals(GitFailureKind.CONFLICT, failure.kind());
        assertEquals(List.of("datei.txt"), failure.paths());
        assertEquals(remoteBefore, remoteHead("main"));
        assertEquals(RepositoryState.MERGING, stateOf(work));
    }

    @Test
    public void aRejectedPushIsRepeatedWithoutCommittingAgain() throws Exception {
        work.write("datei.txt", "geändert\n");
        final int before = commitCount(remote);
        // Eine gesperrte Referenz im Server-Repo: Der Server lehnt den Push ab.
        final File lock = new File(remote, "refs/heads/main.lock");
        Files.createDirectories(lock.getParentFile().toPath());
        Files.createFile(lock.toPath());
        final long first = queue.enqueue(
                Operations.sync(work.directory(), UpdateRequest.Strategy.MERGE, commitAll("Update 1 file")));
        runQueued();
        assertEquals(OperationState.FAILED, entry(first).state());
        assertEquals(GitFailureKind.REJECTED, entry(first).failure().kind());
        final String committed = work.head();
        assertFalse(committed.equals(remoteHead("main")));

        Files.delete(lock.toPath());
        // Was nach dem Bestätigen dazukommt, hat der Nutzer nicht gesehen und bleibt liegen.
        work.write("spaeter.txt", "später\n");
        final long second = queue.retry(first).orElseThrow();
        runQueued();

        assertEquals(OperationState.SUCCEEDED, entry(second).state());
        assertEquals(OperationKind.SYNC, entry(second).kind());
        assertEquals(committed, work.head());
        assertEquals(committed, remoteHead("main"));
        assertEquals(before + 1, commitCount(remote));
        assertFalse(filesOf(remote, "main").contains("spaeter.txt"));
        assertTrue(work.exists("spaeter.txt"));
    }

    @Test
    public void aCommitThatFailedIsMadeByTheRetry() throws Exception {
        work.write("datei.txt", "geändert\n");
        final int before = commitCount(remote);
        final File lock = new File(work.directory(), ".git/index.lock");
        Files.createFile(lock.toPath());
        final long first = queue.enqueue(
                Operations.sync(work.directory(), UpdateRequest.Strategy.MERGE, commitAll("Update 1 file")));
        runQueued();
        assertEquals(OperationState.FAILED, entry(first).state());
        assertEquals(before, commitCount(work.directory()));

        Files.delete(lock.toPath());
        final long second = queue.retry(first).orElseThrow();
        runQueued();

        assertEquals(OperationState.SUCCEEDED, entry(second).state());
        assertEquals(before + 1, commitCount(remote));
    }

    @Test
    public void onMeteredDataNothingIsCommittedUntilTheUserTriesAnyway() throws Exception {
        final OperationQueue wifiOnly = new OperationQueue(engine, queued::add, System::currentTimeMillis,
                new OperationHistory(new MemoryKeyValueStore()), () -> false);
        work.write("datei.txt", "geändert\n");
        final String head = work.head();

        final long first = wifiOnly.enqueue(
                Operations.sync(work.directory(), UpdateRequest.Strategy.MERGE, commitAll("Update 1 file")));
        runQueued();

        assertEquals(head, work.head());
        assertEquals(OperationState.FAILED, wifiOnly.snapshot().get(0).state());
        assertEquals(GitFailureKind.METERED_NETWORK, wifiOnly.snapshot().get(0).failure().kind());
        wifiOnly.retry(first).orElseThrow();
        runQueued();
        assertEquals(work.head(), remoteHead("main"));
        assertFalse(head.equals(work.head()));
    }

    @Test
    public void aCancelledSyncCommitsNothing() throws Exception {
        work.write("datei.txt", "geändert\n");
        final String head = work.head();
        final GitProgress cancelled = new GitProgress() {
            @Override
            public void onProgress(final Phase phase, final float fraction) {
                // egal
            }

            @Override
            public boolean isCancelled() {
                return true;
            }
        };

        final GitFailureException failure = assertThrows(GitFailureException.class, () ->
                Operations.sync(work.directory(), UpdateRequest.Strategy.MERGE, commitAll("Update 1 file"))
                        .execute(engine, cancelled));

        assertEquals(GitFailureKind.CANCELLED, failure.kind());
        assertEquals(head, work.head());
    }

    @Test
    public void aDetachedHeadIsRefusedBeforeAnythingIsCommitted() throws Exception {
        try (Git git = work.open()) {
            git.checkout().setName(work.head()).call();
        }
        assertRefused(GitFailureKind.DETACHED_HEAD);
    }

    @Test
    public void anOpenMergeIsRefused() throws Exception {
        work.commit("datei.txt", "lokal\n", "Lokal ändert", TestRepo.BERND);
        pushFromOther("datei.txt", "fern\n", "Fern ändert");
        assertThrows(GitFailureException.class, () -> sync(null));
        assertEquals(RepositoryState.MERGING, stateOf(work));
        final String head = work.head();

        final GitFailureException failure = assertThrows(GitFailureException.class, () ->
                sync(commitAll("Update 1 file")));

        assertEquals(GitFailureKind.MERGE_IN_PROGRESS, failure.kind());
        assertEquals(head, work.head());
        assertEquals(RepositoryState.MERGING, stateOf(work));
    }

    @Test
    public void conflictMarkersLeftByAStashAreNotCommitted() throws Exception {
        work.write("datei.txt", "weggestellt\n");
        try (Git git = work.open()) {
            git.stashCreate().call();
        }
        work.commit("datei.txt", "committet\n", "Zwischendurch", TestRepo.BERND);
        try (Git git = work.open()) {
            assertThrows(org.eclipse.jgit.api.errors.StashApplyFailureException.class, () -> git.stashApply().call());
        }
        assertEquals(RepositoryState.SAFE, stateOf(work));

        assertRefused(GitFailureKind.CONFLICT);
    }

    @Test
    public void aRepoWithoutRemoteIsRefused() throws Exception {
        final TestRepo alone = TestRepo.init(folder.newFolder("allein"));
        alone.commit("a.txt", "a\n", "Start", TestRepo.ANNA);
        alone.write("a.txt", "b\n");
        final String head = alone.head();

        final GitFailureException failure = assertThrows(GitFailureException.class, () ->
                run(Operations.sync(alone.directory(), UpdateRequest.Strategy.MERGE,
                        new CommitRequest(alone.directory(), "Update 1 file", IDENTITY, false))));

        assertEquals(GitFailureKind.NO_UPSTREAM, failure.kind());
        assertEquals(head, alone.head());
    }

    @Test
    public void aNestedRepoIsNotAddedAsALink() throws Exception {
        final TestRepo nested = TestRepo.init(new File(work.directory(), "eigenes"));
        nested.commit("x.txt", "x\n", "Eigen", TestRepo.ANNA);
        work.write("neu.txt", "neu\n");

        sync(commitAll("Update 1 file"));

        assertEquals(List.of(".gitignore", "datei.txt", "neu.txt", "weg.txt"), filesOf(remote, "main"));
        assertTrue(nested.exists(".git"));
    }

    @Test
    public void onlyANestedRepoLeavesNothingToCommit() throws Exception {
        TestRepo.init(new File(work.directory(), "eigenes")).commit("x.txt", "x\n", "Eigen", TestRepo.ANNA);
        final String head = work.head();

        assertEquals(OperationOutcome.UP_TO_DATE, sync(commitAll("Update 1 file")));

        assertEquals(head, work.head());
    }

    @Test
    public void aNewBranchWithACommitIsPublishedAndTracked() throws Exception {
        work.createBranch("entwurf");
        work.write("neu.txt", "neu\n");

        sync(commitAll("Update 1 file"));

        assertEquals(work.head(), remoteHead("entwurf"));
        try (Git git = work.open()) {
            assertEquals("refs/remotes/origin/entwurf", new org.eclipse.jgit.lib.BranchConfig(
                    git.getRepository().getConfig(), "entwurf").getRemoteTrackingBranch());
        }
    }

    @Test
    public void aBranchDeletedOnTheServerIsNotRecreatedWithoutOwnCommits() throws Exception {
        work.createBranch("entwurf");
        work.write("neu.txt", "neu\n");
        sync(commitAll("Update 1 file"));
        try (Git git = work.open()) {
            // Der Branch ist auf dem Server in main aufgegangen und gelöscht.
            git.push().setRemote("origin").setRefSpecs(new org.eclipse.jgit.transport.RefSpec("entwurf:main")).call();
        }
        try (Git git = Git.open(remote)) {
            git.branchDelete().setBranchNames("refs/heads/entwurf").setForce(true).call();
        }

        assertEquals(OperationOutcome.UP_TO_DATE, sync(null));

        try (Git git = Git.open(remote)) {
            assertEquals(null, git.getRepository().exactRef("refs/heads/entwurf"));
        }
    }

    @Test
    public void theFirstCommitOfAFreshRepoReachesAnEmptyServer() throws Exception {
        final File server = folder.newFolder("leer.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(server).call().close();
        final File fresh = folder.newFolder("frisch");
        engine.initRepository(fresh, "main", server.getAbsolutePath());
        // Ohne Dateien entsteht kein leerer Commit.
        assertEquals(OperationOutcome.UP_TO_DATE, run(Operations.sync(fresh, UpdateRequest.Strategy.MERGE,
                new CommitRequest(fresh, "Update 1 file", IDENTITY, false))));
        Files.write(new File(fresh, "a.txt").toPath(), new byte[] {'a', '\n'});

        assertEquals(OperationOutcome.SYNCED, run(Operations.sync(fresh, UpdateRequest.Strategy.MERGE,
                new CommitRequest(fresh, "Update 1 file", IDENTITY, false))));

        assertEquals(List.of("a.txt"), filesOf(server, "main"));
    }

    /* ------------------------------------------------------------------------------------------ */

    private void assertRefused(
            final GitFailureKind expected
    ) throws Exception {
        work.write("neu.txt", "neu\n");
        final String head = work.head();
        final String remoteBefore = remoteHead("main");

        final GitFailureException failure = assertThrows(GitFailureException.class, () ->
                sync(commitAll("Update 1 file")));

        assertEquals(expected, failure.kind());
        assertEquals(head, work.head());
        assertEquals(remoteBefore, remoteHead("main"));
        try (Git git = work.open()) {
            assertTrue(git.status().call().getUntracked().contains("neu.txt"));
        }
    }

    private CommitRequest commitAll(
            final String message
    ) {
        return new CommitRequest(work.directory(), message, IDENTITY, false);
    }

    private OperationOutcome sync(
            final CommitRequest commit
    ) throws GitFailureException {
        return run(Operations.sync(work.directory(), UpdateRequest.Strategy.MERGE, commit));
    }

    private OperationOutcome run(
            final Operation operation
    ) throws GitFailureException {
        return operation.execute(engine, GitProgress.NONE);
    }

    private void runQueued() {
        while (!queued.isEmpty()) {
            queued.poll().run();
        }
    }

    private OperationEntry entry(
            final long id
    ) {
        return queue.snapshot().stream().filter(entry -> entry.id() == id).findFirst().orElseThrow();
    }

    private TestRepo cloneRemote(
            final String name
    ) throws Exception {
        final File target = new File(folder.getRoot(), name);
        Git.cloneRepository().setURI(remote.getAbsolutePath()).setDirectory(target).call().close();
        return TestRepo.at(target);
    }

    private void pushFromOther(
            final String path,
            final String content,
            final String message
    ) throws Exception {
        final TestRepo other = cloneRemote("other-" + path.replace('.', '-'));
        other.commit(path, content, message, TestRepo.ANNA);
        try (Git git = other.open()) {
            git.push().setRemote("origin").add("main").call();
        }
    }

    private void breakPush() throws Exception {
        try (Git git = work.open()) {
            git.getRepository().getConfig().setString("remote", "origin", "pushurl",
                    new File(folder.getRoot(), "gibt-es-nicht.git").getAbsolutePath());
            git.getRepository().getConfig().save();
        }
    }

    private String remoteHead(
            final String branch
    ) throws Exception {
        try (Git git = Git.open(remote)) {
            return git.getRepository().resolve("refs/heads/" + branch).getName();
        }
    }

    private static int commitCount(
            final File repo
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            int count = 0;
            for (final RevCommit ignored : git.log().add(git.getRepository().resolve("HEAD")).call()) {
                count += 1;
            }
            return count;
        }
    }

    private static List<String> filesOf(
            final File repo,
            final String branch
    ) throws Exception {
        final List<String> files = new ArrayList<>();
        try (Git git = Git.open(repo);
             TreeWalk walk = new TreeWalk(git.getRepository())) {
            walk.addTree(git.getRepository().resolve(branch + "^{tree}"));
            walk.setRecursive(true);
            while (walk.next()) {
                files.add(walk.getPathString());
            }
        }
        return files;
    }

    private static RepositoryState stateOf(
            final TestRepo repo
    ) throws Exception {
        try (Git git = repo.open()) {
            return git.getRepository().getRepositoryState();
        }
    }
}
