package de.lembergmax.gitmax.git;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.DiscardUndo;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheBuilder;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.FileUtils;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Die Sicherung, die „Verwerfen“ vor dem Löschen anlegt, damit sich ein Fehltipp zurücknehmen lässt.
 *
 * <p>Die Sicherung ist ein gewöhnlicher Commit ohne Eltern, dessen Baum nur die verworfenen Dateien mit ihrem Inhalt von vorher
 * enthält; die Nachricht nennt je Datei, was mit ihr geschah ({@code M} geändert, {@code N} neu, {@code A} neu und vorgemerkt,
 * {@code D} gelöscht). Es gibt bewusst keinen Verweis darunter: Ein Ref unter {@code refs/} erschiene im Verlauf „alle Branches“.
 * Statt dessen merkt sich {@code .git/GITMAX_DISCARDED} die letzten Kennungen (wie {@link AutoStash}). Die Objekte bleiben, bis
 * jemand das Repo mit „Git-Daten verdichten“ aufräumt und die Frist von Git (zwei Wochen) verstrichen ist.</p>
 *
 * <p>Zu große Dateien und Namen, die sich in einer Nachricht nicht sicher festhalten lassen, bekommen keine Sicherung; die Oberfläche
 * sagt das vor dem Verwerfen.</p>
 */
final class DiscardBackup {

    /** Eine einzelne Datei über dieser Größe wird nicht gesichert (das Handy soll nicht plötzlich Gigabytes doppelt halten). */
    static final long MAX_FILE_BYTES = 16L * 1024 * 1024;

    /** Mehr als das sichert ein einzelnes Verwerfen insgesamt nicht. */
    static final long MAX_TOTAL_BYTES = 64L * 1024 * 1024;

    /** So viele Sicherungen merkt sich ein Repo; die älteste fällt heraus. */
    static final int KEEP = 10;

    private static final String MARKER_FILE = "GITMAX_DISCARDED";
    private static final String SUBJECT = "Discarded changes (GitMax backup)";
    private static final String AUTHOR_NAME = "GitMax";
    private static final String AUTHOR_EMAIL = "gitmax@localhost";
    private static final int ENTRY_PREFIX_LENGTH = 2;

    private DiscardBackup() {
    }

    /** Was mit einer Datei geschieht, wenn sie verworfen wird. */
    enum Kind {
        /** Verfolgte Datei mit Änderungen: ihr Inhalt von vorher liegt in der Sicherung. */
        MODIFIED('M'),
        /** Neue Datei, Git kennt sie noch nicht: ihr Inhalt liegt in der Sicherung. */
        NEW('N'),
        /** Neue, vorgemerkte Datei: ihr Inhalt liegt in der Sicherung, die Rückkehr merkt sie wieder vor. */
        ADDED('A'),
        /** Verfolgte Datei, die im Arbeitsverzeichnis fehlt: das Verwerfen holt sie zurück, die Rückkehr löscht sie wieder. */
        DELETED('D');

        private final char code;

        Kind(
                final char code
        ) {
            this.code = code;
        }

        static Optional<Kind> of(
                final char code
        ) {
            for (final Kind kind : values()) {
                if (kind.code == code) {
                    return Optional.of(kind);
                }
            }
            return Optional.empty();
        }
    }

    /** Eine Datei der Sicherung. */
    record Entry(
            @NonNull Kind kind,
            @NonNull String path
    ) {
    }

    /**
     * Was gesichert wird und was nicht.
     *
     * @param saved   Dateien, die in die Sicherung kommen
     * @param unsaved Pfade ohne Sicherung
     */
    record Plan(
            @NonNull List<Entry> saved,
            @NonNull List<String> unsaved
    ) {
    }

    /**
     * Ordnet die Pfade ein, die verworfen werden sollen. Pfade ohne Änderung (und ohne Datei, die sich sichern ließe) ergeben
     * keinen Eintrag.
     */
    static List<Entry> candidates(
            @NonNull final File workTree,
            @NonNull final Status status,
            @NonNull final Collection<String> paths
    ) {
        final List<Entry> entries = new ArrayList<>();
        for (final String path : paths) {
            final boolean present = new File(workTree, path).isFile();
            if (status.getUntracked().contains(path)) {
                addIf(present, entries, Kind.NEW, path);
            } else if (status.getAdded().contains(path)) {
                addIf(present, entries, Kind.ADDED, path);
            } else if (status.getMissing().contains(path) || status.getRemoved().contains(path)) {
                entries.add(new Entry(Kind.DELETED, path));
            } else if (status.getModified().contains(path) || status.getChanged().contains(path)) {
                addIf(present, entries, Kind.MODIFIED, path);
            }
        }
        return entries;
    }

    private static void addIf(
            final boolean condition,
            final List<Entry> entries,
            final Kind kind,
            final String path
    ) {
        if (condition) {
            entries.add(new Entry(kind, path));
        }
    }

    /** Teilt die Kandidaten in das, was in die Größen- und Namensgrenzen passt, und den Rest. */
    static Plan plan(
            @NonNull final File workTree,
            @NonNull final List<Entry> candidates
    ) {
        final List<Entry> saved = new ArrayList<>();
        final List<String> unsaved = new ArrayList<>();
        long total = 0;
        for (final Entry entry : candidates) {
            if (!hasSafeName(entry.path())) {
                unsaved.add(entry.path());
                continue;
            }
            if (entry.kind() == Kind.DELETED) {
                saved.add(entry);
                continue;
            }
            final long size = new File(workTree, entry.path()).length();
            if (size > MAX_FILE_BYTES || total + size > MAX_TOTAL_BYTES) {
                unsaved.add(entry.path());
                continue;
            }
            total += size;
            saved.add(entry);
        }
        return new Plan(saved, unsaved);
    }

    /**
     * Legt die Sicherung an und merkt sie sich.
     *
     * @return die Kennung der Sicherung, leer wenn es nichts zu sichern gab
     */
    static Optional<String> save(
            @NonNull final Repository repository,
            @NonNull final Plan plan
    ) throws IOException {
        if (plan.saved().isEmpty()) {
            return Optional.empty();
        }
        final File workTree = repository.getWorkTree();
        try (ObjectInserter inserter = repository.newObjectInserter()) {
            final DirCache cache = DirCache.newInCore();
            final DirCacheBuilder builder = cache.builder();
            for (final Entry entry : plan.saved()) {
                if (entry.kind() != Kind.DELETED) {
                    builder.add(blobEntry(inserter, new File(workTree, entry.path()), entry.path()));
                }
            }
            builder.finish();
            final PersonIdent identity = new PersonIdent(AUTHOR_NAME, AUTHOR_EMAIL);
            final CommitBuilder commit = new CommitBuilder();
            commit.setTreeId(cache.writeTree(inserter));
            commit.setAuthor(identity);
            commit.setCommitter(identity);
            commit.setMessage(message(plan.saved()));
            final ObjectId id = inserter.insert(commit);
            inserter.flush();
            remember(repository, id);
            return Optional.of(id.name());
        }
    }

    /** {@code true}, wenn das Repo mindestens eine Sicherung kennt. */
    static boolean exists(
            @NonNull final Repository repository
    ) {
        return !readIds(repository).isEmpty();
    }

    /**
     * Holt die jüngste Sicherung zurück und vergisst sie danach. Eine Datei, die seit dem Verwerfen wieder geändert (oder, bei neuen
     * Dateien, neu angelegt) wurde, bleibt unberührt und wird gemeldet: Das Zurückholen überschreibt nie neuere Arbeit.
     */
    static DiscardUndo restoreLatest(
            @NonNull final Git git
    ) throws IOException, GitAPIException {
        final Repository repository = git.getRepository();
        final List<String> ids = readIds(repository);
        if (ids.isEmpty()) {
            return new DiscardUndo(0, List.of());
        }
        final String id = ids.get(ids.size() - 1);
        final Set<String> touched = touchedPaths(git.status().call());
        int restored = 0;
        final List<String> skipped = new ArrayList<>();
        try (RevWalk walk = new RevWalk(repository); ObjectReader reader = repository.newObjectReader()) {
            final RevCommit commit = walk.parseCommit(ObjectId.fromString(id));
            for (final Entry entry : parseEntries(commit.getFullMessage())) {
                if (restoreEntry(git, reader, commit, entry, touched)) {
                    restored += 1;
                } else {
                    skipped.add(entry.path());
                }
            }
        } catch (final MissingObjectException gone) {
            // Das Aufräumen der Git-Daten hat die Sicherung entfernt; der Eintrag wäre sonst für immer ein totes Ende.
            forget(repository, ids, id);
            return new DiscardUndo(0, List.of());
        }
        forget(repository, ids, id);
        return new DiscardUndo(restored, skipped);
    }

    private static boolean restoreEntry(
            final Git git,
            final ObjectReader reader,
            final RevCommit commit,
            final Entry entry,
            final Set<String> touched
    ) throws IOException, GitAPIException {
        if (!hasSafeName(entry.path())) {
            return false;
        }
        final File file = new File(git.getRepository().getWorkTree(), entry.path());
        switch (entry.kind()) {
            case MODIFIED:
                return file.isFile() && !touched.contains(entry.path()) && writeBlob(reader, commit, entry.path(), file);
            case NEW:
                return !file.exists() && writeBlob(reader, commit, entry.path(), file);
            case ADDED:
                if (file.exists() || !writeBlob(reader, commit, entry.path(), file)) {
                    return false;
                }
                git.add().addFilepattern(entry.path()).call();
                return true;
            case DELETED:
            default:
                if (!file.isFile() || touched.contains(entry.path())) {
                    return false;
                }
                Files.delete(file.toPath());
                return true;
        }
    }

    private static boolean writeBlob(
            final ObjectReader reader,
            final RevCommit commit,
            final String path,
            final File file
    ) throws IOException {
        try (TreeWalk walk = TreeWalk.forPath(reader, path, commit.getTree())) {
            if (walk == null) {
                return false;
            }
            final File parent = file.getParentFile();
            if (parent != null) {
                FileUtils.mkdirs(parent, true);
            }
            try (OutputStream out = Files.newOutputStream(file.toPath())) {
                reader.open(walk.getObjectId(0)).copyTo(out);
            }
            return true;
        }
    }

    private static DirCacheEntry blobEntry(
            final ObjectInserter inserter,
            final File file,
            final String path
    ) throws IOException {
        final ObjectId blob;
        try (InputStream in = Files.newInputStream(file.toPath())) {
            blob = inserter.insert(Constants.OBJ_BLOB, Files.size(file.toPath()), in);
        }
        final DirCacheEntry entry = new DirCacheEntry(path);
        entry.setFileMode(FileMode.REGULAR_FILE);
        entry.setObjectId(blob);
        return entry;
    }

    private static String message(
            final List<Entry> entries
    ) {
        final StringBuilder text = new StringBuilder(SUBJECT).append("\n");
        for (final Entry entry : entries) {
            text.append('\n').append(entry.kind().code).append(' ').append(entry.path());
        }
        return text.append('\n').toString();
    }

    private static List<Entry> parseEntries(
            final String message
    ) {
        final List<Entry> entries = new ArrayList<>();
        final String[] lines = message.split("\n");
        // Die erste Zeile ist die Überschrift; danach steht je Zeile „Kennbuchstabe, Leerzeichen, Pfad“.
        for (int index = 1; index < lines.length; index++) {
            final String line = lines[index];
            if (line.length() > ENTRY_PREFIX_LENGTH && line.charAt(1) == ' ') {
                Kind.of(line.charAt(0)).ifPresent(kind -> entries.add(new Entry(kind, line.substring(ENTRY_PREFIX_LENGTH))));
            }
        }
        return entries;
    }

    private static Set<String> touchedPaths(
            final Status status
    ) {
        final Set<String> touched = new HashSet<>();
        touched.addAll(status.getAdded());
        touched.addAll(status.getChanged());
        touched.addAll(status.getRemoved());
        touched.addAll(status.getModified());
        touched.addAll(status.getMissing());
        touched.addAll(status.getUntracked());
        touched.addAll(status.getConflicting());
        return touched;
    }

    private static boolean hasSafeName(
            final String path
    ) {
        if (path.isEmpty() || path.indexOf('\n') >= 0 || path.indexOf('\r') >= 0 || path.startsWith("/")) {
            return false;
        }
        if (path.equals(Constants.DOT_GIT) || path.startsWith(Constants.DOT_GIT + "/")) {
            return false;
        }
        for (final String segment : path.split("/")) {
            if (segment.equals("..")) {
                return false;
            }
        }
        return true;
    }

    private static void remember(
            final Repository repository,
            final ObjectId id
    ) throws IOException {
        final List<String> ids = new ArrayList<>(readIds(repository));
        ids.add(id.name());
        while (ids.size() > KEEP) {
            ids.remove(0);
        }
        writeIds(repository, ids);
    }

    private static void forget(
            final Repository repository,
            final List<String> ids,
            final String id
    ) throws IOException {
        final List<String> remaining = new ArrayList<>(ids);
        remaining.remove(id);
        if (remaining.isEmpty()) {
            Files.deleteIfExists(marker(repository).toPath());
        } else {
            writeIds(repository, remaining);
        }
    }

    private static List<String> readIds(
            final Repository repository
    ) {
        final File marker = marker(repository);
        if (!marker.isFile()) {
            return List.of();
        }
        final List<String> ids = new ArrayList<>();
        try {
            for (final String line : Files.readAllLines(marker.toPath(), StandardCharsets.US_ASCII)) {
                if (ObjectId.isId(line.trim())) {
                    ids.add(line.trim());
                }
            }
        } catch (final IOException unreadable) {
            // Eine unlesbare Markierung heißt: keine Sicherung bekannt. Verwerfen scheitert deshalb nicht.
            return List.of();
        }
        return ids;
    }

    private static void writeIds(
            final Repository repository,
            final List<String> ids
    ) throws IOException {
        Files.write(marker(repository).toPath(), (String.join("\n", ids) + "\n").getBytes(StandardCharsets.US_ASCII));
    }

    private static File marker(
            final Repository repository
    ) {
        return new File(repository.getDirectory(), MARKER_FILE);
    }
}
