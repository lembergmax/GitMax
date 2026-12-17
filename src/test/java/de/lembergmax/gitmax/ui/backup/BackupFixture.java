package de.lembergmax.gitmax.ui.backup;

import android.os.Environment;

import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.SettingsBackup;
import de.lembergmax.gitmax.domain.model.SettingsSnapshot;
import de.lembergmax.gitmax.storage.SettingsBackupFile;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Die Sicherung einer früheren Installation im öffentlichen Speicher des Testgeräts. */
public final class BackupFixture {

    private BackupFixture() {
    }

    public static File documents() {
        return new File(Environment.getExternalStorageDirectory(), Environment.DIRECTORY_DOCUMENTS);
    }

    public static File file() {
        return new File(documents(), SettingsBackupFile.NAME);
    }

    public static File previous() {
        return new File(documents(), "gitmax-settings.previous.json");
    }

    /** Dunkles Design, der Ordner „Documents“ und je ein Konto mit und ohne Verschlüsselung. */
    public static SettingsSnapshot snapshot() {
        return new SettingsSnapshot(
                Map.of("theme", "DARK", "wifiOnly", "true", "appLock", "true", "appLockTimeout", "ONE_MINUTE", "language", ""),
                List.of(documents().getAbsolutePath()),
                documents().getAbsolutePath(),
                List.of(account("github.com", "octo", 1L), account("http://gitlab.example.invalid", "tanuki", 2L)),
                List.of());
    }

    public static SettingsBackup backupFrom(
            final String installId
    ) {
        return new SettingsBackup(installId, System.currentTimeMillis(), snapshot());
    }

    public static void writeFromEarlierInstallation() throws IOException {
        if (!documents().isDirectory() && !documents().mkdirs()) {
            throw new IOException("Documents");
        }
        new SettingsBackupFile(documents()).write(backupFrom("earlier-installation"));
    }

    private static Account account(
            final String host,
            final String login,
            final long userId
    ) {
        final ProviderType provider = host.contains("github") ? ProviderType.GITHUB : ProviderType.GITLAB;
        return new Account("x", AccountEndpoint.fromHostInput(provider, host).orElseThrow(), login, userId, login,
                new CommitIdentity(login, login + "@example.invalid"), List.of(), Account.Status.ACTIVE);
    }
}
