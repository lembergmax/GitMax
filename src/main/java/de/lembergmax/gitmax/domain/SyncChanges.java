package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.ChangedFile;
import de.lembergmax.gitmax.domain.model.WorkingTree;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Was „Synchronisieren“ committet: alle Änderungen samt neuer Dateien, ignorierte nicht. Ein nicht verfolgtes eigenes Repo im
 * Ordner bleibt außen vor; es käme sonst nur als Verweis (Gitlink) in den Commit, ohne seinen Inhalt.
 */
public final class SyncChanges {

    private SyncChanges() {
    }

    /** Die Pfade, die vor dem Commit vorzumerken sind (geändert, gelöscht, neu). */
    @NonNull
    public static List<String> toStage(
            @NonNull final File repo,
            @NonNull final WorkingTree tree
    ) {
        Objects.requireNonNull(repo, "repo");
        Objects.requireNonNull(tree, "tree");
        final List<String> paths = new ArrayList<>();
        for (final ChangedFile file : tree.unstaged()) {
            paths.add(file.path());
        }
        for (final ChangedFile file : tree.untracked()) {
            if (!isNestedRepo(repo, file.path())) {
                paths.add(file.path());
            }
        }
        return paths;
    }

    /** Wie viele Dateien der Commit umfasst; eine vorgemerkte und zugleich weiter veränderte zählt einmal. */
    public static int count(
            @NonNull final File repo,
            @NonNull final WorkingTree tree
    ) {
        final Set<String> paths = new LinkedHashSet<>(toStage(repo, tree));
        for (final ChangedFile file : tree.staged()) {
            paths.add(file.path());
        }
        return paths.size();
    }

    /** Die vorgeschlagene Commit-Nachricht; Englisch wie alle Standard-Commit-Nachrichten. */
    @NonNull
    public static String defaultMessage(
            final int files
    ) {
        return files == 1 ? "Update 1 file" : "Update " + files + " files";
    }

    private static boolean isNestedRepo(
            final File repo,
            final String path
    ) {
        return new File(new File(repo, path), ".git").exists();
    }
}
