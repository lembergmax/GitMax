package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * Die in GitMax gemerkten Einstellungen eines Repos, wie sie in eine Sicherung wandern.
 *
 * @param path            absoluter Pfad des Repos
 * @param identity        eigene Commit-Identität; {@code null}, wenn die des Kontos gilt
 * @param strategy        wie beim Aktualisieren zusammengeführt wird
 * @param backgroundFetch ob der Abruf im Hintergrund das Repo mitnimmt
 * @param ciAlert         ob rote CI-Läufe gemeldet werden
 */
public record RepoPreferences(
        @NonNull String path,
        @Nullable CommitIdentity identity,
        @NonNull UpdateRequest.Strategy strategy,
        boolean backgroundFetch,
        boolean ciAlert
) {

    public RepoPreferences {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(strategy, "strategy");
    }

    /** {@code true}, wenn nichts von dem abweicht, was auch ohne Merken gilt. */
    public boolean isDefault() {
        return identity == null && strategy == UpdateRequest.Strategy.MERGE && backgroundFetch && !ciAlert;
    }
}
