package de.lembergmax.gitmax.git;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.git.lfs.LfsFilters;
import de.lembergmax.gitmax.git.signing.CommitSigning;

import org.eclipse.jgit.errors.ConfigInvalidException;
import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.util.FS;
import org.eclipse.jgit.util.SystemReader;

import java.io.File;
import java.io.IOException;
import java.util.Objects;

/**
 * Liest Git-Konfiguration ausschließlich aus dem App-Verzeichnis. Auf Android gibt es keine
 * System-Gitconfig und kein Home-Verzeichnis des Nutzers; JGit würde sonst versuchen, ein
 * {@code git}-Programm zu starten, um den Pfad zu ermitteln. Dieselbe Abschottung hält Tests auf dem
 * Entwicklerrechner von dessen globaler Konfiguration ({@code core.autocrlf} u. a.) fern.
 */
public final class AppSystemReader extends SystemReader.Delegate {

    private static final String SYSTEM_CONFIG_NAME = "gitconfig-system";
    private static final String USER_CONFIG_NAME = ".gitconfig";
    private static final String JGIT_CONFIG_NAME = ".jgitconfig";
    private static final String SECTION_GC = "gc";
    private static final String KEY_GC_AUTO = "auto";
    private static final String KEY_GC_AUTO_DETACH = "autoDetach";
    private static final String SECTION_CORE = "core";
    private static final String KEY_SYMLINKS = "symlinks";
    private static final String KEY_FILE_MODE = "filemode";

    private final File home;

    public AppSystemReader(
            @NonNull final SystemReader delegate,
            @NonNull final File home
    ) {
        super(delegate);
        this.home = Objects.requireNonNull(home, "home");
        LfsFilters.register();
        CommitSigning.register();
    }

    @Override
    public FileBasedConfig openSystemConfig(
            final Config parent,
            final FS fs
    ) {
        // Nie angelegt: eine nicht vorhandene Datei ist eine leere Konfiguration.
        return new FileBasedConfig(parent, new File(home, SYSTEM_CONFIG_NAME), fs);
    }

    @Override
    public FileBasedConfig openUserConfig(
            final Config parent,
            final FS fs
    ) {
        return new FileBasedConfig(parent, new File(home, USER_CONFIG_NAME), fs) {
            @Override
            public void load() throws IOException, ConfigInvalidException {
                super.load();
                disableAutomaticGc(this);
                assumePhoneStorage(this);
                LfsFilters.configure(this);
                askTheAppSigner(this);
            }
        };
    }

    @Override
    public FileBasedConfig openJGitConfig(
            final Config parent,
            final FS fs
    ) {
        return new FileBasedConfig(parent, new File(home, JGIT_CONFIG_NAME), fs);
    }

    @Override
    public StoredConfig getSystemConfig() {
        return openSystemConfig(null, FS.DETECTED);
    }

    @Override
    public StoredConfig getUserConfig() throws IOException, ConfigInvalidException {
        final FileBasedConfig config = openUserConfig(getSystemConfig(), FS.DETECTED);
        config.load();
        return config;
    }

    @Override
    public StoredConfig getJGitConfig() throws IOException, ConfigInvalidException {
        final FileBasedConfig config = openJGitConfig(null, FS.DETECTED);
        config.load();
        return config;
    }

    /**
     * JGits {@code GC} nutzt {@code java.lang.ProcessHandle}, das es auf Android nicht gibt. Ein
     * automatischer Lauf würde mit einem {@code NoClassDefFoundError} abstürzen, deshalb bleibt er aus.
     */
    /**
     * Alle Repos der App liegen auf dem Telefonspeicher, der keine Symlinks und keine Ausführrechte kennt. Für Haupt-Repos setzt
     * {@link RepoConfigurator} das je Repo; Submodule klont JGit aber selbst und checkt sofort aus. Ohne diese Vorgabe brach dort
     * ein Symlink den ganzen Klon ab, und jede Datei galt wegen des Dateimodus als geändert.
     */
    private static void assumePhoneStorage(
            final Config config
    ) {
        config.setBoolean(SECTION_CORE, null, KEY_SYMLINKS, false);
        config.setBoolean(SECTION_CORE, null, KEY_FILE_MODE, false);
    }

    /**
     * JGit legt Commits bei Merge, Rebase, Cherry-pick und Revert selbst an und fragt den Signierer nur, wenn
     * {@code commit.gpgsign} gilt. Ob wirklich signiert wird, entscheidet deshalb allein der Signierer der App (siehe
     * {@link CommitSigning}); was eine globale Datei sonst zum Signieren sagt, wird überschrieben.
     */
    private static void askTheAppSigner(
            final Config config
    ) {
        config.setBoolean("commit", null, "gpgsign", true);
        config.setString("gpg", null, "format", "ssh");
        config.setBoolean("tag", null, "gpgsign", false);
        config.setBoolean("tag", null, "forcesignannotated", false);
    }

    private static void disableAutomaticGc(
            final Config config
    ) {
        config.setInt(SECTION_GC, null, KEY_GC_AUTO, 0);
        config.setBoolean(SECTION_GC, null, KEY_GC_AUTO_DETACH, false);
    }
}
