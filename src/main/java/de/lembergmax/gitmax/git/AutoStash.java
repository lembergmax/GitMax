package de.lembergmax.gitmax.git;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.StashApplyFailureException;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.revwalk.RevCommit;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Der Stash, den „Zwischenspeichern und aktualisieren“ vor einem Merge oder Rebase anlegt, wenn ein Konflikt ihn blockiert.
 *
 * <p>Wie Gits {@code MERGE_AUTOSTASH}: Endet das Aktualisieren im Konflikt, merkt sich das Repo den Stash in
 * {@code .git/GITMAX_AUTOSTASH}; nach Fortsetzen, Überspringen oder Abbrechen wird er wieder angewendet, sobald kein Vorgang mehr
 * läuft. Vorher lagen die Änderungen still im Stash, und keine Meldung nannte sie.</p>
 */
final class AutoStash {

    private static final String MARKER_FILE = "GITMAX_AUTOSTASH";

    private AutoStash() {
    }

    /** Merkt sich {@code stash}, bis der Konflikt im Repo beendet ist. */
    static void remember(
            @NonNull final Repository repository,
            @NonNull final RevCommit stash
    ) throws IOException {
        Files.write(marker(repository).toPath(), stash.getName().getBytes(StandardCharsets.US_ASCII));
    }

    /**
     * Wendet den gemerkten Stash an und löscht ihn, wenn im Repo kein Merge, Rebase oder Cherry-pick mehr läuft. Es wird nur
     * einmal versucht: Stößt das Anwenden auf Konflikte, stehen Konfliktmarken in den Dateien (wie bei {@code git stash pop}),
     * und der Stash bleibt zusätzlich erhalten.
     *
     * @throws GitFailureException {@code CONFLICT}, wenn die Änderungen nur mit Konflikten zurückkamen
     */
    static void restoreIfDone(
            @NonNull final Git git
    ) throws GitFailureException, GitAPIException, IOException {
        final Repository repository = git.getRepository();
        final File marker = marker(repository);
        if (!marker.isFile() || repository.getRepositoryState() != RepositoryState.SAFE) {
            return;
        }
        final String stashId = new String(Files.readAllBytes(marker.toPath()), StandardCharsets.US_ASCII).trim();
        Files.delete(marker.toPath());
        int index = 0;
        for (final RevCommit stash : git.stashList().call()) {
            if (stash.getName().equals(stashId)) {
                apply(git, stashId, index);
                return;
            }
            index += 1;
        }
    }

    /**
     * Wie {@link #restoreIfDone}, nach einem gelungenen Commit oder Reset, der den Merge beendet hat. Ein Zusammenstoß ist dort kein
     * Fehler des Aufrufers: Der Commit oder Reset ist geschehen, die Konflikte stehen sichtbar im Arbeitsbaum, der Stash bleibt.
     */
    static void restoreAfterSuccess(
            @NonNull final Git git
    ) throws GitAPIException, IOException {
        try {
            restoreIfDone(git);
        } catch (final GitFailureException clash) {
            // Gewollt still: siehe Javadoc; der Arbeitsbaum zeigt die Konflikte, der Stash liegt unter Erweitert › Stash.
        }
    }

    /**
     * Vergisst eine Markierung, die kein Ende mehr findet (der Konflikt endete auf einem anderen Weg, etwa außerhalb der App).
     * Der Stash selbst bleibt in der Liste.
     */
    static void forget(
            @NonNull final Repository repository
    ) throws IOException {
        Files.deleteIfExists(marker(repository).toPath());
    }

    private static void apply(
            final Git git,
            final String stashId,
            final int index
    ) throws GitFailureException, GitAPIException {
        try {
            git.stashApply().setStashRef(stashId).call();
        } catch (final StashApplyFailureException clash) {
            throw new GitFailureException(GitFailureKind.CONFLICT,
                    "The changes stashed before the update clashed when they were put back; they also remain in the stash", clash);
        }
        git.stashDrop().setStashRef(index).call();
    }

    private static File marker(
            final Repository repository
    ) {
        return new File(repository.getDirectory(), MARKER_FILE);
    }
}
