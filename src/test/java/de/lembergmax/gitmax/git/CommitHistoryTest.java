package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.PersonIdent;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

public final class CommitHistoryTest {

    private static final PersonIdent AUTHOR = new PersonIdent("Test", "test@example.invalid");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void aCommitIsContainedInItselfAndInItsDescendantsOnly() throws Exception {
        final File repo = folder.newFolder("app");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            final String first = commit(git, "eins");
            final String second = commit(git, "zwei");

            assertTrue(CommitHistory.contains(repo, second, first));
            assertTrue(CommitHistory.contains(repo, second, second));
            assertFalse(CommitHistory.contains(repo, first, second));
            // Ein Stand, den es hier nicht gibt, sagt nichts.
            assertFalse(CommitHistory.contains(repo, "0123456789012345678901234567890123456789", first));
            assertFalse(CommitHistory.contains(repo, "kein-commit", first));
            assertFalse(CommitHistory.contains(repo, second, "0123456789012345678901234567890123456789"));
        }
        assertFalse(CommitHistory.contains(folder.newFolder("leer"), "0123456789012345678901234567890123456789",
                "0123456789012345678901234567890123456789"));
    }

    private static String commit(
            final Git git,
            final String message
    ) throws Exception {
        return git.commit().setMessage(message).setAllowEmpty(true).setSign(false).setAuthor(AUTHOR).setCommitter(AUTHOR)
                .call().getName();
    }
}
