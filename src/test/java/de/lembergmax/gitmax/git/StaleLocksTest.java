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

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

public final class StaleLocksTest {

    private static final long HOUR_MS = 60L * 60L * 1000L;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @After
    public void forgetProcessStart() {
        // Die Prozesszeit ist JVM-weit; spätere Testklassen sollen wie vorher ohne Aufräumen laufen.
        StaleLocks.install(0L);
    }

    @Test
    public void removesOnlyLocksOlderThanTheCutoffAndLeavesObjectsAlone() throws Exception {
        final File gitDirectory = folder.newFolder("repo", ".git");
        final long now = System.currentTimeMillis();
        final File index = file(gitDirectory, "index.lock", now - HOUR_MS);
        final File branch = file(gitDirectory, "refs/heads/main.lock", now - HOUR_MS);
        final File submoduleIndex = file(gitDirectory, "modules/lib/index.lock", now - HOUR_MS);
        final File fresh = file(gitDirectory, "config.lock", now + HOUR_MS);
        final File inObjects = file(gitDirectory, "objects/ab/odd.lock", now - HOUR_MS);
        final File notALock = file(gitDirectory, "index", now - HOUR_MS);

        final List<File> removed = StaleLocks.removeOlderThan(gitDirectory, now);

        assertEquals(3, removed.size());
        assertFalse(index.exists());
        assertFalse(branch.exists());
        assertFalse(submoduleIndex.exists());
        assertTrue(fresh.exists());
        assertTrue(inObjects.exists());
        assertTrue(notALock.exists());
    }

    @Test
    public void nothingIsRemovedBeforeTheProcessStartIsKnown() throws Exception {
        final File gitDirectory = folder.newFolder("repo", ".git");
        final File index = file(gitDirectory, "index.lock", System.currentTimeMillis() - HOUR_MS);

        StaleLocks.removeOnce(gitDirectory);

        assertTrue(index.exists());
    }

    @Test
    public void aCommitSucceedsAfterACrashLeftTheIndexLocked() throws Exception {
        final TestRepo repo = TestRepo.init(folder.newFolder("crashed"));
        repo.commit("a.txt", "eins\n", "Erster", TestRepo.ANNA);
        repo.write("a.txt", "zwei\n");
        file(new File(repo.directory(), ".git"), "index.lock", System.currentTimeMillis() - HOUR_MS);
        StaleLocks.install(System.currentTimeMillis());

        final JgitEngine engine = engine();
        engine.stage(repo.directory(), List.of("a.txt"));
        engine.commit(new CommitRequest(
                repo.directory(), "Nach dem Absturz", new CommitIdentity("Anna", "anna@example.invalid"), false));

        assertFalse(new File(repo.directory(), ".git/index.lock").exists());
    }

    @Test
    public void aLockHeldByARunningOperationStaysAndIsReportedAsLocked() throws Exception {
        final TestRepo repo = TestRepo.init(folder.newFolder("busy"));
        repo.commit("a.txt", "eins\n", "Erster", TestRepo.ANNA);
        repo.write("a.txt", "zwei\n");
        StaleLocks.install(System.currentTimeMillis() - HOUR_MS);
        final File lock = file(new File(repo.directory(), ".git"), "index.lock", System.currentTimeMillis());

        final GitFailureException failure = assertThrows(GitFailureException.class,
                () -> engine().stage(repo.directory(), List.of("a.txt")));

        assertEquals(GitFailureKind.LOCKED, failure.kind());
        assertTrue(lock.exists());
    }

    private static JgitEngine engine() {
        return new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, IdentitySource.NONE);
    }

    private static File file(
            final File parent,
            final String path,
            final long modifiedMillis
    ) throws IOException {
        final File file = new File(parent, path);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), new byte[0]);
        assertTrue(file.setLastModified(modifiedMillis));
        return file;
    }
}
