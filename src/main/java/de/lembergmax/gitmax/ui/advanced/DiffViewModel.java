package de.lembergmax.gitmax.ui.advanced;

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
import de.lembergmax.gitmax.domain.model.DiffHunk;
import de.lembergmax.gitmax.domain.model.DiffLine;
import de.lembergmax.gitmax.domain.model.FileDiff;
import de.lembergmax.gitmax.domain.model.LineEnding;
import de.lembergmax.gitmax.domain.model.LineStaging;
import de.lembergmax.gitmax.domain.model.PatchHunk;
import de.lembergmax.gitmax.domain.model.PatchLine;
import de.lembergmax.gitmax.git.GitAdvanced;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.ui.common.Event;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Lädt den Diff einer Datei: aus einem Commit oder aus der Arbeitskopie (vorgemerkt oder nicht). In der Arbeitskopie lassen
 * sich Abschnitte und einzelne Zeilen vormerken oder herausnehmen; die Auswahl übersteht eine Drehung.
 */
public final class DiffViewModel extends AndroidViewModel {

    /** Woher der Diff kommt. */
    public enum Mode {
        /** Änderung einer Datei in einem Commit. */
        COMMIT,
        /** Noch nicht Vorgemerktes. */
        WORKTREE,
        /** Vorgemerktes, das der nächste Commit enthält. */
        STAGED
    }

    /**
     * Was die Ansicht zeigt.
     *
     * @param diff              der Diff der Datei
     * @param hunks             seine Abschnitte, bei Zeilenauswahl mit den Nummern der Zeilen
     * @param version           Kennung der verglichenen Fassungen; leer, wenn sich keine Zeilen wählen lassen
     * @param wholeFileOnly     warum nur die ganze Datei geht
     * @param whitespaceIgnored ob Leerraum ignoriert wird; dann lassen sich keine Zeilen wählen
     */
    record Content(
            @NonNull FileDiff diff,
            @NonNull List<PatchHunk> hunks,
            @NonNull String version,
            @NonNull Optional<LineStaging.Reason> wholeFileOnly,
            boolean whitespaceIgnored
    ) {

        boolean selectable() {
            return !version.isEmpty();
        }
    }

    /** Ein Schreibvorgang; {@code false} heißt: Die Ansicht war veraltet, nichts wurde geschrieben. */
    private interface Write {
        boolean run() throws GitFailureException;
    }

    private final ServiceLocator services;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<Content> content = new MutableLiveData<>();
    private final MutableLiveData<Set<Integer>> selection = new MutableLiveData<>(Set.of());
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(true);
    private final MutableLiveData<Event<String>> messages = new MutableLiveData<>();

    private File repo;
    private Mode mode;
    private String commitId;
    private String path = "";
    private boolean ignoreWhitespace;
    private int generation;

    public DiffViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
    }

    /** Legt den Diff fest und lädt ihn; ein zweiter Aufruf ändert nichts. */
    public void init(
            @NonNull final String directory,
            @NonNull final Mode newMode,
            @Nullable final String commit,
            @NonNull final String filePath
    ) {
        if (repo != null) {
            return;
        }
        repo = new File(directory);
        mode = newMode;
        commitId = commit;
        path = filePath;
        load();
    }

    @NonNull
    LiveData<Content> content() {
        return content;
    }

    /** Die Nummern der ausgewählten Zeilen. */
    @NonNull
    LiveData<Set<Integer>> selection() {
        return selection;
    }

    /** {@code true}, während geladen oder geschrieben wird. */
    @NonNull
    public LiveData<Boolean> loading() {
        return loading;
    }

    @NonNull
    public LiveData<Event<String>> messages() {
        return messages;
    }

    public boolean ignoreWhitespace() {
        return ignoreWhitespace;
    }

    public void setIgnoreWhitespace(
            final boolean value
    ) {
        ignoreWhitespace = value;
        load();
    }

    /** Wählt eine Zeile aus oder wieder ab. */
    void toggle(
            final int change
    ) {
        if (busy()) {
            return;
        }
        final Set<Integer> next = new HashSet<>(selected());
        if (!next.remove(change)) {
            next.add(change);
        }
        selection.setValue(Set.copyOf(next));
    }

    void clearSelection() {
        selection.setValue(Set.of());
    }

    /** Merkt einen ganzen Abschnitt vor oder nimmt ihn heraus. */
    void applyHunk(
            @NonNull final PatchHunk hunk
    ) {
        apply(hunk.changes());
    }

    /** Merkt die ausgewählten Zeilen vor oder nimmt sie heraus. */
    void applySelection() {
        apply(selected());
    }

    /** Merkt die ganze Datei vor oder nimmt sie ganz heraus. */
    void applyWholeFile() {
        if (mode == Mode.COMMIT || busy()) {
            return;
        }
        write(() -> {
            if (mode == Mode.STAGED) {
                services.engine().unstage(repo, List.of(path));
            } else {
                services.engine().stage(repo, List.of(path));
            }
            return true;
        });
    }

    private void apply(
            final Set<Integer> changes
    ) {
        final Content shown = content.getValue();
        if (shown == null || !shown.selectable() || changes.isEmpty() || busy()) {
            return;
        }
        final Set<Integer> chosen = Set.copyOf(changes);
        final String version = shown.version();
        write(() -> services.advanced().applyLines(repo, path, base(), version, chosen));
    }

    private void write(
            final Write write
    ) {
        loading.setValue(true);
        services.io().execute(() -> {
            Boolean written = null;
            String failure = null;
            try {
                written = write.run();
            } catch (final GitFailureException failed) {
                failure = describe(failed);
            } finally {
                // Immer zurückmelden, auch nach einem Error: Sonst bliebe die Ansicht gesperrt.
                final Boolean result = written;
                final String problem = failure;
                main.post(() -> {
                    if (problem != null) {
                        messages.setValue(new Event<>(problem));
                    }
                    if (result == null) {
                        loading.setValue(false);
                        return;
                    }
                    if (!result) {
                        messages.setValue(new Event<>(getApplication().getString(R.string.diff_stage_outdated)));
                    }
                    load();
                });
            }
        });
    }

    private boolean busy() {
        return Boolean.TRUE.equals(loading.getValue());
    }

    private Set<Integer> selected() {
        final Set<Integer> current = selection.getValue();
        return current == null ? Set.of() : current;
    }

    private GitAdvanced.DiffBase base() {
        return mode == Mode.STAGED ? GitAdvanced.DiffBase.INDEX_VS_HEAD : GitAdvanced.DiffBase.WORKTREE_VS_INDEX;
    }

    private void load() {
        generation += 1;
        final int current = generation;
        final boolean whitespace = ignoreWhitespace;
        loading.setValue(true);
        services.io().execute(() -> {
            Content loaded = null;
            String failure = null;
            try {
                loaded = read(whitespace);
            } catch (final GitFailureException failed) {
                failure = describe(failed);
            } finally {
                // Immer zurückmelden, auch nach einem Error (etwa zu wenig Speicher): Sonst drehte die Ladeanzeige für immer.
                final Content result = loaded;
                final String problem = failure;
                main.post(() -> {
                    if (current != generation) {
                        return;
                    }
                    if (result != null) {
                        // Die Nummern gehören zu den alten Fassungen.
                        selection.setValue(Set.of());
                        content.setValue(result);
                    }
                    loading.setValue(false);
                    if (problem != null) {
                        messages.setValue(new Event<>(problem));
                    }
                });
            }
        });
    }

    private Content read(
            final boolean whitespace
    ) throws GitFailureException {
        if (mode == Mode.COMMIT) {
            return readOnly(services.advanced().diffCommit(repo, commitId, path, whitespace), Optional.empty(), false);
        }
        if (whitespace) {
            return readOnly(services.advanced().diffWorkingTree(repo, path, base(), true), Optional.empty(), true);
        }
        final LineStaging staging = services.advanced().lineStaging(repo, path, base());
        if (staging instanceof LineStaging.WholeFile whole) {
            final FileDiff diff = services.advanced().diffWorkingTree(repo, path, base(), false);
            return readOnly(diff, stillOpen(diff, whole.reason()), false);
        }
        final LineStaging.Lines lines = (LineStaging.Lines) staging;
        // Anzeige und Vormerken kommen aus denselben Fassungen.
        final List<DiffHunk> hunks = lines.hunks().stream()
                .map(hunk -> new DiffHunk(hunk.header(), hunk.lines().stream().map(PatchLine::line).toList()))
                .toList();
        return new Content(new FileDiff(path, path, false, false, hunks), lines.hunks(), lines.version(), Optional.empty(), false);
    }

    /**
     * Ein Grund wie „binär“ gilt für die Datei auch dann noch, wenn längst alles vorgemerkt ist; dann gibt es nichts mehr
     * anzubieten. Eine Änderung ohne Zeilen oder ein Konflikt bleiben offen, obwohl der Diff leer sein kann.
     */
    private static Optional<LineStaging.Reason> stillOpen(
            final FileDiff diff,
            final LineStaging.Reason reason
    ) {
        final boolean done = diff.isEmpty()
                && reason != LineStaging.Reason.NO_LINES && reason != LineStaging.Reason.CONFLICT;
        return done ? Optional.empty() : Optional.of(reason);
    }

    private static Content readOnly(
            final FileDiff diff,
            final Optional<LineStaging.Reason> reason,
            final boolean whitespace
    ) {
        final List<PatchHunk> hunks = new ArrayList<>(diff.hunks().size());
        for (final DiffHunk hunk : diff.hunks()) {
            final List<PatchLine> lines = new ArrayList<>(hunk.lines().size());
            for (final DiffLine line : hunk.lines()) {
                lines.add(new PatchLine(line, PatchLine.UNCHANGED, LineEnding.LF, false));
            }
            hunks.add(new PatchHunk(hunk.header(), lines));
        }
        return new Content(diff, hunks, "", reason, whitespace);
    }

    private String describe(
            final GitFailureException failed
    ) {
        return OperationTexts.failure(getApplication(),
                new OperationEntry.Failure(failed.kind(), failed.getMessage(), failed.paths()));
    }
}
