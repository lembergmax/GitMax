package de.lembergmax.gitmax.git.signing;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.lib.GpgConfig;
import org.eclipse.jgit.lib.StoredConfig;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Entschärft Signier-Einstellungen einer Repo-Konfiguration für die Dauer eines Vorgangs. JGit liest sie bei jedem Commit:
 * Ein unlesbarer Wert ({@code gpg.format=irgendwas}) ließe den Vorgang scheitern, und {@code commit.gpgsign=false} im Repo
 * stellte das eingeschaltete Signieren still ab, gerade bei den Commits, die JGit bei Merge und Rebase selbst anlegt. Die
 * Werte werden danach zurückgeschrieben; die Datei des Nutzers bleibt, wie sie war.
 */
final class SigningConfig {

    private static final String SECTION_COMMIT = "commit";
    private static final String SECTION_TAG = "tag";
    private static final String SECTION_GPG = "gpg";
    private static final String KEY_GPG_SIGN = "gpgsign";
    private static final String KEY_FORCE_SIGN = "forcesignannotated";
    private static final String KEY_FORMAT = "format";

    /** Ein ersetzter Wert; {@code before} ist {@code null}, wenn die Repo-Konfiguration den Schlüssel nicht selbst hatte. */
    private record Change(
            @NonNull String section,
            @NonNull String name,
            @Nullable String before
    ) {
    }

    private final StoredConfig config;
    private final List<Change> changes = new ArrayList<>();

    private SigningConfig(
            final StoredConfig config
    ) {
        this.config = config;
    }

    /**
     * @param sign ob in diesem Vorgang signiert wird; dann gilt {@code commit.gpgsign} auch gegen das Repo
     */
    @NonNull
    static SigningConfig neutralize(
            @NonNull final StoredConfig config,
            final boolean sign
    ) throws IOException {
        final SigningConfig result = new SigningConfig(config);
        if (!hasReadableFormat(config)) {
            result.replace(SECTION_GPG, KEY_FORMAT, GpgConfig.GpgFormat.SSH.toConfigValue());
        }
        if (!isBoolean(config, SECTION_COMMIT, KEY_GPG_SIGN)
                || sign && !config.getBoolean(SECTION_COMMIT, null, KEY_GPG_SIGN, false)) {
            result.replace(SECTION_COMMIT, KEY_GPG_SIGN, Boolean.TRUE.toString());
        }
        if (!isBoolean(config, SECTION_TAG, KEY_GPG_SIGN)) {
            result.replace(SECTION_TAG, KEY_GPG_SIGN, Boolean.FALSE.toString());
        }
        if (!isBoolean(config, SECTION_TAG, KEY_FORCE_SIGN)) {
            result.replace(SECTION_TAG, KEY_FORCE_SIGN, Boolean.FALSE.toString());
        }
        if (!result.changes.isEmpty()) {
            config.save();
        }
        return result;
    }

    /** Schreibt die ersetzten Werte zurück. */
    void restore() throws IOException {
        if (changes.isEmpty()) {
            return;
        }
        for (final Change change : changes) {
            if (change.before() == null) {
                config.unset(change.section(), null, change.name());
            } else {
                config.setString(change.section(), null, change.name(), change.before());
            }
        }
        config.save();
    }

    private void replace(
            final String section,
            final String name,
            final String value
    ) {
        final boolean ownEntry = config.getNames(section, null).stream().anyMatch(name::equalsIgnoreCase);
        changes.add(new Change(section, name, ownEntry ? config.getString(section, null, name) : null));
        config.setString(section, null, name, value);
    }

    private static boolean hasReadableFormat(
            final Config config
    ) {
        try {
            config.getEnum(GpgConfig.GpgFormat.values(), SECTION_GPG, null, KEY_FORMAT, GpgConfig.GpgFormat.OPENPGP);
            return true;
        } catch (final IllegalArgumentException unknown) {
            return false;
        }
    }

    private static boolean isBoolean(
            final Config config,
            final String section,
            final String name
    ) {
        try {
            config.getBoolean(section, null, name, false);
            return true;
        } catch (final IllegalArgumentException unreadable) {
            return false;
        }
    }
}
