package de.lembergmax.gitmax.download;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.lembergmax.gitmax.domain.DownloadName;
import de.lembergmax.gitmax.domain.model.DownloadPlan;
import de.lembergmax.gitmax.ops.NetworkPolicy;
import de.lembergmax.gitmax.provider.ProviderException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Die Downloads der App, einer nach dem anderen. Sie gehören zum Prozess, nicht zu einem Bildschirm: Wer die Seite verlässt und
 * wiederkommt, sieht denselben Stand. Methoden sind von jedem Thread aus sicher; Zuhörer werden auf dem Thread gerufen, der die
 * Änderung auslöst.
 */
public final class ReleaseDownloads {

    /** Liefert die Angaben zum Laden erst, wenn der Download an der Reihe ist (dabei wird der Token gelesen). */
    public interface PlanSource {

        @NonNull
        DownloadPlan plan() throws ProviderException;
    }

    /**
     * Ein Auftrag.
     *
     * @param key      unterscheidet die Datei von allen anderen, auch über Repos hinweg
     * @param fileName vorgeschlagener, noch nicht bereinigter Dateiname
     * @param source   Angaben zum Laden
     */
    public record Job(
            @NonNull String key,
            @NonNull String fileName,
            @NonNull PlanSource source
    ) {

        public Job {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(fileName, "fileName");
            Objects.requireNonNull(source, "source");
        }
    }

    /** Wo ein Download steht. */
    public enum Phase {
        QUEUED,
        RUNNING,
        DONE,
        FAILED,
        CANCELLED;

        public boolean isFinished() {
            return this == DONE || this == FAILED || this == CANCELLED;
        }
    }

    /**
     * Stand eines Downloads.
     *
     * @param name     Dateiname, nach {@link Phase#DONE} der, unter dem die Datei wirklich steht
     * @param done     geladene Bytes
     * @param total    Gesamtgröße, -1 wenn unbekannt
     * @param sha256   berechnete Prüfsumme nach {@link Phase#DONE}, sonst leer
     * @param verified die Prüfsumme stimmt mit der des Anbieters überein
     * @param failure  Grund bei {@link Phase#FAILED}
     */
    public record Status(
            @NonNull String key,
            @NonNull String name,
            @NonNull Phase phase,
            long done,
            long total,
            @NonNull String sha256,
            boolean verified,
            @Nullable DownloadException.Kind failure
    ) {
    }

    private static final long PROGRESS_INTERVAL_NANOS = 300_000_000L;
    private static final long UNKNOWN = -1L;

    /** Ein Auftrag samt seinem Stand; nur unter der Sperre des Objekts verändert. */
    private static final class Entry {

        private final Job job;
        private final boolean allowMetered;
        private final Cancellation cancellation = new Cancellation();
        private Status status;
        private boolean reported;
        /** {@link System#nanoTime} darf negativ sein: Null als Anfangswert hielte dann jeden Fortschritt zurück. */
        private long notifiedAt = System.nanoTime() - PROGRESS_INTERVAL_NANOS;

        private Entry(
                final Job job,
                final boolean allowMetered
        ) {
            this.job = job;
            this.allowMetered = allowMetered;
            this.status = status(job.key(), DownloadName.clean(job.fileName()), Phase.QUEUED, 0L, UNKNOWN);
        }
    }

    private final AssetDownload download;
    private final DownloadSink sink;
    private final NetworkPolicy network;
    private final Executor worker;
    private final Executor closer;
    private final Runnable onQueued;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /**
     * @param worker   führt die Downloads aus, mit genau einem Thread
     * @param closer   beendet abgebrochene Verbindungen abseits des Hauptthreads
     * @param onQueued läuft auf dem aufrufenden Thread, sobald ein Auftrag angenommen ist (startet den Vordergrunddienst)
     */
    public ReleaseDownloads(
            @NonNull final AssetDownload download,
            @NonNull final DownloadSink sink,
            @NonNull final NetworkPolicy network,
            @NonNull final Executor worker,
            @NonNull final Executor closer,
            @NonNull final Runnable onQueued
    ) {
        this.download = Objects.requireNonNull(download, "download");
        this.sink = Objects.requireNonNull(sink, "sink");
        this.network = Objects.requireNonNull(network, "network");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.closer = Objects.requireNonNull(closer, "closer");
        this.onQueued = Objects.requireNonNull(onQueued, "onQueued");
        // Vor dem ersten Auftrag: Der eine Thread arbeitet der Reihe nach.
        worker.execute(sink::discardInterrupted);
    }

    /**
     * Nimmt einen Auftrag an; läuft oder wartet für dieselbe Datei schon einer, geschieht nichts.
     *
     * @param allowMetered „Trotzdem laden“: auch über ein Netz, das „Nur im WLAN“ sonst ausschließt
     */
    public void enqueue(
            @NonNull final Job job,
            final boolean allowMetered
    ) {
        final Entry entry = new Entry(Objects.requireNonNull(job, "job"), allowMetered);
        synchronized (this) {
            final Entry present = entries.get(job.key());
            if (present != null && !present.status.phase().isFinished()) {
                return;
            }
            entries.remove(job.key());
            entries.put(job.key(), entry);
        }
        onQueued.run();
        changed();
        worker.execute(() -> run(entry));
    }

    public void cancel(
            @NonNull final String key
    ) {
        final Entry entry;
        synchronized (this) {
            entry = entries.get(key);
            if (entry == null || entry.status.phase().isFinished()) {
                return;
            }
            entry.cancellation.cancel();
            entry.status = status(key, entry.status.name(), Phase.CANCELLED, 0L, UNKNOWN);
        }
        changed();
        closer.execute(entry.cancellation::disconnect);
    }

    public void cancelAll() {
        final List<String> keys;
        synchronized (this) {
            keys = new ArrayList<>(entries.keySet());
        }
        keys.forEach(this::cancel);
    }

    @NonNull
    public synchronized Optional<Status> status(
            @NonNull final String key
    ) {
        return Optional.ofNullable(entries.get(key)).map(entry -> entry.status);
    }

    /** Die wartenden und laufenden Downloads, der laufende zuerst. */
    @NonNull
    public synchronized List<Status> active() {
        return entries.values().stream()
                .map(entry -> entry.status)
                .filter(status -> !status.phase().isFinished())
                .sorted((first, second) -> Boolean.compare(second.phase() == Phase.RUNNING, first.phase() == Phase.RUNNING))
                .toList();
    }

    /** Die seit dem letzten Aufruf beendeten Downloads, jeder nur einmal (für die Abschluss-Meldung). */
    @NonNull
    public synchronized List<Status> takeFinished() {
        final List<Status> finished = new ArrayList<>();
        for (final Entry entry : entries.values()) {
            if (entry.status.phase().isFinished() && !entry.reported) {
                entry.reported = true;
                finished.add(entry.status);
            }
        }
        return finished;
    }

    public void addListener(
            @NonNull final Runnable listener
    ) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }

    public void removeListener(
            @NonNull final Runnable listener
    ) {
        listeners.remove(listener);
    }

    private void run(
            final Entry entry
    ) {
        if (entry.cancellation.isCancelled()) {
            return;
        }
        final String key = entry.job.key();
        final String name = entry.status.name();
        if (!entry.allowMetered && !network.allowsNow()) {
            finish(entry, failed(key, name, DownloadException.Kind.METERED));
            return;
        }
        update(entry, status(key, name, Phase.RUNNING, 0L, UNKNOWN));
        Status outcome = failed(key, name, DownloadException.Kind.UNEXPECTED);
        try {
            final AssetDownload.Result saved = download.fetch(entry.job.source().plan(), sink,
                    (done, total) -> progress(entry, done, total), entry.cancellation);
            outcome = new Status(key, saved.fileName(), Phase.DONE, saved.bytes(), saved.bytes(), saved.sha256(), saved.verified(),
                    null);
        } catch (final ProviderException failure) {
            outcome = failed(key, name, kindOf(failure));
        } catch (final DownloadException failure) {
            outcome = failure.kind() == DownloadException.Kind.CANCELLED
                    ? status(key, name, Phase.CANCELLED, 0L, UNKNOWN)
                    : failed(key, name, failure.kind());
        } finally {
            // Auch nach einem Error zurückmelden, sonst drehte die Anzeige für immer.
            finish(entry, outcome);
        }
    }

    private void progress(
            final Entry entry,
            final long done,
            final long total
    ) {
        final long now = System.nanoTime();
        synchronized (this) {
            if (entry.cancellation.isCancelled() || now - entry.notifiedAt < PROGRESS_INTERVAL_NANOS) {
                return;
            }
            entry.notifiedAt = now;
            entry.status = status(entry.job.key(), entry.status.name(), Phase.RUNNING, done, total);
        }
        changed();
    }

    private void update(
            final Entry entry,
            final Status next
    ) {
        synchronized (this) {
            if (entry.cancellation.isCancelled()) {
                return;
            }
            entry.status = next;
        }
        changed();
    }

    private void finish(
            final Entry entry,
            final Status outcome
    ) {
        synchronized (this) {
            // Kam der Abbruch erst, als die Datei schon gespeichert war, gilt „gespeichert“: Sie ist ja da.
            if (entry.cancellation.isCancelled() && outcome.phase() != Phase.DONE) {
                return;
            }
            entry.status = outcome;
        }
        changed();
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }

    private static Status status(
            final String key,
            final String name,
            final Phase phase,
            final long done,
            final long total
    ) {
        return new Status(key, name, phase, done, total, "", false, null);
    }

    private static Status failed(
            final String key,
            final String name,
            final DownloadException.Kind kind
    ) {
        return new Status(key, name, Phase.FAILED, 0L, UNKNOWN, "", false, kind);
    }

    private static DownloadException.Kind kindOf(
            final ProviderException failure
    ) {
        switch (failure.kind()) {
            case UNAUTHORIZED:
            case FORBIDDEN:
                return DownloadException.Kind.ACCESS;
            case NOT_FOUND:
                return DownloadException.Kind.NOT_FOUND;
            case RATE_LIMITED:
                return DownloadException.Kind.RATE_LIMITED;
            case NETWORK:
                return DownloadException.Kind.NETWORK;
            case SERVER:
                return DownloadException.Kind.SERVER;
            default:
                return DownloadException.Kind.UNEXPECTED;
        }
    }
}
