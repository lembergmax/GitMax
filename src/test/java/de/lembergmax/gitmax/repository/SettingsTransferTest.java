package de.lembergmax.gitmax.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.LockTimeout;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.RepoPreferences;
import de.lembergmax.gitmax.domain.model.SettingsBackup;
import de.lembergmax.gitmax.domain.model.SettingsSnapshot;
import de.lembergmax.gitmax.domain.model.UpdateRequest;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.SettingsBackupCodec;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class SettingsTransferTest {

    private static final String TOKEN = "ghp_secretTokenThatMustNeverLeave";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private File storage;
    private File documents;
    private SettingsFixture old;

    @Before
    public void setUp() throws Exception {
        storage = folder.newFolder("storage").getCanonicalFile();
        documents = new File(storage, "Documents");
        assertTrue(documents.mkdirs());
        old = new SettingsFixture(storage);
    }

    private SettingsSnapshot configured() throws Exception {
        old.settings.setThemeMode(AppSettings.ThemeMode.DARK);
        old.settings.setSystemColors(true);
        old.settings.setWifiOnly(true);
        old.settings.setBackgroundFetch(AppSettings.FetchInterval.SIX_HOURS);
        old.settings.setBackgroundFetchOnMobileData(true);
        old.settings.setCheckForUpdates(false);
        old.settings.setAutoBackup(false);
        old.settings.setWrapLines(false);
        old.settings.setMarkdownPreview(false);
        old.settings.setAppLock(true);
        old.settings.setLockTimeout(LockTimeout.ONE_MINUTE);
        old.settings.setSignCommits(true);
        old.settings.setSigningKeyId("key-1");
        old.workspace.addRoot(documents);
        old.link(ProviderType.GITHUB, "github.com", 1L, TOKEN);
        final File repo = new File(documents, "alpha");
        final File plain = new File(documents, "plain");
        old.repos.add(repo);
        old.repos.add(plain);
        old.repoSettings.setIdentity(repo, new CommitIdentity("Work", "work@example.invalid"));
        old.repoSettings.setUpdateStrategy(repo, UpdateRequest.Strategy.REBASE);
        old.repoSettings.setBackgroundFetch(repo, false);
        old.repoSettings.enableCiAlert(repo, 1L);
        return old.transfer.collect("de");
    }

    @Test
    public void aNewInstallationGetsEverythingBackExceptTheSecrets() throws Exception {
        final SettingsSnapshot snapshot = configured();
        final SettingsFixture fresh = new SettingsFixture(storage);

        final SettingsTransfer.Result result = fresh.transfer.apply(
                SettingsBackupCodec.decode(SettingsBackupCodec.encode(new SettingsBackup("x", 1L, snapshot))).content());

        assertEquals(AppSettings.ThemeMode.DARK, fresh.settings.themeMode());
        assertTrue(fresh.settings.systemColors());
        assertTrue(fresh.settings.wifiOnly());
        assertEquals(AppSettings.FetchInterval.SIX_HOURS, fresh.settings.backgroundFetch());
        assertTrue(fresh.settings.backgroundFetchOnMobileData());
        assertFalse(fresh.settings.checkForUpdates());
        assertFalse(fresh.settings.autoBackup());
        assertFalse(fresh.settings.wrapLines());
        assertFalse(fresh.settings.markdownPreview());
        assertEquals(List.of(documents), fresh.workspace.roots());
        assertEquals(Optional.of(documents), fresh.workspace.defaultTarget());
        final Account account = fresh.accounts.all().get(0);
        assertEquals("user1", account.login());
        assertEquals("account-1", account.id());
        assertEquals(Account.Status.SECRET_LOST, account.status());
        assertEquals(Optional.empty(), fresh.vault.get("token." + account.id()));
        final File repo = new File(documents, "alpha");
        assertEquals("Work", fresh.repoSettings.identity(repo).orElseThrow().name());
        assertEquals(UpdateRequest.Strategy.REBASE, fresh.repoSettings.updateStrategy(repo));
        assertFalse(fresh.repoSettings.backgroundFetch(repo));
        assertEquals(7_000L, fresh.repoSettings.ciAlertSince(repo).getAsLong());

        assertEquals(1, result.accountsAdded());
        assertEquals(Optional.of("de"), result.language());
        assertEquals(Optional.of(LockTimeout.ONE_MINUTE), result.lock());
        // Die Sperre schaltet die Oberfläche ein, weil nur sie weiß, ob das Gerät eine Bildschirmsperre hat.
        assertFalse(fresh.settings.appLock());
        // Ohne Schlüssel gäbe es nichts zum Signieren.
        assertFalse(fresh.settings.signCommits());
    }

    @Test
    public void noSecretEverEntersTheSnapshot() throws Exception {
        final String text = SettingsBackupCodec.encode(new SettingsBackup("x", 1L, configured()));

        assertFalse(text.contains(TOKEN));
        assertFalse(text.contains("key-1"));
        for (final String stored : old.secrets.raw().values()) {
            assertFalse(text.contains(stored));
        }
    }

    @Test
    public void onlyReposThatDifferFromTheDefaultAreKept() throws Exception {
        final SettingsSnapshot snapshot = configured();

        assertEquals(List.of(new File(documents, "alpha").getAbsolutePath()),
                snapshot.repos().stream().map(RepoPreferences::path).toList());
    }

    @Test
    public void anImportAddsAndNeverReplacesWhatIsThere() throws Exception {
        final SettingsSnapshot snapshot = configured();
        final SettingsFixture current = new SettingsFixture(storage);
        final File other = new File(storage, "Other");
        assertTrue(other.mkdirs());
        current.workspace.addRoot(other);
        current.link(ProviderType.GITHUB, "github.com", 1L, "token-of-this-device");
        current.link(ProviderType.GITLAB, "gitlab.com", 9L, "another");

        final SettingsTransfer.Result result = current.transfer.apply(snapshot);
        current.transfer.apply(snapshot);

        assertEquals(0, result.accountsAdded());
        assertEquals(2, current.accounts.all().size());
        assertEquals(Account.Status.ACTIVE, current.accounts.all().get(0).status());
        assertEquals(Optional.of("token-of-this-device"), current.vault.get("token.linked-1"));
        assertEquals(List.of(other, documents), current.workspace.roots());
        assertEquals(Optional.of(documents), current.workspace.defaultTarget());
    }

    @Test
    public void anImportNeverSwitchesTheLockOffOrLoosensIt() throws Exception {
        final SettingsSnapshot unlocked = old.transfer.collect("");
        final SettingsSnapshot snapshot = configured();
        final SettingsFixture current = new SettingsFixture(storage);
        current.settings.setAppLock(true);
        current.settings.setLockTimeout(LockTimeout.IMMEDIATELY);

        final Optional<LockTimeout> fromLooseFile = current.transfer.apply(snapshot).lock();
        final Optional<LockTimeout> fromUnlockedFile = current.transfer.apply(unlocked).lock();

        assertEquals(Optional.empty(), fromLooseFile);
        assertEquals(Optional.empty(), fromUnlockedFile);
        assertTrue(current.settings.appLock());
        assertEquals(LockTimeout.IMMEDIATELY, current.settings.lockTimeout());
    }

    @Test
    public void foldersOutsideTheStorageAndMissingFoldersAreNotTakenOver() throws Exception {
        final File outside = folder.newFolder("outside").getCanonicalFile();
        final String sneaky = storage.getPath() + File.separator + ".." + File.separator + "outside";
        final SettingsSnapshot snapshot = new SettingsSnapshot(Map.of(),
                List.of(outside.getPath(), sneaky, "relative/folder", storage.getPath(), new File(storage, "gone").getPath()),
                outside.getPath(), List.of(),
                List.of(new RepoPreferences(outside.getPath(), null, UpdateRequest.Strategy.REBASE, false, true)));

        old.transfer.apply(snapshot);

        assertEquals(List.of(), old.workspace.roots());
        assertEquals(UpdateRequest.Strategy.MERGE, old.repoSettings.updateStrategy(outside));
        assertTrue(old.repoSettings.backgroundFetch(outside));
        assertTrue(old.repoSettings.ciAlertSince(outside).isEmpty());
    }

    @Test
    public void unknownValuesAreIgnored() {
        old.settings.setThemeMode(AppSettings.ThemeMode.LIGHT);
        old.settings.setWifiOnly(true);
        final SettingsSnapshot snapshot = new SettingsSnapshot(
                Map.of("theme", "PINK", "wifiOnly", "perhaps", "appLock", "true", "appLockTimeout", "NEVER", "extra", "1"),
                List.of(), "", List.of(), List.of());

        final SettingsTransfer.Result result = old.transfer.apply(snapshot);

        assertEquals(AppSettings.ThemeMode.LIGHT, old.settings.themeMode());
        assertTrue(old.settings.wifiOnly());
        assertEquals(Optional.of(LockTimeout.FIVE_MINUTES), result.lock());
        assertEquals(Optional.empty(), result.language());
    }
}
