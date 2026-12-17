package de.lembergmax.gitmax.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.SettingsBackup;
import de.lembergmax.gitmax.storage.SettingsBackupFile;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class AutoBackupTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private File storage;
    private File documents;
    private File target;
    private boolean access = true;
    private long now = 100L;

    @Before
    public void setUp() throws IOException {
        storage = folder.newFolder("storage").getCanonicalFile();
        documents = new File(storage, "Documents");
        assertTrue(documents.mkdirs());
        target = new File(documents, SettingsBackupFile.NAME);
    }

    private AutoBackup backupOf(
            final SettingsFixture installation,
            final String installId
    ) {
        return new AutoBackup(new SettingsBackupFile(documents), installation.transfer, installation.settings, installation.store,
                () -> access, () -> installId, () -> now);
    }

    private SettingsFixture configured() throws Exception {
        final SettingsFixture installation = new SettingsFixture(storage);
        installation.workspace.addRoot(documents);
        installation.link(ProviderType.GITHUB, "github.com", 1L, "token");
        return installation;
    }

    private SettingsBackup written() throws Exception {
        return new SettingsBackupFile(documents).read();
    }

    @Test
    public void theCurrentStateIsWrittenAndOnlyAgainWhenItChanged() throws Exception {
        final SettingsFixture installation = configured();
        final AutoBackup backup = backupOf(installation, "one");

        backup.save("de");
        now = 200L;
        backup.save("de");

        assertEquals(100L, written().savedAtMillis());
        assertEquals("one", written().installId());
        assertEquals(100L, backup.lastSavedMillis().getAsLong());

        installation.settings.setWifiOnly(true);
        backup.save("de");

        assertEquals(200L, written().savedAtMillis());
        assertEquals("true", written().content().preferences().get("wifiOnly"));
    }

    @Test
    public void anEmptyStateNeverReplacesABackup() throws Exception {
        final SettingsFixture installation = new SettingsFixture(storage);
        final AutoBackup backup = backupOf(installation, "one");

        backup.save("");
        assertFalse(target.exists());

        installation.workspace.addRoot(documents);
        backup.save("");
        installation.workspace.removeRoot(documents);
        backup.save("");

        assertEquals(1, written().content().workspaceRoots().size());
    }

    @Test
    public void theBackupOfAnEarlierInstallationStaysUntilTheUserDecided() throws Exception {
        backupOf(configured(), "old").save("de");
        final SettingsFixture fresh = new SettingsFixture(storage);
        fresh.workspace.addRoot(documents);
        final AutoBackup backup = backupOf(fresh, "new");
        now = 200L;

        backup.save("");

        assertEquals("old", written().installId());
        assertEquals("old", backup.pendingRestore().orElseThrow().installId());
        assertEquals("old", backup.offer().orElseThrow().installId());
        assertTrue(backup.lastSavedMillis().isEmpty());

        backup.takeOver("");

        assertEquals("new", written().installId());
        assertTrue(backup.pendingRestore().isEmpty());
        final File previous = new File(documents, "gitmax-settings.previous.json");
        assertTrue(new String(Files.readAllBytes(previous.toPath()), StandardCharsets.UTF_8).contains("\"old\""));
    }

    @Test
    public void afterTakingOverAnEmptyInstallationLeavesOnlyTheOldFileAside() throws Exception {
        backupOf(configured(), "old").save("de");
        final AutoBackup backup = backupOf(new SettingsFixture(storage), "new");

        backup.takeOver("");

        assertFalse(target.exists());
        assertTrue(new File(documents, "gitmax-settings.previous.json").exists());
    }

    @Test
    public void postponingAsksAgainOnlyAfterARestart() throws Exception {
        backupOf(configured(), "old").save("de");
        final SettingsFixture fresh = new SettingsFixture(storage);
        final AutoBackup backup = backupOf(fresh, "new");

        backup.postpone();

        assertTrue(backup.offer().isEmpty());
        assertTrue(backup.pendingRestore().isPresent());
        assertTrue(backupOf(fresh, "new").offer().isPresent());
    }

    @Test
    public void anUnreadableFileIsSetAsideInsteadOfBeingOverwritten() throws Exception {
        Files.write(target.toPath(), "something else".getBytes(StandardCharsets.UTF_8));
        final AutoBackup backup = backupOf(configured(), "one");

        assertTrue(backup.pendingRestore().isEmpty());
        backup.save("");

        assertEquals("one", written().installId());
        assertEquals("something else",
                new String(Files.readAllBytes(new File(documents, "gitmax-settings.previous.json").toPath()),
                        StandardCharsets.UTF_8));
    }

    @Test
    public void nothingHappensWithoutTheSwitchWithoutAccessOrInsideARepository() throws Exception {
        final SettingsFixture installation = configured();
        final AutoBackup backup = backupOf(installation, "one");

        installation.settings.setAutoBackup(false);
        backup.save("");
        assertFalse(target.exists());

        installation.settings.setAutoBackup(true);
        access = false;
        backup.save("");
        assertFalse(target.exists());
        assertTrue(backup.pendingRestore().isEmpty());
        assertTrue(backup.lastSavedMillis().isEmpty());

        access = true;
        assertTrue(new File(storage, ".git").mkdirs());
        backup.save("");
        assertFalse(target.exists());
    }
}
