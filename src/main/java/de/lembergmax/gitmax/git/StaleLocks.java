package de.lembergmax.gitmax.git;

import androidx.annotation.NonNull;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Räumt Sperrdateien ({@code *.lock}) weg, die ein abgebrochener Git-Vorgang im Git-Ordner eines Repos zurückgelassen hat.
 *
 * <p>JGit legt für jede Änderung an Index, Refs oder Konfiguration zuerst {@code name.lock} an und benennt sie am Ende um.
 * Stirbt der Prozess dazwischen (Absturz, Android beendet die App, leerer Akku), bleibt die Datei liegen, und jeder weitere
 * Vorgang im Repo scheitert mit „Cannot lock“, bis jemand sie von Hand löscht.</p>
 *
 * <p>Weg kommen nur Sperren, die älter sind als der laufende App-Prozess: Eine jüngere kann dieser Prozess selbst halten. Jedes
 * Repo wird deshalb je Prozess nur einmal geprüft, beim ersten Öffnen; später entstehende Sperren sind nie älter als der
 * Prozess. Bewusst in Kauf genommen: Arbeitet eine andere Git-App (etwa Termux) seit vor dem Start von GitMax noch im selben
 * Repo, verliert sie ihre Sperre.</p>
 */
public final class StaleLocks {

    private static final String LOCK_SUFFIX = ".lock";

    /** Objektordner enthalten keine Sperren von JGit, aber oft Tausende Dateien; sie werden übersprungen. */
    private static final String OBJECTS_DIRECTORY = "objects";

    /** Git-Ordner, die dieser Prozess schon geprüft hat. */
    private static final Set<String> checkedGitDirectories = ConcurrentHashMap.newKeySet();

    /** Start des Prozesses in Millisekunden seit 1970; {@code 0}, solange nicht eingerichtet (dann wird nichts gelöscht). */
    private static volatile long processStartMillis;

    private StaleLocks() {
    }

    /** Merkt sich den Start des App-Prozesses; vorher löscht {@link #removeOnce(File)} nichts. */
    static void install(
            final long processStart
    ) {
        processStartMillis = processStart;
    }

    /** Entfernt beim ersten Aufruf je Git-Ordner alle Sperren, die älter sind als der App-Prozess. */
    static void removeOnce(
            @NonNull final File gitDirectory
    ) {
        Objects.requireNonNull(gitDirectory, "gitDirectory");
        final long cutoff = processStartMillis;
        if (cutoff <= 0L || !checkedGitDirectories.add(gitDirectory.getAbsolutePath())) {
            return;
        }
        removeOlderThan(gitDirectory, cutoff);
    }

    /**
     * Entfernt alle Sperrdateien unter {@code gitDirectory} (ohne Objektordner), die vor {@code cutoffMillis} zuletzt geändert
     * wurden.
     *
     * @return die entfernten Dateien
     */
    @NonNull
    static List<File> removeOlderThan(
            @NonNull final File gitDirectory,
            final long cutoffMillis
    ) {
        final List<File> removed = new ArrayList<>();
        removeIn(gitDirectory, cutoffMillis, removed);
        return removed;
    }

    private static void removeIn(
            final File directory,
            final long cutoffMillis,
            final List<File> removed
    ) {
        final File[] children = directory.listFiles();
        if (children == null) {
            return;
        }
        for (final File child : children) {
            if (child.isDirectory()) {
                if (!OBJECTS_DIRECTORY.equals(child.getName())) {
                    removeIn(child, cutoffMillis, removed);
                }
            } else if (isStale(child, cutoffMillis) && child.delete()) {
                removed.add(child);
            }
        }
    }

    private static boolean isStale(
            final File file,
            final long cutoffMillis
    ) {
        // 0 heißt: Zeitpunkt nicht lesbar. Dann lieber stehen lassen als eine womöglich frische Sperre löschen.
        final long modified = file.lastModified();
        return file.getName().endsWith(LOCK_SUFFIX) && modified > 0L && modified < cutoffMillis;
    }
}
