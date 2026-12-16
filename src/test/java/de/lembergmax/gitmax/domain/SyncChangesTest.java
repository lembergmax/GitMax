package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.ChangedFile;
import de.lembergmax.gitmax.domain.model.WorkingTree;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;

public final class SyncChangesTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void everythingUnstagedAndNewIsStagedAndAFileInBothListsCountsOnce() {
        final WorkingTree tree = new WorkingTree(
                List.of(),
                List.of(new ChangedFile("a.txt", ChangedFile.Kind.MODIFIED), new ChangedFile("b.txt", ChangedFile.Kind.ADDED)),
                List.of(new ChangedFile("a.txt", ChangedFile.Kind.MODIFIED), new ChangedFile("c.txt", ChangedFile.Kind.DELETED)),
                List.of(new ChangedFile("d.txt", ChangedFile.Kind.UNTRACKED)),
                false);

        assertEquals(List.of("a.txt", "c.txt", "d.txt"), SyncChanges.toStage(folder.getRoot(), tree));
        assertEquals(4, SyncChanges.count(folder.getRoot(), tree));
    }

    @Test
    public void anOwnRepoInTheFolderIsLeftOut() throws Exception {
        final File repo = folder.newFolder("repo");
        assertTrue(new File(repo, "eigenes/.git").mkdirs());
        final WorkingTree tree = new WorkingTree(List.of(), List.of(), List.of(),
                List.of(new ChangedFile("eigenes", ChangedFile.Kind.UNTRACKED)), false);

        assertTrue(SyncChanges.toStage(repo, tree).isEmpty());
        assertEquals(0, SyncChanges.count(repo, tree));
    }

    @Test
    public void theSuggestedMessageIsEnglishAndCountsTheFiles() {
        assertEquals("Update 1 file", SyncChanges.defaultMessage(1));
        assertEquals("Update 3 files", SyncChanges.defaultMessage(3));
    }
}
