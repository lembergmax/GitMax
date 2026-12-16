package de.lembergmax.gitmax.git;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.Reflog;
import de.lembergmax.gitmax.domain.model.ReflogAction;
import de.lembergmax.gitmax.domain.model.ReflogPosition;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.errors.IncorrectObjectTypeException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ReflogEntry;
import org.eclipse.jgit.lib.ReflogReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Liest die früheren Stände eines Branches aus dem Reflog und prüft, ob man gefahrlos dorthin zurück kann.
 *
 * <p>Gelesen wird das Reflog des aktuellen Branches, nicht das von {@code HEAD}: Dort stehen auch die Wechsel zwischen Branches
 * und die Zwischenschritte eines Rebase, und „zurück“ setzte dann den aktuellen Branch auf einen Commit eines anderen. Nur bei
 * losgelöstem {@code HEAD} zählt dessen Reflog.
 */
final class ReflogOperations {

    private static final int MAX_ENTRIES = 200;

    @NonNull
    Reflog read(
            @NonNull final File repoDirectory
    ) throws GitFailureException {
        try (Git git = JgitEngine.open(repoDirectory); RevWalk walk = new RevWalk(git.getRepository())) {
            final Repository repository = git.getRepository();
            final String fullBranch = repository.getFullBranch();
            final boolean onBranch = fullBranch != null && fullBranch.startsWith(Constants.R_HEADS);
            final ReflogReader reader = repository.getRefDatabase().getReflogReader(onBranch ? fullBranch : Constants.HEAD);
            final List<ReflogEntry> entries = reader == null ? List.of() : reader.getReverseEntries(MAX_ENTRIES);
            return new Reflog(onBranch ? Repository.shortenRefName(fullBranch) : Constants.HEAD,
                    positions(walk, repository.resolve(Constants.HEAD), entries));
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    /**
     * Verweigert ein Zurücksetzen, bei dem etwas verloren ginge: offener Merge oder Rebase, nicht committete Änderungen oder
     * nicht verfolgte (auch ignorierte) Dateien, die der Zielstand überschriebe. Der verlassene Stand steht danach im Reflog.
     */
    void requireRestorable(
            @NonNull final File repoDirectory,
            @NonNull final String commitId
    ) throws GitFailureException {
        try (Git git = JgitEngine.open(repoDirectory); RevWalk walk = new RevWalk(git.getRepository())) {
            final Repository repository = git.getRepository();
            if (repository.getRepositoryState() != RepositoryState.SAFE) {
                throw new GitFailureException(GitFailureKind.DIRTY_TREE, "A merge or rebase is in progress", null);
            }
            if (git.status().call().hasUncommittedChanges()) {
                throw new GitFailureException(GitFailureKind.DIRTY_TREE,
                        "Local changes prevent going back; commit or stash them first", null);
            }
            final ObjectId target = repository.resolve(commitId + "^{commit}");
            if (target == null) {
                throw new GitFailureException(GitFailureKind.NOT_FOUND, "Commit not found: " + commitId, null);
            }
            final List<String> blocked = untrackedInTheWay(repository, walk.parseCommit(target));
            if (!blocked.isEmpty()) {
                throw new GitFailureException(GitFailureKind.DIRTY_TREE,
                        "Untracked files would be overwritten", blocked, null);
            }
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    private static List<ReflogPosition> positions(
            final RevWalk walk,
            final ObjectId head,
            final List<ReflogEntry> entries
    ) throws IOException {
        final List<ReflogPosition> positions = new ArrayList<>();
        final Set<ObjectId> listed = new HashSet<>();
        for (final ReflogEntry entry : entries) {
            listed.add(entry.getNewId());
            final Optional<RevCommit> commit = commitOf(walk, entry.getNewId());
            commit.ifPresent(found -> add(positions, new ReflogPosition(found.getName(), ReflogAction.of(entry.getComment()),
                    entry.getComment(), found.getShortMessage(), entry.getWho().getWhenAsInstant().toEpochMilli(),
                    found.getId().equals(head))));
        }
        if (entries.isEmpty()) {
            return positions;
        }
        // Der Stand vor dem ältesten Eintrag steht nirgends als Ziel, etwa nach einem Klon, der ohne Eintrag angelegt wurde.
        final ObjectId before = entries.get(entries.size() - 1).getOldId();
        if (!ObjectId.zeroId().equals(before) && !listed.contains(before)) {
            commitOf(walk, before).ifPresent(found -> add(positions, new ReflogPosition(found.getName(), ReflogAction.BEFORE, "",
                    found.getShortMessage(), found.getCommitterIdent().getWhenAsInstant().toEpochMilli(),
                    found.getId().equals(head))));
        }
        return positions;
    }

    /** Den aktuellen Stand nur einmal zeigen: Frühere Einträge mit demselben Commit führten nirgendwohin. */
    private static void add(
            final List<ReflogPosition> positions,
            final ReflogPosition position
    ) {
        if (!position.current() || positions.stream().noneMatch(ReflogPosition::current)) {
            positions.add(position);
        }
    }

    /** Leer, wenn es den Commit nicht mehr gibt (etwa nach „Git-Daten verdichten“). */
    private static Optional<RevCommit> commitOf(
            final RevWalk walk,
            final ObjectId id
    ) throws IOException {
        if (ObjectId.zeroId().equals(id)) {
            return Optional.empty();
        }
        try {
            return Optional.of(walk.parseCommit(id));
        } catch (final MissingObjectException | IncorrectObjectTypeException gone) {
            return Optional.empty();
        }
    }

    /** Pfade, an denen der Zielstand eine Datei anlegt, wo jetzt etwas liegt, das Git nicht kennt. */
    private static List<String> untrackedInTheWay(
            final Repository repository,
            final RevCommit target
    ) throws IOException {
        final DirCache index = repository.readDirCache();
        final Map<String, String> byLowerCase = new HashMap<>();
        for (int position = 0; position < index.getEntryCount(); position += 1) {
            final String path = index.getEntry(position).getPathString();
            byLowerCase.put(path.toLowerCase(Locale.ROOT), path);
        }
        final File root = repository.getWorkTree();
        final Set<String> blocked = new TreeSet<>();
        try (TreeWalk tree = new TreeWalk(repository)) {
            tree.addTree(target.getTree());
            tree.setRecursive(true);
            while (tree.next()) {
                final String path = tree.getPathString();
                if (tree.getFileMode(0) != FileMode.GITLINK && index.findEntry(path) < 0) {
                    untrackedAt(root, byLowerCase, path).ifPresent(blocked::add);
                }
            }
        }
        return new ArrayList<>(blocked);
    }

    private static Optional<String> untrackedAt(
            final File root,
            final Map<String, String> tracked,
            final String path
    ) throws IOException {
        for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1)) {
            final String parent = path.substring(0, slash);
            if (new File(root, parent).isFile()) {
                return isTracked(root, tracked, parent) ? Optional.empty() : Optional.of(parent);
            }
        }
        final File file = new File(root, path);
        if (file.isFile()) {
            return isTracked(root, tracked, path) ? Optional.empty() : Optional.of(path);
        }
        if (!file.isDirectory()) {
            return Optional.empty();
        }
        try (Stream<Path> below = Files.walk(file.toPath())) {
            for (final Path found : (Iterable<Path>) below.filter(Files::isRegularFile)::iterator) {
                final String relative = root.toPath().relativize(found).toString().replace(File.separatorChar, '/');
                if (!isTracked(root, tracked, relative)) {
                    return Optional.of(path);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Ob Git die Datei kennt. Der Telefonspeicher unterscheidet Groß- und Kleinschreibung nicht: Heißt ein Eintrag nur anders
     * geschrieben, ist es dieselbe Datei.
     */
    private static boolean isTracked(
            final File root,
            final Map<String, String> tracked,
            final String path
    ) throws IOException {
        final String known = tracked.get(path.toLowerCase(Locale.ROOT));
        if (known == null) {
            return false;
        }
        final File other = new File(root, known);
        return known.equals(path) || other.exists() && Files.isSameFile(new File(root, path).toPath(), other.toPath());
    }
}
