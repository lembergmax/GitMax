package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.model.CloneRequest;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.lib.TreeFormatter;
import org.eclipse.jgit.transport.Transport;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Prüft den Klon in Teilschritten gegen ein lokales Remote, das Filter und einzelne Objekte erlaubt, auch wenn die Verbindung
 * mitten im Klon abreißt und der Klon später fortgesetzt wird.
 */
public final class BatchedCloneTest {

    private static final PersonIdent IDENT = new PersonIdent("Test", "test@example.invalid");
    private static final int FILE_COUNT = 25;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private SystemReader originalReader;
    private File source;
    private CuttingProtocol protocol;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        source = folder.newFolder("source");
        protocol = new CuttingProtocol(source);
        Transport.register(protocol);
    }

    @After
    public void tearDown() {
        Transport.unregister(protocol);
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void aCloneCutOffByTheNetworkKeepsWhatItHasAndResumesWithoutStartingOver() throws Exception {
        seedSource(true);
        final File work = new File(folder.getRoot(), "work");
        // Verbindung 1 holt Commits und Verzeichnisse, Verbindung 2 das erste Paket; danach ist das Netz weg.
        protocol.failFromConnection(3, true);

        assertThrows(IOException.class, () -> runCut(work));

        assertTrue(PartialClone.isResumable(work));
        final Set<String> packsBefore = packNames(work);
        assertEquals("Commits und Verzeichnisse, dazu das erste Paket", 2, packsBefore.size());

        protocol.heal();
        try (Git git = runCut(work).orElseThrow()) {
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef("HEAD").call();

            assertEquals("main", git.getRepository().getBranch());
            for (int i = 0; i < FILE_COUNT; i++) {
                assertEquals("inhalt " + i, read(new File(work, "datei" + i + ".txt")));
            }
            assertTrue(git.status().call().isClean());
        }
        assertTrue("Was schon geladen war, wird weiterverwendet", packNames(work).containsAll(packsBefore));
    }

    @Test
    public void theEngineKeepsAStoppedStepwiseCloneAndResumesItOnTheNextClone() throws Exception {
        seedSource(true);
        final List<String> journal = new ArrayList<>();
        final JgitEngine engine = new JgitEngine(GitCredentials.NONE, file -> false, recording(journal), IdentitySource.NONE,
                ignored -> CuttingProtocol.URI);
        final RemoteUrl url = RemoteUrl.parse("http://gitlab.example.invalid/max/schule.git").orElseThrow();
        final File work = new File(folder.getRoot(), "work");
        final CloneRequest request = new CloneRequest(url, work, null, false, false);
        // Commits und Verzeichnisse kommen an, beim ersten Paket mit Dateiinhalten meldet der Server einen Fehler.
        protocol.failFromConnection(2, false);

        final GitFailureException failure = assertThrows(GitFailureException.class,
                () -> engine.cloneRepository(request, GitProgress.NONE));

        assertTrue(failure.getMessage(), failure.getMessage().startsWith("Stepwise clone stopped after 0 of "));
        assertTrue(PartialClone.isResumable(work));
        assertEquals(List.of("begin work", "pause work"), journal);

        protocol.heal();
        engine.cloneRepository(request, GitProgress.NONE);

        assertFalse(PartialClone.isPartial(work));
        assertEquals("inhalt 7", read(new File(work, "datei7.txt")));
        assertTrue(engine.status(work).isClean());
        assertEquals(List.of("begin work", "pause work", "begin work", "end work"), journal);
    }

    @Test
    public void aCloneWhoseCheckoutCannotWorkIsRemovedInsteadOfOfferingAResumeThatWouldFailAgain() throws Exception {
        seedSource(true);
        commitTreeWithForbiddenPath();
        final List<String> journal = new ArrayList<>();
        final JgitEngine engine = new JgitEngine(GitCredentials.NONE, file -> false, recording(journal), IdentitySource.NONE,
                ignored -> CuttingProtocol.URI);
        final RemoteUrl url = RemoteUrl.parse("http://gitlab.example.invalid/max/schule.git").orElseThrow();
        final File work = new File(folder.getRoot(), "work");

        assertThrows(GitFailureException.class,
                () -> engine.cloneRepository(new CloneRequest(url, work, null, false, false), GitProgress.NONE));

        assertFalse(work.exists());
        assertEquals(List.of("begin work", "end work"), journal);
    }

    @Test
    public void aStepwiseCloneThatStoppedBeforeAnythingArrivedIsRemoved() throws Exception {
        seedSource(true);
        final JgitEngine engine = new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, IdentitySource.NONE,
                ignored -> CuttingProtocol.URI);
        final RemoteUrl url = RemoteUrl.parse("http://gitlab.example.invalid/max/schule.git").orElseThrow();
        final File work = new File(folder.getRoot(), "work");
        protocol.failFromConnection(1, false);

        assertThrows(GitFailureException.class,
                () -> engine.cloneRepository(new CloneRequest(url, work, null, false, false), GitProgress.NONE));

        assertFalse(work.exists());
    }

    @Test
    public void cloneInSeveralStepsGivesTheSameRepoAsOneStep() throws Exception {
        seedSource(true);
        final File work = new File(folder.getRoot(), "work");

        try (Git git = run(work, null, false, 4).orElseThrow()) {
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef("HEAD").call();

            assertEquals("main", git.getRepository().getBranch());
            for (int i = 0; i < FILE_COUNT; i++) {
                assertEquals("inhalt " + i, read(new File(work, "datei" + i + ".txt")));
            }
            assertTrue("Mehrere Pakete: ein Paket je Schritt", packCount(work) > 1);
            assertTrue(git.status().call().isClean());
            assertEquals("origin", git.getRepository().getConfig().getString("branch", "main", "remote"));
            assertEquals("refs/heads/main", git.getRepository().getConfig().getString("branch", "main", "merge"));
            assertTrue(git.getRepository().getObjectDatabase().has(git.getRepository().resolve("origin/main")));
        }
    }

    @Test
    public void aServerWithoutFilterSupportMakesTheCallerFallBack() throws Exception {
        seedSource(false);
        final File work = new File(folder.getRoot(), "work");

        final Optional<Git> result = run(work, null, false, 4);

        assertFalse(result.isPresent());
    }

    @Test
    public void aShallowCloneKeepsOnlyTheLatestCommit() throws Exception {
        seedSource(true);
        final File work = new File(folder.getRoot(), "work");

        try (Git git = run(work, null, true, 4).orElseThrow()) {
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef("HEAD").call();

            int commits = 0;
            for (final var ignored : git.log().call()) {
                commits++;
            }
            assertEquals(1, commits);
            assertEquals("inhalt 3", read(new File(work, "datei3.txt")));
        }
    }

    @Test
    public void aNamedBranchIsCheckedOut() throws Exception {
        seedSource(true);
        try (Git git = Git.open(source)) {
            git.checkout().setCreateBranch(true).setName("zweig").call();
            write(new File(source, "zweig.txt"), "nur im zweig");
            git.add().addFilepattern(".").call();
            git.commit().setMessage("zweig").setAuthor(IDENT).setCommitter(IDENT).call();
            git.checkout().setName("main").call();
        }
        final File work = new File(folder.getRoot(), "work");

        try (Git git = run(work, "zweig", false, 4).orElseThrow()) {
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef("HEAD").call();

            assertEquals("zweig", git.getRepository().getBranch());
            assertEquals("nur im zweig", read(new File(work, "zweig.txt")));
        }
    }

    private Optional<Git> run(
            final File work,
            final String branch,
            final boolean shallow,
            final int firstBatch
    ) throws Exception {
        return new BatchedClone(source.toURI().toString(), work, branch, shallow, null, null, 30,
                new ProgressAdapter(GitProgress.NONE), firstBatch, 1L, 50L).run();
    }

    private Optional<Git> runCut(
            final File work
    ) throws Exception {
        return new BatchedClone(CuttingProtocol.URI, work, null, false, null, null, 30,
                new ProgressAdapter(GitProgress.NONE), 4, 1L, 50L).run();
    }

    private static CloneJournal recording(
            final List<String> log
    ) {
        return new CloneJournal() {
            @Override
            public void begin(final CloneRequest request) {
                log.add("begin " + request.target().getName());
            }

            @Override
            public void end(final File target) {
                log.add("end " + target.getName());
            }

            @Override
            public void pause(final File target) {
                log.add("pause " + target.getName());
            }
        };
    }

    /** Ein Commit, dessen Baum einen Ordner {@code .git} enthält: Laden geht, Auschecken verweigert JGit jedes Mal. */
    private void commitTreeWithForbiddenPath() throws Exception {
        try (Git git = Git.open(source); ObjectInserter inserter = git.getRepository().newObjectInserter()) {
            final ObjectId blob = inserter.insert(Constants.OBJ_BLOB, "x".getBytes(StandardCharsets.UTF_8));
            final TreeFormatter inner = new TreeFormatter();
            inner.append("config", FileMode.REGULAR_FILE, blob);
            final ObjectId innerTree = inserter.insert(inner);
            final TreeFormatter root = new TreeFormatter();
            root.append(".git", FileMode.TREE, innerTree);
            root.append("datei.txt", FileMode.REGULAR_FILE, blob);
            final ObjectId rootTree = inserter.insert(root);
            final CommitBuilder commit = new CommitBuilder();
            commit.setTreeId(rootTree);
            commit.setParentId(git.getRepository().resolve("HEAD"));
            commit.setAuthor(IDENT);
            commit.setCommitter(IDENT);
            commit.setMessage("verbotener Pfad");
            final ObjectId commitId = inserter.insert(commit);
            inserter.flush();
            final RefUpdate update = git.getRepository().updateRef("refs/heads/main");
            update.setNewObjectId(commitId);
            update.forceUpdate();
        }
    }

    private static Set<String> packNames(
            final File work
    ) {
        final String[] packs = new File(work, ".git/objects/pack").list((dir, name) -> name.endsWith(".pack"));
        return packs == null ? Set.of() : new HashSet<>(Arrays.asList(packs));
    }

    private void seedSource(
            final boolean allowFilter
    ) throws Exception {
        try (Git git = Git.init().setInitialBranch("main").setDirectory(source).call()) {
            final StoredConfig config = git.getRepository().getConfig();
            config.setBoolean("uploadpack", null, "allowfilter", allowFilter);
            config.setBoolean("uploadpack", null, "allowanysha1inwant", allowFilter);
            config.save();
            write(new File(source, "start.txt"), "erster stand");
            git.add().addFilepattern(".").call();
            git.commit().setMessage("eins").setAuthor(IDENT).setCommitter(IDENT).call();
            for (int i = 0; i < FILE_COUNT; i++) {
                write(new File(source, "datei" + i + ".txt"), "inhalt " + i);
            }
            git.add().addFilepattern(".").call();
            git.commit().setMessage("zwei").setAuthor(IDENT).setCommitter(IDENT).call();
        }
    }

    private static int packCount(
            final File work
    ) {
        final String[] packs = new File(work, ".git/objects/pack").list((dir, name) -> name.endsWith(".pack"));
        return packs == null ? 0 : packs.length;
    }

    private static void write(
            final File file,
            final String content
    ) throws Exception {
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(
            final File file
    ) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
