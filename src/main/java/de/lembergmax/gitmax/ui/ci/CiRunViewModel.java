package de.lembergmax.gitmax.ui.ci;

import android.app.Application;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.provider.ForgeRefusedException;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.ui.common.Event;
import de.lembergmax.gitmax.ui.common.ProviderErrorTexts;

import java.util.List;
import java.util.OptionalLong;

/**
 * Ein Lauf mit seinen Jobs, samt Neustarten. Solange ein Neustart unterwegs ist, nimmt das ViewModel keinen zweiten an; das gilt
 * auch über eine Drehung hinweg.
 */
public final class CiRunViewModel extends CiViewModel {

    /**
     * @param error      warum nicht geladen werden konnte
     * @param run        der Lauf, sobald er geladen ist
     * @param restarting ein Neustart ist unterwegs
     * @param writeError warum der Neustart nicht ging
     */
    record State(
            boolean loading,
            @Nullable String error,
            @Nullable CiRun run,
            @NonNull List<CiJob> jobs,
            @Nullable Project project,
            boolean restarting,
            @Nullable String writeError
    ) {
    }

    private final MutableLiveData<State> state = new MutableLiveData<>(new State(true, null, null, List.of(), null, false, null));
    private final MutableLiveData<Event<String>> messages = new MutableLiveData<>();
    private Bundle arguments;
    private int generation;

    public CiRunViewModel(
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

    /** Einmalige Rückmeldungen, etwa „Neustart angefordert“. */
    @NonNull
    LiveData<Event<String>> messages() {
        return messages;
    }

    /** Lädt neu; der bisherige Stand bleibt dabei stehen. */
    void load() {
        generation += 1;
        final int current = generation;
        final State before = state.getValue();
        // Ein Hinweis zum letzten Neustart gilt für den neuen Stand nicht mehr.
        state.setValue(new State(true, null, before.run(), before.jobs(), before.project(), before.restarting(), null));
        final Bundle shown = arguments;
        services.io().execute(() -> {
            CiRun run = null;
            List<CiJob> jobs = List.of();
            Project project = null;
            String error = null;
            try {
                project = project(shown);
                run = services.ci().run(project.target(), CiArguments.runId(shown));
                jobs = services.ci().jobs(project.target(), run.id());
            } catch (final UnknownProject unknown) {
                error = getApplication().getString(unknown.text());
            } catch (final ProviderException failed) {
                error = CiTexts.readError(getApplication(), failed, project != null && project.gitlab());
            } finally {
                final CiRun loaded = run;
                final List<CiJob> loadedJobs = jobs;
                final Project loadedProject = project;
                final String problem = error;
                main.post(() -> {
                    if (current == generation) {
                        final State now = state.getValue();
                        state.setValue(new State(false, problem, loaded, loadedJobs, loadedProject, now.restarting(),
                                now.writeError()));
                    }
                });
            }
        });
    }

    /** Startet die gescheiterten Jobs neu, mit {@code job} nur diesen einen. */
    void restart(
            @NonNull final OptionalLong job
    ) {
        final State before = state.getValue();
        if (before.restarting() || before.run() == null || before.project() == null) {
            return;
        }
        final Project project = before.project();
        final long run = before.run().id();
        state.setValue(new State(before.loading(), before.error(), before.run(), before.jobs(), project, true, null));
        services.io().execute(() -> {
            String problem = getApplication().getString(R.string.ci_restart_refused);
            try {
                if (job.isPresent()) {
                    services.ci().restartJob(project.target(), job.getAsLong());
                } else {
                    services.ci().restartFailedJobs(project.target(), run);
                }
                problem = null;
            } catch (final ForgeRefusedException refused) {
                problem = describe(refused, project.gitlab());
            } catch (final ProviderException failed) {
                // Ob ein Neustart ohne Antwort angekommen ist, weiß niemand.
                problem = failed.kind() == ProviderException.Kind.NETWORK
                        ? getApplication().getString(R.string.forge_uncertain)
                        : ProviderErrorTexts.describe(getApplication(), failed);
            } finally {
                final String result = problem;
                main.post(() -> {
                    final State now = state.getValue();
                    state.setValue(new State(now.loading(), now.error(), now.run(), now.jobs(), now.project(), false, result));
                    if (result == null) {
                        messages.setValue(new Event<>(getApplication().getString(R.string.ci_restarted)));
                        load();
                    }
                });
            }
        });
    }

    private String describe(
            final ForgeRefusedException refused,
            final boolean gitlab
    ) {
        final String text = getApplication().getString(refused.reason() == ForgeRefusedException.Reason.NO_PERMISSION
                ? gitlab ? R.string.ci_permission_restart_gitlab : R.string.ci_permission_restart_github
                : R.string.ci_restart_refused);
        return refused.detail().isEmpty() ? text
                : getApplication().getString(R.string.forge_server_says, text, refused.detail());
    }
}
