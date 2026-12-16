package de.lembergmax.gitmax.ui.search;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.SearchResult;
import de.lembergmax.gitmax.git.WorkingTreeSearch;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationTexts;

import java.io.File;

/**
 * Die Suche in den Dateien eines Repos. Jede neue Eingabe bricht den laufenden Durchgang ab; ein Zähler sorgt dafür, dass nur das
 * Ergebnis der letzten Eingabe ankommt. Zustand nur auf dem Hauptthread.
 */
public final class RepoSearchViewModel extends AndroidViewModel {

    /** Stand der Suche. */
    public enum Status {
        /** Es ist nichts eingegeben. */
        IDLE,
        SEARCHING,
        DONE,
        /** Vom Nutzer angehalten; die bis dahin gefundenen Treffer bleiben stehen. */
        STOPPED,
        FAILED
    }

    /**
     * Zustand des Bildschirms.
     *
     * @param status  Stand der Suche
     * @param result  Treffer und übersprungene Dateien; während einer Suche noch die der vorigen
     * @param failure Meldung bei {@link Status#FAILED}, sonst leer
     */
    public record UiState(
            @NonNull Status status,
            @NonNull SearchResult result,
            @NonNull String failure
    ) {
    }

    /** So lange wartet die Suche nach dem letzten Tastendruck. */
    static final long TYPING_PAUSE_MILLIS = 300L;

    private final ServiceLocator services;
    private final WorkingTreeSearch search = new WorkingTreeSearch();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<UiState> state = new MutableLiveData<>(new UiState(Status.IDLE, SearchResult.EMPTY, ""));
    private final Runnable start = this::start;

    private File repo;
    private String query = "";
    private boolean caseSensitive;
    /** Zählt die Durchgänge; der laufende liest mit und hört auf, sobald er überholt ist. */
    private volatile int generation;
    /** Durchgang, den der Nutzer angehalten hat. */
    private volatile int stopped = -1;

    public RepoSearchViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
    }

    /** Legt das Repo fest; ein zweiter Aufruf ändert nichts. */
    public void init(
            @NonNull final String directory
    ) {
        if (repo == null) {
            repo = new File(directory);
        }
    }

    @NonNull
    public LiveData<UiState> state() {
        return state;
    }

    @NonNull
    public String query() {
        return query;
    }

    public boolean caseSensitive() {
        return caseSensitive;
    }

    /** Neue Eingabe: Der laufende Durchgang endet sofort, der nächste beginnt nach einer kurzen Tipp-Pause. */
    public void setQuery(
            @NonNull final String newQuery,
            final boolean matchCase
    ) {
        if (newQuery.equals(query) && matchCase == caseSensitive) {
            return;
        }
        query = newQuery;
        caseSensitive = matchCase;
        abandonRun();
        if (query.isBlank()) {
            state.setValue(new UiState(Status.IDLE, SearchResult.EMPTY, ""));
            return;
        }
        publishSearching();
        main.postDelayed(start, TYPING_PAUSE_MILLIS);
    }

    /** Sucht ohne Tipp-Pause, auch dieselbe Eingabe noch einmal (etwa nach einer Änderung an den Dateien). */
    public void searchNow() {
        if (query.isBlank()) {
            return;
        }
        abandonRun();
        publishSearching();
        start();
    }

    /** Hält die laufende Suche an. */
    public void stop() {
        if (current().status() != Status.SEARCHING) {
            return;
        }
        main.removeCallbacks(start);
        stopped = generation;
        state.setValue(new UiState(Status.STOPPED, SearchResult.EMPTY, ""));
    }

    @Override
    protected void onCleared() {
        abandonRun();
    }

    private UiState current() {
        final UiState value = state.getValue();
        if (value == null) {
            throw new IllegalStateException("The search has no state");
        }
        return value;
    }

    private void abandonRun() {
        main.removeCallbacks(start);
        generation += 1;
    }

    private void publishSearching() {
        state.setValue(new UiState(Status.SEARCHING, current().result(), ""));
    }

    private void start() {
        final int run = generation;
        final File directory = repo;
        final String needle = query;
        final boolean matchCase = caseSensitive;
        services.io().execute(() -> {
            SearchResult result = null;
            String failure = "";
            try {
                result = search.search(directory, needle, matchCase, () -> run != generation || run == stopped);
            } catch (final GitFailureException failed) {
                failure = OperationTexts.failure(getApplication(),
                        new OperationEntry.Failure(failed.kind(), failed.getMessage(), failed.paths()));
            } finally {
                // Immer zurückmelden, auch nach einem Error (etwa zu wenig Speicher): Sonst drehte die Ladeanzeige für immer.
                final SearchResult found = result;
                final String problem = failure;
                main.post(() -> finish(run, found, problem));
            }
        });
    }

    /** @param found {@code null}, wenn die Suche gescheitert ist */
    private void finish(
            final int run,
            final SearchResult found,
            @NonNull final String problem
    ) {
        if (run != generation) {
            return;
        }
        if (found == null) {
            state.setValue(new UiState(Status.FAILED, SearchResult.EMPTY, problem));
            return;
        }
        state.setValue(new UiState(run == stopped ? Status.STOPPED : Status.DONE, found, ""));
    }
}
