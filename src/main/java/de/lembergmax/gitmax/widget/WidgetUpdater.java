package de.lembergmax.gitmax.widget;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationQueue;
import de.lembergmax.gitmax.repository.LocalRepoRepository;
import de.lembergmax.gitmax.storage.WorkspaceStore;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * Hält das Widget aktuell, ohne eigenen Takt: nach beendeten Vorgängen, nach dem Abruf im Hintergrund, beim Verlassen der App
 * und beim Hinzufügen. Liegt kein Widget auf dem Startbildschirm, wird nichts gelesen. Mehrere Anfragen während eines
 * Durchgangs werden zu einem weiteren zusammengefasst.
 */
public final class WidgetUpdater {

    private final Context context;
    private final WidgetRepoReader reader;
    private final BooleanSupplier hideRepos;
    private final Executor executor;
    private final Object lock = new Object();
    /** Wer nach dem nächsten Durchgang benachrichtigt werden will; hält {@code lock}. */
    private final List<Runnable> waiting = new ArrayList<>();
    private boolean scheduled;
    /** Die Vorgänge, die zuletzt noch offen waren; hält {@code lock}. */
    private Set<Long> open = new HashSet<>();

    /**
     * @param executor  ein einzelner Arbeits-Thread; das Lesen aller Repos blockiert
     * @param hideRepos ob das Widget keine Repos nennen darf (App-Sperre)
     */
    public WidgetUpdater(
            @NonNull final Context context,
            @NonNull final WorkspaceStore workspace,
            @NonNull final LocalRepoRepository repos,
            @NonNull final OperationQueue queue,
            @NonNull final Executor executor,
            @NonNull final BooleanSupplier hideRepos
    ) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
        this.reader = new WidgetRepoReader(workspace, repos, queue);
        this.executor = Objects.requireNonNull(executor, "executor");
        this.hideRepos = Objects.requireNonNull(hideRepos, "hideRepos");
    }

    /** Für die Warteschlange: aktualisiert, sobald ein Vorgang geendet hat (Fortschritt allein löst nichts aus). */
    public void onOperations(
            @NonNull final List<OperationEntry> entries
    ) {
        final Set<Long> now = entries.stream()
                .filter(entry -> !entry.state().isFinished())
                .map(OperationEntry::id)
                .collect(Collectors.toSet());
        final boolean finished;
        synchronized (lock) {
            finished = !now.containsAll(open);
            open = now;
        }
        if (finished) {
            requestRefresh(() -> {
            });
        }
    }

    /**
     * Aktualisiert im Hintergrund.
     *
     * @param done läuft danach, auch wenn das Lesen scheiterte
     */
    public void requestRefresh(
            @NonNull final Runnable done
    ) {
        synchronized (lock) {
            waiting.add(Objects.requireNonNull(done, "done"));
            if (scheduled) {
                return;
            }
            scheduled = true;
        }
        executor.execute(this::runScheduled);
    }

    /** Aktualisiert sofort auf dem aufrufenden Arbeits-Thread (Abruf im Hintergrund). */
    public synchronized void refreshNow() {
        final AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) {
            return;
        }
        final int[] widgets = manager.getAppWidgetIds(new ComponentName(context, RepoWidgetProvider.class));
        if (widgets.length == 0) {
            return;
        }
        final WidgetContent content = hideRepos.getAsBoolean() ? WidgetContent.HIDDEN : reader.read();
        manager.updateAppWidget(widgets, WidgetRenderer.render(context, content));
    }

    private void runScheduled() {
        final List<Runnable> batch;
        synchronized (lock) {
            scheduled = false;
            batch = new ArrayList<>(waiting);
            waiting.clear();
        }
        try {
            refreshNow();
        } finally {
            batch.forEach(Runnable::run);
        }
    }
}
