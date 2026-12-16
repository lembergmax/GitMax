package de.lembergmax.gitmax.git;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.LinePatch;
import de.lembergmax.gitmax.domain.model.LineStaging;

import org.eclipse.jgit.attributes.Attribute;
import org.eclipse.jgit.attributes.Attributes;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.HistogramDiff;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.diff.RawTextComparator;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEditor;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.PathFilter;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Merkt einzelne Abschnitte und Zeilen einer Datei vor oder nimmt sie wieder heraus. JGit kennt das nicht: Aus zwei Fassungen
 * (beim Vormerken Index und Arbeitsdatei, beim Herausnehmen letzter Commit und Index) wird der neue Inhalt selbst zusammengesetzt
 * und direkt in den Index geschrieben; die Arbeitsdatei bleibt unberührt.
 *
 * <p>Die Arbeitsdatei wird so gelesen wie beim normalen Vormerken (Zeilenenden nach {@code core.autocrlf} und
 * {@code .gitattributes}). Wo das nicht sicher geht, gibt es einen {@link LineStaging.Reason Grund}, und nur die ganze Datei
 * lässt sich bearbeiten.</p>
 */
final class PartialStaging {

    private static final String ATTRIBUTE_FILTER = "filter";
    private static final String ATTRIBUTE_DIFF = "diff";
    private static final String ATTRIBUTE_ENCODING = "working-tree-encoding";
    private static final String FILTER_LFS = "lfs";
    private static final String ABSENT = "-";
    private static final byte[] NOTHING = new byte[0];

    /** Ein Eintrag im Index oder im letzten Commit. */
    private record Blob(
            ObjectId id,
            FileMode mode
    ) {

        private String key() {
            return id.name() + ":" + mode.getBits();
        }
    }

    /** Die Arbeitsdatei, umgewandelt wie beim Vormerken, und was der Index über sie festhielte. */
    private record WorkFile(
            byte[] content,
            FileMode mode,
            long length,
            Instant modified
    ) {
    }

    /**
     * Die verglichenen Fassungen zum selben Zeitpunkt.
     *
     * @param older   beim Vormerken der Index, beim Herausnehmen der letzte Commit
     * @param newer   beim Vormerken die Arbeitsdatei, beim Herausnehmen der Index
     * @param index   Eintrag im Index
     * @param head    Eintrag im letzten Commit; nur beim Herausnehmen gelesen
     * @param work    Arbeitsdatei; nur beim Vormerken gelesen
     * @param version Kennung beider Fassungen
     */
    private record Snapshot(
            byte[] older,
            byte[] newer,
            Optional<Blob> index,
            Optional<Blob> head,
            Optional<WorkFile> work,
            String version
    ) {
    }

    /** Die Datei lässt sich nur als Ganzes bearbeiten. */
    private static final class Refused extends Exception {

        private final LineStaging.Reason reason;

        private Refused(
                final LineStaging.Reason reason
        ) {
            super(reason.name(), null, false, false);
            this.reason = reason;
        }
    }

    PartialStaging() {
    }

    @NonNull
    LineStaging read(
            @NonNull final File repoDirectory,
            @NonNull final String path,
            @NonNull final GitAdvanced.DiffBase base
    ) throws GitFailureException {
        try (org.eclipse.jgit.api.Git git = JgitEngine.open(repoDirectory)) {
            final Repository repository = git.getRepository();
            final Snapshot snapshot = snapshot(repository, repository.readDirCache(), path, base);
            return new LineStaging.Lines(patchOf(snapshot).hunks(HistoryReader.CONTEXT_LINES), snapshot.version());
        } catch (final Refused refused) {
            return new LineStaging.WholeFile(refused.reason);
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    /**
     * Schreibt die gewählten Änderungen in den Index (beim Vormerken) oder nimmt sie heraus.
     *
     * @return {@code false}, wenn die Fassungen nicht mehr die von {@code version} sind; dann bleibt alles, wie es ist
     */
    boolean apply(
            @NonNull final File repoDirectory,
            @NonNull final String path,
            @NonNull final GitAdvanced.DiffBase base,
            @NonNull final String version,
            @NonNull final Set<Integer> chosen
    ) throws GitFailureException {
        try (org.eclipse.jgit.api.Git git = JgitEngine.open(repoDirectory)) {
            final Repository repository = git.getRepository();
            // Erst sperren, dann lesen: Zwischen Prüfung und Schreiben kann sich der Index so nicht ändern.
            final DirCache cache = repository.lockDirCache();
            try {
                final Snapshot snapshot = snapshot(repository, cache, path, base);
                if (!snapshot.version().equals(version)) {
                    return false;
                }
                if (!chosen.isEmpty()) {
                    write(repository, cache, path, base, snapshot, chosen);
                }
                return true;
            } finally {
                cache.unlock();
            }
        } catch (final Refused refused) {
            // Was eben noch zeilenweise ging und jetzt nicht mehr, hat sich geändert.
            return false;
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Lesen                                                                                      */
    /* ------------------------------------------------------------------------------------------ */

    private static Snapshot snapshot(
            final Repository repository,
            final DirCache cache,
            final String path,
            final GitAdvanced.DiffBase base
    ) throws IOException, Refused {
        final boolean staging = base == GitAdvanced.DiffBase.WORKTREE_VS_INDEX;
        final Optional<Blob> index = indexEntry(cache, path);
        final Optional<Blob> head = staging ? Optional.empty() : headEntry(repository, path);
        requireRegular(index);
        requireRegular(head);
        if (staging && index.isEmpty()) {
            requireFreePath(cache, path);
        }
        final Optional<WorkFile> work = inspect(repository, cache, path, staging);
        return staging ? worktreeSnapshot(repository, index, work) : stagedSnapshot(repository, index, head);
    }

    private static Snapshot worktreeSnapshot(
            final Repository repository,
            final Optional<Blob> index,
            final Optional<WorkFile> work
    ) throws IOException, Refused {
        if (work.isEmpty() && index.isPresent()) {
            throw new Refused(LineStaging.Reason.DELETED);
        }
        final byte[] older = contentOf(repository, index);
        final byte[] newer = work.map(WorkFile::content).orElse(NOTHING);
        requireText(older);
        requireText(newer);
        // Geändert ohne geänderte Zeile: eine leere neue Datei oder nur der Modus.
        if (work.isPresent() && Arrays.equals(older, newer)
                && (index.isEmpty() || !index.get().mode().equals(work.get().mode()))) {
            throw new Refused(LineStaging.Reason.NO_LINES);
        }
        final String newerKey = work.isEmpty() ? ABSENT : new ObjectInserter.Formatter().idFor(Constants.OBJ_BLOB, newer).name();
        return new Snapshot(older, newer, index, Optional.empty(), work, key(index) + " " + newerKey);
    }

    private static Snapshot stagedSnapshot(
            final Repository repository,
            final Optional<Blob> index,
            final Optional<Blob> head
    ) throws IOException, Refused {
        if (index.isEmpty() && head.isPresent()) {
            throw new Refused(LineStaging.Reason.DELETED);
        }
        final byte[] older = contentOf(repository, head);
        final byte[] newer = contentOf(repository, index);
        requireText(older);
        requireText(newer);
        if (index.isPresent() && Arrays.equals(older, newer)
                && (head.isEmpty() || !head.get().mode().equals(index.get().mode()))) {
            throw new Refused(LineStaging.Reason.NO_LINES);
        }
        return new Snapshot(older, newer, index, head, Optional.empty(), key(head) + " " + key(index));
    }

    private static String key(
            final Optional<Blob> blob
    ) {
        return blob.map(Blob::key).orElse(ABSENT);
    }

    private static Optional<Blob> indexEntry(
            final DirCache cache,
            final String path
    ) throws Refused {
        final int position = cache.findEntry(path);
        if (position < 0) {
            return Optional.empty();
        }
        final DirCacheEntry entry = cache.getEntry(position);
        if (entry.getStage() != DirCacheEntry.STAGE_0) {
            throw new Refused(LineStaging.Reason.CONFLICT);
        }
        return Optional.of(new Blob(entry.getObjectId(), entry.getFileMode()));
    }

    /**
     * Ein neuer Eintrag neben Einträgen, die denselben Namen als Ordner bzw. Datei führen, machte den Index ungültig: Das räumt
     * nur das Vormerken der ganzen Änderung richtig auf.
     */
    private static void requireFreePath(
            final DirCache cache,
            final String path
    ) throws Refused {
        if (cache.getEntriesWithin(path).length > 0) {
            throw new Refused(LineStaging.Reason.PATH_CLASH);
        }
        for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1)) {
            if (cache.findEntry(path.substring(0, slash)) >= 0) {
                throw new Refused(LineStaging.Reason.PATH_CLASH);
            }
        }
    }

    private static Optional<Blob> headEntry(
            final Repository repository,
            final String path
    ) throws IOException {
        final ObjectId head = repository.resolve(Constants.HEAD);
        if (head == null) {
            return Optional.empty();
        }
        try (RevWalk walk = new RevWalk(repository);
             TreeWalk tree = TreeWalk.forPath(repository, path, walk.parseCommit(head).getTree())) {
            return tree == null ? Optional.empty() : Optional.of(new Blob(tree.getObjectId(0), tree.getFileMode(0)));
        }
    }

    private static void requireRegular(
            final Optional<Blob> blob
    ) throws Refused {
        if (blob.isPresent() && !isRegular(blob.get().mode())) {
            throw new Refused(LineStaging.Reason.SPECIAL);
        }
    }

    private static boolean isRegular(
            final FileMode mode
    ) {
        return FileMode.REGULAR_FILE.equals(mode) || FileMode.EXECUTABLE_FILE.equals(mode);
    }

    /**
     * Prüft die Attribute der Datei und liest beim Vormerken die Arbeitsdatei genau so, wie {@code AddCommand} es täte.
     *
     * @return die Arbeitsdatei, leer beim Herausnehmen oder wenn es keine gibt
     */
    private static Optional<WorkFile> inspect(
            final Repository repository,
            final DirCache cache,
            final String path,
            final boolean readContent
    ) throws IOException, Refused {
        try (TreeWalk walk = new TreeWalk(repository)) {
            walk.setOperationType(TreeWalk.OperationType.CHECKIN_OP);
            walk.setFilter(PathFilter.create(path));
            walk.setRecursive(true);
            walk.addTree(new DirCacheIterator(cache));
            final FileTreeIterator files = new FileTreeIterator(repository);
            // Mit dem Index verbunden: Sonst würden Dateien, die schon mit CRLF im Index stehen, anders als beim Vormerken umgewandelt.
            files.setDirCacheIterator(walk, 0);
            walk.addTree(files);
            while (walk.next()) {
                if (!path.equals(walk.getPathString())) {
                    continue;
                }
                requirePlainText(walk.getAttributes());
                final FileTreeIterator file = walk.getTree(1, FileTreeIterator.class);
                if (!readContent || file == null) {
                    return Optional.empty();
                }
                return Optional.of(read(file, walk.getTree(0, DirCacheIterator.class)));
            }
            return Optional.empty();
        }
    }

    private static void requirePlainText(
            final Attributes attributes
    ) throws Refused {
        final Attribute filter = attributes.get(ATTRIBUTE_FILTER);
        if (hasValue(filter)) {
            throw new Refused(FILTER_LFS.equals(filter.getValue()) ? LineStaging.Reason.LFS : LineStaging.Reason.FILTER);
        }
        if (hasValue(attributes.get(ATTRIBUTE_ENCODING))) {
            throw new Refused(LineStaging.Reason.FILTER);
        }
        final Attribute diff = attributes.get(ATTRIBUTE_DIFF);
        if (diff != null && diff.getState() == Attribute.State.UNSET) {
            throw new Refused(LineStaging.Reason.BINARY);
        }
    }

    private static boolean hasValue(
            final Attribute attribute
    ) {
        return attribute != null
                && (attribute.getState() == Attribute.State.SET || attribute.getState() == Attribute.State.CUSTOM);
    }

    private static WorkFile read(
            final FileTreeIterator file,
            final DirCacheIterator entry
    ) throws IOException, Refused {
        if (!isRegular(file.getEntryFileMode())) {
            throw new Refused(LineStaging.Reason.SPECIAL);
        }
        // Größe und Zeit vor dem Inhalt festhalten: Ändert sich die Datei beim Lesen, fällt das später auf.
        final long length = file.getEntryLength();
        final Instant modified = file.getEntryLastModifiedInstant();
        requireSmall(length);
        try (InputStream content = file.openEntryStream()) {
            final byte[] bytes = content.readNBytes(HistoryReader.MAX_DIFF_BYTES + 1);
            requireSmall(bytes.length);
            return new WorkFile(bytes, file.getIndexFileMode(entry), length, modified);
        }
    }

    private static byte[] contentOf(
            final Repository repository,
            final Optional<Blob> blob
    ) throws IOException, Refused {
        if (blob.isEmpty()) {
            return NOTHING;
        }
        final ObjectLoader loader = repository.open(blob.get().id(), Constants.OBJ_BLOB);
        requireSmall(loader.getSize());
        return loader.getBytes();
    }

    private static void requireSmall(
            final long size
    ) throws Refused {
        if (size > HistoryReader.MAX_DIFF_BYTES) {
            throw new Refused(LineStaging.Reason.TOO_LARGE);
        }
    }

    private static void requireText(
            final byte[] content
    ) throws Refused {
        for (final byte value : content) {
            if (value == 0) {
                throw new Refused(LineStaging.Reason.BINARY);
            }
        }
        try {
            StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content));
        } catch (final CharacterCodingException notText) {
            throw new Refused(LineStaging.Reason.BINARY);
        }
    }

    /** Anzeige und Schreiben rechnen mit denselben Unterschieden. */
    private static LinePatch patchOf(
            final Snapshot snapshot
    ) {
        final List<LinePatch.Change> changes = new HistogramDiff()
                .diff(RawTextComparator.DEFAULT, new RawText(snapshot.older()), new RawText(snapshot.newer()))
                .stream()
                .map(PartialStaging::changeOf)
                .toList();
        return new LinePatch(snapshot.older(), snapshot.newer(), changes);
    }

    private static LinePatch.Change changeOf(
            final Edit edit
    ) {
        return new LinePatch.Change(edit.getBeginA(), edit.getEndA(), edit.getBeginB(), edit.getEndB());
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Schreiben                                                                                  */
    /* ------------------------------------------------------------------------------------------ */

    private static void write(
            final Repository repository,
            final DirCache cache,
            final String path,
            final GitAdvanced.DiffBase base,
            final Snapshot snapshot,
            final Set<Integer> chosen
    ) throws IOException {
        final LinePatch patch = patchOf(snapshot);
        final boolean everything = chosen.size() == patch.changeCount();
        final DirCacheEditor editor = cache.editor();
        if (base == GitAdvanced.DiffBase.WORKTREE_VS_INDEX) {
            final WorkFile work = snapshot.work().orElseThrow();
            final FileMode mode = snapshot.index().map(Blob::mode).orElse(work.mode());
            final ObjectId id = insert(repository, patch.apply(chosen));
            // Nur wenn alles vorgemerkt ist, darf der Eintrag wie die Arbeitsdatei aussehen (wie nach „git add“).
            editor.add(entry(path, new Blob(id, mode), everything ? work.length() : 0, everything ? work.modified() : Instant.EPOCH));
        } else if (everything && snapshot.head().isEmpty()) {
            editor.add(new DirCacheEditor.DeletePath(path));
        } else {
            final Blob result = everything
                    ? snapshot.head().orElseThrow()
                    : new Blob(insert(repository, patch.apply(allBut(patch, chosen))), snapshot.index().orElseThrow().mode());
            editor.add(entry(path, result, 0, Instant.EPOCH));
        }
        if (!editor.commit()) {
            throw new IOException("Could not write the index");
        }
    }

    private static Set<Integer> allBut(
            final LinePatch patch,
            final Set<Integer> chosen
    ) {
        final Set<Integer> rest = new HashSet<>();
        for (int number = 0; number < patch.changeCount(); number += 1) {
            if (!chosen.contains(number)) {
                rest.add(number);
            }
        }
        return rest;
    }

    private static ObjectId insert(
            final Repository repository,
            final byte[] content
    ) throws IOException {
        try (ObjectInserter inserter = repository.newObjectInserter()) {
            final ObjectId id = inserter.insert(Constants.OBJ_BLOB, content);
            inserter.flush();
            return id;
        }
    }

    /**
     * Ein neuer Stand für den Eintrag. Die Länge 0 bei nicht leerem Inhalt und die Zeit 0 sagen JGit und Git, dass sie den Inhalt
     * der Arbeitsdatei vergleichen müssen; passende Angaben ließen eine nur teilweise vorgemerkte Datei unverändert aussehen.
     */
    private static DirCacheEditor.PathEdit entry(
            final String path,
            final Blob blob,
            final long length,
            final Instant modified
    ) {
        return new DirCacheEditor.PathEdit(path) {
            @Override
            public void apply(
                    final DirCacheEntry target
            ) {
                target.setFileMode(blob.mode());
                target.setObjectId(blob.id());
                target.setLength(length);
                target.setLastModified(modified);
            }
        };
    }
}
