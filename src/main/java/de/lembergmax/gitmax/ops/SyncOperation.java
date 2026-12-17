package de.lembergmax.gitmax.ops;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.SyncChanges;
import de.lembergmax.gitmax.domain.model.CommitRequest;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.PushRequest;
import de.lembergmax.gitmax.domain.model.UpdateOutcome;
import de.lembergmax.gitmax.domain.model.UpdateRequest;
import de.lembergmax.gitmax.domain.model.WorkingTree;
import de.lembergmax.gitmax.git.GitEngine;
import de.lembergmax.gitmax.git.GitProgress;

import java.io.File;
import java.util.Objects;

/**
 * „Synchronisieren“: auf Wunsch alle Änderungen committen, nach der Strategie des Repos aktualisieren und pushen, was noch auf
 * keinem Server liegt. Ein Konflikt bleibt wie beim Aktualisieren zum Lösen stehen, dann wird nichts gepusht. Gepusht wird nie
 * erzwungen.
 *
 * <p>Der Commit-Schritt läuft je Vorgang höchstens einmal: Die Warteschlange wiederholt dieselbe Instanz, und ein „Erneut
 * versuchen“ nach gescheitertem Holen oder Pushen darf nichts committen, was der Nutzer beim Bestätigen nicht gesehen hat.</p>
 */
final class SyncOperation implements Operation {

    private final File repo;
    private final UpdateRequest.Strategy strategy;
    @Nullable
    private final CommitRequest commit;
    /** Der Commit-Schritt ist durch (mit oder ohne neuen Commit). */
    private volatile boolean commitDone;
    /** Dieser Vorgang hat einen Commit angelegt. */
    private volatile boolean committed;

    SyncOperation(
            @NonNull final File repo,
            @NonNull final UpdateRequest.Strategy strategy,
            @Nullable final CommitRequest commit
    ) {
        this.repo = Objects.requireNonNull(repo, "repo");
        this.strategy = Objects.requireNonNull(strategy, "strategy");
        this.commit = commit;
    }

    @NonNull
    @Override
    public OperationKind kind() {
        return OperationKind.SYNC;
    }

    @NonNull
    @Override
    public String title() {
        return repo.getName();
    }

    @NonNull
    @Override
    public File directory() {
        return repo;
    }

    @NonNull
    @Override
    public OperationOutcome execute(
            @NonNull final GitEngine engine,
            @NonNull final GitProgress progress
    ) throws GitFailureException {
        // Vor dem ersten Schritt und bei jedem Versuch: Sonst committete ein Sync mitten in einen Merge oder auf losen HEAD.
        engine.requireSyncable(repo);
        commitOnce(engine, progress);
        stopIfCancelled(progress);
        final UpdateOutcome updated = update(engine, progress);
        stopIfCancelled(progress);
        // Ohne eigene Commits kein Push: Er bräuchte Schreibrecht, auch wenn es nichts zu schicken gibt.
        final boolean push = engine.hasUnpushedCommits(repo);
        if (push) {
            engine.push(new PushRequest(repo, false, false), progress);
        }
        final boolean changed = committed || push || updated == UpdateOutcome.FAST_FORWARDED
                || updated == UpdateOutcome.MERGED || updated == UpdateOutcome.REBASED;
        return changed ? OperationOutcome.SYNCED : OperationOutcome.UP_TO_DATE;
    }

    private void commitOnce(
            final GitEngine engine,
            final GitProgress progress
    ) throws GitFailureException {
        if (commit == null || commitDone) {
            return;
        }
        stopIfCancelled(progress);
        progress.onProgress(GitProgress.Phase.WORKING, GitProgress.UNKNOWN);
        final WorkingTree tree = engine.status(repo);
        if (SyncChanges.count(repo, tree) > 0) {
            engine.stage(repo, SyncChanges.toStage(repo, tree));
            try {
                engine.commit(commit);
                committed = true;
            } catch (final GitFailureException failure) {
                // Nach dem Vormerken kann nichts übrig sein (etwa nur Zeilenenden geändert); dann gibt es nichts zu committen.
                if (failure.kind() != GitFailureKind.NOTHING_TO_COMMIT) {
                    throw failure;
                }
            }
        }
        commitDone = true;
    }

    private UpdateOutcome update(
            final GitEngine engine,
            final GitProgress progress
    ) throws GitFailureException {
        try {
            return engine.update(new UpdateRequest(repo, strategy, UpdateRequest.ConflictPolicy.LEAVE, false), progress);
        } catch (final GitFailureException failure) {
            // „Nur vorspulen“ scheitert an auseinandergelaufenen Ständen jedes Mal; das braucht eine eigene Erklärung.
            if (strategy == UpdateRequest.Strategy.FAST_FORWARD_ONLY && failure.kind() == GitFailureKind.NOT_FAST_FORWARD) {
                throw new GitFailureException(GitFailureKind.DIVERGED_FAST_FORWARD_ONLY, failure.getMessage(), failure);
            }
            throw failure;
        }
    }

    private static void stopIfCancelled(
            final GitProgress progress
    ) throws GitFailureException {
        if (progress.isCancelled()) {
            throw new GitFailureException(GitFailureKind.CANCELLED, "Cancelled", null);
        }
    }
}
