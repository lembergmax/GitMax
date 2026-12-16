package de.lembergmax.gitmax.git;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.LineSearch;
import de.lembergmax.gitmax.domain.model.SearchHit;
import de.lembergmax.gitmax.domain.model.SearchResult;
import de.lembergmax.gitmax.storage.RepoFiles;
import de.lembergmax.gitmax.storage.TextFileIo;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.WorkingTreeIterator;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Sucht einen Text in den Dateien des Arbeitsbaums. Durchsucht wird, was Git als Teil des Projekts sieht: verfolgte und neue
 * Dateien, ohne {@code .git}, ohne ignorierte und ohne verschachtelte Repos (auch Submodule). Binärdateien und Dateien über
 * {@link #MAX_FILE_BYTES} werden gezählt, aber nicht gelesen. Symbolischen Verknüpfungen folgt die Suche nicht, und jede gelesene
 * Datei muss laut {@link RepoFiles#resolve} im Repo liegen.
 */
public final class WorkingTreeSearch {

    /** Höchstens so viele Treffer liefert eine Suche. */
    public static final int MAX_HITS = 500;

    /** Größere Dateien werden nicht durchsucht. */
    public static final long MAX_FILE_BYTES = 1024L * 1024;

    /**
     * Durchsucht das Repo.
     *
     * @param needle    Suchtext, wörtlich genommen und nicht leer
     * @param cancelled wird vor jedem Eintrag gefragt; liefert er {@code true}, endet die Suche mit dem bis dahin Gefundenen
     */
    @NonNull
    public SearchResult search(
            @NonNull final File repoDirectory,
            @NonNull final String needle,
            final boolean caseSensitive,
            @NonNull final BooleanSupplier cancelled
    ) throws GitFailureException {
        Objects.requireNonNull(repoDirectory, "repoDirectory");
        Objects.requireNonNull(cancelled, "cancelled");
        final Collector collector = new Collector(new RepoFiles(repoDirectory), new LineSearch(needle, caseSensitive));
        try (Git git = JgitEngine.open(repoDirectory)) {
            walk(git.getRepository(), collector, cancelled);
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
        return collector.result();
    }

    private static void walk(
            final Repository repository,
            final Collector collector,
            final BooleanSupplier cancelled
    ) throws IOException {
        try (TreeWalk walk = new TreeWalk(repository)) {
            final int index = walk.addTree(new DirCacheIterator(repository.readDirCache()));
            final FileTreeIterator onDisk = new FileTreeIterator(repository);
            final int workTree = walk.addTree(onDisk);
            onDisk.setDirCacheIterator(walk, index);
            // Ein ignorierter Ordner wird nur betreten, wenn darin Verfolgtes liegt; alles andere darin bleibt ignoriert.
            String ignoredDirectory = null;
            while (!collector.truncated && !cancelled.getAsBoolean() && walk.next()) {
                final WorkingTreeIterator entry = walk.getTree(workTree, WorkingTreeIterator.class);
                if (entry == null) {
                    continue;
                }
                final String path = walk.getPathString();
                if (ignoredDirectory != null && !path.startsWith(ignoredDirectory)) {
                    ignoredDirectory = null;
                }
                final boolean tracked = walk.getTree(index, DirCacheIterator.class) != null;
                final boolean ignored = ignoredDirectory != null || entry.isEntryIgnored();
                if (ignored && !tracked) {
                    continue;
                }
                if (walk.isSubtree()) {
                    if (ignored && ignoredDirectory == null) {
                        ignoredDirectory = path + "/";
                    }
                    walk.enterSubtree();
                } else if (isFile(entry.getEntryFileMode())) {
                    collector.read(path);
                }
            }
        }
    }

    private static boolean isFile(
            final FileMode mode
    ) {
        return FileMode.REGULAR_FILE.equals(mode) || FileMode.EXECUTABLE_FILE.equals(mode);
    }

    /** Sammelt Treffer und Zähler eines Durchgangs. */
    private static final class Collector {

        private final RepoFiles files;
        private final LineSearch lines;
        private final List<SearchHit> hits = new ArrayList<>();
        private boolean truncated;
        private int skippedBinary;
        private int skippedLarge;
        private int skippedUnreadable;

        private Collector(
                final RepoFiles files,
                final LineSearch lines
        ) {
            this.files = files;
            this.lines = lines;
        }

        private void read(
                final String path
        ) {
            try {
                final File file = files.resolve(path);
                final TextFileIo.Result content = TextFileIo.read(file, MAX_FILE_BYTES);
                switch (content.kind()) {
                    case TOO_LARGE:
                        skippedLarge += 1;
                        break;
                    case BINARY:
                        skippedBinary += 1;
                        break;
                    case NOT_UTF8:
                        // ISO 8859-1 bildet jedes Byte ab: So bleiben auch Umlaute älterer Windows-Dateien auffindbar.
                        add(path, new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1));
                        break;
                    case TEXT:
                    default:
                        add(path, content.text());
                        break;
                }
            } catch (final RepoFiles.FilesException | IOException unreadable) {
                skippedUnreadable += 1;
            }
        }

        private void add(
                final String path,
                final String text
        ) {
            final int room = MAX_HITS - hits.size();
            // Ein Treffer mehr als Platz ist zeigt, dass es weitere gäbe.
            final List<SearchHit> found = lines.find(path, text, room + 1);
            if (found.size() > room) {
                truncated = true;
                hits.addAll(found.subList(0, room));
            } else {
                hits.addAll(found);
            }
        }

        private SearchResult result() {
            return new SearchResult(hits, truncated, skippedBinary, skippedLarge, skippedUnreadable);
        }
    }
}
