package de.lembergmax.gitmax.git;

import androidx.annotation.NonNull;

import org.eclipse.jgit.lib.Constants;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Objects;

/**
 * Kennzeichnet einen Klon, der noch nicht fertig ist. Die Markierung liegt im Git-Ordner, solange der Klon in Teilschritten
 * ({@link BatchedClone}) läuft oder abgebrochen wurde; sie fällt erst weg, wenn auch das Auschecken geklappt hat. Ein Ordner mit
 * Markierung ist kein brauchbares Repo, aber ein Klon, der sich fortsetzen lässt: Was schon geladen ist, bleibt liegen.
 */
public final class PartialClone {

    private static final String MARKER = "GITMAX_PARTIAL_CLONE";
    private static final String MARKER_TEXT = "Clone by GitMax not finished yet; it can be resumed.\n";
    private static final String UNFINISHED_PACK_PREFIX = "incoming_";
    private static final String PACK_SUFFIX = ".pack";
    private static final String INDEX_SUFFIX = ".idx";

    private PartialClone() {
    }

    /** {@code true}, wenn in {@code workTree} ein unfertiger Klon liegt. */
    public static boolean isPartial(
            @NonNull final File workTree
    ) {
        return marker(new File(workTree, Constants.DOT_GIT)).isFile();
    }

    /**
     * {@code true}, wenn in {@code workTree} ein unfertiger Klon liegt, der schon etwas geladen hat. Ein Klon, der abbrach, bevor
     * das erste Paket ankam, ist nichts wert, was man fortsetzen müsste, und wird wie früher gelöscht.
     */
    public static boolean isResumable(
            @NonNull final File workTree
    ) {
        if (!isPartial(workTree)) {
            return false;
        }
        final String[] packs = new File(workTree, Constants.DOT_GIT + "/" + Constants.OBJECTS + "/pack")
                .list((dir, name) -> name.endsWith(PACK_SUFFIX));
        return packs != null && packs.length > 0;
    }

    static void mark(
            final File gitDir
    ) throws IOException {
        Files.write(marker(gitDir).toPath(), MARKER_TEXT.getBytes(StandardCharsets.UTF_8));
    }

    static void clear(
            final File workTree
    ) throws IOException {
        Files.deleteIfExists(marker(new File(workTree, Constants.DOT_GIT)).toPath());
    }

    /**
     * Entfernt, was ein abgerissener Abruf halb geschrieben hat: JGit legt ein Paket als {@code objects/incoming_*} an und
     * verschiebt es erst fertig nach {@code objects/pack}; ein Paket ohne Index dort stammt aus einem Abbruch beim Verschieben.
     * Beides enthält nichts, worauf sich das Repo verlässt, und würde nur Platz belegen.
     */
    static void removeUnfinishedPacks(
            final File gitDir
    ) {
        final File objects = new File(gitDir, Constants.OBJECTS);
        final File[] unfinished = objects.listFiles((dir, name) -> name.startsWith(UNFINISHED_PACK_PREFIX));
        if (unfinished != null) {
            for (final File file : unfinished) {
                deleteQuietly(file);
            }
        }
        final File[] packs = new File(objects, "pack").listFiles((dir, name) -> name.endsWith(PACK_SUFFIX));
        if (packs != null) {
            for (final File pack : packs) {
                final String base = pack.getName().substring(0, pack.getName().length() - PACK_SUFFIX.length());
                if (!new File(pack.getParentFile(), base + INDEX_SUFFIX).isFile()) {
                    deleteQuietly(pack);
                }
            }
        }
    }

    private static File marker(
            final File gitDir
    ) {
        return new File(Objects.requireNonNull(gitDir, "gitDir"), MARKER);
    }

    private static void deleteQuietly(
            final File file
    ) {
        try {
            Files.deleteIfExists(file.toPath());
        } catch (final IOException cannotDelete) {
            // Bleibt liegen; es stört den Klon nicht, belegt nur Platz bis zum Verwerfen des Ordners.
        }
    }
}
