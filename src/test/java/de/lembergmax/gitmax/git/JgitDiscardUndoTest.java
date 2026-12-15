package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.model.ChangedFile;
import de.lembergmax.gitmax.domain.model.DiscardOutcome;
import de.lembergmax.gitmax.domain.model.DiscardUndo;
import de.lembergmax.gitmax.domain.model.WorkingTree;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Prüft das Verwerfen mit Sicherung und „Rückgängig“: was gesichert wird, was zurückkommt und was dabei unberührt bleibt. */
public final class JgitDiscardUndoTest {

    private static final String ORIGINAL = "original\n";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private SystemReader originalReader;
    private TestRepo repo;
    private JgitEngine engine;
    private File work;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        repo = TestRepo.init(folder.newFolder("work"));
        work = repo.directory();
        repo.commit("datei.txt", ORIGINAL, "Erste Datei", TestRepo.ANNA);
        repo.commit("zwei.txt", ORIGINAL, "Zweite Datei", TestRepo.ANNA);
        engine = new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, IdentitySource.NONE);
    }

    @After
    public void tearDown() {
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void discardSavesModifiedNewAndStagedNewFilesAndUndoBringsThemBack() throws Exception {
        repo.write("datei.txt", "geändert\n");
        repo.write("neu.txt", "neu\n");
        repo.write("ordner/vorgemerkt.txt", "vorgemerkt\n");
        engine.stage(work, List.of("ordner/vorgemerkt.txt"));

        final DiscardOutcome outcome = engine.discard(work, List.of("datei.txt", "neu.txt", "ordner/vorgemerkt.txt"));

        assertEquals(new DiscardOutcome(3, 3, List.of()), outcome);
        assertTrue(engine.status(work).isClean());
        assertTrue(engine.canUndoDiscard(work));

        final DiscardUndo undo = engine.undoDiscard(work);

        assertEquals(new DiscardUndo(3, List.of()), undo);
        assertEquals("geändert\n", repo.read("datei.txt"));
        assertEquals("neu\n", repo.read("neu.txt"));
        assertEquals("vorgemerkt\n", repo.read("ordner/vorgemerkt.txt"));
        final WorkingTree tree = engine.status(work);
        assertEquals(List.of(new ChangedFile("datei.txt", ChangedFile.Kind.MODIFIED)), tree.unstaged());
        assertEquals(List.of(new ChangedFile("neu.txt", ChangedFile.Kind.UNTRACKED)), tree.untracked());
        assertEquals(List.of(new ChangedFile("ordner/vorgemerkt.txt", ChangedFile.Kind.ADDED)), tree.staged());
        assertFalse(engine.canUndoDiscard(work));
    }

    @Test
    public void undoDeletesAFileAgainThatTheDiscardHadBroughtBack() throws Exception {
        assertTrue(new File(work, "zwei.txt").delete());

        engine.discard(work, List.of("zwei.txt"));
        assertEquals(ORIGINAL, repo.read("zwei.txt"));

        final DiscardUndo undo = engine.undoDiscard(work);

        assertEquals(1, undo.restored());
        assertFalse(repo.exists("zwei.txt"));
        assertEquals(List.of(new ChangedFile("zwei.txt", ChangedFile.Kind.DELETED)), engine.status(work).unstaged());
    }

    @Test
    public void undoLeavesAFileAloneThatChangedAgainSinceTheDiscard() throws Exception {
        repo.write("datei.txt", "erste Fassung\n");
        repo.write("neu.txt", "erste Fassung\n");
        engine.discard(work, List.of("datei.txt", "neu.txt"));
        repo.write("datei.txt", "neuere Arbeit\n");
        repo.write("neu.txt", "neuere Arbeit\n");

        final DiscardUndo undo = engine.undoDiscard(work);

        assertEquals(new DiscardUndo(0, List.of("datei.txt", "neu.txt")), undo);
        assertEquals("neuere Arbeit\n", repo.read("datei.txt"));
        assertEquals("neuere Arbeit\n", repo.read("neu.txt"));
    }

    @Test
    public void discardDoesNotSaveFilesOverTheSizeLimitAndSaysSoBeforehand() throws Exception {
        final File big = new File(work, "gross.bin");
        try (var out = Files.newOutputStream(big.toPath())) {
            out.write(new byte[(int) (DiscardBackup.MAX_FILE_BYTES + 1)]);
        }
        repo.write("klein.txt", "klein\n");

        assertEquals(List.of("gross.bin"), engine.unsavedByDiscard(work, List.of("gross.bin", "klein.txt")));
        final DiscardOutcome outcome = engine.discard(work, List.of("gross.bin", "klein.txt"));

        assertEquals(new DiscardOutcome(2, 1, List.of("gross.bin")), outcome);
        assertFalse(big.exists());
        assertEquals(1, engine.undoDiscard(work).restored());
        assertEquals("klein\n", repo.read("klein.txt"));
        assertFalse(big.exists());
    }

    @Test
    public void undoGoesBackOneDiscardAtATime() throws Exception {
        repo.write("eins.txt", "eins\n");
        engine.discard(work, List.of("eins.txt"));
        repo.write("zwei-neu.txt", "zwei\n");
        engine.discard(work, List.of("zwei-neu.txt"));

        engine.undoDiscard(work);
        assertTrue(repo.exists("zwei-neu.txt"));
        assertFalse(repo.exists("eins.txt"));
        assertTrue(engine.canUndoDiscard(work));

        engine.undoDiscard(work);
        assertTrue(repo.exists("eins.txt"));
        assertFalse(engine.canUndoDiscard(work));
    }

    @Test
    public void onlyTheNewestBackupsAreKept() throws Exception {
        for (int index = 0; index < DiscardBackup.KEEP + 2; index++) {
            repo.write("neu-" + index + ".txt", "x\n");
            engine.discard(work, List.of("neu-" + index + ".txt"));
        }

        final List<String> lines = new ArrayList<>(Files.readAllLines(new File(work, ".git/GITMAX_DISCARDED").toPath()));

        assertEquals(DiscardBackup.KEEP, lines.size());
    }

    @Test
    public void theBackupLeavesNoRefBehindThatCouldShowUpInTheHistory() throws Exception {
        final List<String> before = refNames();
        repo.write("datei.txt", "geändert\n");

        engine.discard(work, List.of("datei.txt"));

        assertEquals(before, refNames());
    }

    @Test
    public void undoWithoutAnyBackupDoesNothing() throws Exception {
        assertFalse(engine.canUndoDiscard(work));
        assertEquals(new DiscardUndo(0, List.of()), engine.undoDiscard(work));
    }

    @Test
    public void discardingACleanFileNeedsNoBackup() throws Exception {
        final DiscardOutcome outcome = engine.discard(work, List.of("datei.txt"));

        assertEquals(new DiscardOutcome(1, 0, List.of()), outcome);
        assertFalse(engine.canUndoDiscard(work));
    }

    @Test
    public void undoKeepsAWorkingTreeFileThatTheUserCreatedInTheMeantimeInPlaceOfANewOne() throws Exception {
        repo.write("neu.txt", "alt\n");
        engine.discard(work, List.of("neu.txt"));
        repo.write("neu.txt", "inzwischen\n");

        final DiscardUndo undo = engine.undoDiscard(work);

        assertEquals(List.of("neu.txt"), undo.skipped());
        assertEquals("inzwischen\n", repo.read("neu.txt"));
    }

    private List<String> refNames() throws Exception {
        try (Git git = repo.open()) {
            final List<String> names = new ArrayList<>();
            for (final Ref ref : git.getRepository().getRefDatabase().getRefs()) {
                names.add(ref.getName());
            }
            return names;
        }
    }
}
