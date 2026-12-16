package de.lembergmax.gitmax.ops;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.BranchInfo;
import de.lembergmax.gitmax.domain.model.LocalRepo;
import de.lembergmax.gitmax.git.GitAdvanced;
import de.lembergmax.gitmax.git.GitEngine;
import de.lembergmax.gitmax.git.GitProgress;
import de.lembergmax.gitmax.git.PartialClone;
import de.lembergmax.gitmax.repository.LocalRepoRepository;
import de.lembergmax.gitmax.storage.KeyValueStore;
import de.lembergmax.gitmax.storage.RepoSettingsStore;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Ein Durchgang „Abruf im Hintergrund“: holt für jedes Repo den neuen Stand vom Server und nennt die, deren Branch dadurch
 * zurückliegt. Zusammengeführt wird nichts.
 *
 * <p>Die Vorgänge laufen bewusst nicht über die Warteschlange: Die startete den Vordergrunddienst, was aus dem Hintergrund nicht
 * erlaubt ist. Damit sich beide nicht in die Quere kommen, wird jeder Ordner in der Warteschlange reserviert. Fehler bleiben
 * still; der nächste Durchgang versucht es wieder.
 */
public final class BackgroundFetch {

    /** Android bricht einen Durchgang nach rund zehn Minuten ab; der nächste macht nach diesem Repo weiter. */
    private static final String CURSOR_KEY = "background_fetch.cursor";

    /** Der Stand, dem der aktuelle Branch folgt. */
    private record Upstream(String tip, int behind) {
    }

    private final LocalRepoRepository repos;
    private final RepoSettingsStore settings;
    private final GitEngine engine;
    private final GitAdvanced advanced;
    private final OperationQueue queue;
    private final KeyValueStore store;

    public BackgroundFetch(
            @NonNull final LocalRepoRepository repos,
            @NonNull final RepoSettingsStore settings,
            @NonNull final GitEngine engine,
            @NonNull final GitAdvanced advanced,
            @NonNull final OperationQueue queue,
            @NonNull final KeyValueStore store
    ) {
        this.repos = Objects.requireNonNull(repos, "repos");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.advanced = Objects.requireNonNull(advanced, "advanced");
        this.queue = Objects.requireNonNull(queue, "queue");
        this.store = Objects.requireNonNull(store, "store");
    }

    /**
     * @param stopped wird zwischen den Repos und während eines Abrufs geprüft
     * @return Namen der Repos, die durch diesen Durchgang neue Commits bekommen haben
     */
    @NonNull
    public List<String> run(
            @NonNull final BooleanSupplier stopped
    ) {
        final List<String> news = new ArrayList<>();
        for (final LocalRepo repo : startingAfterTheLast(repos.scan(stopped))) {
            if (stopped.getAsBoolean()) {
                break;
            }
            final File directory = repo.directory();
            if (!settings.backgroundFetch(directory) || PartialClone.isPartial(directory) || !queue.tryReserve(directory)) {
                continue;
            }
            try {
                store.put(CURSOR_KEY, directory.getAbsolutePath());
                if (fetchBroughtNews(directory, stopped)) {
                    news.add(repo.name());
                }
            } finally {
                queue.release(directory);
            }
        }
        return news;
    }

    private boolean fetchBroughtNews(
            final File directory,
            final BooleanSupplier stopped
    ) {
        try {
            final Optional<Upstream> before = upstream(directory);
            engine.fetchInBackground(directory, cancelledWhen(stopped));
            final Optional<Upstream> after = upstream(directory);
            return after.isPresent() && after.get().behind() > 0
                    && !before.map(Upstream::tip).equals(after.map(Upstream::tip));
        } catch (final GitFailureException quiet) {
            // Kein Netz, abgelehnte Anmeldung, kein Remote: Beim Abrufen von Hand erfährt der Nutzer den Grund.
            return false;
        }
    }

    private Optional<Upstream> upstream(
            final File directory
    ) throws GitFailureException {
        final List<BranchInfo> branches = advanced.branches(directory);
        final Optional<BranchInfo> current = branches.stream().filter(BranchInfo::current).findFirst();
        if (current.isEmpty() || current.get().upstream() == null) {
            return Optional.empty();
        }
        return branches.stream()
                .filter(branch -> branch.remote() && branch.name().equals(current.get().upstream()))
                .findFirst()
                .map(remote -> new Upstream(remote.tipId(), current.get().behind()));
    }

    /** Beginnt hinter dem zuletzt bearbeiteten Repo, damit nach einem Abbruch die hinteren nicht immer leer ausgehen. */
    private List<LocalRepo> startingAfterTheLast(
            final List<LocalRepo> all
    ) {
        final String last = store.get(CURSOR_KEY).orElse("");
        int start = 0;
        for (int index = 0; index < all.size(); index += 1) {
            if (all.get(index).directory().getAbsolutePath().equals(last)) {
                start = index + 1;
            }
        }
        final List<LocalRepo> order = new ArrayList<>(all.subList(start, all.size()));
        order.addAll(all.subList(0, start));
        return order;
    }

    private static GitProgress cancelledWhen(
            final BooleanSupplier stopped
    ) {
        return new GitProgress() {
            @Override
            public void onProgress(
                    @NonNull final Phase phase,
                    final float fraction
            ) {
                // Im Hintergrund zeigt niemand einen Fortschritt.
            }

            @Override
            public boolean isCancelled() {
                return stopped.getAsBoolean();
            }
        };
    }
}
