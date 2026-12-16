package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Ein Abschnitt eines Diffs mit auswählbaren Zeilen.
 *
 * @param header Kopfzeile wie {@code @@ -3,7 +3,8 @@}
 * @param lines  Zeilen des Abschnitts
 */
public record PatchHunk(
        @NonNull String header,
        @NonNull List<PatchLine> lines
) {

    public PatchHunk {
        Objects.requireNonNull(header, "header");
        lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
    }

    /** Die Nummern aller auswählbaren Zeilen des Abschnitts. */
    @NonNull
    public Set<Integer> changes() {
        final Set<Integer> changes = new LinkedHashSet<>();
        for (final PatchLine line : lines) {
            if (line.isSelectable()) {
                changes.add(line.change());
            }
        }
        return changes;
    }
}
