package de.lembergmax.gitmax.ui.releases;

import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.ReleaseAddress;
import de.lembergmax.gitmax.domain.WebLinks;
import de.lembergmax.gitmax.domain.model.LocalRepo;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.Release;
import de.lembergmax.gitmax.domain.model.ReleaseAsset;
import de.lembergmax.gitmax.download.ReleaseDownloads;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.provider.ReleaseClient;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.repository.ReleaseRepository;
import de.lembergmax.gitmax.ui.common.Event;
import de.lembergmax.gitmax.ui.common.ProviderErrorTexts;

import java.io.File;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Die Releases eines Repos samt dem Stand ihrer Downloads. Die Downloads selbst gehören dem Prozess
 * ({@link ReleaseDownloads}) und laufen weiter, wenn diese Seite verlassen wird.
 */
public final class ReleasesViewModel extends AndroidViewModel {

    /**
     * @param repo  {@code besitzer/repo}, leer solange nicht bekannt
     * @param error warum nichts geladen werden konnte
     */
    record State(
            boolean loading,
            @Nullable String error,
            @NonNull String repo,
            @NonNull List<ReleaseAdapter.Item> items
    ) {
    }

    private final ServiceLocator services;
    private final ReleaseDownloads downloads;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable publish = this::publish;
    private final Runnable downloadsChanged = () -> {
        main.removeCallbacks(publish);
        main.post(publish);
    };
    private final MutableLiveData<State> state = new MutableLiveData<>(new State(true, null, "", List.of()));
    private final MutableLiveData<Event<ReleaseDownloads.Status>> finished = new MutableLiveData<>();
    private final Set<String> expanded = new HashSet<>();
    /** Der zuletzt gesehene Stand je Datei: Nur ein Wechsel zu „fertig“ wird gemeldet. */
    private final Map<String, ReleaseDownloads.Phase> phases = new HashMap<>();
    private List<Release> releases = List.of();
    private ReleaseRepository.Source source;
    private File directory;
    private String error;
    private boolean loading = true;
    private boolean started;
    private int generation;

    public ReleasesViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
        this.downloads = services.releaseDownloads();
        downloads.addListener(downloadsChanged);
    }

    void start(
            @NonNull final Bundle arguments
    ) {
        if (started) {
            return;
        }
        started = true;
        source = ReleaseArguments.source(arguments).orElse(null);
        directory = ReleaseArguments.directory(arguments).orElse(null);
        load();
    }

    @NonNull
    LiveData<State> state() {
        return state;
    }

    /** Ein Download ist gerade fertig geworden oder gescheitert. */
    @NonNull
    LiveData<Event<ReleaseDownloads.Status>> finished() {
        return finished;
    }

    void load() {
        generation += 1;
        final int current = generation;
        loading = true;
        error = null;
        publish();
        final ReleaseRepository.Source known = source;
        services.io().execute(() -> {
            ReleaseRepository.Source resolved = known;
            List<Release> loaded = List.of();
            String problem = getApplication().getString(R.string.releases_failed_title);
            try {
                if (resolved == null) {
                    resolved = resolve(directory).orElse(null);
                }
                if (resolved == null) {
                    problem = getApplication().getString(R.string.releases_no_repo);
                } else {
                    loaded = services.releases().releases(resolved);
                    problem = null;
                }
            } catch (final ProviderException failure) {
                problem = describe(resolved, failure);
            } finally {
                // Immer zurückmelden, auch nach einem Error: Sonst drehte die Ladeanzeige für immer.
                final ReleaseRepository.Source found = resolved;
                final List<Release> result = loaded;
                final String message = problem;
                main.post(() -> {
                    if (current != generation) {
                        return;
                    }
                    source = found;
                    releases = result;
                    error = message;
                    loading = false;
                    publish();
                });
            }
        });
    }

    void toggleNotes(
            @NonNull final String id
    ) {
        if (!expanded.remove(id)) {
            expanded.add(id);
        }
        publish();
    }

    void download(
            @NonNull final ReleaseAdapter.Item.File file,
            final boolean allowMetered
    ) {
        final ReleaseRepository.Source from = source;
        final ReleaseAsset asset = file.asset();
        if (from == null) {
            return;
        }
        phases.put(file.id(), ReleaseDownloads.Phase.QUEUED);
        final ServiceLocator locator = services;
        downloads.enqueue(new ReleaseDownloads.Job(file.id(), asset.fileName(), () -> locator.releases().plan(from, asset)),
                allowMetered);
    }

    void cancel(
            @NonNull final String key
    ) {
        downloads.cancel(key);
    }

    @Override
    protected void onCleared() {
        downloads.removeListener(downloadsChanged);
        main.removeCallbacksAndMessages(null);
    }

    /** Wo ein geklontes Repo zu Hause ist: bei einem Konto, sonst öffentlich auf github.com oder gitlab.com. */
    private Optional<ReleaseRepository.Source> resolve(
            @Nullable final File repo
    ) {
        if (repo == null) {
            return Optional.empty();
        }
        final Optional<ForgeRepository.Target> target = services.forge().target(repo);
        if (target.isPresent()) {
            return Optional.of(new ReleaseRepository.Source(target.get().account().id(),
                    target.get().account().endpoint().provider(), target.get().project().path(), target.get().project().id()));
        }
        final File parent = repo.getParentFile();
        return services.localRepos().origin(new LocalRepo(repo, parent == null ? repo : parent))
                .flatMap(origin -> ReleaseAddress.parse(WebLinks.repo(origin, true)))
                .map(address -> ReleaseRepository.Source.anonymous(address.provider(), address.path()));
    }

    private String describe(
            @Nullable final ReleaseRepository.Source from,
            final ProviderException failure
    ) {
        if (failure.kind() == ProviderException.Kind.NOT_FOUND && from != null && from.accountId().isEmpty()) {
            return getApplication().getString(R.string.releases_not_public);
        }
        return ProviderErrorTexts.describe(getApplication(), failure);
    }

    private void publish() {
        final List<ReleaseAdapter.Item> items = new ArrayList<>();
        final List<ReleaseDownloads.Status> done = new ArrayList<>();
        final String server = loading || source == null ? "" : serverOf(source);
        for (int index = 0; index < releases.size(); index += 1) {
            final Release release = releases.get(index);
            items.add(new ReleaseAdapter.Item.Head("release-" + index, release));
            if (!release.notes().isEmpty()) {
                final String notesId = "notes-" + index;
                items.add(new ReleaseAdapter.Item.Notes(notesId, release.notes(), expanded.contains(notesId)));
            }
            if (release.assets().isEmpty()) {
                items.add(new ReleaseAdapter.Item.Hint("empty-" + index, getApplication().getString(R.string.release_no_files)));
            }
            for (final ReleaseAsset asset : release.assets()) {
                final String key = keyOf(source, asset);
                final ReleaseDownloads.Status status = downloads.status(key).orElse(null);
                if (status != null && justFinished(status)) {
                    done.add(status);
                }
                items.add(new ReleaseAdapter.Item.File(key, asset, externalHost(server, asset), status));
            }
        }
        if (releases.size() >= ReleaseClient.PAGE) {
            items.add(new ReleaseAdapter.Item.Hint("more",
                    getApplication().getString(R.string.releases_truncated, releases.size())));
        }
        state.setValue(new State(loading, error, source == null ? "" : source.path(), items));
        done.forEach(status -> finished.setValue(new Event<>(status)));
    }

    private boolean justFinished(
            final ReleaseDownloads.Status status
    ) {
        final ReleaseDownloads.Phase before = phases.put(status.key(), status.phase());
        return before != null && !before.isFinished()
                && (status.phase() == ReleaseDownloads.Phase.DONE || status.phase() == ReleaseDownloads.Phase.FAILED);
    }

    /** Dieselbe Datei desselben Repos hat immer denselben Schlüssel, auch nach einem neuen Laden der Liste. */
    private static String keyOf(
            final ReleaseRepository.Source from,
            final ReleaseAsset asset
    ) {
        return String.join("|", from.accountId(), from.provider().name(), from.path(), asset.id());
    }

    /** Der Hostname des Servers, bei dem das Repo liegt. */
    private String serverOf(
            final ReleaseRepository.Source from
    ) {
        return services.accounts().find(from.accountId())
                .map(account -> account.endpoint().hostname())
                .orElse(from.provider().defaultHost());
    }

    /** Die Dateien eines GitLab-Release sind Verweise und können woanders liegen; das gehört vor dem Laden gezeigt. */
    private String externalHost(
            final String server,
            final ReleaseAsset asset
    ) {
        if (source == null || source.provider() != ProviderType.GITLAB || server.isEmpty()) {
            return "";
        }
        try {
            final String host = URI.create(asset.url()).getHost();
            return host == null || host.equalsIgnoreCase(server) ? "" : host;
        } catch (final IllegalArgumentException malformed) {
            return "";
        }
    }
}
