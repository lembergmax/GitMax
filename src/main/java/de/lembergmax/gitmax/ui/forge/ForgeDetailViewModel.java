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
import de.lembergmax.gitmax.domain.model.BranchCleanup;
import de.lembergmax.gitmax.domain.model.CiState;
import de.lembergmax.gitmax.domain.model.ForgeComment;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeSettings;
import de.lembergmax.gitmax.domain.model.MergeBlocker;
import de.lembergmax.gitmax.domain.model.MergeCommand;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.RequestCheckout;
import de.lembergmax.gitmax.domain.model.RequestState;
import de.lembergmax.gitmax.ops.Operations;
import de.lembergmax.gitmax.provider.ForgeRefusedException;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.ui.common.Event;
import de.lembergmax.gitmax.ui.common.ProviderErrorTexts;

import java.util.List;

/**
 * Ein Request oder Issue mit Prüfergebnis und Gespräch, samt Kommentieren und Mergen. Solange eine Anfrage, die etwas
 * ändert, unterwegs ist, nimmt das ViewModel keine zweite an; das gilt auch über eine Drehung hinweg.
 */
public final class ForgeDetailViewModel extends AndroidViewModel {

    /**
     * @param item       mit Branches, sobald sie geladen sind
     * @param comments   leer, solange sie zum ersten Mal laden
     * @param error      warum etwas fehlt
     * @param checkout   Auftrag zum Auschecken, {@code null} ohne lokales Repo
     * @param state      offen, gemergt oder geschlossen
     * @param loaded     Request und Gespräch wurden ohne Fehler gelesen
     * @param canMerge   der gezeigte Stand lässt sich mergen
     * @param merging    das Mergen wird vorbereitet oder läuft
     * @param sending    der Kommentar ist unterwegs
     * @param writeError warum das Mergen nicht ging
     * @param sendError  warum der Kommentar nicht ankam
     */
    record State(
            boolean loading,
            @NonNull ForgeItem item,
            @NonNull CiState ci,
            @NonNull List<ForgeComment> comments,
            @Nullable String error,
            @Nullable RequestCheckout checkout,
            @NonNull RequestState state,
            boolean loaded,
            boolean canMerge,
            boolean merging,
            boolean sending,
            @Nullable String writeError,
            @Nullable String sendError
    ) {
    }

    private final ServiceLocator services;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final MutableLiveData<Event<String>> messages = new MutableLiveData<>();
    private final MutableLiveData<Event<MergePrompt>> mergePrompts = new MutableLiveData<>();
    private final MutableLiveData<Event<Boolean>> commentsSent = new MutableLiveData<>();
    private final MutableLiveData<Event<Boolean>> merges = new MutableLiveData<>();
    private ForgeRepository.Entry entry;
    private boolean gitlab;
    private int generation;

    private boolean loading;
    private ForgeItem item;
    private CiState ci = CiState.NONE;
    private List<ForgeComment> comments = List.of();
    private String error;
    private RequestCheckout checkout;
    private RequestState requestState = RequestState.OPEN;
    private MergeBlocker blocker = MergeBlocker.NONE;
    private boolean loaded;
    private boolean merging;
    private boolean sending;
    private String writeError;
    private String sendError;
    private String draft = "";

    public ForgeDetailViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
    }

    void start(
            @NonNull final ForgeRepository.Entry shown
    ) {
        if (entry == null) {
            entry = shown;
            item = shown.item();
            gitlab = services.forge().provider(shown.accountId()).filter(type -> type == ProviderType.GITLAB).isPresent();
            load();
        }
    }

    @NonNull
    LiveData<State> state() {
        return state;
    }

    /** Einmalige Rückmeldungen, etwa „Gemergt“. */
    @NonNull
    LiveData<Event<String>> messages() {
        return messages;
    }

    @NonNull
    LiveData<Event<MergePrompt>> mergePrompts() {
        return mergePrompts;
    }

    /** Meldet einmal, dass ein Kommentar angekommen ist; das Eingabefeld leert sich dann. */
    @NonNull
    LiveData<Event<Boolean>> commentsSent() {
        return commentsSent;
    }

    /** Meldet einmal, dass gemergt wurde; die Liste dahinter lädt dann neu. */
    @NonNull
    LiveData<Event<Boolean>> merges() {
        return merges;
    }

    @NonNull
    String commentDraft() {
        return draft;
    }

    void setCommentDraft(
            @NonNull final String text
    ) {
        draft = text;
    }

    /**
     * Reiht das Auschecken ein. Gibt {@code false} zurück, wenn für das Repo schon ein Vorgang wartet oder läuft.
     */
    boolean checkOut(
            @NonNull final RequestCheckout wanted
    ) {
        if (services.operations().hasActive(wanted.repo())) {
            return false;
        }
        services.operations().enqueue(Operations.checkoutRequest(wanted));
        return true;
    }

    /** Neu laden auf Wunsch des Nutzers; die Meldungen früherer Versuche verschwinden. */
    void reload() {
        writeError = null;
        sendError = null;
        load();
    }

    private void load() {
        generation += 1;
        final int current = generation;
        loading = true;
        loaded = false;
        error = null;
        publish();
        final ForgeItem asked = entry.item();
        services.io().execute(() -> {
            ForgeItem found = asked;
            CiState checks = CiState.NONE;
            RequestState openness = RequestState.OPEN;
            MergeBlocker obstacle = MergeBlocker.NONE;
            List<ForgeComment> conversation = List.of();
            String problem = null;
            RequestCheckout clone = null;
            boolean complete = false;
            try {
                if (found.changeRequest()) {
                    final ForgeDetails details = services.forge().details(entry.accountId(), found);
                    found = details.item();
                    checks = details.ci();
                    openness = details.state();
                    obstacle = details.blocker();
                    final ForgeItem full = found;
                    clone = services.forge().localClone(entry.accountId(), full)
                            .flatMap(directory -> services.forge().checkout(entry.accountId(), full, directory))
                            .orElse(null);
                }
                conversation = services.forge().comments(entry.accountId(), found);
                complete = true;
            } catch (final ProviderException failed) {
                problem = ProviderErrorTexts.describe(getApplication(), failed);
            } finally {
                final ForgeItem shown = found;
                final CiState shownChecks = checks;
                final RequestState shownState = openness;
                final MergeBlocker shownBlocker = obstacle;
                final List<ForgeComment> shownComments = conversation;
                final String shownProblem = problem;
                final RequestCheckout shownCheckout = clone;
                final boolean shownComplete = complete;
                main.post(() -> {
                    if (current != generation) {
                        return;
                    }
                    loading = false;
                    item = shown;
                    ci = shownChecks;
                    requestState = shownState;
                    blocker = shownBlocker;
                    comments = shownComments;
                    error = shownProblem;
                    checkout = shownCheckout;
                    loaded = shownComplete;
                    publish();
                });
            }
        });
    }

    /** Schickt den Entwurf als Kommentar ab. */
    void sendComment() {
        final String body = draft.strip();
        if (sending || !loaded || body.isEmpty()) {
            return;
        }
        sending = true;
        sendError = null;
        publish();
        final ForgeItem target = item;
        services.io().execute(() -> {
            String failure = null;
            boolean sent = false;
            try {
                services.forge().comment(entry.accountId(), target, body);
                sent = true;
            } catch (final ForgeRefusedException refused) {
                failure = ForgeWriteTexts.describe(getApplication(), refused, ForgeWriteTexts.Action.COMMENT, gitlab,
                        MergeBlocker.NONE, "");
            } catch (final ProviderException failed) {
                failure = ForgeWriteTexts.describe(getApplication(), failed);
            } finally {
                final boolean arrived = sent;
                // Ohne Antwort und ohne Grund (ein Error) ist offen, ob der Kommentar ankam.
                final String reason = arrived || failure != null ? failure : getApplication().getString(R.string.forge_uncertain);
                main.post(() -> {
                    sending = false;
                    sendError = reason;
                    if (arrived) {
                        draft = "";
                        commentsSent.setValue(new Event<>(Boolean.TRUE));
                        load();
                    } else {
                        publish();
                    }
                });
            }
        });
    }

    /**
     * Holt den Stand frisch und meldet, was die Bestätigung zeigt. Hat sich der Branch seit der Anzeige geändert oder ist der
     * Request nicht mehr offen, wird stattdessen neu geladen.
     */
    void prepareMerge() {
        if (merging || !canMerge()) {
            return;
        }
        merging = true;
        writeError = null;
        publish();
        final ForgeItem shown = item;
        services.io().execute(() -> {
            MergePrompt prompt = null;
            String problem = null;
            boolean outdated = false;
            try {
                final ForgeDetails fresh = services.forge().details(entry.accountId(), shown);
                if (fresh.state() != RequestState.OPEN) {
                    problem = getApplication().getString(R.string.forge_no_longer_open);
                    outdated = true;
                } else if (!fresh.item().headSha().equals(shown.headSha())) {
                    problem = getApplication().getString(R.string.forge_changed);
                    outdated = true;
                } else {
                    final ForgeSettings settings = services.forge().settings(entry.accountId(), shown);
                    prompt = MergePrompt.of(fresh, settings, gitlab);
                }
            } catch (final ProviderException failed) {
                problem = ProviderErrorTexts.describe(getApplication(), failed);
            } finally {
                final MergePrompt ready = prompt;
                final String reason = problem;
                final boolean stale = outdated;
                main.post(() -> {
                    merging = false;
                    writeError = reason;
                    if (stale) {
                        load();
                        return;
                    }
                    if (ready != null) {
                        ci = ready.ci();
                        blocker = ready.blocker();
                        mergePrompts.setValue(new Event<>(ready));
                    }
                    publish();
                });
            }
        });
    }

    /** Mergt den bestätigten Stand. */
    void merge(
            @NonNull final MergeCommand command
    ) {
        if (merging) {
            return;
        }
        if (!canMerge() || !command.expectedSha().equals(item.headSha())) {
            writeError = getApplication().getString(R.string.forge_changed);
            load();
            return;
        }
        merging = true;
        writeError = null;
        publish();
        final ForgeItem shown = item;
        final MergeBlocker known = blocker;
        services.io().execute(() -> {
            BranchCleanup cleanup = null;
            String failure = null;
            boolean outdated = false;
            try {
                cleanup = services.forge().merge(entry.accountId(), shown, command);
            } catch (final ForgeRefusedException refused) {
                failure = ForgeWriteTexts.describe(getApplication(), refused, ForgeWriteTexts.Action.MERGE, gitlab, known,
                        shown.targetBranch());
                outdated = refused.reason() == ForgeRefusedException.Reason.HEAD_CHANGED;
            } catch (final ProviderException failed) {
                failure = ForgeWriteTexts.describe(getApplication(), failed);
            } finally {
                final BranchCleanup done = cleanup;
                final boolean stale = outdated;
                final String reason = done != null || failure != null ? failure
                        : getApplication().getString(R.string.forge_uncertain);
                main.post(() -> {
                    merging = false;
                    writeError = reason;
                    if (done != null) {
                        requestState = RequestState.MERGED;
                        messages.setValue(new Event<>(getApplication().getString(mergedText(done))));
                        merges.setValue(new Event<>(Boolean.TRUE));
                        load();
                    } else if (stale) {
                        load();
                    } else {
                        publish();
                    }
                });
            }
        });
    }

    private int mergedText(
            final BranchCleanup cleanup
    ) {
        switch (cleanup) {
            case DELETED:
                return R.string.forge_merged_branch_deleted;
            case REQUESTED:
                return R.string.forge_merged_branch_requested;
            case FAILED:
                return gitlab ? R.string.forge_merged_branch_kept_gitlab : R.string.forge_merged_branch_kept_github;
            case NONE:
            default:
                return R.string.forge_merged;
        }
    }

    /** Nur ein offener Request, dessen Stand frisch gelesen ist; Entwürfe lassen sich bei keinem Anbieter mergen. */
    private boolean canMerge() {
        return loaded && item.changeRequest() && requestState == RequestState.OPEN && !item.draft()
                && !item.headSha().isEmpty();
    }

    private void publish() {
        state.setValue(new State(loading, item, ci, comments, error, checkout, requestState, loaded, canMerge(), merging,
                sending, writeError, sendError));
    }
}
