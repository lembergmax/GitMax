package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.DiffLine;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.LineStaging;
import de.lembergmax.gitmax.domain.model.PatchHunk;
import de.lembergmax.gitmax.domain.model.PatchLine;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEditor;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.treewalk.TreeWalk;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/** Zeilenweises Vormerken gegen lokale Repos: Jeder Fall vergleicht den vorgemerkten Blob Byte für Byte. */
public final class JgitPartialStagingTest {

    private static final GitAdvanced.DiffBase WORKTREE = GitAdvanced.DiffBase.WORKTREE_VS_INDEX;
    private static final GitAdvanced.DiffBase STAGED = GitAdvanced.DiffBase.INDEX_VS_HEAD;
    private static final PersonIdent AUTHOR = new PersonIdent("Anna", "anna@example.invalid");
    private static final String FILE = "datei.txt";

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
    }

    @After
    public void tearDown() {
        SystemReader.setInstance(originalReader);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Abschnitte und Zeilen                                                                      */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void stagesOneOfTwoHunks() throws Exception {
        commit(FILE, numbered(30));
        final String changed = numbered(30).replace("Zeile 2\n", "Zwei\n").replace("Zeile 25\n", "Fünfundzwanzig\n");
        write(FILE, changed);
        final LineStaging.Lines lines = lines(FILE, WORKTREE);
        assertEquals(2, lines.hunks().size());
        assertEquals("@@ -1,5 +1,5 @@", lines.hunks().get(0).header());

        stage(FILE, WORKTREE, lines, lines.hunks().get(1).changes());

        assertStaged(FILE, numbered(30).replace("Zeile 25\n", "Fünfundzwanzig\n"));
        assertWorktree(FILE, changed);
        assertStatus(FILE, true, true);
        assertEquals(1, lines(FILE, WORKTREE).hunks().size());
        assertEquals(1, lines(FILE, STAGED).hunks().size());
    }

    @Test
    public void aCommitAfterPartialStagingHoldsExactlyTheStagedBytes() throws Exception {
        commit("ordner/andere.txt", "x\n");
        commit("ordner/datei.txt", "a\nb\nc\n");
        write("ordner/datei.txt", "A\nb\nC\n");

        stageLines("ordner/datei.txt", "-a", "+A");
        try (Git git = Git.open(repo)) {
            git.commit().setMessage("Teil").setAuthor(AUTHOR).setCommitter(AUTHOR).call();
        }

        assertEquals("A\nb\nc\n", text(headBytes("ordner/datei.txt")));
        assertEquals("x\n", text(headBytes("ordner/andere.txt")));
        assertStatus("ordner/datei.txt", false, true);
    }

    @Test
    public void theNewLineTakesThePlaceOfTheRemovedOne() throws Exception {
        commit(FILE, "a\nb\nc\n");
        write(FILE, "A\nB\nC\n");

        stageLines(FILE, "-a", "+A");
        assertStaged(FILE, "A\nb\nc\n");
        stageLines(FILE, "-c", "+C");
        assertStaged(FILE, "A\nb\nC\n");
        stageLines(FILE, "-b", "+B");
        assertStaged(FILE, "A\nB\nC\n");
        assertStatus(FILE, true, false);
    }

    @Test
    public void onlyRemovalsOrOnlyAdditionsCanBeStaged() throws Exception {
        commit(FILE, "a\nb\nc\nd\n");
        write(FILE, "a\nneu\nd\n");

        stageLines(FILE, "-c");
        assertStaged(FILE, "a\nb\nd\n");
        stageLines(FILE, "+neu");
        assertStaged(FILE, "a\nb\nneu\nd\n");
        stageLines(FILE, "-b");
        assertStaged(FILE, "a\nneu\nd\n");
        assertStatus(FILE, true, false);
    }

    @Test
    public void addedLinesWithoutARemovalFollowTheOldLines() throws Exception {
        commit(FILE, "a\nb\n");
        write(FILE, "A\nB\n");

        stageLines(FILE, "+A", "+B");

        assertStaged(FILE, "a\nb\nA\nB\n");
    }

    @Test
    public void changesAtTheStartAndTheEndOfTheFile() throws Exception {
        commit(FILE, "a\nb\nc\n");
        write(FILE, "anfang\na\nb\nc\nende\n");

        stageLines(FILE, "+ende");
        assertStaged(FILE, "a\nb\nc\nende\n");
        stageLines(FILE, "+anfang");
        assertStaged(FILE, "anfang\na\nb\nc\nende\n");
    }

    @Test
    public void stagingEverythingIsLikeNormalStaging() throws Exception {
        commit(FILE, "a\nb\nc\n");
        write(FILE, "a\nB\nc\nd\n");
        final byte[] expected = afterNormalAdd(FILE);
        final LineStaging.Lines lines = lines(FILE, WORKTREE);

        stage(FILE, WORKTREE, lines, all(lines));

        assertArrayEquals(expected, indexBytes(FILE));
        assertStatus(FILE, true, false);
        assertTrue(lines(FILE, WORKTREE).hunks().isEmpty());
    }

    @Test
    public void aPartiallyStagedFileNeverLooksCleanEvenWithEqualSize() throws Exception {
        commit(FILE, "a\nb\n");
        write(FILE, "A\nB\n");

        stageLines(FILE, "-a", "+A");

        // Gleiche Länge wie die Arbeitsdatei: Passende Angaben im Index ließen sie unverändert aussehen.
        assertStatus(FILE, true, true);
        try (Git git = Git.open(repo)) {
            assertEquals(0, git.getRepository().readDirCache().getEntry(FILE).getLength());
        }
    }

    @Test
    public void pathsInFoldersWithSpacesAndUmlauts() throws Exception {
        commit("Übungs Ordner/ß datei.txt", "a\nb\n");
        commit("Übungs Ordner/ß datei.txt.bak", "a\nb\n");
        write("Übungs Ordner/ß datei.txt", "a\nc\n");
        write("Übungs Ordner/ß datei.txt.bak", "a\nd\n");

        stageLines("Übungs Ordner/ß datei.txt", "-b", "+c");

        assertStaged("Übungs Ordner/ß datei.txt", "a\nc\n");
        assertStaged("Übungs Ordner/ß datei.txt.bak", "a\nb\n");
    }

    @Test
    public void theFileModeOfTheIndexStays() throws Exception {
        commit(FILE, "a\nb\n");
        setIndexMode(FILE, FileMode.EXECUTABLE_FILE);
        write(FILE, "a\nb\nc\n");

        stageLines(FILE, "+c");

        try (Git git = Git.open(repo)) {
            assertEquals(FileMode.EXECUTABLE_FILE, git.getRepository().readDirCache().getEntry(FILE).getFileMode());
        }
        assertStaged(FILE, "a\nb\nc\n");
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Zeilenenden, BOM, Attribute                                                                */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void crlfWithoutConversionStaysCrlf() throws Exception {
        commit(FILE, "a\r\nb\r\nc\r\n");
        write(FILE, "A\r\nb\r\nC\r\n");

        stageLines(FILE, "-c", "+C");

        assertStaged(FILE, "a\r\nb\r\nC\r\n");
        assertWorktree(FILE, "A\r\nb\r\nC\r\n");
    }

    @Test
    public void mixedLineEndingsAreKeptByteByByte() throws Exception {
        commit(FILE, "a\r\nb\nc\r\nd\n");
        write(FILE, "a\nb\r\nc\r\nD\r\n");

        stageLines(FILE, "-a", "+a");
        assertStaged(FILE, "a\nb\nc\r\nd\n");
        stageLines(FILE, "-d", "+D");
        assertStaged(FILE, "a\nb\nc\r\nD\r\n");
        stageLines(FILE, "-b", "+b");
        assertStaged(FILE, "a\nb\r\nc\r\nD\r\n");
        assertStatus(FILE, true, false);
    }

    @Test
    public void autocrlfTrueStoresLineFeeds() throws Exception {
        configure("autocrlf", "true");
        assertConvertedToLineFeeds();
    }

    @Test
    public void autocrlfInputStoresLineFeeds() throws Exception {
        configure("autocrlf", "input");
        assertConvertedToLineFeeds();
    }

    @Test
    public void eolCrlfAttributeStoresLineFeeds() throws Exception {
        commit(".gitattributes", "*.txt text eol=crlf\n");
        assertConvertedToLineFeeds();
    }

    @Test
    public void textAutoAttributeStoresLineFeeds() throws Exception {
        commit(".gitattributes", "* text=auto eol=lf\n");
        assertConvertedToLineFeeds();
    }

    private void assertConvertedToLineFeeds() throws Exception {
        commit(FILE, "a\r\nb\r\nc\r\n");
        assertStaged(FILE, "a\nb\nc\n");
        write(FILE, "A\r\nb\r\nC\r\nd\r\n");
        final byte[] normal = afterNormalAdd(FILE);

        stageLines(FILE, "-a", "+A");
        assertStaged(FILE, "A\nb\nc\n");
        assertWorktree(FILE, "A\r\nb\r\nC\r\nd\r\n");
        final LineStaging.Lines rest = lines(FILE, WORKTREE);
        stage(FILE, WORKTREE, rest, all(rest));

        assertArrayEquals(normal, indexBytes(FILE));
        assertStatus(FILE, true, false);
    }

    @Test
    public void minusTextKeepsCrlfEvenWithAutocrlf() throws Exception {
        configure("autocrlf", "true");
        commit(".gitattributes", "*.txt -text\n");
        commit(FILE, "a\r\nb\r\n");
        write(FILE, "A\r\nB\r\n");

        stageLines(FILE, "-b", "+B");

        assertStaged(FILE, "a\r\nB\r\n");
    }

    @Test
    public void aFileAlreadyStoredWithCrlfKeepsCrlf() throws Exception {
        commit(FILE, "a\r\nb\r\nc\r\n");
        configure("autocrlf", "true");
        write(FILE, "A\r\nb\r\nC\r\n");
        final byte[] normal = afterNormalAdd(FILE);
        assertEquals("A\r\nb\r\nC\r\n", text(normal));

        stageLines(FILE, "-a", "+A");
        assertStaged(FILE, "A\r\nb\r\nc\r\n");
        stageLines(FILE, "-c", "+C");

        assertArrayEquals(normal, indexBytes(FILE));
    }

    @Test
    public void theByteOrderMarkSurvives() throws Exception {
        commit(FILE, "\uFEFFa\nb\nc\n");
        write(FILE, "\uFEFFA\nb\nC\n");
        final LineStaging.Lines lines = lines(FILE, WORKTREE);
        final PatchLine first = lines.hunks().get(0).lines().get(0);
        assertEquals("a", first.line().text());
        assertTrue(first.byteOrderMark());

        stageLines(FILE, "-c", "+C");
        assertStaged(FILE, "\uFEFFa\nb\nC\n");
        stageLines(FILE, "-a", "+A");
        assertStaged(FILE, "\uFEFFA\nb\nC\n");
    }

    @Test
    public void removingTheByteOrderMarkIsAChangeOfItsOwnLine() throws Exception {
        commit(FILE, "\uFEFFa\nb\n");
        write(FILE, "a\nB\n");

        stageLines(FILE, "-b", "+B");
        assertStaged(FILE, "\uFEFFa\nB\n");
        stageLines(FILE, "-a", "+a");
        assertStaged(FILE, "a\nB\n");
    }

    @Test
    public void aLineAddedAfterAFileWithoutFinalNewlineGetsItsOwnLine() throws Exception {
        commit(FILE, "a\nb");
        write(FILE, "a\nb\nc");

        stageLines(FILE, "+c");

        assertStaged(FILE, "a\nb\nc");
    }

    @Test
    public void addingOnlyTheFinalNewline() throws Exception {
        commit(FILE, "a\nb");
        write(FILE, "a\nb\nc\n");

        stageLines(FILE, "-b", "+b");
        assertStaged(FILE, "a\nb\n");
        stageLines(FILE, "+c");
        assertStaged(FILE, "a\nb\nc\n");
        assertStatus(FILE, true, false);
    }

    @Test
    public void removingTheFinalNewline() throws Exception {
        commit(FILE, "a\nb\n");
        write(FILE, "a\nb");
        final LineStaging.Lines lines = lines(FILE, WORKTREE);

        stage(FILE, WORKTREE, lines, all(lines));

        assertStaged(FILE, "a\nb");
        assertStatus(FILE, true, false);
    }

    @Test
    public void theAddedLineEndingFollowsTheFile() throws Exception {
        commit(FILE, "a\r\nb");
        write(FILE, "a\r\nb\r\nc\r\n");

        stageLines(FILE, "+c");

        assertStaged(FILE, "a\r\nb\r\nc\r\n");
    }

    @Test
    public void loneCarriageReturnsStayUntouched() throws Exception {
        commit(FILE, "a\rb\nc\n");
        write(FILE, "a\rb\nC\nd\r");

        stageLines(FILE, "+d\r");

        assertStaged(FILE, "a\rb\nc\nd\r");
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Neue Dateien                                                                               */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void partOfANewFileCanBeStaged() throws Exception {
        commit("andere.txt", "x\n");
        write(FILE, "a\nb\nc\n");

        stageLines(FILE, "+a", "+c");

        assertStaged(FILE, "a\nc\n");
        assertWorktree(FILE, "a\nb\nc\n");
        try (Git git = Git.open(repo)) {
            final Status status = git.status().call();
            assertTrue(status.getAdded().contains(FILE));
            assertTrue(status.getModified().contains(FILE));
        }
    }

    @Test
    public void aWholeNewFileIsStoredLikeNormalStaging() throws Exception {
        configure("autocrlf", "true");
        write(FILE, "a\r\nb\r\n");
        final byte[] normal = afterNormalAdd(FILE);
        final LineStaging.Lines lines = lines(FILE, WORKTREE);

        stage(FILE, WORKTREE, lines, all(lines));

        assertArrayEquals(normal, indexBytes(FILE));
        try (Git git = Git.open(repo)) {
            assertTrue(git.status().call().getModified().isEmpty());
        }
    }

    @Test
    public void anEmptyNewFileHasNoLines() throws Exception {
        write(FILE, "");

        assertRefused(LineStaging.Reason.NO_LINES, FILE, WORKTREE);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Herausnehmen                                                                               */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void unstagesOneOfTwoHunks() throws Exception {
        commit(FILE, numbered(30));
        final String changed = numbered(30).replace("Zeile 2\n", "Zwei\n").replace("Zeile 25\n", "Fünfundzwanzig\n");
        write(FILE, changed);
        add(FILE);
        final LineStaging.Lines lines = lines(FILE, STAGED);
        assertEquals(2, lines.hunks().size());

        stage(FILE, STAGED, lines, lines.hunks().get(1).changes());

        assertStaged(FILE, numbered(30).replace("Zeile 2\n", "Zwei\n"));
        assertWorktree(FILE, changed);
        assertStatus(FILE, true, true);
    }

    @Test
    public void unstagesSingleLines() throws Exception {
        commit(FILE, "a\nb\nc\n");
        write(FILE, "A\nB\nc\nd\n");
        add(FILE);

        stageLines(FILE, STAGED, "-a", "+A");
        assertStaged(FILE, "a\nB\nc\nd\n");
        stageLines(FILE, STAGED, "+d");
        assertStaged(FILE, "a\nB\nc\n");
        assertWorktree(FILE, "A\nB\nc\nd\n");
    }

    @Test
    public void unstagingEverythingRestoresTheCommittedEntry() throws Exception {
        commit(FILE, "a\r\nb\n");
        write(FILE, "A\nb\nc");
        add(FILE);
        final LineStaging.Lines lines = lines(FILE, STAGED);

        stage(FILE, STAGED, lines, all(lines));

        assertArrayEquals(headBytes(FILE), indexBytes(FILE));
        assertStatus(FILE, false, true);
        assertTrue(lines(FILE, STAGED).hunks().isEmpty());
    }

    @Test
    public void unstagingNeedsNoWorkingFile() throws Exception {
        commit(FILE, "a\nb\n");
        write(FILE, "A\nB\n");
        add(FILE);
        assertTrue(new File(repo, FILE).delete());

        stageLines(FILE, STAGED, "-a", "+A");

        assertStaged(FILE, "a\nB\n");
        assertFalse(new File(repo, FILE).exists());
    }

    @Test
    public void unstagingPartOfANewFileKeepsTheRest() throws Exception {
        commit("andere.txt", "x\n");
        write(FILE, "a\nb\nc\n");
        add(FILE);

        stageLines(FILE, STAGED, "+b");

        assertStaged(FILE, "a\nc\n");
        assertWorktree(FILE, "a\nb\nc\n");
    }

    @Test
    public void unstagingAWholeNewFileRemovesItFromTheIndex() throws Exception {
        commit("andere.txt", "x\n");
        write(FILE, "a\nb\n");
        add(FILE);
        final LineStaging.Lines lines = lines(FILE, STAGED);

        stage(FILE, STAGED, lines, all(lines));

        try (Git git = Git.open(repo)) {
            assertTrue(git.status().call().getUntracked().contains(FILE));
            assertTrue(git.getRepository().readDirCache().findEntry(FILE) < 0);
        }
        assertWorktree(FILE, "a\nb\n");
        assertTrue(lines(FILE, STAGED).hunks().isEmpty());
    }

    @Test
    public void unstagesBeforeTheFirstCommit() throws Exception {
        write(FILE, "a\nb\n");
        add(FILE);

        stageLines(FILE, STAGED, "+a");

        assertStaged(FILE, "b\n");
    }

    @Test
    public void aStagedDeletionCanOnlyBeUnstagedAsAWhole() throws Exception {
        commit(FILE, "a\n");
        try (Git git = Git.open(repo)) {
            git.rm().addFilepattern(FILE).call();
        }

        assertRefused(LineStaging.Reason.DELETED, FILE, STAGED);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Veraltet, gesperrt                                                                         */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void aChangedWorkingFileIsNotWritten() throws Exception {
        commit(FILE, "a\nb\n");
        write(FILE, "A\nb\n");
        final LineStaging.Lines lines = lines(FILE, WORKTREE);
        write(FILE, "A\nb\nnoch mehr\n");

        assertOutdated(lines, FILE, WORKTREE);
    }

    @Test
    public void aChangedIndexIsNotWritten() throws Exception {
        commit(FILE, "a\nb\n");
        write(FILE, "A\nB\n");
        final LineStaging.Lines lines = lines(FILE, WORKTREE);
        stageLines(FILE, "-a", "+A");

        assertOutdated(lines, FILE, WORKTREE);
    }

    @Test
    public void aDeletedWorkingFileIsNotWritten() throws Exception {
        commit(FILE, "a\nb\n");
        write(FILE, "A\nb\n");
        final LineStaging.Lines lines = lines(FILE, WORKTREE);
        assertTrue(new File(repo, FILE).delete());

        assertOutdated(lines, FILE, WORKTREE);
    }

    @Test
    public void attributesChangedSinceTheDisplayBlockTheWrite() throws Exception {
        commit(FILE, "a\nb\n");
        write(FILE, "A\nb\n");
        final LineStaging.Lines lines = lines(FILE, WORKTREE);
        write(".gitattributes", "*.txt -diff\n");

        assertOutdated(lines, FILE, WORKTREE);
    }

    @Test
    public void aNewCommitBlocksUnstaging() throws Exception {
        commit(FILE, "a\nb\n");
        write(FILE, "A\nb\n");
        add(FILE);
        final LineStaging.Lines lines = lines(FILE, STAGED);
        try (Git git = Git.open(repo)) {
            git.commit().setMessage("dazwischen").setAuthor(AUTHOR).setCommitter(AUTHOR).call();
        }

        assertOutdated(lines, FILE, STAGED);
    }

    @Test
    public void aLockedIndexIsReportedLikeNormalStaging() throws Exception {
        commit(FILE, "a\nb\n");
        write(FILE, "A\nb\n");
        final LineStaging.Lines lines = lines(FILE, WORKTREE);
        final File lock = new File(repo, ".git/index.lock");
        assertTrue(lock.createNewFile());
        final byte[] index = indexFile();

        final GitFailureException failure = assertThrows(GitFailureException.class,
                () -> advanced.applyLines(repo, FILE, WORKTREE, lines.version(), all(lines)));

        assertEquals(GitFailureKind.LOCKED, failure.kind());
        assertArrayEquals(index, indexFile());
        // Die fremde Sperre gehört uns nicht und bleibt liegen.
        assertTrue(lock.exists());
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Nur die ganze Datei                                                                        */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void binaryFilesAreRefused() throws Exception {
        commit(FILE, "a\n");
        write(FILE, "a\n\0b\n");

        assertRefused(LineStaging.Reason.BINARY, FILE, WORKTREE);
        add(FILE);
        assertRefused(LineStaging.Reason.BINARY, FILE, STAGED);
    }

    @Test
    public void textThatIsNotUtf8IsRefused() throws Exception {
        commit(FILE, "a\n");
        writeBytes(FILE, new byte[]{'a', '\n', (byte) 0xE4, '\n'});

        assertRefused(LineStaging.Reason.BINARY, FILE, WORKTREE);
    }

    @Test
    public void theBinaryAndNoDiffAttributesAreRespected() throws Exception {
        commit(".gitattributes", "*.bin binary\n*.nodiff -diff\n");
        commit("a.bin", "a\n");
        commit("a.nodiff", "a\n");
        write("a.bin", "b\n");
        write("a.nodiff", "b\n");

        assertRefused(LineStaging.Reason.BINARY, "a.bin", WORKTREE);
        assertRefused(LineStaging.Reason.BINARY, "a.nodiff", WORKTREE);
    }

    @Test
    public void tooLargeFilesAreRefused() throws Exception {
        commit(FILE, "a\n");
        write(FILE, "x".repeat(HistoryReader.MAX_DIFF_BYTES + 1));

        assertRefused(LineStaging.Reason.TOO_LARGE, FILE, WORKTREE);
        add(FILE);
        assertRefused(LineStaging.Reason.TOO_LARGE, FILE, STAGED);
    }

    @Test
    public void lfsFilesAreRefusedWithoutStoringAnything() throws Exception {
        commit(".gitattributes", "*.dat filter=lfs diff=lfs merge=lfs -text\n");
        write("gross.dat", "Inhalt\n");

        assertRefused(LineStaging.Reason.LFS, "gross.dat", WORKTREE);
        assertFalse(new File(repo, ".git/lfs/objects").exists());
    }

    @Test
    public void otherFiltersAndEncodingsAreRefused() throws Exception {
        commit(".gitattributes", "*.gefiltert filter=eigenes\n*.u16 working-tree-encoding=UTF-16\n");
        write("a.gefiltert", "a\n");
        write("a.u16", "a\n");

        assertRefused(LineStaging.Reason.FILTER, "a.gefiltert", WORKTREE);
        assertRefused(LineStaging.Reason.FILTER, "a.u16", WORKTREE);
    }

    @Test
    public void conflictsAreRefused() throws Exception {
        commit(FILE, "a\n");
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("seite").call();
        }
        commit(FILE, "seite\n");
        try (Git git = Git.open(repo)) {
            git.checkout().setName("main").call();
        }
        commit(FILE, "haupt\n");
        try (Git git = Git.open(repo)) {
            git.merge().include(git.getRepository().resolve("seite")).call();
        }

        assertRefused(LineStaging.Reason.CONFLICT, FILE, WORKTREE);
        assertRefused(LineStaging.Reason.CONFLICT, FILE, STAGED);
    }

    @Test
    public void symlinkEntriesAreRefused() throws Exception {
        commit(FILE, "ziel");
        setIndexMode(FILE, FileMode.SYMLINK);
        write(FILE, "anderes ziel");

        assertRefused(LineStaging.Reason.SPECIAL, FILE, WORKTREE);
    }

    @Test
    public void aDeletedFileIsRefused() throws Exception {
        commit(FILE, "a\n");
        assertTrue(new File(repo, FILE).delete());

        assertRefused(LineStaging.Reason.DELETED, FILE, WORKTREE);
    }

    @Test
    public void aFolderThatIsNowAtTheFilesPlaceIsNotStaged() throws Exception {
        commit(FILE, "a\n");
        assertTrue(new File(repo, FILE).delete());
        write(FILE + "/innen.txt", "x\n");

        assertRefused(LineStaging.Reason.DELETED, FILE, WORKTREE);
    }

    @Test
    public void aNewFileWhereTheIndexStillHasAFolderIsRefused() throws Exception {
        commit("ordner/innen.txt", "x\n");
        assertTrue(new File(repo, "ordner/innen.txt").delete());
        assertTrue(new File(repo, "ordner").delete());
        write("ordner", "jetzt eine Datei\n");

        assertRefused(LineStaging.Reason.PATH_CLASH, "ordner", WORKTREE);
    }

    @Test
    public void aNewFileBelowAPathTheIndexStillKnowsAsFileIsRefused() throws Exception {
        commit("eintrag", "x\n");
        assertTrue(new File(repo, "eintrag").delete());
        write("eintrag/innen.txt", "y\n");

        assertRefused(LineStaging.Reason.PATH_CLASH, "eintrag/innen.txt", WORKTREE);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Zufall                                                                                     */
    /* ------------------------------------------------------------------------------------------ */

    @Test
    public void randomSelectionsLeaveTheWorkingFileAloneAndEndAtTheNormalResult() throws Exception {
        final Random random = new Random(20261216L);
        final String[] settings = {"false", "true", "input"};
        for (int run = 0; run < 45; run += 1) {
            configure("autocrlf", "false");
            final String name = "zufall" + run + ".txt";
            final String committed = randomText(random);
            commit(name, committed);
            final String setting = settings[run % settings.length];
            configure("autocrlf", setting);
            final String changed = randomText(random);
            write(name, changed);
            final byte[] normal = afterNormalAdd(name);

            // Schrittweise zufällige Teile vormerken, bis nichts mehr offen ist.
            for (int step = 0; step < 50; step += 1) {
                final LineStaging.Lines lines = lines(name, WORKTREE);
                if (lines.hunks().isEmpty()) {
                    break;
                }
                stage(name, WORKTREE, lines, step > 40 ? all(lines) : someOf(random, all(lines)));
                assertWorktree(name, changed);
            }

            // Danach hat das normale Vormerken nichts mehr zu tun.
            final byte[] staged = indexBytes(name);
            add(name);
            assertArrayEquals("Lauf " + run, staged, indexBytes(name));
            // Steht CRLF im Index und soll umgewandelt werden, hängt die Umwandlung am jeweiligen Stand des Index (wie bei
            // „git add -p“): Verliert ein Teilschritt das letzte CRLF, wird ab da umgewandelt.
            if (setting.equals("false") || !committed.contains("\r\n")) {
                assertArrayEquals("Lauf " + run, normal, staged);
            }
        }
    }

    private static String randomText(
            final Random random
    ) {
        final String[] words = {"a", "b", "c", "", "  d", "ä"};
        final String[] endings = {"\n", "\r\n"};
        final boolean mixed = random.nextBoolean();
        final String ending = endings[random.nextInt(2)];
        final StringBuilder text = new StringBuilder();
        final int count = 1 + random.nextInt(14);
        for (int line = 0; line < count; line += 1) {
            text.append(words[random.nextInt(words.length)]).append(mixed ? endings[random.nextInt(2)] : ending);
        }
        if (random.nextInt(3) == 0) {
            text.append("ende");
        }
        return text.toString();
    }

    private static Set<Integer> someOf(
            final Random random,
            final Set<Integer> numbers
    ) {
        final List<Integer> pool = new ArrayList<>(numbers);
        final Set<Integer> chosen = new LinkedHashSet<>();
        chosen.add(pool.get(random.nextInt(pool.size())));
        for (final Integer number : pool) {
            if (random.nextInt(3) == 0) {
                chosen.add(number);
            }
        }
        return chosen;
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Hilfen                                                                                     */
    /* ------------------------------------------------------------------------------------------ */

    private LineStaging.Lines lines(
            final String path,
            final GitAdvanced.DiffBase base
    ) throws Exception {
        final LineStaging staging = advanced.lineStaging(repo, path, base);
        assertTrue("Erwartet waren Zeilen, nicht " + staging, staging instanceof LineStaging.Lines);
        return (LineStaging.Lines) staging;
    }

    private void assertRefused(
            final LineStaging.Reason reason,
            final String path,
            final GitAdvanced.DiffBase base
    ) throws Exception {
        assertEquals(new LineStaging.WholeFile(reason), advanced.lineStaging(repo, path, base));
    }

    private void assertOutdated(
            final LineStaging.Lines lines,
            final String path,
            final GitAdvanced.DiffBase base
    ) throws Exception {
        final byte[] index = indexFile();

        assertFalse(advanced.applyLines(repo, path, base, lines.version(), all(lines)));

        assertArrayEquals(index, indexFile());
        assertFalse(new File(repo, ".git/index.lock").exists());
    }

    private void stage(
            final String path,
            final GitAdvanced.DiffBase base,
            final LineStaging.Lines lines,
            final Set<Integer> numbers
    ) throws Exception {
        assertTrue(advanced.applyLines(repo, path, base, lines.version(), numbers));
        assertFalse(new File(repo, ".git/index.lock").exists());
    }

    private void stageLines(
            final String path,
            final String... wanted
    ) throws Exception {
        stageLines(path, WORKTREE, wanted);
    }

    private void stageLines(
            final String path,
            final GitAdvanced.DiffBase base,
            final String... wanted
    ) throws Exception {
        final LineStaging.Lines lines = lines(path, base);
        stage(path, base, lines, ids(lines, wanted));
    }

    /** Nummern der Zeilen, beschrieben als „+text“ oder „-text“; jede Beschreibung trifft die erste noch nicht gewählte. */
    private static Set<Integer> ids(
            final LineStaging.Lines lines,
            final String... wanted
    ) {
        final List<PatchLine> all = lines.hunks().stream().flatMap(hunk -> hunk.lines().stream()).collect(Collectors.toList());
        final Set<Integer> ids = new LinkedHashSet<>();
        for (final String description : wanted) {
            final DiffLine.Type type = description.startsWith("+") ? DiffLine.Type.ADDED : DiffLine.Type.REMOVED;
            final PatchLine match = all.stream()
                    .filter(line -> line.line().type() == type && line.line().text().equals(description.substring(1))
                            && !ids.contains(line.change()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Keine Zeile " + description + " in " + all));
            ids.add(match.change());
        }
        return ids;
    }

    private static Set<Integer> all(
            final LineStaging.Lines lines
    ) {
        final Set<Integer> numbers = new LinkedHashSet<>();
        for (final PatchHunk hunk : lines.hunks()) {
            numbers.addAll(hunk.changes());
        }
        return numbers;
    }

    private void configure(
            final String key,
            final String value
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            final StoredConfig config = git.getRepository().getConfig();
            config.setString("core", null, key, value);
            config.save();
        }
    }

    private void setIndexMode(
            final String path,
            final FileMode mode
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            final DirCache cache = git.getRepository().lockDirCache();
            try {
                final DirCacheEditor editor = cache.editor();
                editor.add(new DirCacheEditor.PathEdit(path) {
                    @Override
                    public void apply(
                            final DirCacheEntry entry
                    ) {
                        entry.setFileMode(mode);
                    }
                });
                assertTrue(editor.commit());
            } finally {
                cache.unlock();
            }
        }
    }

    private void commit(
            final String path,
            final String content
    ) throws Exception {
        write(path, content);
        add(path);
        try (Git git = Git.open(repo)) {
            git.commit().setMessage(path).setAuthor(AUTHOR).setCommitter(AUTHOR).call();
        }
    }

    private void add(
            final String path
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern(path).call();
        }
    }

    /** Was das normale Vormerken speichern würde; der Index steht danach wieder wie vorher. */
    private byte[] afterNormalAdd(
            final String path
    ) throws Exception {
        final File index = new File(repo, ".git/index");
        final byte[] before = index.isFile() ? indexFile() : null;
        add(path);
        final byte[] stored = indexBytes(path);
        if (before == null) {
            assertTrue(index.delete());
        } else {
            Files.write(index.toPath(), before);
        }
        return stored;
    }

    private byte[] indexFile() throws IOException {
        return Files.readAllBytes(new File(repo, ".git/index").toPath());
    }

    private byte[] indexBytes(
            final String path
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            final DirCacheEntry entry = git.getRepository().readDirCache().getEntry(path);
            return git.getRepository().open(entry.getObjectId()).getBytes();
        }
    }

    private byte[] headBytes(
            final String path
    ) throws Exception {
        try (Git git = Git.open(repo);
             TreeWalk tree = TreeWalk.forPath(git.getRepository(), path,
                     git.getRepository().parseCommit(git.getRepository().resolve("HEAD")).getTree())) {
            return git.getRepository().open(tree.getObjectId(0)).getBytes();
        }
    }

    private void assertStaged(
            final String path,
            final String expected
    ) throws Exception {
        // Erst lesbar verglichen (Zeilenenden sichtbar), dann die Bytes selbst.
        assertEquals(visible(expected), visible(text(indexBytes(path))));
        assertArrayEquals(expected.getBytes(StandardCharsets.UTF_8), indexBytes(path));
    }

    private void assertWorktree(
            final String path,
            final String expected
    ) throws IOException {
        assertArrayEquals(expected.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(new File(repo, path).toPath()));
    }

    private void assertStatus(
            final String path,
            final boolean staged,
            final boolean unstaged
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            final Status status = git.status().call();
            assertEquals("vorgemerkt", staged, status.getChanged().contains(path));
            assertEquals("nicht vorgemerkt", unstaged, status.getModified().contains(path));
        }
    }

    private static String visible(
            final String text
    ) {
        return text.replace("\r", "\\r").replace("\n", "\\n");
    }

    private static String text(
            final byte[] bytes
    ) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static String numbered(
            final int count
    ) {
        final StringBuilder text = new StringBuilder();
        for (int line = 1; line <= count; line += 1) {
            text.append("Zeile ").append(line).append('\n');
        }
        return text.toString();
    }

    private void write(
            final String path,
            final String content
    ) throws IOException {
        writeBytes(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private void writeBytes(
            final String path,
            final byte[] content
    ) throws IOException {
        final File file = new File(repo, path);
        final File parent = file.getParentFile();
        assertTrue(parent.isDirectory() || parent.mkdirs());
        Files.write(file.toPath(), content);
    }
}
