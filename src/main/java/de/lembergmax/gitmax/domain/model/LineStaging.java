package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/** Ob sich eine Datei zeilenweise vormerken oder herausnehmen lässt, und wenn ja, mit welchen Zeilen. */
public sealed interface LineStaging {

    /** Warum nur die ganze Datei geht. */
    enum Reason {
        /** Die Datei wurde gelöscht. */
        DELETED,
        /** Binärdatei oder kein gültiges UTF-8. */
        BINARY,
        /** Zu groß für einen Zeilen-Diff. */
        TOO_LARGE,
        /** Mit Git LFS gespeichert. */
        LFS,
        /** Ein anderer Git-Filter oder eine Umkodierung greift. */
        FILTER,
        /** Ungelöster Konflikt. */
        CONFLICT,
        /** Symlink oder Submodul. */
        SPECIAL,
        /** Eine Datei und ein Ordner haben die Plätze getauscht. */
        PATH_CLASH,
        /** Geändert ohne eine geänderte Zeile: leere neue Datei oder nur der Dateimodus. */
        NO_LINES
    }

    /**
     * Die Datei lässt sich zeilenweise bearbeiten.
     *
     * @param hunks   Abschnitte; leer, wenn es nichts mehr vorzumerken oder herauszunehmen gibt
     * @param version Kennung der beiden verglichenen Fassungen; geschrieben wird nur, solange sie noch stimmt
     */
    record Lines(
            @NonNull List<PatchHunk> hunks,
            @NonNull String version
    ) implements LineStaging {

        public Lines {
            hunks = List.copyOf(Objects.requireNonNull(hunks, "hunks"));
            Objects.requireNonNull(version, "version");
        }
    }

    /** Die Datei lässt sich nur als Ganzes vormerken oder herausnehmen. */
    record WholeFile(
            @NonNull Reason reason
    ) implements LineStaging {

        public WholeFile {
            Objects.requireNonNull(reason, "reason");
        }
    }
}
