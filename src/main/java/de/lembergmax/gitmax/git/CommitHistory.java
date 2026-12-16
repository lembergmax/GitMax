package de.lembergmax.gitmax.git;

import androidx.annotation.NonNull;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevWalk;

import java.io.File;
import java.io.IOException;
import java.util.Objects;

/** Fragt, ob ein Commit in der Geschichte eines anderen liegt. */
public final class CommitHistory {

    private CommitHistory() {
    }

    /**
     * @return {@code true}, wenn {@code commit} der Commit {@code tip} selbst oder einer seiner Vorfahren ist; {@code false} auch,
     * wenn {@code tip} hier unbekannt ist (noch nicht abgerufen) oder sich nichts lesen lässt
     */
    public static boolean contains(
            @NonNull final File repo,
            @NonNull final String tip,
            @NonNull final String commit
    ) {
        Objects.requireNonNull(repo, "repo");
        Objects.requireNonNull(tip, "tip");
        Objects.requireNonNull(commit, "commit");
        try (Git git = Git.open(repo)) {
            final Repository repository = git.getRepository();
            final ObjectId tipId = ObjectId.fromString(tip);
            if (!repository.getObjectDatabase().has(tipId)) {
                return false;
            }
            try (RevWalk walk = new RevWalk(repository)) {
                return walk.isMergedInto(walk.parseCommit(ObjectId.fromString(commit)), walk.parseCommit(tipId));
            }
        } catch (final IOException | IllegalArgumentException unreadable) {
            return false;
        }
    }
}
