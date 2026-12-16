package de.lembergmax.gitmax.git;

import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

/**
 * Merkt sich, was der Nutzer vom Server kennt, während ein Abruf im Hintergrund die Tracking-Refs weiterschiebt. Ohne das ginge
 * ein erzwungener Push danach über Commits hinweg, die nie jemand gesehen hat: Seine Absicherung vergleicht mit dem
 * Tracking-Ref. Sobald der Nutzer selbst abruft, aktualisiert oder pusht, zählt wieder der Tracking-Ref.
 */
final class SeenRemoteState {

    private static final String MARKER_FILE = "GITMAX_SEEN_REFS";

    private SeenRemoteState() {
    }

    /** Hält den heutigen Stand fest, wenn noch keiner festgehalten ist. */
    static void keep(
            final Repository repository
    ) throws IOException {
        final File marker = marker(repository);
        if (marker.isFile()) {
            return;
        }
        final StringBuilder lines = new StringBuilder();
        for (final Ref ref : repository.getRefDatabase().getRefsByPrefix(Constants.R_REMOTES)) {
            if (ref.getObjectId() != null) {
                lines.append(ref.getObjectId().getName()).append(' ').append(ref.getName()).append('\n');
            }
        }
        final File temporary = new File(marker.getPath() + ".tmp");
        Files.write(temporary.toPath(), lines.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(temporary.toPath(), marker.toPath(), StandardCopyOption.ATOMIC_MOVE);
    }

    static void forget(
            final Repository repository
    ) throws IOException {
        Files.deleteIfExists(marker(repository).toPath());
    }

    /**
     * Was der Nutzer von {@code trackingRef} zuletzt kannte. Gab es den Ref damals noch nicht, ist es die Null-Kennung; leer,
     * wenn es ihn nie gab und nichts festgehalten ist.
     */
    static Optional<ObjectId> lastSeen(
            final Repository repository,
            final String trackingRef
    ) throws IOException {
        final File marker = marker(repository);
        if (!marker.isFile() || !trackingRef.startsWith(Constants.R_REMOTES)) {
            return Optional.ofNullable(repository.resolve(trackingRef));
        }
        for (final String line : Files.readAllLines(marker.toPath(), StandardCharsets.UTF_8)) {
            final int space = line.indexOf(' ');
            if (space > 0 && line.substring(space + 1).equals(trackingRef)) {
                return Optional.of(ObjectId.fromString(line.substring(0, space)));
            }
        }
        return Optional.of(ObjectId.zeroId());
    }

    private static File marker(
            final Repository repository
    ) {
        return new File(repository.getDirectory(), MARKER_FILE);
    }
}
