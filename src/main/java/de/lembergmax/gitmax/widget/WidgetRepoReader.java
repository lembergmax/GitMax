package de.lembergmax.gitmax.widget;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.LocalRepo;
import de.lembergmax.gitmax.domain.model.RepoStatus;
import de.lembergmax.gitmax.git.PartialClone;
import de.lembergmax.gitmax.ops.OperationQueue;
import de.lembergmax.gitmax.repository.LocalRepoRepository;
import de.lembergmax.gitmax.storage.StoragePermission;
import de.lembergmax.gitmax.storage.WorkspaceStore;

import org.eclipse.jgit.api.errors.GitAPIException;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Liest für das Widget den Zustand aller Repos. Blockiert. Ein Ordner, an dem gerade ein Vorgang arbeitet, wird nicht
 * angefasst (sein letzter bekannter Stand bleibt stehen); während des Lesens wartet die Warteschlange mit ihm, damit sich beide
 * nicht in die Quere kommen.
 */
final class WidgetRepoReader {

    private final WorkspaceStore workspace;
    private final LocalRepoRepository repos;
    private final OperationQueue queue;
    /** Der zuletzt gelesene Stand je Ordner, für Ordner mit laufendem Vorgang. */
    private Map<String, WidgetRepo> last = new HashMap<>();

    WidgetRepoReader(
            @NonNull final WorkspaceStore workspace,
            @NonNull final LocalRepoRepository repos,
            @NonNull final OperationQueue queue
    ) {
        this.workspace = Objects.requireNonNull(workspace, "workspace");
        this.repos = Objects.requireNonNull(repos, "repos");
        this.queue = Objects.requireNonNull(queue, "queue");
    }

    @NonNull
    synchronized WidgetContent read() {
        if (!StoragePermission.isGranted() || workspace.roots().isEmpty()) {
            return WidgetContent.NOT_SET_UP;
        }
        final Map<String, WidgetRepo> read = new HashMap<>();
        final List<WidgetRepo> withWork = new ArrayList<>();
        for (final LocalRepo repo : repos.scan(() -> false)) {
            final WidgetRepo row = read(repo);
            if (row != null) {
                read.put(row.path(), row);
                if (row.hasWork()) {
                    withWork.add(row);
                }
            }
        }
        last = read;
        return new WidgetContent(true, false, withWork);
    }

    /** {@code null}, wenn es für das Repo nichts zu zeigen gibt (halber Klon, unlesbar, beschäftigt und noch nie gelesen). */
    private WidgetRepo read(
            final LocalRepo repo
    ) {
        final File directory = repo.directory();
        if (PartialClone.isPartial(directory)) {
            return null;
        }
        if (!queue.tryReserve(directory)) {
            return last.get(directory.getAbsolutePath());
        }
        try {
            final RepoStatus status = repos.fullStatus(repo);
            return new WidgetRepo(directory.getAbsolutePath(), repo.name(), status.changed(), status.ahead(), status.behind(),
                    status.conflicted());
        } catch (final IOException | GitAPIException | RuntimeException unreadable) {
            // Ein unlesbares Repo zeigt „Lokal“; im Widget hätte es keine Zähler.
            return null;
        } finally {
            queue.release(directory);
        }
    }
}
