package de.lembergmax.gitmax.ui.update;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.AppRelease;
import de.lembergmax.gitmax.update.UpdateException;
import de.lembergmax.gitmax.update.UpdateService;

import java.io.File;
import java.util.Objects;
import java.util.Optional;

/** Der Ablauf einer Aktualisierung: suchen, laden, prüfen. Überlebt eine Drehung des Bildschirms. */
public final class UpdateViewModel extends AndroidViewModel {

    /** Wo der Ablauf steht. */
    enum Phase {
        CHECKING,
        UP_TO_DATE,
        UNSUPPORTED,
        AVAILABLE,
        DOWNLOADING,
        READY,
        FAILED
    }

    /**
     * @param release die neuere Version, sobald eine gefunden ist
     * @param percent Fortschritt beim Laden
     * @param apk     die geprüfte Datei, sobald sie da ist
     * @param failure warum es nicht geklappt hat
     */
    record State(
            @NonNull Phase phase,
            @Nullable AppRelease release,
            int percent,
            @Nullable File apk,
            @Nullable UpdateException.Kind failure
    ) {
    }

    private final ServiceLocator services;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private volatile boolean cancelled;
    private boolean installOffered;

    public UpdateViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
    }

    /**
     * Beginnt den Ablauf; ein zweiter Aufruf (Drehung) ändert nichts.
     *
     * @param useFound eine beim Start schon gefundene Version anbieten, statt noch einmal zu suchen
     */
    void start(
            final boolean useFound
    ) {
        if (state.getValue() != null) {
            return;
        }
        final UpdateService updates = services.updates();
        if (!updates.canSelfUpdate()) {
            publish(Phase.UNSUPPORTED, null, 0, null, null);
            return;
        }
        final Optional<AppRelease> found = useFound ? updates.found() : Optional.empty();
        if (found.isPresent()) {
            publish(Phase.AVAILABLE, found.get(), 0, null, null);
        } else {
            search();
        }
    }

    @NonNull
    LiveData<State> state() {
        return state;
    }

    @NonNull
    String currentVersion() {
        return services.updates().currentVersion();
    }

    void search() {
        publish(Phase.CHECKING, null, 0, null, null);
        services.io().execute(() -> {
            try {
                final Optional<AppRelease> newer = services.updates().search();
                post(newer.map(release -> new State(Phase.AVAILABLE, release, 0, null, null))
                        .orElse(new State(Phase.UP_TO_DATE, null, 0, null, null)));
            } catch (final UpdateException failed) {
                post(new State(Phase.FAILED, null, 0, null, failed.kind()));
            }
        });
    }

    void download() {
        final State now = Objects.requireNonNull(state.getValue(), "state");
        final AppRelease release = now.release();
        if (release == null || now.phase() == Phase.DOWNLOADING) {
            return;
        }
        cancelled = false;
        installOffered = false;
        publish(Phase.DOWNLOADING, release, 0, null, null);
        services.io().execute(() -> {
            try {
                final File apk = services.updates().download(release,
                        percent -> post(new State(Phase.DOWNLOADING, release, percent, null, null)), () -> cancelled);
                post(new State(Phase.READY, release, 0, apk, null));
            } catch (final UpdateException failed) {
                post(new State(Phase.FAILED, release, 0, null, failed.kind()));
            }
        });
    }

    void cancel() {
        cancelled = true;
    }

    /** {@code true} beim ersten Aufruf je Download: Dann startet die Installation von selbst. */
    boolean offerInstall() {
        if (installOffered) {
            return false;
        }
        installOffered = true;
        return true;
    }

    @Override
    protected void onCleared() {
        cancelled = true;
    }

    private void post(
            final State next
    ) {
        main.post(() -> {
            // Ein abgebrochener Download meldet sich noch; dann ist der Dialog schon zu.
            if (!cancelled) {
                state.setValue(next);
            }
        });
    }

    private void publish(
            final Phase phase,
            @Nullable final AppRelease release,
            final int percent,
            @Nullable final File apk,
            @Nullable final UpdateException.Kind failure
    ) {
        state.setValue(new State(phase, release, percent, apk, failure));
    }
}
