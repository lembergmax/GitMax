package de.lembergmax.gitmax.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

public final class SettingsBackupFileTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void anOversizedFileIsNotRead() throws IOException {
        final byte[] bytes = new byte[SettingsBackupFile.MAX_BYTES + 1];
        Arrays.fill(bytes, (byte) ' ');
        final File directory = folder.newFolder("documents");
        Files.write(new File(directory, SettingsBackupFile.NAME).toPath(), bytes);
        final SettingsBackupFile file = new SettingsBackupFile(directory);

        assertTrue(file.exists());
        assertThrows(IOException.class, file::read);
        assertEquals(SettingsBackupFile.MAX_BYTES,
                SettingsBackupFile.readText(new ByteArrayInputStream(bytes, 0, SettingsBackupFile.MAX_BYTES)).length());
    }

    @Test
    public void aFolderInsideARepositoryIsRecognised() throws IOException {
        final File repo = folder.newFolder("repo");
        final File nested = new File(repo, "a/b");
        assertTrue(nested.mkdirs());

        assertFalse(new SettingsBackupFile(nested).isInsideRepository());
        assertTrue(new File(repo, ".git").mkdir());

        assertTrue(new SettingsBackupFile(nested).isInsideRepository());
        assertTrue(new SettingsBackupFile(repo).isInsideRepository());
    }
}
