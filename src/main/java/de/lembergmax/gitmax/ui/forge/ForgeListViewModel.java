package de.lembergmax.gitmax.ui.forge;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.LocalRepo;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.RepoStatus;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.ui.common.ProviderErrorTexts;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Die Liste eines Repos (Requests oder Issues) oder, ohne Repo, die offenen Requests aller Konten. Branches und Prüfergebnis
 * werden erst für sichtbare Zeilen nachgeladen.
 */
public final class ForgeListViewModel extends AndroidViewModel {

    /** Eine Zeile; {@code details} erst, wenn sie nachgeladen sind. */
    record Row(
            @NonNull ForgeRepository.Entry entry,
            @Nullable ForgeDetails details
    ) {
    }

    /**
     * @param error     warum nichts geladen werden konnte
     * @param notice    Konten, die in der Übersicht fehlen
     * @param gitlab    Texte von GitLab („Merge-Requests“)
     * @param canCreate der aktuelle Branch des Repos ist nicht der Standard-Branch
     */
    record State(
            boolean loading,
            @Nullable String error,
            @NonNull List<Row> rows,
            @Nullable String notice,
            boolean gitlab,
            boolean canCreate
    ) {
    }

    private final ServiceLocator services;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>(new State(true, null, List.of(), null, false, false));
    private final Map<String, ForgeDetails> details = new HashMap<>();
    private final Set<String> asked = new HashSet<>();
    private List<ForgeRepository.Entry> entries = List.of();
    private File repo;
    private boolean started;
    private boolean issues;
    private boolean gitlab;
    private boolean canCreate;
    private String notice;
    private int generation;

    public ForgeListViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
    }

    /**
     * @param directory das Repo, {@code null} für die Übersicht aller Konten
     */
    void start(
            @Nullable final File directory
    ) {
        if (started) {
            return;
        }
        started = true;
        repo = directory;
        load();
    }

    @NonNull
    LiveData<State> state() {
        return state;
    }

    boolean showsIssues() {
        return issues;
    }

    void showIssues(
            final boolean wanted
    ) {
        if (wanted != issues) {
            issues = wanted;
            load();
        }
    }

    void load() {
        generation += 1;
        final int current = generation;
        entries = List.of();
        details.clear();
        asked.clear();
        notice = null;
        state.setValue(new State(true, null, List.of(), null, gitlab, canCreate));
        final boolean wantIssues = issues;
        services.io().execute(() -> {
            List<ForgeRepository.Entry> loaded = List.of();
            String error = null;
            String missing = null;
            boolean lab = false;
            boolean creatable = false;
            try {
                if (repo == null) {
                    final ForgeRepository.Overview overview = services.forge().mine();
                    loaded = overview.entries();
                    if (!overview.failed().isEmpty()) {
                        missing = getApplication().getString(R.string.forge_overview_failed,
                                String.join(", ", overview.failed().stream().map(Account::label).toList()));
                    }
                } else {
                    final Optional<ForgeRepository.Target> target = services.forge().target(repo);
                    if (target.isEmpty()) {
                        error = getApplication().getString(R.string.forge_no_account);
                    } else {
                        lab = target.get().account().endpoint().provider() == ProviderType.GITLAB;
                        creatable = offersNewRequest(target.get());
                        loaded = wantIssues ? services.forge().issues(target.get())
                                : services.forge().changeRequests(target.get());
                    }
                }
            } catch (final ProviderException failed) {
                error = ProviderErrorTexts.describe(getApplication(), failed);
            } finally {
                // Immer zurückmelden, auch nach einem Error: Sonst drehte die Ladeanzeige für immer.
                final List<ForgeRepository.Entry> result = loaded;
                final String problem = error;
                final String absent = missing;
                final boolean isGitlab = lab;
                final boolean mayCreate = creatable;
                main.post(() -> {
                    if (current != generation) {
                        return;
                    }
                    entries = result;
                    gitlab = isGitlab;
                    canCreate = mayCreate;
                    notice = absent;
                    publish(problem);
                });
            }
        });
    }

    /**
     * Ob sich aus dem aktuellen Branch ein Request anlegen lässt. Lässt sich der Standard-Branch nicht erfragen, wird das
     * Anlegen angeboten; der Bildschirm dafür prüft es noch einmal.
     */
    private boolean offersNewRequest(
            final ForgeRepository.Target target
    ) {
        final File parent = repo.getParentFile();
        final RepoStatus status;
        try {
            status = services.localRepos().quickStatus(new LocalRepo(repo, parent == null ? repo : parent));
        } catch (final IOException unreadable) {
            return false;
        }
        if (status.detached()) {
            return false;
        }
        String defaultBranch = services.forge().knownDefaultBranch(target).orElse("");
        if (defaultBranch.isEmpty()) {
            try {
                defaultBranch = services.forge().settings(target).defaultBranch();
            } catch (final ProviderException unknown) {
                return true;
            }
        }
        return !status.branch().equals(defaultBranch);
    }

    /** Lädt Branches und Prüfergebnis für eine Zeile nach, die gerade gezeigt wird; je Zeile einmal. */
    void shown(
            @NonNull final ForgeRepository.Entry entry
    ) {
        final String key = key(entry);
        if (!entry.item().changeRequest() || !asked.add(key)) {
            return;
        }
        final int current = generation;
        services.io().execute(() -> {
            final ForgeDetails loaded;
            try {
                loaded = services.forge().details(entry.accountId(), entry.item());
            } catch (final ProviderException unavailable) {
                // Die Zeile bleibt ohne Zeichen; die Detailansicht sagt den Grund.
                return;
            }
            main.post(() -> {
                if (current == generation) {
                    details.put(key, loaded);
                    publish(null);
                }
            });
        });
    }

    private void publish(
            @Nullable final String error
    ) {
        final List<Row> rows = new ArrayList<>(entries.size());
        for (final ForgeRepository.Entry entry : entries) {
            rows.add(new Row(entry, details.get(key(entry))));
        }
        state.setValue(new State(false, error, rows, notice, gitlab, canCreate));
    }

    private static String key(
            final ForgeRepository.Entry entry
    ) {
        return entry.accountId() + "/" + entry.item().project() + "#" + entry.item().number();
    }
}
