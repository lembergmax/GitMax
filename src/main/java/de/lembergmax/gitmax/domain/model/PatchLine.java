package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Eine Zeile eines Diffs, die sich einzeln auswählen lässt.
 *
 * @param line          Art, Zeilennummern und Text ohne Zeilenende und ohne Byte-Order-Mark
 * @param change        Nummer der geänderten Zeile in dieser Datei oder {@link #UNCHANGED}
 * @param ending        Zeilenende
 * @param byteOrderMark ob die Zeile mit einer UTF-8-Byte-Order-Mark beginnt
 */
public record PatchLine(
        @NonNull DiffLine line,
        int change,
        @NonNull LineEnding ending,
        boolean byteOrderMark
) {

    /** Nummer einer Zeile, die sich nicht auswählen lässt. */
    public static final int UNCHANGED = -1;

    public PatchLine {
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(ending, "ending");
    }

    public boolean isSelectable() {
        return change != UNCHANGED;
    }
}
