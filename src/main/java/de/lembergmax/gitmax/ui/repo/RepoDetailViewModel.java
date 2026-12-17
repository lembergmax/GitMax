package de.lembergmax.gitmax.ui.repo;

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
import de.lembergmax.gitmax.domain.GitLfs;
import de.lembergmax.gitmax.domain.IgnoreRules;
import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.TransportPolicy;
import de.lembergmax.gitmax.domain.WebLinks;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.BranchInfo;
import de.lembergmax.gitmax.domain.model.ChangedFile;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.CommitRequest;
import de.lembergmax.gitmax.domain.model.DiscardOutcome;
import de.lembergmax.gitmax.domain.model.DiscardUndo;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.LfsMissing;
import de.lembergmax.gitmax.domain.model.LocalRepo;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.PushRequest;
import de.lembergmax.gitmax.domain.model.RepoStatus;
import de.lembergmax.gitmax.domain.model.UpdateRequest;
import de.lembergmax.gitmax.domain.model.WorkingTree;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationState;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.git.ssh.KnownHostsStore;
import de.lembergmax.gitmax.ops.Operations;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.repository.RepoRemover;
import de.lembergmax.gitmax.ui.common.Event;

import org.eclipse.jgit.api.errors.GitAPIException;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Zustand und Aktionen eines einzelnen Repos: Status, Änderungen, Vormerken, Committen, Aktualisieren und
 * Pushen. Zeigt außerdem den laufenden Vorgang dieses Repos und, wenn der letzte scheiterte, den Grund.
 */
public final class RepoDetailViewModel extends AndroidViewModel {

    /**
     * Was der Bildschirm zeichnet.
     *
     * @param name       Ordnername
     * @param path       vollständiger Pfad
     * @param loading    der Zustand wird gerade gelesen
     * @param unreadable das Repo ließ sich nicht lesen
     * @param status     Zustand des Branches, {@code null} bis er gelesen ist
     * @param tree       Änderungen, {@code null} bis sie gelesen sind
     * @param active     wartender oder laufender Vorgang dieses Repos
     * @param failure    zuletzt gescheiterter Vorgang dieses Repos, solange er nicht ausgeblendet wurde
     * @param usesLfs    {@code .gitattributes} bindet Dateien an Git LFS
     * @param lfsMissing LFS-Dateien, an deren Stelle noch der Zeiger steht
     * @param canUndoDiscard ein Verwerfen lässt sich noch zurückholen
     * @param webUrl     die Seite des Repos beim Anbieter, {@code null} ohne Remote
     * @param selection  die ausgewählten Zeilen der Änderungsliste (Schlüssel aus {@link RepoDetailAdapter#keyOf}), leer ohne Auswahl
     * @param switching  der Branch wird gerade gewechselt
     * @param forge      der Anbieter, bei dem das Repo liegt und für den ein Konto verbunden ist, sonst {@code null}
     */
    public record UiState(
            @NonNull String name,
            @NonNull String path,
            boolean loading,
            boolean unreadable,
            @Nullable RepoStatus status,
            @Nullable WorkingTree tree,
            @Nullable OperationEntry active,
            @Nullable OperationEntry failure,
            boolean usesLfs,
            @NonNull LfsMissing lfsMissing,
            boolean canUndoDiscard,
            @Nullable String webUrl,
            @NonNull Set<String> selection,
            boolean switching,
            @Nullable ProviderType forge
    ) {
    }

    /**
     * Ausgang eines Commits.
     *
     * @param shortId gekürzte Kennung bei Erfolg
     * @param error   Beschreibung bei Misserfolg
     */
    public record CommitResult(
            @Nullable String shortId,
            @Nullable String error
    ) {
    }

    /**
     * Was die Rückfrage vor dem Verwerfen zeigt.
     *
     * @param paths   die Dateien, die verworfen würden
     * @param changed davon geänderte oder gelöschte Dateien, die auf den letzten Commit zurückgehen
     * @param created davon neue Dateien, die gelöscht werden
     * @param unsaved Dateien, die sich nicht sichern lassen und danach weg sind
     */
    public record DiscardPrompt(
            @NonNull List<String> paths,
            int changed,
            int created,
            @NonNull List<String> unsaved
    ) {
    }

    /** Eine Git-Aktion, die scheitern darf. */
    private interface GitTask {

        void run() throws GitFailureException;
    }

    /** Größer ist keine sinnvolle {@code .gitattributes}; so bleibt das Lesen beim Laden billig. */
    private static final long MAX_ATTRIBUTES_BYTES = 64 * 1024L;

    private final ServiceLocator services;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<UiState> state = new MutableLiveData<>();
    private final MutableLiveData<Event<String>> messages = new MutableLiveData<>();
    private final MutableLiveData<Event<CommitResult>> commitResults = new MutableLiveData<>();
    private final MutableLiveData<Event<Boolean>> deletions = new MutableLiveData<>();
    private final MutableLiveData<Event<DiscardPrompt>> discardPrompts = new MutableLiveData<>();
    private final MutableLiveData<Event<DiscardOutcome>> discardOutcomes = new MutableLiveData<>();
    private final MutableLiveData<Event<List<BranchInfo>>> branchChoices = new MutableLiveData<>();
    private final Observer<List<OperationEntry>> operationObserver = this::onOperations;

    private File directory;
    private LocalRepo repo;
    private boolean loading = true;
    private boolean unreadable;
    private RepoStatus status;
    private WorkingTree tree;
    private OperationEntry active;
    private OperationEntry failure;
    private boolean usesLfs;
    private LfsMissing lfsMissing = LfsMissing.NONE;
    private boolean canUndoDiscard;
    private String webUrl;
    private final Set<String> selection = new LinkedHashSet<>();
    private boolean branchesPending;
    private boolean switching;
    private ProviderType forge;
    private String defaultBranch;
    private long dismissedFailureId;
    private int loadGeneration;
    /** Die beendeten Vorgänge dieses Repos beim letzten Stand, {@code null} vor dem ersten. */
    private Set<Long> finishedIds;

    public RepoDetailViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
    }

    /** Legt das Repo fest; ein zweiter Aufruf (Drehung des Bildschirms) ändert nichts. */
    public void init(
            @NonNull final String path
    ) {
        if (directory != null) {
            return;
        }
        directory = new File(path);
        final File parent = directory.getParentFile();
        repo = new LocalRepo(directory, parent == null ? directory : parent);
        services.operations().entries().observeForever(operationObserver);
        publish();
        reload();
    }

    @NonNull
    public LiveData<UiState> state() {
        return state;
    }

    @NonNull
    public LiveData<Event<String>> messages() {
        return messages;
    }

    @NonNull
    public LiveData<Event<CommitResult>> commitResults() {
        return commitResults;
    }

    /** Meldet einmal, dass das Repo vom Gerät gelöscht wurde. */
    @NonNull
    public LiveData<Event<Boolean>> deletions() {
        return deletions;
    }

    /** Meldet einmal, dass die Rückfrage vor dem Verwerfen gezeigt werden soll. */
    @NonNull
    public LiveData<Event<DiscardPrompt>> discardPrompts() {
        return discardPrompts;
    }

    /** Meldet einmal, was ein Verwerfen getan hat; die Oberfläche bietet dann „Rückgängig“ an. */
    @NonNull
    public LiveData<Event<DiscardOutcome>> discardOutcomes() {
        return discardOutcomes;
    }

    /** Meldet einmal die Branches, zwischen denen die Auswahl im Kopf wechseln kann. */
    @NonNull
    public LiveData<Event<List<BranchInfo>>> branchChoices() {
        return branchChoices;
    }

    @NonNull
    public File directory() {
        return directory;
    }

    /**
     * Ob sich aus dem aktuellen Branch ein Pull-/Merge-Request anlegen lässt: Er ist nicht der Standard-Branch. Ohne
     * geladene Repo-Liste gelten {@code main} und {@code master} als solcher.
     */
    boolean offersNewRequest() {
        if (forge == null || status == null || status.detached()) {
            return false;
        }
        return defaultBranch != null ? !status.branch().equals(defaultBranch)
                : !status.branch().equals("main") && !status.branch().equals("master");
    }

    @Override
    protected void onCleared() {
        services.operations().entries().removeObserver(operationObserver);
    }

    /** Liest Status und Änderungen neu. */
    public void reload() {
        loading = true;
        publish();
        loadGeneration += 1;
        final int generation = loadGeneration;
        services.io().execute(() -> {
            RepoStatus newStatus = null;
            WorkingTree newTree = null;
            boolean undoable = false;
            final String page = readWebUrl();
            final Optional<ForgeRepository.Target> target = services.forge().target(directory);
            final ProviderType provider = target.map(found -> found.account().endpoint().provider()).orElse(null);
            final String knownDefault = target.flatMap(services.forge()::knownDefaultBranch).orElse(null);
            boolean failed = false;
            final boolean lfs = readUsesLfs();
            final LfsMissing missing = readLfsMissing();
            try {
                newStatus = services.localRepos().fullStatus(repo);
                newTree = services.engine().status(directory);
                undoable = services.engine().canUndoDiscard(directory);
            } catch (final IOException | GitAPIException | GitFailureException | RuntimeException unreadableRepo) {
                failed = true;
            }
            final RepoStatus loadedStatus = newStatus;
            final WorkingTree loadedTree = newTree;
            final boolean loadUndoable = undoable;
            final boolean loadFailed = failed;
            main.post(() -> {
                // Ein neueres Laden hat Vorrang; dieses Ergebnis ist dann schon veraltet.
                if (generation != loadGeneration) {
                    return;
                }
                status = loadedStatus;
                tree = loadedTree;
                usesLfs = lfs;
                lfsMissing = missing;
                canUndoDiscard = loadUndoable;
                webUrl = page;
                forge = provider;
                defaultBranch = knownDefault;
                if (loadedTree != null) {
                    // Was inzwischen nicht mehr geändert ist (committet, verworfen, von außen), fällt aus der Auswahl.
                    selection.retainAll(selectableKeys(loadedTree));
                }
                unreadable = loadFailed;
                loading = false;
                publish();
            });
        });
    }

    /** Merkt oder nimmt zurück: wechselt die Vormerkung der Datei. */
    public void toggle(
            @NonNull final ChangedFile file,
            final boolean staged
    ) {
        if (staged) {
            run(() -> services.engine().unstage(directory, List.of(file.path())));
        } else {
            run(() -> services.engine().stage(directory, List.of(file.path())));
        }
    }

    /** Merkt eine Datei vor und liest danach den Stand neu. */
    public void stage(
            @NonNull final String path
    ) {
        run(() -> services.engine().stage(directory, List.of(path)));
    }

    public void stageAll(
            @NonNull final List<ChangedFile> files
    ) {
        run(() -> services.engine().stage(directory, paths(files)));
    }

    public void unstageAll(
            @NonNull final List<ChangedFile> files
    ) {
        run(() -> services.engine().unstage(directory, paths(files)));
    }

    /**
     * Bereitet das Verwerfen vor: Die Oberfläche zeigt die Rückfrage mit den Zahlen und dem Hinweis auf Dateien ohne Sicherung.
     * Mehrfach genannte Pfade (vorgemerkt und zugleich weiter verändert) zählen einmal.
     */
    public void requestDiscard(
            @NonNull final List<ChangedFile> files
    ) {
        final Map<String, Boolean> created = new LinkedHashMap<>();
        for (final ChangedFile file : files) {
            final boolean isNew = file.kind() == ChangedFile.Kind.UNTRACKED || file.kind() == ChangedFile.Kind.ADDED;
            created.merge(file.path(), isNew, Boolean::logicalOr);
        }
        if (created.isEmpty()) {
            return;
        }
        final List<String> paths = new ArrayList<>(created.keySet());
        final int createdCount = (int) created.values().stream().filter(Boolean::booleanValue).count();
        services.io().execute(() -> {
            try {
                final List<String> unsaved = services.engine().unsavedByDiscard(directory, paths);
                final DiscardPrompt prompt = new DiscardPrompt(paths, paths.size() - createdCount, createdCount, unsaved);
                main.post(() -> discardPrompts.setValue(new Event<>(prompt)));
            } catch (final GitFailureException failed) {
                main.post(() -> messages.setValue(new Event<>(describe(failed))));
            }
        });
    }

    /** Wählt die Zeile aus oder nimmt sie aus der Auswahl. */
    public void toggleSelection(
            @NonNull final String key
    ) {
        if (!selection.remove(key)) {
            selection.add(key);
        }
        publish();
    }

    public void clearSelection() {
        if (!selection.isEmpty()) {
            selection.clear();
            publish();
        }
    }

    /** Wählt alle Dateien aus, die sich vormerken, zurücknehmen oder verwerfen lassen (Konflikte nicht). */
    public void selectAllChanges() {
        if (tree == null) {
            return;
        }
        selection.addAll(selectableKeys(tree));
        publish();
    }

    /** Merkt die ausgewählten, noch nicht vorgemerkten Dateien vor und hebt die Auswahl auf. */
    public void stageSelected() {
        if (tree == null) {
            return;
        }
        final List<ChangedFile> files = new ArrayList<>(selectedIn(RepoDetailAdapter.Section.UNSTAGED, tree.unstaged()));
        files.addAll(selectedIn(RepoDetailAdapter.Section.UNTRACKED, tree.untracked()));
        clearSelection();
        if (!files.isEmpty()) {
            stageAll(files);
        }
    }

    /** Nimmt die ausgewählten vorgemerkten Dateien zurück und hebt die Auswahl auf. */
    public void unstageSelected() {
        if (tree == null) {
            return;
        }
        final List<ChangedFile> files = selectedIn(RepoDetailAdapter.Section.STAGED, tree.staged());
        clearSelection();
        if (!files.isEmpty()) {
            unstageAll(files);
        }
    }

    /** Fragt vor dem Verwerfen der ausgewählten Dateien nach; die Auswahl bleibt, bis verworfen wird. */
    public void requestDiscardSelected() {
        if (tree == null) {
            return;
        }
        final List<ChangedFile> files = new ArrayList<>(selectedIn(RepoDetailAdapter.Section.STAGED, tree.staged()));
        files.addAll(selectedIn(RepoDetailAdapter.Section.UNSTAGED, tree.unstaged()));
        files.addAll(selectedIn(RepoDetailAdapter.Section.UNTRACKED, tree.untracked()));
        requestDiscard(files);
    }

    private List<ChangedFile> selectedIn(
            final RepoDetailAdapter.Section section,
            final List<ChangedFile> files
    ) {
        final List<ChangedFile> picked = new ArrayList<>();
        for (final ChangedFile file : files) {
            if (selection.contains(RepoDetailAdapter.keyOf(section, file))) {
                picked.add(file);
            }
        }
        return picked;
    }

    private static Set<String> selectableKeys(
            final WorkingTree working
    ) {
        final Set<String> keys = new LinkedHashSet<>();
        for (final ChangedFile file : working.staged()) {
            keys.add(RepoDetailAdapter.keyOf(RepoDetailAdapter.Section.STAGED, file));
        }
        for (final ChangedFile file : working.unstaged()) {
            keys.add(RepoDetailAdapter.keyOf(RepoDetailAdapter.Section.UNSTAGED, file));
        }
        for (final ChangedFile file : working.untracked()) {
            keys.add(RepoDetailAdapter.keyOf(RepoDetailAdapter.Section.UNTRACKED, file));
        }
        return keys;
    }

    /** Liest die Branches für die Auswahl im Kopf; ein zweiter Tipp, solange gelesen wird, öffnet keine zweite Auswahl. */
    public void requestBranches() {
        if (branchesPending || switching) {
            return;
        }
        branchesPending = true;
        services.io().execute(() -> {
            List<BranchInfo> read = null;
            String error = null;
            try {
                read = switchTargets(services.advanced().branches(directory));
            } catch (final GitFailureException failed) {
                error = describe(failed);
            } finally {
                final List<BranchInfo> targets = read;
                final String failureText = error;
                main.post(() -> {
                    branchesPending = false;
                    if (targets != null) {
                        branchChoices.setValue(new Event<>(targets));
                    } else if (failureText != null) {
                        messages.setValue(new Event<>(failureText));
                    }
                });
            }
        });
    }

    /**
     * Wechselt auf den Branch; ein Remote-Branch wird dabei als lokaler Branch mit Tracking angelegt. Lokale Änderungen, die
     * nicht im Weg sind, kommen wie bei Git mit.
     */
    public void switchBranch(
            @NonNull final BranchInfo branch
    ) {
        if (branch.current() || switching || active != null) {
            return;
        }
        switching = true;
        publish();
        services.io().execute(() -> {
            String outcome = null;
            try {
                final String local;
                if (branch.remote()) {
                    local = services.advanced().checkoutRemoteBranch(directory, branch.name());
                } else {
                    services.advanced().checkoutBranch(directory, branch.name());
                    local = branch.name();
                }
                outcome = getApplication().getString(R.string.repo_switched, local);
            } catch (final GitFailureException failed) {
                outcome = describe(failed);
            } finally {
                final String text = outcome;
                main.post(() -> {
                    switching = false;
                    if (text != null) {
                        messages.setValue(new Event<>(text));
                    }
                    reload();
                });
            }
        });
    }

    /** Alle lokalen Branches und dazu die Remote-Branches, für die es noch keinen lokalen gibt. */
    private static List<BranchInfo> switchTargets(
            final List<BranchInfo> branches
    ) {
        final Set<String> local = new LinkedHashSet<>();
        for (final BranchInfo branch : branches) {
            if (!branch.remote()) {
                local.add(branch.name());
            }
        }
        final List<BranchInfo> targets = new ArrayList<>();
        for (final BranchInfo branch : branches) {
            if (!branch.remote() || !local.contains(branch.name().substring(branch.name().indexOf('/') + 1))) {
                targets.add(branch);
            }
        }
        return targets;
    }

    /** Verwirft die Dateien (nach der Rückfrage); die Sicherung dafür legt die Engine an. */
    public void discard(
            @NonNull final List<String> paths
    ) {
        clearSelection();
        services.io().execute(() -> {
            try {
                final DiscardOutcome outcome = services.engine().discard(directory, paths);
                main.post(() -> discardOutcomes.setValue(new Event<>(outcome)));
            } catch (final GitFailureException failed) {
                main.post(() -> messages.setValue(new Event<>(describe(failed))));
            }
            reloadFromBackground();
        });
    }

    /**
     * Trägt das Muster in die {@code .gitignore} im Wurzelordner des Repos ein (sie wird bei Bedarf angelegt) und liest danach den
     * Stand neu: Die ignorierten Dateien verschwinden aus der Liste. Ein Muster, das schon drinsteht, ändert nichts.
     */
    public void ignore(
            @NonNull final String pattern
    ) {
        services.io().execute(() -> {
            final File file = new File(directory, ".gitignore");
            try {
                final String existing = file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
                final String updated = IgnoreRules.append(existing, pattern);
                if (!updated.equals(existing)) {
                    Files.write(file.toPath(), updated.getBytes(StandardCharsets.UTF_8));
                }
                main.post(() -> messages.setValue(new Event<>(getApplication().getString(R.string.repo_ignored, pattern))));
            } catch (final IOException unwritable) {
                main.post(() -> messages.setValue(new Event<>(getApplication().getString(R.string.repo_ignore_failed))));
            }
            reloadFromBackground();
        });
    }

    /** Holt das jüngste Verwerfen zurück und meldet, was zurückkam und was übersprungen wurde. */
    public void undoDiscard() {
        services.io().execute(() -> {
            try {
                final DiscardUndo undo = services.engine().undoDiscard(directory);
                final String text = undoText(undo);
                main.post(() -> messages.setValue(new Event<>(text)));
            } catch (final GitFailureException failed) {
                main.post(() -> messages.setValue(new Event<>(describe(failed))));
            }
            reloadFromBackground();
        });
    }

    private String undoText(
            final DiscardUndo undo
    ) {
        final Application app = getApplication();
        if (undo.restored() == 0 && undo.skipped().isEmpty()) {
            return app.getString(R.string.repo_discard_undo_empty);
        }
        if (undo.skipped().isEmpty()) {
            return app.getResources().getQuantityString(R.plurals.repo_discard_undone, undo.restored(), undo.restored());
        }
        return app.getString(R.string.repo_discard_undone_skipped, undo.restored(), undo.skipped().size());
    }

    /** Aktualisiert das Repo; Konflikte bleiben im Repo stehen, damit man sie lösen kann. */
    public void update(
            final boolean autoStash
    ) {
        services.operations().enqueue(Operations.update(new UpdateRequest(
                directory, services.repoSettings().updateStrategy(directory), UpdateRequest.ConflictPolicy.LEAVE, autoStash)));
    }

    public void fetch() {
        services.operations().enqueue(Operations.fetch(directory));
    }

    /** Lädt die LFS-Inhalte, die noch fehlen. */
    public void downloadLfs() {
        services.operations().enqueue(Operations.lfsDownload(directory));
    }

    /** Pusht; gibt {@code false} zurück, wenn es nichts zu pushen gibt. */
    public boolean push() {
        if (status != null && status.hasUpstream() && status.ahead() == 0) {
            return false;
        }
        services.operations().enqueue(Operations.push(new PushRequest(directory, false, false)));
        return true;
    }

    /** Erzwingt den Push: der Branch auf dem Server wird durch den lokalen Stand ersetzt (mit Lease-Prüfung der Engine). */
    public void forcePush() {
        services.operations().enqueue(Operations.push(new PushRequest(directory, false, true)));
    }

    /** Löscht das Repo samt Arbeitskopie vom Gerät; läuft noch ein Vorgang dafür, geschieht nichts. */
    public void deleteFromDevice() {
        if (active != null) {
            messages.setValue(new Event<>(getApplication().getString(R.string.repo_delete_busy)));
            return;
        }
        services.io().execute(() -> {
            String error = null;
            try {
                services.repoRemover().delete(directory);
            } catch (final RepoRemover.RemovalException failed) {
                error = getApplication().getString(failed.reason() == RepoRemover.Reason.WORKSPACE_ROOT
                        ? R.string.repo_delete_root : R.string.repo_delete_failed);
            }
            final String failure = error;
            main.post(() -> {
                if (failure == null) {
                    deletions.setValue(new Event<>(Boolean.TRUE));
                } else {
                    messages.setValue(new Event<>(failure));
                    reload();
                }
            });
        });
    }

    public void abortMerge() {
        run(() -> services.engine().abortMerge(directory));
    }

    /** Die SSH-Server, denen die App vertraut; die Oberfläche zeigt damit den Fingerabdruck eines gescheiterten Vorgangs. */
    @NonNull
    public KnownHostsStore knownHosts() {
        return services.knownHosts();
    }

    /** Ob die Warteschlange den Vorgang selbst wiederholen kann (nicht mehr nach einem Neustart der App). */
    public boolean canRetry(
            @NonNull final OperationEntry entry
    ) {
        return services.operations().canRetry(entry);
    }

    /**
     * Stellt einen gescheiterten Vorgang erneut ein. Nach einem Neustart der App kennt die Warteschlange ihn nur noch aus dem
     * Verlauf und kann ihn nicht wiederholen; dann wird derselbe Vorgang für dieses Repo neu angestoßen, statt still nichts zu tun.
     */
    public void retry(
            @NonNull final OperationEntry entry
    ) {
        if (services.operations().canRetry(entry)) {
            services.operations().retry(entry);
            return;
        }
        switch (entry.kind()) {
            case UPDATE:
                update(false);
                break;
            case FETCH:
                fetch();
                break;
            case PUSH:
                push();
                break;
            case LFS:
                downloadLfs();
                break;
            default:
                break;
        }
    }

    public void dismissFailure() {
        if (failure != null) {
            dismissedFailureId = failure.id();
            failure = null;
            publish();
        }
    }

    /** Die Identität für Commits in diesem Repo, falls eine bestimmbar ist. */
    @NonNull
    public Optional<CommitIdentity> identity() {
        return services.identities().resolve(directory);
    }

    public void chooseIdentity(
            @NonNull final CommitIdentity identity
    ) {
        services.identities().choose(directory, identity);
    }

    /**
     * Committet; bei {@code stageAll} wird vorher alles vorgemerkt, bei {@code thenPush} danach gepusht. Das
     * Ergebnis kommt über {@link #commitResults()}.
     */
    public void commit(
            @NonNull final String message,
            @NonNull final CommitIdentity identity,
            final boolean amend,
            final boolean stageAll,
            final boolean thenPush
    ) {
        services.io().execute(() -> {
            CommitResult result = null;
            try {
                if (stageAll) {
                    final WorkingTree current = services.engine().status(directory);
                    final List<String> toStage = new ArrayList<>();
                    current.unstaged().forEach(file -> toStage.add(file.path()));
                    current.untracked().forEach(file -> toStage.add(file.path()));
                    services.engine().stage(directory, toStage);
                }
                final String id = services.engine().commit(new CommitRequest(directory, message, identity, amend));
                result = new CommitResult(id, null);
                if (thenPush) {
                    services.operations().enqueue(Operations.push(new PushRequest(directory, false, false)));
                }
            } catch (final GitFailureException failed) {
                result = new CommitResult(null, describe(failed));
            } finally {
                // Auch nach einem Error (zu wenig Speicher): Das Commit-Sheet wartet auf eine Antwort und bliebe sonst gesperrt.
                final CommitResult outcome = result != null ? result
                        : new CommitResult(null, getApplication().getString(R.string.op_failure_unknown));
                main.post(() -> commitResults.setValue(new Event<>(outcome)));
                reloadFromBackground();
            }
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    private void run(
            @NonNull final GitTask task
    ) {
        services.io().execute(() -> {
            try {
                task.run();
            } catch (final GitFailureException failed) {
                main.post(() -> messages.setValue(new Event<>(describe(failed))));
            }
            reloadFromBackground();
        });
    }

    /** Die Seite des Repos beim Anbieter, aus dem Remote {@code origin}; {@code null}, wenn es keinen gibt. */
    private String readWebUrl() {
        final Optional<RemoteUrl> origin = services.localRepos().origin(repo);
        if (origin.isEmpty()) {
            return null;
        }
        final List<AccountEndpoint> endpoints = services.accounts().all().stream().map(Account::endpoint).toList();
        return WebLinks.repo(origin.get(), !TransportPolicy.isInsecureHost(endpoints, origin.get().host()));
    }

    /** Ob {@code .gitattributes} im Wurzelordner irgendein Muster an den LFS-Filter bindet. */
    private boolean readUsesLfs() {
        final File attributes = new File(directory, ".gitattributes");
        if (!attributes.isFile() || attributes.length() > MAX_ATTRIBUTES_BYTES) {
            return false;
        }
        try {
            return GitLfs.usesLfs(new String(Files.readAllBytes(attributes.toPath()), StandardCharsets.UTF_8));
        } catch (final IOException unreadable) {
            return false;
        }
    }

    private LfsMissing readLfsMissing() {
        try {
            return services.engine().lfsMissing(directory);
        } catch (final GitFailureException | RuntimeException unreadableRepo) {
            // Ein unlesbares Repo meldet schon der Status; der Hinweis auf LFS entfällt dann.
            return LfsMissing.NONE;
        }
    }

    private void reloadFromBackground() {
        main.post(this::reload);
    }

    private String describe(
            @NonNull final GitFailureException failed
    ) {
        return OperationTexts.failure(getApplication(),
                new OperationEntry.Failure(failed.kind(), failed.getMessage(), failed.paths()));
    }

    private static List<String> paths(
            final List<ChangedFile> files
    ) {
        final List<String> paths = new ArrayList<>(files.size());
        for (final ChangedFile file : files) {
            paths.add(file.path());
        }
        return paths;
    }

    private void onOperations(
            @NonNull final List<OperationEntry> entries
    ) {
        final String own = directory.getAbsolutePath();
        OperationEntry running = null;
        OperationEntry queued = null;
        OperationEntry latestFinished = null;
        final Set<Long> finished = new HashSet<>();
        for (final OperationEntry entry : entries) {
            if (!entry.directory().equals(own)) {
                continue;
            }
            if (entry.state() == OperationState.RUNNING) {
                running = entry;
            } else if (entry.state() == OperationState.QUEUED) {
                queued = entry;
            } else {
                finished.add(entry.id());
                if (latestFinished == null || entry.id() > latestFinished.id()) {
                    latestFinished = entry;
                }
            }
        }
        // Ein Fehler gilt nur, solange nichts Neueres für dieses Repo beendet wurde.
        final OperationEntry lastFailure = latestFinished != null
                && latestFinished.state() == OperationState.FAILED
                && latestFinished.id() > dismissedFailureId ? latestFinished : null;
        final OperationEntry nowActive = running != null ? running : queued;
        final boolean justFinished = active != null && nowActive == null;
        // Die Warteschlange meldet nur den jüngsten Stand: Ein schneller Vorgang ist oft schon beendet, ohne je laufend
        // erschienen zu sein. Ohne diesen Vergleich bliebe, was er geändert hat (auch ein Konflikt), unsichtbar.
        final boolean newlyFinished = finishedIds != null && !finishedIds.containsAll(finished);
        finishedIds = finished;
        active = nowActive;
        failure = lastFailure;
        publish();
        if (justFinished || newlyFinished) {
            reload();
        }
    }

    /**
     * Der Fehler, den das Banner zeigt. Ein Konflikt, der im Repo nicht mehr besteht (gelöst und fortgesetzt, oder ein
     * Sammel-Update hat ihn sauber zurückgenommen), führte mit „Konflikte öffnen“ ins Leere und kam bei jedem Öffnen wieder.
     */
    @Nullable
    private OperationEntry visibleFailure() {
        if (active != null || failure == null) {
            return null;
        }
        final OperationEntry.Failure reason = failure.failure();
        final boolean conflictGone = reason != null
                && (reason.kind() == GitFailureKind.CONFLICT || reason.kind() == GitFailureKind.MERGE_IN_PROGRESS)
                && tree != null && tree.conflicts().isEmpty() && !tree.inProgress();
        return conflictGone ? null : failure;
    }

    private void publish() {
        state.setValue(new UiState(directory.getName(), directory.getAbsolutePath(), loading, unreadable,
                status, tree, active, visibleFailure(), usesLfs, lfsMissing, canUndoDiscard, webUrl, Set.copyOf(selection), switching,
                forge));
    }
}
