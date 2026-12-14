package de.lembergmax.gitmax.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.model.CloneRequest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

/**
 * Prüft, dass beim Start nur halbe Klone verschwinden, die sich nicht fortsetzen lassen, nie ein fertiger Klon, und dass ein
 * pausierter Klon samt Auftrag einen Neustart der App übersteht.
 */
public final class PersistentCloneJournalTest {

    private static final RemoteUrl URL = RemoteUrl.parse("http://gitlab.example.invalid/max/schule.git").orElseThrow();

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final MemoryKeyValueStore store = new MemoryKeyValueStore();

    @Test
    public void theFolderOfAnInterruptedCloneThatCannotBeResumedIsDeletedWithItsContent() throws Exception {
        final File half = cloneFolder("halb");
        new PersistentCloneJournal(store).begin(request(half));

        // Ein neuer Prozess sieht nur noch das, was im Speicher steht.
        final List<File> removed = new PersistentCloneJournal(store).cleanUpInterrupted(target -> false);

        assertEquals(List.of(half), removed);
        assertFalse(half.exists());
    }

    @Test
    public void anInterruptedCloneThatCanBeResumedIsKeptAsPausedWithItsRequest() throws Exception {
        final File half = cloneFolder("halb");
        final CloneRequest request = new CloneRequest(URL, half, "abgabe", true, true);
        new PersistentCloneJournal(store).begin(request);

        final PersistentCloneJournal restarted = new PersistentCloneJournal(store);
        final List<File> removed = restarted.cleanUpInterrupted(target -> true);

        assertTrue(removed.isEmpty());
        assertTrue(half.isDirectory());
        assertEquals(Optional.of(request), new PersistentCloneJournal(store).pausedAt(half));
    }

    @Test
    public void aPausedCloneSurvivesARestartOfTheApp() throws Exception {
        final File half = cloneFolder("halb");
        final PersistentCloneJournal journal = new PersistentCloneJournal(store);
        journal.begin(request(half));
        journal.pause(half);

        final PersistentCloneJournal restarted = new PersistentCloneJournal(store);
        restarted.cleanUpInterrupted(target -> true);

        assertEquals(Optional.of(request(half)), restarted.pausedAt(half));
        assertTrue(half.isDirectory());
    }

    @Test
    public void aRunningCloneIsNotReportedAsPaused() throws Exception {
        final File half = cloneFolder("halb");
        final PersistentCloneJournal journal = new PersistentCloneJournal(store);
        journal.begin(request(half));

        assertFalse(journal.pausedAt(half).isPresent());
    }

    @Test
    public void aPausedCloneWhoseFolderWasDeletedByHandIsForgottenButNothingIsDeleted() throws Exception {
        final File half = cloneFolder("halb");
        final PersistentCloneJournal journal = new PersistentCloneJournal(store);
        journal.begin(request(half));
        journal.pause(half);

        final List<File> removed = new PersistentCloneJournal(store).cleanUpInterrupted(target -> false);

        assertTrue(removed.isEmpty());
        assertTrue("Ein pausierter Klon wird nie ungefragt gelöscht", half.isDirectory());
        assertFalse(new PersistentCloneJournal(store).pausedAt(half).isPresent());
    }

    @Test
    public void discardingDeletesTheFolderAndForgetsTheClone() throws Exception {
        final File half = cloneFolder("halb");
        final PersistentCloneJournal journal = new PersistentCloneJournal(store);
        journal.begin(request(half));
        journal.pause(half);

        journal.discard(half);

        assertFalse(half.exists());
        assertFalse(new PersistentCloneJournal(store).pausedAt(half).isPresent());
    }

    @Test
    public void anEntryOfTheEarlierFormatHasNoRequestAndIsDeletedAsBefore() throws Exception {
        final File half = cloneFolder("halb");
        store.put("clone.pending.v1", "[\"" + half.getAbsolutePath().replace("\\", "\\\\") + "\"]");

        final List<File> removed = new PersistentCloneJournal(store).cleanUpInterrupted(target -> true);

        assertEquals(List.of(half), removed);
        assertFalse(half.exists());
    }

    @Test
    public void aFinishedCloneStaysWhenTheAppStartsAgain() throws Exception {
        final File done = cloneFolder("fertig");
        final PersistentCloneJournal journal = new PersistentCloneJournal(store);
        journal.begin(request(done));
        journal.end(done);

        final List<File> removed = new PersistentCloneJournal(store).cleanUpInterrupted(target -> false);

        assertTrue(removed.isEmpty());
        assertTrue(done.isDirectory());
    }

    @Test
    public void onlyTheUnfinishedOneOfSeveralClonesIsDeleted() throws Exception {
        final File done = cloneFolder("fertig");
        final File half = cloneFolder("halb");
        final PersistentCloneJournal journal = new PersistentCloneJournal(store);
        journal.begin(request(done));
        journal.begin(request(half));
        journal.end(done);

        new PersistentCloneJournal(store).cleanUpInterrupted(target -> false);

        assertTrue(done.isDirectory());
        assertFalse(half.exists());
    }

    @Test
    public void aFolderThatIsAlreadyGoneIsNoProblem() {
        final File gone = new File(folder.getRoot(), "weg");
        new PersistentCloneJournal(store).begin(request(gone));

        new PersistentCloneJournal(store).cleanUpInterrupted(target -> false);

        assertFalse(gone.exists());
    }

    @Test
    public void theJournalIsEmptyAfterTheCleanUp() throws Exception {
        final File half = cloneFolder("halb");
        new PersistentCloneJournal(store).begin(request(half));
        final PersistentCloneJournal restarted = new PersistentCloneJournal(store);
        restarted.cleanUpInterrupted(target -> false);
        assertTrue(half.mkdirs());

        final List<File> second = restarted.cleanUpInterrupted(target -> false);

        assertTrue("Ein zweiter Lauf darf einen neu angelegten Ordner nicht anfassen", second.isEmpty());
        assertTrue(half.isDirectory());
    }

    private static CloneRequest request(
            final File target
    ) {
        return new CloneRequest(URL, target, null, false, false);
    }

    private File cloneFolder(
            final String name
    ) throws Exception {
        final File target = folder.newFolder(name);
        Files.write(new File(target, "datei.txt").toPath(), new byte[] {1, 2, 3});
        return target;
    }
}
