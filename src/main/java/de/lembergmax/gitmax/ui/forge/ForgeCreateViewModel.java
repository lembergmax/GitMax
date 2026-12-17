package de.lembergmax.gitmax.ui.forge;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.CommitInfo;
import de.lembergmax.gitmax.domain.model.LocalRepo;
import de.lembergmax.gitmax.domain.model.LogQuery;
import de.lembergmax.gitmax.domain.model.MergeBlocker;
import de.lembergmax.gitmax.domain.model.NewChangeRequest;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.PushRequest;
import de.lembergmax.gitmax.domain.model.RepoStatus;
import de.lembergmax.gitmax.git.CommitHistory;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationState;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.ops.Operations;
import de.lembergmax.gitmax.provider.ForgeRefusedException;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.ui.common.Event;
import de.lembergmax.gitmax.ui.common.ProviderErrorTexts;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Der Entwurf eines neuen Pull-/Merge-Requests und was das Anlegen braucht. Der Entwurf liegt hier und übersteht so eine
 * Drehung; ob der Branch schon auf dem Server ist, sagt der Server selbst.
 */
public final class ForgeCreateViewModel extends AndroidViewModel {

    /** Ob der Server alle Commits des Branches hat. */
    enum Publication {
        PUBLISHED,
        /** Den Branch gibt es auf dem Server nicht; ein Request ist noch nicht möglich. */
        UNPUBLISHED,
        /** Den Branch gibt es, aber nicht mit allen lokalen Commits. */
        OUTDATED
    }

    /**
     * @param project    das Projekt beim Anbieter
     * @param source     der aktuelle Branch, leer bis er gelesen ist
     * @param blocked    warum sich nichts anlegen lässt, {@code null} wenn das Formular gilt
     * @param pushing    der angestoßene Push läuft noch
     * @param submitting das Anlegen läuft oder ist gelungen
     * @param branches   Vorschläge für den Ziel-Branch
     * @param error      warum das Pushen oder Anlegen nicht ging
     */
    record State(
            boolean loading,
            boolean gitlab,
            @NonNull String project,
            @NonNull String source,
            @Nullable String blocked,
            @NonNull Publication publication,
            boolean pushing,
            boolean submitting,
            @NonNull List<String> branches,
            @Nullable String error
    ) {
    }

    /** Die Eingaben des Nutzers. */
    record Draft(
            @NonNull String title,
            @NonNull String base,
            @NonNull String body,
            boolean draft
    ) {
    }

    /** Was beim Laden zusammenkommt. */
    private record Loaded(
            ForgeRepository.Target target,
            String source,
            String subject,
            String defaultBranch,
            Publication publication,
            List<String> branches
    ) {
    }

    /** Ein Grund, aus dem sich nichts anlegen lässt. */
    private static final class Unusable extends Exception {

        private Unusable(
                final String reason
        ) {
            super(reason);
        }
    }

    private final ServiceLocator services;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final MutableLiveData<Event<ForgeRepository.Entry>> created = new MutableLiveData<>();
    private final MutableLiveData<Event<String>> messages = new MutableLiveData<>();
    private final Observer<List<OperationEntry>> operationObserver = this::onOperations;

    private File directory;
    private ForgeRepository.Target target;
    private int generation;
    private boolean loading;
    private boolean gitlab;
    private String source = "";
    private String blocked;
    private Publication publication = Publication.PUBLISHED;
    private boolean pushing;
    private long pushMarker;
    private boolean submitting;
    private List<String> branches = List.of();
    private String error;
    private boolean prefilled;
    private Draft draft = new Draft("", "", "", false);

    public ForgeCreateViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
    }

    void start(
            @NonNull final File repo
    ) {
        if (directory != null) {
            return;
        }
        directory = repo;
        services.operations().entries().observeForever(operationObserver);
        load();
    }

    @Override
    protected void onCleared() {
        services.operations().entries().removeObserver(operationObserver);
    }

    @NonNull
    LiveData<State> state() {
        return state;
    }

    /** Meldet einmal den angelegten Request. */
    @NonNull
    LiveData<Event<ForgeRepository.Entry>> created() {
        return created;
    }

    @NonNull
    LiveData<Event<String>> messages() {
        return messages;
    }

    @NonNull
    Draft draft() {
        return draft;
    }

    void edit(
            @NonNull final Draft changed
    ) {
        draft = changed;
    }

    /** Liest Repo, Projekt und Stand des Branches auf dem Server neu. */
    void load() {
        generation += 1;
        final int current = generation;
        loading = true;
        blocked = null;
        publish();
        services.io().execute(() -> {
            Loaded loaded = null;
            String problem = null;
            try {
                loaded = read();
            } catch (final Unusable unusable) {
                problem = unusable.getMessage();
            } catch (final ProviderException failed) {
                problem = failed.kind() == ProviderException.Kind.NOT_FOUND
                        ? getApplication().getString(R.string.forge_repo_not_found)
                        : ProviderErrorTexts.describe(getApplication(), failed);
            } catch (final IOException | GitFailureException | RuntimeException unreadable) {
                problem = getApplication().getString(R.string.forge_create_unreadable);
            } finally {
                final Loaded result = loaded;
                final String reason = result != null || problem != null ? problem
                        : getApplication().getString(R.string.forge_create_unreadable);
                main.post(() -> {
                    if (current == generation) {
                        apply(result, reason);
                    }
                });
            }
        });
    }

    private void apply(
            @Nullable final Loaded loaded,
            @Nullable final String problem
    ) {
        loading = false;
        blocked = problem;
        if (loaded != null) {
            target = loaded.target();
            gitlab = target.account().endpoint().provider() == ProviderType.GITLAB;
            source = loaded.source();
            publication = loaded.publication();
            branches = loaded.branches();
            if (!prefilled) {
                prefilled = true;
                draft = new Draft(loaded.subject(), loaded.defaultBranch(), draft.body(), draft.draft());
            }
        }
        publish();
    }

    /** Läuft im Hintergrund. */
    private Loaded read() throws Unusable, ProviderException, IOException, GitFailureException {
        final ForgeRepository.Target found = services.forge().target(directory)
                .orElseThrow(() -> unusable(R.string.forge_no_account));
        final File parent = directory.getParentFile();
        final RepoStatus status = services.localRepos()
                .quickStatus(new LocalRepo(directory, parent == null ? directory : parent));
        if (status.detached()) {
            throw unusable(R.string.forge_create_detached);
        }
        final List<CommitInfo> head = services.advanced().log(directory, new LogQuery(null, false, "", "", "", 0, 1));
        if (head.isEmpty()) {
            throw unusable(R.string.forge_create_empty_repo);
        }
        final String defaultBranch = services.forge().settings(found).defaultBranch();
        final String branch = status.branch();
        if (branch.equals(defaultBranch)) {
            throw new Unusable(getApplication().getString(R.string.forge_create_on_default, branch));
        }
        List<String> names;
        try {
            names = services.forge().branches(found).stream().filter(name -> !name.equals(branch)).toList();
        } catch (final ProviderException unavailable) {
            // Ohne Vorschläge lässt sich der Ziel-Branch immer noch eintippen.
            names = List.of();
        }
        return new Loaded(found, branch, head.get(0).subject(), defaultBranch, publicationOf(found, branch, head.get(0).id()),
                names);
    }

    private Publication publicationOf(
            final ForgeRepository.Target found,
            final String branch,
            final String localHead
    ) throws ProviderException {
        final Optional<String> remote = services.forge().branchHead(found, branch);
        if (remote.isEmpty()) {
            return Publication.UNPUBLISHED;
        }
        // Steht der Server weiter als wir, hat er unsere Commits trotzdem.
        return remote.get().equals(localHead) || CommitHistory.contains(directory, remote.get(), localHead)
                ? Publication.PUBLISHED : Publication.OUTDATED;
    }

    private Unusable unusable(
            final int message
    ) {
        return new Unusable(getApplication().getString(message));
    }

    /** Stößt den Push über die Warteschlange an; danach wird der Stand auf dem Server neu gelesen. */
    void push() {
        if (pushing || submitting) {
            return;
        }
        if (services.operations().hasActive(directory)) {
            messages.setValue(new Event<>(getApplication().getString(R.string.repo_delete_busy)));
            return;
        }
        final List<OperationEntry> known = services.operations().entries().getValue();
        pushMarker = known == null ? 0L : known.stream().mapToLong(OperationEntry::id).max().orElse(0L);
        pushing = true;
        error = null;
        publish();
        services.operations().enqueue(Operations.push(new PushRequest(directory, false, false)));
    }

    private void onOperations(
            @NonNull final List<OperationEntry> entries
    ) {
        if (!pushing) {
            return;
        }
        final String own = directory.getAbsolutePath();
        for (final OperationEntry entry : entries) {
            if (entry.id() > pushMarker && entry.kind() == OperationKind.PUSH && entry.directory().equals(own)
                    && entry.state().isFinished()) {
                pushing = false;
                if (entry.state() == OperationState.SUCCEEDED) {
                    load();
                } else {
                    final OperationEntry.Failure failure = entry.failure();
                    error = failure == null ? null : OperationTexts.failure(getApplication(), failure);
                    publish();
                }
                return;
            }
        }
    }

    /**
     * Legt den Request an. Ein zweiter Aufruf, solange der erste läuft oder nachdem er gelungen ist, tut nichts. Titel und
     * Ziel-Branch prüft die Oberfläche vorher.
     */
    void create() {
        if (submitting || pushing || loading || blocked != null || target == null) {
            return;
        }
        submitting = true;
        error = null;
        publish();
        final ForgeRepository.Target where = target;
        final boolean lab = gitlab;
        final NewChangeRequest request = new NewChangeRequest(draft.title().strip(), draft.body().strip(), source,
                draft.base().strip(), draft.draft());
        services.io().execute(() -> {
            ForgeRepository.Entry entry = null;
            String failure = null;
            try {
                entry = services.forge().create(where, request);
            } catch (final ForgeRefusedException refused) {
                failure = ForgeWriteTexts.describe(getApplication(), refused, ForgeWriteTexts.Action.CREATE, lab,
                        MergeBlocker.NONE, request.targetBranch());
            } catch (final ProviderException failed) {
                failure = ForgeWriteTexts.describe(getApplication(), failed);
            } finally {
                final ForgeRepository.Entry made = entry;
                final String reason = made != null || failure != null ? failure
                        : getApplication().getString(R.string.forge_uncertain);
                main.post(() -> {
                    // Nach Erfolg bleibt gesperrt: Der Bildschirm wird verlassen.
                    submitting = made != null;
                    error = reason;
                    publish();
                    if (made != null) {
                        created.setValue(new Event<>(made));
                    }
                });
            }
        });
    }

    private void publish() {
        state.setValue(new State(loading, gitlab, target == null ? "" : target.project().path(), source, blocked, publication,
                pushing, submitting, branches, error));
    }
}
