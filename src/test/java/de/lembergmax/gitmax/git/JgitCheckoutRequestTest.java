package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.CheckoutResult;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.PushRequest;
import de.lembergmax.gitmax.domain.model.RequestCheckout;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.BranchConfig;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Prüft das Auschecken eines Pull-Requests gegen ein lokales Bare-Repo mit {@code refs/pull/N/head}. */
public final class JgitCheckoutRequestTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private SystemReader originalReader;
    private JgitEngine engine;
    private File other;
    private File work;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        final File remote = folder.newFolder("remote.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call().close();
        other = folder.newFolder("other");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(other).call()) {
            git.remoteAdd().setName("origin").setUri(new org.eclipse.jgit.transport.URIish(remote.getAbsolutePath())).call();
        }
        commit(other, "datei.txt", "eins\n");
        push(other, "main:main");
        work = new File(folder.getRoot(), "work");
        Git.cloneRepository().setURI(remote.getAbsolutePath()).setDirectory(work).call().close();
        engine = new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, IdentitySource.NONE);
        branchOfOther("feature");
        commit(other, "neu.txt", "aus dem Request\n");
        push(other, "feature:feature");
        push(other, "feature:refs/pull/1/head");
    }

    @After
    public void tearDown() {
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void aRequestFromTheSameRepoBecomesATrackingBranch() throws Exception {
        assertEquals(CheckoutResult.BRANCH, checkout(sameRepo("feature")));

        assertEquals("feature", branch());
        assertEquals("aus dem Request\n", read(work, "neu.txt"));
        try (Git git = Git.open(work)) {
            assertEquals("refs/remotes/origin/feature",
                    new BranchConfig(git.getRepository().getConfig(), "feature").getRemoteTrackingBranch());
        }
    }

    @Test
    public void anExistingBranchIsBroughtUpToDate() throws Exception {
        checkout(sameRepo("feature"));
        switchTo("main");
        commit(other, "mehr.txt", "noch ein Commit\n");
        push(other, "feature:feature");

        assertEquals(CheckoutResult.BRANCH, checkout(sameRepo("feature")));

        assertEquals("feature", branch());
        assertTrue(new File(work, "mehr.txt").isFile());
    }

    @Test
    public void aBranchWithOwnCommitsIsNotTouched() throws Exception {
        checkout(sameRepo("feature"));
        commit(work, "lokal.txt", "meins\n");
        commit(other, "mehr.txt", "vom Server\n");
        push(other, "feature:feature");
        final String mine = head();

        assertEquals(CheckoutResult.OWN_COMMITS, checkout(sameRepo("feature")));

        assertEquals(mine, head());
    }

    @Test
    public void aRequestFromAForkIsCheckedOutDetachedAndAddsNoRef() throws Exception {
        final String tip = tipOfOther();

        assertEquals(CheckoutResult.DETACHED, checkout(fork(1, tip)));

        assertEquals(tip, head());
        try (Git git = Git.open(work)) {
            assertFalse(git.getRepository().getFullBranch().startsWith("refs/"));
            assertTrue(git.getRepository().getRefDatabase().getRefsByPrefix("refs/remotes/origin/pr").isEmpty());
        }
    }

    @Test
    public void aRequestThatMovedOrIsGoneIsNotCheckedOut() throws Exception {
        assertEquals(GitFailureKind.REQUEST_OUTDATED,
                kindOf(fork(1, "1234567890123456789012345678901234567890")));
        assertEquals(GitFailureKind.REQUEST_OUTDATED, kindOf(fork(9, "")));
        assertEquals(GitFailureKind.REQUEST_OUTDATED, kindOf(sameRepo("weg")));
        assertEquals("main", branch());
    }

    @Test
    public void localChangesInTheWayStopItAndLeaveNoBranch() throws Exception {
        write(work, "neu.txt", "meine eigene Datei\n");

        assertEquals(GitFailureKind.DIRTY_TREE, kindOf(sameRepo("feature")));

        assertEquals("main", branch());
        assertEquals("meine eigene Datei\n", read(work, "neu.txt"));
        try (Git git = Git.open(work)) {
            assertEquals(null, git.getRepository().exactRef("refs/heads/feature"));
        }
    }

    @Test
    public void aForkCheckoutDoesNotMakeBackgroundCommitsCountAsSeen() throws Exception {
        commit(work, "lokal.txt", "meins\n");
        switchOtherTo("main");
        commit(other, "fern.txt", "nie gesehen\n");
        push(other, "main:main");
        engine.fetchInBackground(work, GitProgress.NONE);

        checkout(fork(1, ""));
        switchTo("main");

        assertEquals(GitFailureKind.REMOTE_CHANGED, assertThrows(GitFailureException.class,
                () -> engine.push(new PushRequest(work, false, true), GitProgress.NONE)).kind());
    }

    private CheckoutResult checkout(
            final RequestCheckout request
    ) throws GitFailureException {
        return engine.checkoutRequest(request, GitProgress.NONE);
    }

    private GitFailureKind kindOf(
            final RequestCheckout request
    ) {
        return assertThrows(GitFailureException.class, () -> checkout(request)).kind();
    }

    private RequestCheckout sameRepo(
            final String branch
    ) {
        return new RequestCheckout(work, false, branch, "refs/pull/1/head", "");
    }

    private RequestCheckout fork(
            final int number,
            final String sha
    ) {
        return new RequestCheckout(work, true, "feature", "refs/pull/" + number + "/head", sha);
    }

    private String branch() throws Exception {
        try (Git git = Git.open(work)) {
            return git.getRepository().getBranch();
        }
    }

    private String head() throws Exception {
        try (Git git = Git.open(work)) {
            return git.getRepository().resolve("HEAD").getName();
        }
    }

    private String tipOfOther() throws Exception {
        try (Git git = Git.open(other)) {
            return git.getRepository().resolve("refs/heads/feature").getName();
        }
    }

    private void switchTo(
            final String branch
    ) throws Exception {
        try (Git git = Git.open(work)) {
            git.checkout().setName("refs/heads/" + branch).call();
        }
    }

    private void switchOtherTo(
            final String branch
    ) throws Exception {
        try (Git git = Git.open(other)) {
            git.checkout().setName("refs/heads/" + branch).call();
        }
    }

    private void branchOfOther(
            final String branch
    ) throws Exception {
        try (Git git = Git.open(other)) {
            git.checkout().setCreateBranch(true).setName(branch).call();
        }
    }

    private static void push(
            final File from,
            final String spec
    ) throws Exception {
        try (Git git = Git.open(from)) {
            git.push().setRemote("origin").setRefSpecs(new RefSpec(spec)).call();
        }
    }

    private static void commit(
            final File directory,
            final String file,
            final String content
    ) throws Exception {
        write(directory, file, content);
        try (Git git = Git.open(directory)) {
            git.add().addFilepattern(file).call();
            git.commit().setMessage(file).setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
        }
    }

    private static void write(
            final File directory,
            final String file,
            final String content
    ) throws Exception {
        Files.write(new File(directory, file).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(
            final File directory,
            final String file
    ) throws Exception {
        return new String(Files.readAllBytes(new File(directory, file).toPath()), StandardCharsets.UTF_8);
    }
}
