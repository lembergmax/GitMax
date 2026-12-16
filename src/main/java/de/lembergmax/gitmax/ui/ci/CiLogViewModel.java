package de.lembergmax.gitmax.ui.ci;

import android.app.Application;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.domain.model.CiLog;
import de.lembergmax.gitmax.domain.model.CiStatus;
import de.lembergmax.gitmax.provider.ProviderException;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/** Das Protokoll eines Jobs. Ein laufender Download endet, sobald neu geladen oder der Bildschirm verlassen wird. */
public final class CiLogViewModel extends CiViewModel {

    /**
     * @param title warum es nichts zu zeigen gibt, 0 wenn ein Protokoll da ist
     * @param body  Erläuterung dazu
     * @param log   das Protokoll, {@code null} solange keines gelesen ist
     */
    record State(
            boolean loading,
            @StringRes int title,
            @Nullable String body,
            @Nullable CiLog log
    ) {
    }

    private final MutableLiveData<State> state = new MutableLiveData<>(new State(true, 0, null, null));
    /** Zählt die Ladevorgänge; ein älterer Download bricht ab, sobald die Zahl weiter ist. */
    private final AtomicInteger generation = new AtomicInteger();
    private Bundle arguments;
    private boolean jumpToEnd;

    public CiLogViewModel(
            @NonNull final Application application
    ) {
        super(application);
    }

    /** Beim ersten Aufruf wird geladen; nach einer Drehung steht das Protokoll noch da. */
    void start(
            @NonNull final Bundle shown
    ) {
        if (arguments == null) {
            arguments = shown;
            load();
        }
    }

    @NonNull
    LiveData<State> state() {
        return state;
    }

    /** Ob nach diesem Laden ans Ende zu springen ist (der Job ist gescheitert); gilt genau einmal. */
    boolean consumeJumpToEnd() {
        final boolean jump = jumpToEnd;
        jumpToEnd = false;
        return jump;
    }

    void load() {
        final int current = generation.incrementAndGet();
        state.setValue(new State(true, 0, null, state.getValue().log()));
        final Bundle shown = arguments;
        final CiStatus status = CiArguments.jobStatus(shown);
        services.io().execute(() -> {
            CiLog log = null;
            int title = R.string.ci_log_unavailable_title;
            String body = null;
            Project project = null;
            try {
                project = project(shown);
                final Optional<CiLog> read = services.ci().log(project.target(), CiArguments.jobId(shown),
                        () -> generation.get() != current);
                if (read.isEmpty()) {
                    body = getApplication().getString(R.string.ci_log_too_large);
                } else if (read.get().rows().isEmpty()) {
                    title = R.string.ci_log_empty_title;
                    body = getApplication().getString(status.isPending() ? R.string.ci_log_pending : R.string.ci_log_empty_body);
                } else {
                    title = 0;
                    log = read.get();
                }
            } catch (final UnknownProject unknown) {
                body = getApplication().getString(unknown.text());
            } catch (final ProviderException failed) {
                body = failed.kind() == ProviderException.Kind.NOT_FOUND
                        ? getApplication().getString(status.isPending() ? R.string.ci_log_pending : R.string.ci_log_missing)
                        : CiTexts.readError(getApplication(), failed, project != null && project.gitlab());
            } finally {
                final State loaded = new State(false, title, body, log);
                main.post(() -> {
                    if (current == generation.get()) {
                        jumpToEnd = loaded.log() != null && status == CiStatus.FAILED;
                        state.setValue(loaded);
                    }
                });
            }
        });
    }

    @Override
    protected void onCleared() {
        generation.incrementAndGet();
    }
}
