package de.lembergmax.gitmax.ops;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.CiRun;

import java.io.File;
import java.util.List;
import java.util.Objects;

/**
 * Die neu gescheiterten CI-Läufe eines Repos, die noch zu melden sind.
 *
 * @param repo   Ordner des Repos
 * @param since  Stand der Einschaltung, zu dem sie gehören
 * @param runs   mindestens ein Lauf, neueste zuerst wie vom Anbieter
 */
public record CiAlert(
        @NonNull File repo,
        long since,
        @NonNull List<CiRun> runs
) {

    public CiAlert {
        Objects.requireNonNull(repo, "repo");
        runs = List.copyOf(Objects.requireNonNull(runs, "runs"));
        if (runs.isEmpty()) {
            throw new IllegalArgumentException("An alert needs a run");
        }
    }
}
