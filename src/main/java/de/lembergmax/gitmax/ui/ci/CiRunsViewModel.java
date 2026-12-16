package de.lembergmax.gitmax.ui.ci;

import android.app.Application;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.provider.ProviderException;

import java.util.List;
import java.util.Optional;

/** Die letzten Läufe eines Projekts oder die eines Pull-/Merge-Requests. */
public final class CiRunsViewModel extends CiViewModel {

    /**
     * @param error   warum nichts geladen werden konnte
     * @param project das Projekt, sobald es feststeht
     * @param request {@code #5} bzw. {@code !5}, wenn nur die Läufe eines Requests gezeigt werden
     */
    record State(
            boolean loading,
            @Nullable String error,
            @NonNull List<CiRun> runs,
            @Nullable Project project,
            @NonNull String request
    ) {
    }

    private final MutableLiveData<State> state = new MutableLiveData<>(new State(true, null, List.of(), null, ""));
    private Bundle arguments;
    private int generation;

    public CiRunsViewModel(
            @NonNull final Application application
    ) {
        super(application);
    }

    void start(
            @NonNull final Bundle shown
    ) {
        arguments = shown;
    }

    @NonNull
    LiveData<State> state() {
        return state;
    }

    /** Lädt neu; die bisherigen Läufe bleiben dabei stehen. */
    void load() {
        generation += 1;
        final int current = generation;
        final State before = state.getValue();
        state.setValue(new State(true, null, before.runs(), before.project(), before.request()));
        final Bundle shown = arguments;
        services.io().execute(() -> {
            List<CiRun> runs = List.of();
            Project project = null;
            String request = "";
            String error = null;
            try {
                project = project(shown);
                final Optional<ForgeItem> item = CiArguments.request(shown);
                if (item.isPresent()) {
                    request = (project.gitlab() ? "!" : "#") + item.get().number();
                    runs = services.ci().requestRuns(project.target().accountId(), item.get());
                } else {
                    runs = services.ci().runs(project.target());
                }
            } catch (final UnknownProject unknown) {
                error = getApplication().getString(unknown.text());
            } catch (final ProviderException failed) {
                error = CiTexts.readError(getApplication(), failed, project != null && project.gitlab());
            } finally {
                // Immer zurückmelden, auch nach einem Error: Sonst drehte die Ladeanzeige für immer.
                final State loaded = new State(false, error, runs, project, request);
                main.post(() -> {
                    if (current == generation) {
                        state.setValue(loaded);
                    }
                });
            }
        });
    }
}
