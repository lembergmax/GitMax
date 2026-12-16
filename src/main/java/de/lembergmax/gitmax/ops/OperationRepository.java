package de.lembergmax.gitmax.ops;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.lembergmax.gitmax.domain.model.CloneRequest;
import de.lembergmax.gitmax.git.PartialClone;
import de.lembergmax.gitmax.git.RepoOrigins;
import de.lembergmax.gitmax.storage.PersistentCloneJournal;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Die Schnittstelle der Oberfläche zu den Git-Vorgängen: reiht Vorgänge ein, startet den
 * Vordergrunddienst und stellt den Stand als {@link LiveData} bereit.
 */
public final class OperationRepository {

    private final Context context;
    private final OperationQueue queue;
    private final PersistentCloneJournal clones;
    private final Executor io;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private final MutableLiveData<List<OperationEntry>> entries = new MutableLiveData<>();

    public OperationRepository(
            @NonNull final Context context,
            @NonNull final OperationQueue queue,
            @NonNull final PersistentCloneJournal clones,
            @NonNull final Executor io
    ) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
        this.queue = Objects.requireNonNull(queue, "queue");
        this.clones = Objects.requireNonNull(clones, "clones");
        this.io = Objects.requireNonNull(io, "io");
        entries.setValue(queue.snapshot());
        queue.addListener(changed -> requestRefresh());
    }

    /** Alle Vorgänge, älteste zuerst. */
    @NonNull
    public LiveData<List<OperationEntry>> entries() {
        return entries;
    }

    /** Die Warteschlange selbst, für den Dienst. */
    @NonNull
    OperationQueue queue() {
        return queue;
    }

    /** Reiht den Vorgang ein und sorgt dafür, dass der Vordergrunddienst läuft. */
    public void enqueue(
            @NonNull final Operation operation
    ) {
        Objects.requireNonNull(operation, "operation");
        io.execute(() -> {
            queue.enqueue(operation);
            GitOperationService.start(context);
        });
    }

    public void cancel(
            final long id
    ) {
        io.execute(() -> queue.cancel(id));
    }

    public void cancelAll() {
        io.execute(queue::cancelAll);
    }

    /**
     * Stellt einen gescheiterten Vorgang erneut ein. Ein abgebrochener Klon setzt dabei fort, was schon geladen ist; nach einem
     * Neustart der App (der Vorgang selbst ist dann nicht mehr bekannt) kommt sein Auftrag aus dem Klon-Journal.
     */
    public void retry(
            @NonNull final OperationEntry entry
    ) {
        io.execute(() -> {
            if (queue.retry(entry.id()).isPresent()) {
                GitOperationService.start(context);
            } else if (entry.kind() == OperationKind.CLONE) {
                enqueueResume(new File(entry.directory()));
            }
        });
    }

    public void clearFinished() {
        io.execute(queue::clearFinished);
    }

    public boolean canRetry(
            @NonNull final OperationEntry entry
    ) {
        return queue.canRetry(entry.id()) || isNewestPausedClone(entry);
    }

    /** {@code true}, wenn der Vorgang ein Klon ist, der sich fortsetzen lässt (statt von vorn zu beginnen). */
    public boolean canResume(
            @NonNull final OperationEntry entry
    ) {
        return entry.kind() == OperationKind.CLONE && entry.state().isFinished()
                && PartialClone.isResumable(new File(entry.directory()));
    }

    /** Setzt den pausierten Klon in {@code target} fort; tut nichts, wenn dort schon ein Vorgang wartet oder läuft. */
    public void resumeClone(
            @NonNull final File target
    ) {
        io.execute(() -> enqueueResume(target));
    }

    /**
     * Löscht einen pausierten Klon samt Ordner. {@code done} läuft danach auf dem Hauptthread, mit {@code false}, wenn sich der
     * Ordner nicht ganz löschen ließ.
     */
    public void discardClone(
            @NonNull final File target,
            @NonNull final Consumer<Boolean> done
    ) {
        io.execute(() -> {
            boolean removed = false;
            try {
                if (PartialClone.isPartial(target) && !hasActive(target)) {
                    clones.discard(target);
                    removed = true;
                }
            } catch (final IOException cannotDelete) {
                // Ein Rest bleibt liegen; die Oberfläche meldet es, der Nutzer kann den Ordner von Hand löschen.
            } finally {
                final boolean result = removed;
                main.post(() -> done.accept(result));
            }
        });
    }

    /** Wie {@link #resumeClone(File)}, aber sofort auf dem aufrufenden Thread (für den Dienst). */
    void resumeCloneNow(
            @NonNull final File target
    ) {
        enqueueResume(target);
    }

    /** Liest Journal und Repo-Konfiguration; auf dem Hauptthread nur für einen einzelnen Aufruf nach einem Tipp. */
    private void enqueueResume(
            final File target
    ) {
        if (!PartialClone.isPartial(target) || hasActive(target)) {
            return;
        }
        final Optional<CloneRequest> request = clones.pausedAt(target).or(() -> RepoOrigins.originOf(target)
                .map(url -> new CloneRequest(url, target, null, false, false)));
        if (request.isPresent()) {
            queue.enqueue(Operations.clone(request.get()));
            GitOperationService.start(context);
        }
    }

    /** Ob für den Ordner ein Vorgang wartet oder läuft. */
    public boolean hasActive(
            @NonNull final File target
    ) {
        final String path = target.getAbsolutePath();
        for (final OperationEntry entry : queue.snapshot()) {
            if (!entry.state().isFinished() && path.equals(entry.directory())) {
                return true;
            }
        }
        return false;
    }

    /** Nur der jüngste Klon eines Ordners bietet „Fortsetzen“ an, sonst stünde der Knopf an jedem früheren Versuch. */
    private boolean isNewestPausedClone(
            final OperationEntry entry
    ) {
        if (!canResume(entry)) {
            return false;
        }
        for (final OperationEntry other : queue.snapshot()) {
            if (other.id() > entry.id() && other.kind() == OperationKind.CLONE && other.directory().equals(entry.directory())) {
                return false;
            }
        }
        return !hasActive(new File(entry.directory()));
    }

    /** Liest den Stand erst auf dem Hauptthread, damit nie ein älterer Stand einen neueren überschreibt. */
    private void requestRefresh() {
        if (refreshPending.compareAndSet(false, true)) {
            main.post(() -> {
                refreshPending.set(false);
                entries.setValue(queue.snapshot());
            });
        }
    }
}
