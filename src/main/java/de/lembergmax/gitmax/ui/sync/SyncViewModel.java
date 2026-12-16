package de.lembergmax.gitmax.ui.sync;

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
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.SyncChanges;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.CommitRequest;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.ops.Operations;

import java.io.File;
import java.util.List;
import java.util.Objects;

/**
 * Führt die Repos eines Sync-Dialogs nacheinander durch: je Repo den Stand lesen, dann bestätigen (oder, wenn nichts zu
 * committen ist, gleich starten) und zum nächsten. Der Zustand wird nur auf dem Hauptthread verändert.
 */
public final class SyncViewModel extends AndroidViewModel {

    /** Wo der Dialog beim aktuellen Repo steht. */
    enum Phase {
        /** Der Stand des Repos wird gelesen. */
        CHECKING,
        /** Sync ist möglich. */
        READY,
        /** Sync ist hier nicht möglich; {@link State#refusal()} sagt, warum. */
        REFUSED,
        /** Alle Repos sind abgearbeitet. */
        DONE
    }

    /**
     * Was der Dialog zeigt.
     *
     * @param repo     das aktuelle Repo
     * @param refusal  Erklärung bei {@link Phase#REFUSED}
     * @param changes  Dateien, die committet würden; 0, wenn es nichts zu committen gibt
     * @param identity Commit-Identität, {@code null}, wenn keine bekannt ist
     * @param index    Platz des Repos in der Reihe, ab 0
     * @param total    Zahl der Repos
     */
    record State(
            @NonNull Phase phase,
            @NonNull File repo,
            @Nullable String refusal,
            int changes,
            @Nullable CommitIdentity identity,
            int index,
            int total
    ) {
    }

    private final ServiceLocator services;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private List<File> repos;
    private String message = "";
    private int index;
    private int started;

    public SyncViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
    }

    /** Legt die Repos fest; ein zweiter Aufruf (Drehung) ändert nichts. */
    void init(
            @NonNull final List<File> targets
    ) {
        if (repos != null) {
            return;
        }
        repos = List.copyOf(Objects.requireNonNull(targets, "targets"));
        check();
    }

    @NonNull
    LiveData<State> state() {
        return state;
    }

    /** Die Commit-Nachricht, wie sie gerade im Feld steht. */
    @NonNull
    String message() {
        return message;
    }

    void setMessage(
            @NonNull final String text
    ) {
        message = text;
    }

    /** So viele Vorgänge sind bisher eingereiht. */
    int started() {
        return started;
    }

    /** Merkt die Identität für das aktuelle Repo. */
    void chooseIdentity(
            @NonNull final CommitIdentity identity
    ) {
        final State current = state.getValue();
        if (current == null || current.phase() != Phase.READY) {
            return;
        }
        services.identities().choose(current.repo(), identity);
        state.setValue(new State(current.phase(), current.repo(), null, current.changes(), identity, current.index(),
                current.total()));
    }

    /**
     * Reiht den Sync von {@code repo} ein und geht zum nächsten. Committet nur, wenn beim Lesen Änderungen da waren; dafür
     * müssen Nachricht und Identität stehen. Ist der Dialog schon weiter, geschieht nichts: Ein verspäteter Aufruf darf kein
     * anderes Repo ohne Bestätigung starten.
     */
    void start(
            @NonNull final File repo
    ) {
        final State current = state.getValue();
        if (current == null || current.phase() != Phase.READY || !current.repo().equals(repo)) {
            return;
        }
        CommitRequest commit = null;
        if (current.changes() > 0) {
            if (current.identity() == null || message.isBlank()) {
                return;
            }
            commit = new CommitRequest(current.repo(), message.strip(), current.identity(), false);
        }
        services.operations().enqueue(Operations.sync(current.repo(),
                services.repoSettings().updateStrategy(current.repo()), commit));
        started += 1;
        advance();
    }

    /** Lässt das aktuelle Repo aus und geht zum nächsten. */
    void skip() {
        final State current = state.getValue();
        if (current != null && current.phase() != Phase.DONE) {
            advance();
        }
    }

    private void advance() {
        index += 1;
        check();
    }

    private void check() {
        if (index >= repos.size()) {
            final File last = repos.isEmpty() ? new File("") : repos.get(repos.size() - 1);
            state.setValue(new State(Phase.DONE, last, null, 0, null, repos.size(), repos.size()));
            return;
        }
        final int at = index;
        final File repo = repos.get(at);
        message = "";
        state.setValue(new State(Phase.CHECKING, repo, null, 0, null, at, repos.size()));
        services.io().execute(() -> {
            String refusal = null;
            int changes = 0;
            CommitIdentity identity = null;
            boolean completed = false;
            try {
                if (services.operations().hasActive(repo)) {
                    refusal = getApplication().getString(R.string.sync_busy);
                } else {
                    services.engine().requireSyncable(repo);
                    changes = SyncChanges.count(repo, services.engine().status(repo));
                    identity = services.identities().resolve(repo).orElse(null);
                }
                completed = true;
            } catch (final GitFailureException failure) {
                refusal = describe(failure);
                completed = true;
            } finally {
                // Auch nach einem Error muss der Dialog aus „wird geprüft“ heraus.
                final String text = completed ? refusal : getApplication().getString(R.string.op_failure_unknown);
                final int count = changes;
                final CommitIdentity author = identity;
                main.post(() -> show(at, repo, text, count, author));
            }
        });
    }

    private void show(
            final int at,
            final File repo,
            @Nullable final String refusal,
            final int changes,
            @Nullable final CommitIdentity identity
    ) {
        // Wurde das Repo inzwischen übersprungen, gilt dieses Ergebnis nicht mehr.
        if (at != index) {
            return;
        }
        message = changes > 0 ? SyncChanges.defaultMessage(changes) : "";
        state.setValue(new State(refusal == null ? Phase.READY : Phase.REFUSED, repo, refusal, changes, identity, at, repos.size()));
    }

    private String describe(
            final GitFailureException failure
    ) {
        if (failure.kind() == GitFailureKind.NO_UPSTREAM) {
            return getApplication().getString(R.string.sync_no_remote);
        }
        return OperationTexts.failure(getApplication(),
                new OperationEntry.Failure(failure.kind(), failure.getMessage(), failure.paths()));
    }
}
