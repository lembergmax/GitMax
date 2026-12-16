package de.lembergmax.gitmax.git.lfs;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.GitLfs;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.LfsMissing;
import de.lembergmax.gitmax.git.GitProgress;

import org.eclipse.jgit.attributes.Attribute;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.errors.LockFailedException;
import org.eclipse.jgit.lib.AnyObjectId;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevObject;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.PathFilter;
import org.eclipse.jgit.treewalk.filter.TreeFilter;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Was GitMax mit LFS-Inhalten tut: feststellen, welche noch fehlen, sie auf Wunsch laden und an die Stelle ihrer Zeiger
 * setzen, und vor einem Push die Inhalte der neuen Commits zum Server schicken.
 */
public final class LfsContent {

    /** Woher die Adresse des LFS-Servers kommt; leer bei einem Remote ohne Webadresse. */
    @FunctionalInterface
    public interface Endpoints {

        @NonNull
        Optional<LfsEndpoint> resolve() throws GitFailureException;
    }

    private record Found(
            String path,
            GitLfs.Pointer pointer
    ) {
    }

    private record Stale(
            String path,
            ObjectId pointer,
            long size,
            Instant modified
    ) {
    }

    /** Wenige je Anfrage: Die Adressen, die der Server nennt, laufen ab. */
    private static final int BATCH = 20;
    /**
     * So viel älter als jetzt gilt eine eingesetzte Datei. Sonst hielte JGit sie für „vielleicht nach dem Index geändert“ und
     * läse sie bei jeder Statusabfrage ganz.
     */
    private static final long RACY_MARGIN_MS = 3_000;
    private static final long REPORT_STEP_BYTES = 512 * 1024;
    private static final long MAX_ATTRIBUTES_BYTES = 1024 * 1024;

    private LfsContent() {
    }

    @NonNull
    public static LfsMissing missing(
            @NonNull final Repository repository
    ) throws IOException {
        final List<Found> files = find(repository);
        return new LfsMissing(files.size(), files.stream().mapToLong(found -> found.pointer().size()).sum());
    }

    /**
     * Lädt alle fehlenden Inhalte und setzt sie ein. Was schon geladen ist, bleibt bei einem Abbruch erhalten, auch der Anfang
     * der gerade laufenden Datei.
     */
    public static void download(
            @NonNull final Repository repository,
            @NonNull final Endpoints endpoints,
            @NonNull final GitProgress progress
    ) throws IOException, GitFailureException {
        final List<Found> files = find(repository);
        final LfsStore store = new LfsStore(repository);
        final Map<String, GitLfs.Pointer> wanted = new LinkedHashMap<>();
        files.stream().map(Found::pointer).filter(pointer -> !store.has(pointer))
                .forEach(pointer -> wanted.putIfAbsent(pointer.oid(), pointer));
        final Set<String> written = new LinkedHashSet<>();
        try {
            materialize(repository, store, files, written);
            if (wanted.isEmpty()) {
                return;
            }
            final LfsClient client = new LfsClient(endpoints.resolve().orElseThrow(() -> new GitFailureException(
                    GitFailureKind.NOT_FOUND, "The remote of this repo has no LFS server", null)));
            final Meter meter = new Meter(progress, GitProgress.Phase.RECEIVING, wanted.values());
            for (final List<GitLfs.Pointer> batch : batches(wanted.values())) {
                meter.checkCancelled();
                for (final LfsClient.Reply reply : client.batch("download", batch)) {
                    final GitLfs.Pointer pointer = reply.pointer();
                    if (reply.download() == null) {
                        throw new GitFailureException(GitFailureKind.LFS_MISSING,
                                "The LFS server does not offer " + pointer.oid() + ": " + reply.error(), null);
                    }
                    final File partial = store.partial(pointer.oid());
                    client.download(reply.download(), partial, pointer, meter);
                    store.adopt(partial, pointer.oid());
                    meter.finished(pointer.size());
                    materialize(repository, store, files, written);
                }
            }
        } finally {
            refreshIndex(repository, written);
        }
    }

    /**
     * Schickt die Inhalte, auf die die noch nicht übertragenen Commits zeigen, sofern der Server sie nicht hat. Fehlt ein
     * Inhalt auch auf dem Gerät, scheitert der Vorgang: Ein Zeiger ohne Inhalt wäre auf dem Server eine kaputte Datei.
     *
     * @param remote Remote, dessen Stände als schon übertragen gelten
     * @param tips   was gepusht werden soll
     */
    public static void upload(
            @NonNull final Repository repository,
            @NonNull final Endpoints endpoints,
            @NonNull final String remote,
            @NonNull final Collection<ObjectId> tips,
            @NonNull final GitProgress progress
    ) throws IOException, GitFailureException {
        final Map<String, GitLfs.Pointer> outgoing = outgoing(repository, remote, tips);
        if (outgoing.isEmpty()) {
            return;
        }
        final Optional<LfsEndpoint> endpoint = endpoints.resolve();
        if (endpoint.isEmpty()) {
            return;
        }
        final LfsStore store = new LfsStore(repository);
        final LfsClient client = new LfsClient(endpoint.get());
        final Meter meter = new Meter(progress, GitProgress.Phase.PUSHING, outgoing.values());
        for (final List<GitLfs.Pointer> batch : batches(outgoing.values())) {
            meter.checkCancelled();
            for (final LfsClient.Reply reply : client.batch("upload", batch)) {
                final GitLfs.Pointer pointer = reply.pointer();
                if (reply.error() != null) {
                    throw new GitFailureException(GitFailureKind.REJECTED, "The LFS server refused: " + reply.error(), null);
                }
                if (reply.upload() != null) {
                    if (!store.has(pointer)) {
                        throw new GitFailureException(GitFailureKind.LFS_MISSING,
                                "Neither this device nor the server has " + pointer.oid(), null);
                    }
                    client.upload(reply.upload(), store.object(pointer.oid()), meter);
                    if (reply.verify() != null) {
                        client.verify(reply.verify(), pointer);
                    }
                }
                meter.finished(pointer.size());
            }
        }
    }

    /**
     * Bringt Index-Einträge geladener LFS-Dateien in Ordnung, deren Größe oder Zeit nicht zur Datei passt, obwohl der Inhalt
     * stimmt, etwa nach Branch-Wechsel oder Verwerfen. JGit schreibt diesen Befund anders als Git am PC nie zurück und läse die
     * ganze Datei sonst bei jeder Statusabfrage.
     *
     * <p>Nur eine Beschleunigung: Gelingt es nicht, bleibt alles, wie es war.</p>
     */
    public static void settle(
            @NonNull final Repository repository
    ) {
        try {
            final List<Stale> stale = stale(repository);
            if (!stale.isEmpty()) {
                record(repository, stale);
            }
        } catch (final IOException unreadable) {
            // Der eigentliche Vorgang meldet, was mit dem Repo nicht stimmt.
        }
    }

    /** Dateien, deren Inhalt der Zeiger im Index beschreibt, deren Eintrag aber nicht zur Datei passt. */
    private static List<Stale> stale(
            final Repository repository
    ) throws IOException {
        final List<Stale> stale = new ArrayList<>();
        if (repository.isBare()) {
            return stale;
        }
        final DirCache index = repository.readDirCache();
        if (!usesLfs(repository, index)) {
            return stale;
        }
        try (TreeWalk walk = new TreeWalk(repository)) {
            walk.setOperationType(TreeWalk.OperationType.CHECKOUT_OP);
            walk.addTree(new DirCacheIterator(index));
            walk.setRecursive(true);
            while (walk.next()) {
                final DirCacheEntry entry = walk.getTree(0, DirCacheIterator.class).getDirCacheEntry();
                if (entry == null || entry.getStage() != DirCacheEntry.STAGE_0 || !isFile(entry.getFileMode())) {
                    continue;
                }
                final File file = new File(repository.getWorkTree(), entry.getPathString());
                // Die billigen Prüfungen zuerst: Passt der Eintrag zur Datei, ist nichts zu tun.
                if (!file.isFile() || file.length() <= GitLfs.MAX_POINTER_BYTES || matches(repository, entry, file)
                        || !isLfsTracked(walk)) {
                    continue;
                }
                final Optional<GitLfs.Pointer> pointer = pointerAt(walk.getObjectReader(), entry.getObjectId());
                if (pointer.isEmpty() || file.length() != pointer.get().size()) {
                    continue;
                }
                final Instant seen = repository.getFS().lastModifiedInstant(file);
                if (sha256(file).equals(pointer.get().oid())) {
                    stale.add(new Stale(entry.getPathString(), entry.getObjectId(), file.length(), seen));
                }
            }
        }
        return stale;
    }

    private static void record(
            final Repository repository,
            final List<Stale> stale
    ) throws IOException {
        final DirCache index;
        try {
            index = repository.lockDirCache();
        } catch (final LockFailedException busy) {
            // Ein laufender Vorgang arbeitet am Index; beim nächsten Öffnen ist wieder Gelegenheit.
            return;
        }
        try {
            for (final Stale file : stale) {
                final DirCacheEntry entry = index.getEntry(file.path());
                final File content = new File(repository.getWorkTree(), file.path());
                // Seit der Prüfung kann sich beides geändert haben.
                if (entry != null && entry.getObjectId().equals(file.pointer()) && content.length() == file.size()
                        && repository.getFS().lastModifiedInstant(content).equals(file.modified())) {
                    record(repository, entry, content);
                }
            }
            index.write();
            if (!index.commit()) {
                throw new IOException("The index could not be written");
            }
        } finally {
            index.unlock();
        }
    }

    /** Trägt Größe und Zeit der Datei in ihren Eintrag ein; die Kennung des Zeigers bleibt. */
    private static void record(
            final Repository repository,
            final DirCacheEntry entry,
            final File file
    ) throws IOException {
        if (file.lastModified() > System.currentTimeMillis() - RACY_MARGIN_MS) {
            backdate(file);
        }
        entry.setLength(file.length());
        entry.setLastModified(repository.getFS().lastModifiedInstant(file));
    }

    private static boolean matches(
            final Repository repository,
            final DirCacheEntry entry,
            final File file
    ) throws IOException {
        // Der Index hält nur die unteren 32 Bit der Größe.
        return entry.getLength() == (int) file.length()
                && entry.getLastModifiedInstant().equals(repository.getFS().lastModifiedInstant(file));
    }

    private static String sha256(
            final File file
    ) throws IOException {
        final MessageDigest digest = Sha256.digest();
        try (InputStream source = Files.newInputStream(file.toPath())) {
            final byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = source.read(buffer)) >= 0) {
                digest.update(buffer, 0, count);
            }
        }
        return Sha256.hex(digest);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Fehlende Dateien                                                                           */
    /* ------------------------------------------------------------------------------------------ */

    private static List<Found> find(
            final Repository repository
    ) throws IOException {
        final List<Found> found = new ArrayList<>();
        if (repository.isBare()) {
            return found;
        }
        final DirCache index = repository.readDirCache();
        if (!usesLfs(repository, index)) {
            return found;
        }
        try (TreeWalk walk = new TreeWalk(repository)) {
            walk.setOperationType(TreeWalk.OperationType.CHECKOUT_OP);
            walk.addTree(new DirCacheIterator(index));
            walk.setRecursive(true);
            while (walk.next()) {
                final DirCacheEntry entry = walk.getTree(0, DirCacheIterator.class).getDirCacheEntry();
                if (entry == null || entry.getStage() != DirCacheEntry.STAGE_0 || !isFile(entry.getFileMode())
                        || !isLfsTracked(walk)) {
                    continue;
                }
                final Optional<GitLfs.Pointer> pointer = pointerAt(walk.getObjectReader(), entry.getObjectId());
                final File file = new File(repository.getWorkTree(), entry.getPathString());
                if (pointer.isPresent() && holds(file, pointer.get())) {
                    found.add(new Found(entry.getPathString(), pointer.get()));
                }
            }
        }
        return found;
    }

    /** Billige Vorprüfung, damit ein Repo ohne LFS nicht Datei für Datei durchgesehen wird. */
    private static boolean usesLfs(
            final Repository repository,
            final DirCache index
    ) throws IOException {
        final File info = new File(repository.getDirectory(), Constants.INFO_ATTRIBUTES);
        if (info.isFile() && GitLfs.usesLfs(new String(Files.readAllBytes(info.toPath()), StandardCharsets.UTF_8))) {
            return true;
        }
        try (ObjectReader reader = repository.newObjectReader()) {
            for (int position = 0; position < index.getEntryCount(); position += 1) {
                final DirCacheEntry entry = index.getEntry(position);
                final String path = entry.getPathString();
                final boolean attributes = path.equals(Constants.DOT_GIT_ATTRIBUTES)
                        || path.endsWith("/" + Constants.DOT_GIT_ATTRIBUTES);
                if (attributes && isFile(entry.getFileMode())
                        && reader.getObjectSize(entry.getObjectId(), Constants.OBJ_BLOB) <= MAX_ATTRIBUTES_BYTES
                        && GitLfs.usesLfs(new String(reader.open(entry.getObjectId()).getBytes(), StandardCharsets.UTF_8))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isLfsTracked(
            final TreeWalk walk
    ) {
        final Attribute filter = walk.getAttributes().get(Constants.ATTR_FILTER);
        return filter != null && "lfs".equals(filter.getValue());
    }

    private static boolean isFile(
            final FileMode mode
    ) {
        return FileMode.REGULAR_FILE.equals(mode) || FileMode.EXECUTABLE_FILE.equals(mode);
    }

    private static Optional<GitLfs.Pointer> pointerAt(
            final ObjectReader reader,
            final AnyObjectId id
    ) throws IOException {
        if (reader.getObjectSize(id, Constants.OBJ_BLOB) > GitLfs.MAX_POINTER_BYTES) {
            return Optional.empty();
        }
        return GitLfs.parsePointer(new String(reader.open(id, Constants.OBJ_BLOB).getBytes(), StandardCharsets.UTF_8));
    }

    /** {@code true}, wenn an der Stelle der Datei noch genau dieser Zeiger steht. */
    private static boolean holds(
            final File file,
            final GitLfs.Pointer pointer
    ) throws IOException {
        if (!file.isFile() || file.length() > GitLfs.MAX_POINTER_BYTES) {
            return false;
        }
        return GitLfs.parsePointer(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8))
                .map(present -> present.oid().equals(pointer.oid()))
                .orElse(false);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Einsetzen                                                                                  */
    /* ------------------------------------------------------------------------------------------ */

    private static void materialize(
            final Repository repository,
            final LfsStore store,
            final List<Found> files,
            final Set<String> written
    ) throws IOException {
        for (final Found found : files) {
            final File target = new File(repository.getWorkTree(), found.path());
            // Die Prüfung „steht noch der Zeiger da?“ kommt zuletzt: Was inzwischen geändert wurde, bleibt.
            if (written.contains(found.path()) || !store.has(found.pointer()) || !holds(target, found.pointer())) {
                continue;
            }
            final File temporary = store.temporary();
            try {
                Files.copy(store.object(found.pointer().oid()).toPath(), temporary.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
                backdate(temporary);
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                written.add(found.path());
            } finally {
                Files.deleteIfExists(temporary.toPath());
            }
        }
    }

    @SuppressWarnings("ResultOfMethodCallIgnored")
    private static void backdate(
            final File file
    ) {
        // Klappt das auf diesem Dateisystem nicht, kostet es nur Zeit bei der Statusabfrage.
        file.setLastModified(System.currentTimeMillis() - RACY_MARGIN_MS);
    }

    /** Trägt Größe und Zeit der eingesetzten Dateien in den Index ein; die Kennung des Zeigers bleibt. */
    private static void refreshIndex(
            final Repository repository,
            final Set<String> paths
    ) throws IOException {
        if (paths.isEmpty()) {
            return;
        }
        final DirCache index = repository.lockDirCache();
        try {
            for (final String path : paths) {
                final DirCacheEntry entry = index.getEntry(path);
                if (entry != null) {
                    record(repository, entry, new File(repository.getWorkTree(), path));
                }
            }
            index.write();
            if (!index.commit()) {
                throw new IOException("The index could not be written");
            }
        } finally {
            index.unlock();
        }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Ausgehende Commits                                                                         */
    /* ------------------------------------------------------------------------------------------ */

    private static Map<String, GitLfs.Pointer> outgoing(
            final Repository repository,
            final String remote,
            final Collection<ObjectId> tips
    ) throws IOException {
        final Map<String, GitLfs.Pointer> outgoing = new LinkedHashMap<>();
        try (RevWalk walk = new RevWalk(repository)) {
            for (final ObjectId tip : tips) {
                final RevObject object = walk.peel(walk.parseAny(tip));
                if (object instanceof RevCommit) {
                    walk.markStart(walk.parseCommit(object));
                }
            }
            for (final Ref ref : repository.getRefDatabase().getRefsByPrefix(Constants.R_REMOTES + remote + "/")) {
                final ObjectId id = ref.getObjectId();
                final RevObject object = id == null ? null : walk.peel(walk.parseAny(id));
                if (object instanceof RevCommit) {
                    walk.markUninteresting(walk.parseCommit(object));
                }
            }
            for (final RevCommit commit : walk) {
                collect(repository, walk, commit, outgoing);
            }
        }
        return outgoing;
    }

    /** Die Zeiger, die ein Commit gegenüber seinem ersten Vorgänger neu bringt. */
    private static void collect(
            final Repository repository,
            final RevWalk walk,
            final RevCommit commit,
            final Map<String, GitLfs.Pointer> outgoing
    ) throws IOException {
        try (TreeWalk changes = new TreeWalk(repository, walk.getObjectReader())) {
            if (commit.getParentCount() == 0) {
                changes.addTree(new EmptyTreeIterator());
            } else {
                final RevCommit parent = commit.getParent(0);
                walk.parseHeaders(parent);
                changes.addTree(parent.getTree());
            }
            changes.addTree(commit.getTree());
            changes.setRecursive(true);
            changes.setFilter(TreeFilter.ANY_DIFF);
            while (changes.next()) {
                if (!isFile(changes.getFileMode(1))) {
                    continue;
                }
                final Optional<GitLfs.Pointer> pointer = pointerAt(walk.getObjectReader(), changes.getObjectId(1));
                if (pointer.isPresent() && !outgoing.containsKey(pointer.get().oid())
                        && isLfsTrackedIn(repository, commit.getTree(), changes.getPathString())) {
                    outgoing.put(pointer.get().oid(), pointer.get());
                }
            }
        }
    }

    /** Ein Text, der wie ein Zeiger aussieht, zählt nur, wenn die Datei in diesem Stand zu LFS gehört. */
    private static boolean isLfsTrackedIn(
            final Repository repository,
            final RevTree tree,
            final String path
    ) throws IOException {
        try (TreeWalk walk = new TreeWalk(repository)) {
            walk.setOperationType(TreeWalk.OperationType.CHECKOUT_OP);
            walk.addTree(tree);
            walk.setRecursive(true);
            walk.setFilter(PathFilter.create(path));
            return walk.next() && isLfsTracked(walk);
        }
    }

    private static List<List<GitLfs.Pointer>> batches(
            final Collection<GitLfs.Pointer> pointers
    ) {
        final List<GitLfs.Pointer> all = new ArrayList<>(pointers);
        final List<List<GitLfs.Pointer>> batches = new ArrayList<>();
        for (int from = 0; from < all.size(); from += BATCH) {
            batches.add(all.subList(from, Math.min(all.size(), from + BATCH)));
        }
        return batches;
    }

    /** Fortschritt über alle Inhalte zusammen, in Bytes. */
    private static final class Meter implements LfsTransfer {

        private final GitProgress progress;
        private final GitProgress.Phase phase;
        private final long total;
        private long done;
        private long reported;

        private Meter(
                final GitProgress progress,
                final GitProgress.Phase phase,
                final Collection<GitLfs.Pointer> pointers
        ) {
            this.progress = progress;
            this.phase = phase;
            this.total = pointers.stream().mapToLong(GitLfs.Pointer::size).sum();
            report(0);
        }

        @Override
        public void at(
                final long position
        ) throws GitFailureException {
            checkCancelled();
            if (done + position - reported >= REPORT_STEP_BYTES) {
                report(done + position);
            }
        }

        private void finished(
                final long size
        ) {
            done += size;
            report(done);
        }

        private void checkCancelled() throws GitFailureException {
            if (progress.isCancelled()) {
                throw new GitFailureException(GitFailureKind.CANCELLED, "Cancelled", null);
            }
        }

        private void report(
                final long bytes
        ) {
            reported = bytes;
            progress.onProgress(phase, total > 0 ? Math.min(1f, (float) bytes / total) : GitProgress.UNKNOWN);
            progress.onBytes(bytes);
        }
    }
}
