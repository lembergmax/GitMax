package de.lembergmax.gitmax.git;

import static de.lembergmax.gitmax.git.SignatureChecks.assertUnsigned;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.CommitRequest;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.RunningOperation;
import de.lembergmax.gitmax.domain.model.SignatureKind;
import de.lembergmax.gitmax.domain.model.SshKeyInfo;
import de.lembergmax.gitmax.domain.model.SshKeyType;
import de.lembergmax.gitmax.domain.model.UpdateOutcome;
import de.lembergmax.gitmax.domain.model.UpdateRequest;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

/**
 * Signierte Commits auf allen Wegen, auf denen die App Commits anlegt, dazu was bei fehlendem Schlüssel oder einem Fehler
 * mitten in einem Vorgang passiert. Die Einstellungen im Repo prüft {@link JgitSigningConfigTest}.
 */
public final class JgitSignedCommitsTest {

    private static final CommitIdentity MAX = new CommitIdentity("Max", "max@example.invalid");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private SystemReader originalReader;
    private SigningSetup signing;
    private JgitEngine engine;
    private JgitAdvanced advanced;
    private TestRepo repo;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        signing = new SigningSetup();
        final IdentitySource identity = directory -> Optional.of(MAX);
        engine = new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, identity);
        advanced = new JgitAdvanced(identity);
        repo = TestRepo.init(folder.newFolder("repo"));
        repo.commit("datei.txt", "eins\nzwei\ndrei\n", "Erste Datei", TestRepo.ANNA);
    }

    @After
    public void tearDown() {
        signing.close();
        SystemReader.setInstance(originalReader);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Commit und Amend                                                                           */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void withSigningOffCommitsStayUnsigned() throws Exception {
        commitFile(repo.directory(), "neu.txt", "neu\n", "Neu");

        assertUnsigned(repo.directory(), "HEAD");
        assertEquals(0, signing.commitSignatures());
    }

    @Test
    public void commitAndAmendAreSignedWithEd25519() throws Exception {
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);

        commitFile(repo.directory(), "neu.txt", "neu\n", "Neu");
        assertSigned(repo.directory(), "HEAD", key);

        repo.write("neu.txt", "anders\n");
        engine.stage(repo.directory(), List.of("neu.txt"));
        engine.commit(new CommitRequest(repo.directory(), "Neu, geändert", MAX, true));

        assertEquals("Neu, geändert", head(repo.directory()).getFullMessage());
        assertSigned(repo.directory(), "HEAD", key);
    }

    @Test
    public void commitsAreSignedWithRsa() throws Exception {
        final SshKeyInfo key = signing.turnOn(SshKeyType.RSA);

        commitFile(repo.directory(), "neu.txt", "neu\n", "Neu mit Umlaut: ü");

        assertSigned(repo.directory(), "HEAD", key);
    }

    @Test
    public void theFirstCommitOfANewRepoIsSigned() throws Exception {
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);
        final File created = new File(folder.getRoot(), "neues-repo");

        engine.initRepository(created, "main", null);
        commitFile(created, "README.md", "# neu\n", "Initial commit");

        assertSigned(created, "HEAD", key);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Aktualisieren                                                                              */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void theMergeCommitOfAnUpdateIsSigned() throws Exception {
        final File work = divergedClone();
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);

        assertEquals(UpdateOutcome.MERGED, engine.update(update(work, UpdateRequest.Strategy.MERGE, false), GitProgress.NONE));

        assertEquals(2, head(work).getParentCount());
        assertSigned(work, "HEAD", key);
    }

    @Test
    public void theRebasedCommitsOfAnUpdateAreSigned() throws Exception {
        final File work = divergedClone();
        commitFile(work, "zweite.txt", "zweite\n", "Zweite");
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);

        assertEquals(UpdateOutcome.REBASED, engine.update(update(work, UpdateRequest.Strategy.REBASE, false), GitProgress.NONE));

        assertSigned(work, "HEAD", key);
        assertSigned(work, "HEAD~1", key);
    }

    @Test
    public void aFastForwardNeedsNoKey() throws Exception {
        final File work = behindClone();
        signing.turnOn(SshKeyType.ED25519);
        signing.removeChosenKey();

        assertEquals(UpdateOutcome.FAST_FORWARDED,
                engine.update(update(work, UpdateRequest.Strategy.MERGE, false), GitProgress.NONE));
    }

    @Test
    public void withoutTheKeyAnUpdateFailsBeforeAnythingChanges() throws Exception {
        final File work = divergedClone();
        signing.turnOn(SshKeyType.ED25519);
        signing.removeChosenKey();
        write(work, "lokal.txt", "ungespeichert\n");
        final String before = head(work).name();

        for (final UpdateRequest.Strategy strategy : List.of(UpdateRequest.Strategy.MERGE, UpdateRequest.Strategy.REBASE)) {
            assertSigningFailure(() -> engine.update(update(work, strategy, true), GitProgress.NONE));

            assertEquals(before, head(work).name());
            assertEquals(RunningOperation.NONE, advanced.runningOperation(work));
            assertTrue(advanced.stashes(work).isEmpty());
            assertEquals("ungespeichert\n", read(work, "lokal.txt"));
        }
    }

    @Test
    public void theAutomaticStashStaysUnsignedAndComesBack() throws Exception {
        final File work = divergedClone();
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);
        write(work, "lokal.txt", "ungespeichert\n");
        engine.stage(work, List.of("lokal.txt"));

        assertEquals(UpdateOutcome.MERGED, engine.update(update(work, UpdateRequest.Strategy.MERGE, true), GitProgress.NONE));

        assertEquals("nur der Merge-Commit", 1, signing.commitSignatures());
        assertSigned(work, "HEAD", key);
        assertEquals("ungespeichert\n", read(work, "lokal.txt"));
    }

    @Test
    public void aStashIsNotSigned() throws Exception {
        signing.turnOn(SshKeyType.ED25519);
        repo.write("datei.txt", "lokal\n");

        advanced.stash(repo.directory(), "beiseite", false);

        assertUnsigned(repo.directory(), "refs/stash");
        assertEquals(0, signing.commitSignatures());
    }

    @Test
    public void aSigningErrorDuringAnUpdateMergeLeavesTheRepoAsItWas() throws Exception {
        final File work = divergedClone();
        signing.turnOn(SshKeyType.ED25519);
        signing.failAfter(0);
        final String before = head(work).name();

        assertSigningFailure(() -> engine.update(update(work, UpdateRequest.Strategy.MERGE, false), GitProgress.NONE));

        assertUntouched(work, before);
    }

    @Test
    public void aSigningErrorInTheMiddleOfAnUpdateRebaseTakesItBack() throws Exception {
        final File work = divergedClone();
        commitFile(work, "zweite.txt", "zweite\n", "Zweite");
        signing.turnOn(SshKeyType.ED25519);
        signing.failAfter(1);
        final String before = head(work).name();

        assertSigningFailure(() -> engine.update(update(work, UpdateRequest.Strategy.REBASE, false), GitProgress.NONE));

        assertUntouched(work, before);
        assertEquals("main", branch(work));
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Branches, Cherry-pick, Revert                                                              */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void mergingABranchSigns() throws Exception {
        divergeBranch("feature");
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);

        advanced.merge(repo.directory(), "feature");

        assertEquals(2, head(repo.directory()).getParentCount());
        assertSigned(repo.directory(), "HEAD", key);
    }

    @Test
    public void rebasingABranchSigns() throws Exception {
        divergeBranch("feature");
        repo.checkout("feature");
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);

        advanced.rebase(repo.directory(), "main");

        assertSigned(repo.directory(), "HEAD", key);
    }

    @Test
    public void cherryPickAndRevertSign() throws Exception {
        divergeBranch("feature");
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);

        advanced.cherryPick(repo.directory(), resolve(repo.directory(), "feature").name());
        assertSigned(repo.directory(), "HEAD", key);

        advanced.revert(repo.directory(), head(repo.directory()).name());
        assertSigned(repo.directory(), "HEAD", key);
    }

    @Test
    public void withoutTheKeyNothingCreatesACommit() throws Exception {
        divergeBranch("feature");
        signing.turnOn(SshKeyType.ED25519);
        signing.removeChosenKey();
        final String before = head(repo.directory()).name();
        final String feature = resolve(repo.directory(), "feature").name();

        assertSigningFailure(() -> advanced.merge(repo.directory(), "feature"));
        assertSigningFailure(() -> advanced.rebase(repo.directory(), "feature"));
        assertSigningFailure(() -> advanced.cherryPick(repo.directory(), feature));
        assertSigningFailure(() -> advanced.revert(repo.directory(), before));
        assertUntouched(repo.directory(), before);

        assertSigningFailure(() -> commitFile(repo.directory(), "neu.txt", "neu\n", "Neu"));
        assertEquals(before, head(repo.directory()).name());
    }

    @Test
    public void noChosenKeyFailsInsteadOfCommittingUnsigned() throws Exception {
        signing.settings.setSignCommits(true);
        final String before = head(repo.directory()).name();

        assertSigningFailure(() -> commitFile(repo.directory(), "neu.txt", "neu\n", "Neu"));

        assertEquals(before, head(repo.directory()).name());
    }

    @Test
    public void aSigningErrorAtTheCommitLeavesTheRepoAsItWas() throws Exception {
        divergeBranch("feature");
        signing.turnOn(SshKeyType.ED25519);
        signing.failAfter(0);
        final String before = head(repo.directory()).name();
        final String feature = resolve(repo.directory(), "feature").name();

        assertSigningFailure(() -> advanced.merge(repo.directory(), "feature"));
        assertUntouched(repo.directory(), before);
        assertSigningFailure(() -> advanced.rebase(repo.directory(), "feature"));
        assertUntouched(repo.directory(), before);
        assertSigningFailure(() -> advanced.cherryPick(repo.directory(), feature));
        assertUntouched(repo.directory(), before);
        assertSigningFailure(() -> advanced.revert(repo.directory(), before));
        assertUntouched(repo.directory(), before);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Fortsetzen nach einem Konflikt                                                             */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void continuingAMergeSigns() throws Exception {
        divergeOnDatei();
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);
        assertThrows(GitFailureException.class, () -> advanced.merge(repo.directory(), "feature"));
        resolveConflict("zusammen\n");

        advanced.continueOperation(repo.directory(), MAX);

        assertEquals(2, head(repo.directory()).getParentCount());
        assertSigned(repo.directory(), "HEAD", key);
    }

    @Test
    public void continuingACherryPickAndARevertSigns() throws Exception {
        divergeOnDatei();
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);
        final String feature = resolve(repo.directory(), "feature").name();
        assertThrows(GitFailureException.class, () -> advanced.cherryPick(repo.directory(), feature));
        resolveConflict("zusammen\n");
        advanced.continueOperation(repo.directory(), MAX);
        assertSigned(repo.directory(), "HEAD", key);

        final String older = resolve(repo.directory(), "HEAD~1").name();
        assertThrows(GitFailureException.class, () -> advanced.revert(repo.directory(), older));
        resolveConflict("zurück\n");
        advanced.continueOperation(repo.directory(), MAX);
        assertSigned(repo.directory(), "HEAD", key);
    }

    @Test
    public void continuingARebaseSignsEveryCommit() throws Exception {
        twoCommitsThatRebaseWithAConflictFirst();
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);
        assertThrows(GitFailureException.class, () -> advanced.rebase(repo.directory(), "main"));
        resolveConflict("zusammen\n");

        advanced.continueOperation(repo.directory(), MAX);

        assertEquals(RunningOperation.NONE, advanced.runningOperation(repo.directory()));
        assertSigned(repo.directory(), "HEAD", key);
        assertSigned(repo.directory(), "HEAD~1", key);
    }

    @Test
    public void skippingARebaseStepSignsTheRest() throws Exception {
        twoCommitsThatRebaseWithAConflictFirst();
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);
        assertThrows(GitFailureException.class, () -> advanced.rebase(repo.directory(), "main"));

        advanced.skipRebase(repo.directory());

        assertEquals(RunningOperation.NONE, advanced.runningOperation(repo.directory()));
        assertEquals("Zweite", head(repo.directory()).getFullMessage());
        assertSigned(repo.directory(), "HEAD", key);
    }

    @Test
    public void skippingTheLastStepNeedsNoKey() throws Exception {
        divergeOnDatei();
        repo.checkout("feature");
        signing.turnOn(SshKeyType.ED25519);
        assertThrows(GitFailureException.class, () -> advanced.rebase(repo.directory(), "main"));
        signing.removeChosenKey();

        advanced.skipRebase(repo.directory());

        assertEquals(RunningOperation.NONE, advanced.runningOperation(repo.directory()));
    }

    @Test
    public void withoutTheKeyARunningRebaseStaysAsItIsAndContinuesWithANewKey() throws Exception {
        twoCommitsThatRebaseWithAConflictFirst();
        signing.turnOn(SshKeyType.ED25519);
        assertThrows(GitFailureException.class, () -> advanced.rebase(repo.directory(), "main"));
        resolveConflict("zusammen\n");
        final String stopped = head(repo.directory()).name();
        signing.removeChosenKey();

        assertSigningFailure(() -> advanced.continueOperation(repo.directory(), MAX));
        assertSigningFailure(() -> advanced.skipRebase(repo.directory()));

        assertEquals(stopped, head(repo.directory()).name());
        assertEquals(RunningOperation.REBASE, advanced.runningOperation(repo.directory()));
        final SshKeyInfo replacement = signing.turnOn(SshKeyType.ED25519);
        advanced.continueOperation(repo.directory(), MAX);
        assertEquals(RunningOperation.NONE, advanced.runningOperation(repo.directory()));
        assertSigned(repo.directory(), "HEAD", replacement);
        assertSigned(repo.directory(), "HEAD~1", replacement);
    }

    @Test
    public void aSigningErrorOnTheResolvedCommitKeepsTheRebaseContinuable() throws Exception {
        twoCommitsThatRebaseWithAConflictFirst();
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);
        assertThrows(GitFailureException.class, () -> advanced.rebase(repo.directory(), "main"));
        resolveConflict("zusammen\n");
        signing.failAfter(0);

        assertSigningFailure(() -> advanced.continueOperation(repo.directory(), MAX));

        assertEquals(RunningOperation.REBASE, advanced.runningOperation(repo.directory()));
        signing.stopFailing();
        advanced.continueOperation(repo.directory(), MAX);
        assertEquals("Zweite", head(repo.directory()).getFullMessage());
        assertEquals("Feature ändert", resolve(repo.directory(), "HEAD~1").getFullMessage());
        assertSigned(repo.directory(), "HEAD", key);
        assertSigned(repo.directory(), "HEAD~1", key);
    }

    @Test
    public void aSigningErrorOnALaterCommitAbortsTheRebaseSoThatNothingIsLost() throws Exception {
        twoCommitsThatRebaseWithAConflictFirst();
        final String before = head(repo.directory()).name();
        signing.turnOn(SshKeyType.ED25519);
        assertThrows(GitFailureException.class, () -> advanced.rebase(repo.directory(), "main"));
        resolveConflict("zusammen\n");
        signing.failAfter(1);

        assertSigningFailure(() -> advanced.continueOperation(repo.directory(), MAX));

        assertUntouched(repo.directory(), before);
        assertEquals("feature", branch(repo.directory()));
    }

    @Test
    public void aSigningErrorWhileSkippingAbortsTheRebase() throws Exception {
        twoCommitsThatRebaseWithAConflictFirst();
        final String before = head(repo.directory()).name();
        signing.turnOn(SshKeyType.ED25519);
        assertThrows(GitFailureException.class, () -> advanced.rebase(repo.directory(), "main"));
        signing.failAfter(0);

        assertSigningFailure(() -> advanced.skipRebase(repo.directory()));

        assertUntouched(repo.directory(), before);
        assertEquals("feature", branch(repo.directory()));
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Verlauf                                                                                    */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void theCommitDetailTellsWhetherACommitIsSigned() throws Exception {
        assertEquals(SignatureKind.NONE, signatureOfHead());

        signing.turnOn(SshKeyType.ED25519);
        commitFile(repo.directory(), "neu.txt", "neu\n", "Neu");

        assertEquals(SignatureKind.SSH, signatureOfHead());
    }

    @Test
    public void tagsStayUnsigned() throws Exception {
        signing.turnOn(SshKeyType.ED25519);

        advanced.createTag(repo.directory(), "v1", null, "Version 1", MAX);

        try (Git git = repo.open(); RevWalk walk = new RevWalk(git.getRepository())) {
            assertNull(walk.parseTag(git.getRepository().resolve("refs/tags/v1")).getRawGpgSignature());
        }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Hilfen                                                                                     */
    /* ------------------------------------------------------------------------------------------ */

    private interface Action {

        void run() throws Exception;
    }

    private static void assertSigningFailure(
            final Action action
    ) {
        final GitFailureException failure = assertThrows(GitFailureException.class, action::run);
        assertEquals(failure.getMessage(), GitFailureKind.SIGNING_FAILED, failure.kind());
    }

    private static void assertSigned(
            final File directory,
            final String revision,
            final SshKeyInfo key
    ) throws Exception {
        SignatureChecks.assertSigned(directory, revision, key, MAX.email());
    }

    private void assertUntouched(
            final File directory,
            final String before
    ) throws Exception {
        assertEquals(before, head(directory).name());
        assertEquals(RunningOperation.NONE, advanced.runningOperation(directory));
        assertTrue(engine.status(directory).isClean());
    }

    private SignatureKind signatureOfHead() throws Exception {
        return advanced.commit(repo.directory(), head(repo.directory()).name()).signature();
    }

    private void commitFile(
            final File directory,
            final String path,
            final String content,
            final String message
    ) throws Exception {
        write(directory, path, content);
        engine.stage(directory, List.of(path));
        engine.commit(new CommitRequest(directory, message, MAX, false));
    }

    /** {@code branch} und {@code main} haben je einen eigenen Commit; {@code main} ist ausgecheckt. */
    private void divergeBranch(
            final String branch
    ) throws Exception {
        repo.createBranch(branch);
        repo.commit(branch + ".txt", "feature\n", "Feature " + branch, TestRepo.BERND);
        repo.checkout("main");
        repo.commit("main-" + branch + ".txt", "main\n", "Main " + branch, TestRepo.ANNA);
    }

    /** Beide Zweige ändern dieselbe Zeile; {@code main} ist ausgecheckt. */
    private void divergeOnDatei() throws Exception {
        repo.createBranch("feature");
        repo.commit("datei.txt", "feature\n", "Feature ändert", TestRepo.BERND);
        repo.checkout("main");
        repo.commit("datei.txt", "main\n", "Main ändert", TestRepo.ANNA);
    }

    /** Auf {@code feature}: erst ein Commit, der beim Aufsetzen auf {@code main} kollidiert, dann ein zweiter. */
    private void twoCommitsThatRebaseWithAConflictFirst() throws Exception {
        divergeOnDatei();
        repo.checkout("feature");
        repo.commit("zweite.txt", "zweite\n", "Zweite", TestRepo.BERND);
    }

    private void resolveConflict(
            final String content
    ) throws Exception {
        repo.write("datei.txt", content);
        advanced.markResolved(repo.directory(), "datei.txt");
    }

    /** Ein Klon, der nur hinter seinem Remote liegt. */
    private File behindClone() throws Exception {
        final File remote = new File(folder.getRoot(), "remote.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call().close();
        try (Git git = repo.open()) {
            git.push().setRemote(remote.getAbsolutePath()).add("main").call();
        }
        final File work = new File(folder.getRoot(), "work");
        Git.cloneRepository().setURI(remote.getAbsolutePath()).setDirectory(work).call().close();
        repo.commit("vom-pc.txt", "pc\n", "Vom PC", TestRepo.BERND);
        try (Git git = repo.open()) {
            git.push().setRemote(remote.getAbsolutePath()).add("main").call();
        }
        return work;
    }

    /** Ein Klon mit einem eigenen Commit, während das Remote einen anderen bekommen hat. Vor dem Einschalten aufrufen. */
    private File divergedClone() throws Exception {
        final File work = behindClone();
        commitFile(work, "lokal-commit.txt", "lokal\n", "Lokal");
        return work;
    }

    private static UpdateRequest update(
            final File work,
            final UpdateRequest.Strategy strategy,
            final boolean autoStash
    ) {
        return new UpdateRequest(work, strategy, UpdateRequest.ConflictPolicy.LEAVE, autoStash);
    }

    private static RevCommit head(
            final File directory
    ) throws IOException {
        return resolve(directory, "HEAD");
    }

    private static RevCommit resolve(
            final File directory,
            final String revision
    ) throws IOException {
        try (Git git = Git.open(directory); RevWalk walk = new RevWalk(git.getRepository())) {
            return walk.parseCommit(git.getRepository().resolve(revision));
        }
    }

    private static String branch(
            final File directory
    ) throws IOException {
        try (Git git = Git.open(directory)) {
            return git.getRepository().getBranch();
        }
    }

    private static void write(
            final File directory,
            final String path,
            final String content
    ) throws IOException {
        Files.write(new File(directory, path).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(
            final File directory,
            final String path
    ) throws IOException {
        return new String(Files.readAllBytes(new File(directory, path).toPath()), StandardCharsets.UTF_8);
    }
}
