package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Alles, was eine Sicherung der Einstellungen trägt. Geheimnisse gehören nie dazu: Ein {@link Account} kennt seinen Token
 * nicht, SSH-Schlüssel fehlen ganz.
 *
 * @param preferences    Einstellungen der App als Ganzes, Name auf Wert
 * @param workspaceRoots Pfade der Arbeitsordner in ihrer Reihenfolge
 * @param defaultRoot    Pfad des Standard-Zielordners, leer ohne Arbeitsordner
 * @param accounts       verknüpfte Konten
 * @param repos          Repos mit eigenen Einstellungen
 */
public record SettingsSnapshot(
        @NonNull Map<String, String> preferences,
        @NonNull List<String> workspaceRoots,
        @NonNull String defaultRoot,
        @NonNull List<Account> accounts,
        @NonNull List<RepoPreferences> repos
) {

    public SettingsSnapshot {
        preferences = Map.copyOf(Objects.requireNonNull(preferences, "preferences"));
        workspaceRoots = List.copyOf(Objects.requireNonNull(workspaceRoots, "workspaceRoots"));
        Objects.requireNonNull(defaultRoot, "defaultRoot");
        accounts = List.copyOf(Objects.requireNonNull(accounts, "accounts"));
        repos = List.copyOf(Objects.requireNonNull(repos, "repos"));
    }

    /** {@code true}, solange weder ein Arbeitsordner noch ein Konto eingerichtet ist. */
    public boolean isBlank() {
        return workspaceRoots.isEmpty() && accounts.isEmpty();
    }
}
