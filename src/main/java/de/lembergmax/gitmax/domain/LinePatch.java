package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.DiffLine;
import de.lembergmax.gitmax.domain.model.LineEnding;
import de.lembergmax.gitmax.domain.model.PatchHunk;
import de.lembergmax.gitmax.domain.model.PatchLine;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Zwei Fassungen einer Textdatei und ihre Unterschiede, byteweise: Daraus entstehen die angezeigten Abschnitte und die Fassung,
 * die nur ausgewählte Änderungen enthält. Jede Zeile behält ihr Zeilenende; nichts wird dekodiert und wieder kodiert.
 *
 * <p>Jede entfernte und jede hinzugefügte Zeile hat eine Nummer, in der Reihenfolge der Anzeige (je Unterschied erst die
 * entfernten, dann die hinzugefügten Zeilen). Beim Anwenden ersetzt die k-te gewählte Hinzufügung eines Unterschieds die k-te
 * gewählte Entfernung an deren Stelle: Wer von zwei geänderten Zeilen nur die erste wählt, bekommt die neue erste Zeile an ihrem
 * Platz. Übrige Hinzufügungen folgen nach der letzten ersetzten Zeile; ist keine Entfernung gewählt, stehen sie hinter den
 * alten Zeilen (wie bei {@code git add -p}).</p>
 */
public final class LinePatch {

    /**
     * Ein Unterschied: Die alten Zeilen {@code [oldStart, oldEnd)} werden durch die neuen Zeilen {@code [newStart, newEnd)}
     * ersetzt. Zeilen zählen ab 0.
     */
    public record Change(
            int oldStart,
            int oldEnd,
            int newStart,
            int newEnd
    ) {

        private int removed() {
            return oldEnd - oldStart;
        }

        private int added() {
            return newEnd - newStart;
        }
    }

    private static final byte LINE_FEED = '\n';
    private static final byte CARRIAGE_RETURN = '\r';
    private static final byte[] BYTE_ORDER_MARK = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private final List<byte[]> oldLines;
    private final List<byte[]> newLines;
    private final List<Change> changes;
    /** Nummer der ersten entfernten Zeile je Unterschied. */
    private final int[] firstNumbers;
    private final int count;

    /**
     * @param older   alte Fassung
     * @param newer   neue Fassung
     * @param changes Unterschiede in aufsteigender Reihenfolge, ohne Überschneidung
     */
    public LinePatch(
            @NonNull final byte[] older,
            @NonNull final byte[] newer,
            @NonNull final List<Change> changes
    ) {
        this.oldLines = split(Objects.requireNonNull(older, "older"));
        this.newLines = split(Objects.requireNonNull(newer, "newer"));
        this.changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
        this.firstNumbers = new int[this.changes.size()];
        int next = 0;
        for (int index = 0; index < this.changes.size(); index += 1) {
            firstNumbers[index] = next;
            next += this.changes.get(index).removed() + this.changes.get(index).added();
        }
        this.count = next;
    }

    /** Anzahl der auswählbaren Zeilen; ihre Nummern sind {@code 0} bis {@code changeCount() - 1}. */
    public int changeCount() {
        return count;
    }

    /**
     * Die Abschnitte für die Anzeige, mit den Kopfzeilen wie bei Git.
     *
     * @param context unveränderte Zeilen vor und nach jeder Änderung
     */
    @NonNull
    public List<PatchHunk> hunks(
            final int context
    ) {
        final List<PatchHunk> hunks = new ArrayList<>();
        int first = 0;
        while (first < changes.size()) {
            int last = first;
            while (last + 1 < changes.size() && changes.get(last + 1).oldStart() - changes.get(last).oldEnd() <= 2 * context) {
                last += 1;
            }
            hunks.add(hunk(first, last, context));
            first = last + 1;
        }
        return hunks;
    }

    /**
     * Die alte Fassung mit genau den gewählten Änderungen.
     *
     * @param chosen Nummern der gewählten Zeilen
     * @return bei allen Nummern die neue Fassung, ohne Nummern die alte
     */
    @NonNull
    public byte[] apply(
            @NonNull final Set<Integer> chosen
    ) {
        Objects.requireNonNull(chosen, "chosen");
        for (final int number : chosen) {
            if (number < 0 || number >= count) {
                throw new IllegalArgumentException("There is no changed line " + number);
            }
        }
        final List<byte[]> result = new ArrayList<>();
        int copied = 0;
        for (int index = 0; index < changes.size(); index += 1) {
            final Change change = changes.get(index);
            result.addAll(oldLines.subList(copied, change.oldStart()));
            replace(change, firstNumbers[index], chosen, result);
            copied = change.oldEnd();
        }
        result.addAll(oldLines.subList(copied, oldLines.size()));
        return join(result);
    }

    private void replace(
            final Change change,
            final int firstNumber,
            final Set<Integer> chosen,
            final List<byte[]> result
    ) {
        int removals = 0;
        for (int line = 0; line < change.removed(); line += 1) {
            removals += chosen.contains(firstNumber + line) ? 1 : 0;
        }
        final List<byte[]> additions = new ArrayList<>();
        for (int line = 0; line < change.added(); line += 1) {
            if (chosen.contains(firstNumber + change.removed() + line)) {
                additions.add(newLines.get(change.newStart() + line));
            }
        }
        int added = 0;
        for (int line = 0; line < change.removed(); line += 1) {
            if (!chosen.contains(firstNumber + line)) {
                result.add(oldLines.get(change.oldStart() + line));
                continue;
            }
            removals -= 1;
            // Nach der letzten ersetzten Zeile folgen alle übrigen Hinzufügungen.
            final int until = removals == 0 ? additions.size() : Math.min(added + 1, additions.size());
            result.addAll(additions.subList(added, until));
            added = until;
        }
        result.addAll(additions.subList(added, additions.size()));
    }

    /**
     * Setzt die Zeilen zusammen. Eine Zeile ohne Zeilenende darf nur die letzte sein; rückt etwas hinter sie, bekommt sie das
     * in der Datei übliche Ende, sonst verschmölzen zwei Zeilen zu einer.
     */
    private byte[] join(
            final List<byte[]> lines
    ) {
        final ByteArrayOutputStream joined = new ByteArrayOutputStream();
        for (int index = 0; index < lines.size(); index += 1) {
            final byte[] line = lines.get(index);
            joined.writeBytes(line);
            if (index < lines.size() - 1 && endingOf(line) == LineEnding.NONE) {
                joined.writeBytes(usualEnding());
            }
        }
        return joined.toByteArray();
    }

    private byte[] usualEnding() {
        int balance = balanceOf(newLines);
        if (balance == 0) {
            balance = balanceOf(oldLines);
        }
        return balance > 0 ? new byte[]{CARRIAGE_RETURN, LINE_FEED} : new byte[]{LINE_FEED};
    }

    /** Wie viele Zeilen mehr auf CRLF als auf LF enden. */
    private static int balanceOf(
            final List<byte[]> lines
    ) {
        int balance = 0;
        for (final byte[] line : lines) {
            final LineEnding ending = endingOf(line);
            if (ending == LineEnding.CRLF) {
                balance += 1;
            } else if (ending == LineEnding.LF) {
                balance -= 1;
            }
        }
        return balance;
    }

    private PatchHunk hunk(
            final int first,
            final int last,
            final int context
    ) {
        final Change start = changes.get(first);
        final Change end = changes.get(last);
        final int oldFrom = Math.max(0, start.oldStart() - context);
        final int newFrom = Math.max(0, start.newStart() - (start.oldStart() - oldFrom));
        final int oldTo = Math.min(oldLines.size(), end.oldEnd() + context);
        final int newTo = end.newEnd() + (oldTo - end.oldEnd());
        final List<PatchLine> lines = new ArrayList<>();
        int oldLine = oldFrom;
        int newLine = newFrom;
        for (int index = first; index <= last; index += 1) {
            final Change change = changes.get(index);
            while (oldLine < change.oldStart()) {
                lines.add(line(DiffLine.Type.CONTEXT, oldLine, newLine, oldLines.get(oldLine), PatchLine.UNCHANGED));
                oldLine += 1;
                newLine += 1;
            }
            int number = firstNumbers[index];
            while (oldLine < change.oldEnd()) {
                lines.add(line(DiffLine.Type.REMOVED, oldLine, -1, oldLines.get(oldLine), number));
                oldLine += 1;
                number += 1;
            }
            while (newLine < change.newEnd()) {
                lines.add(line(DiffLine.Type.ADDED, -1, newLine, newLines.get(newLine), number));
                newLine += 1;
                number += 1;
            }
        }
        while (oldLine < oldTo) {
            lines.add(line(DiffLine.Type.CONTEXT, oldLine, newLine, oldLines.get(oldLine), PatchLine.UNCHANGED));
            oldLine += 1;
            newLine += 1;
        }
        return new PatchHunk("@@ -" + range(oldFrom, oldTo - oldFrom) + " +" + range(newFrom, newTo - newFrom) + " @@", lines);
    }

    /** Bereich einer Kopfzeile wie bei Git: ab 1 gezählt; bei 0 Zeilen die Zeile davor, bei genau einer ohne Anzahl. */
    private static String range(
            final int from,
            final int length
    ) {
        if (length == 0) {
            return from + ",0";
        }
        return length == 1 ? String.valueOf(from + 1) : (from + 1) + "," + length;
    }

    /** @param oldIndex Zeile in der alten Fassung ab 0, -1 bei einer hinzugefügten; {@code newIndex} entsprechend */
    private static PatchLine line(
            final DiffLine.Type type,
            final int oldIndex,
            final int newIndex,
            final byte[] bytes,
            final int change
    ) {
        final LineEnding ending = endingOf(bytes);
        final boolean marked = startsWithMark(bytes);
        final int from = marked ? BYTE_ORDER_MARK.length : 0;
        final int length = bytes.length - from - (ending == LineEnding.CRLF ? 2 : ending == LineEnding.LF ? 1 : 0);
        final String text = new String(bytes, from, length, StandardCharsets.UTF_8);
        return new PatchLine(new DiffLine(type, oldIndex + 1, newIndex + 1, text), change, ending, marked);
    }

    private static LineEnding endingOf(
            final byte[] line
    ) {
        if (line[line.length - 1] != LINE_FEED) {
            return LineEnding.NONE;
        }
        return line.length > 1 && line[line.length - 2] == CARRIAGE_RETURN ? LineEnding.CRLF : LineEnding.LF;
    }

    private static boolean startsWithMark(
            final byte[] line
    ) {
        if (line.length < BYTE_ORDER_MARK.length) {
            return false;
        }
        for (int index = 0; index < BYTE_ORDER_MARK.length; index += 1) {
            if (line[index] != BYTE_ORDER_MARK[index]) {
                return false;
            }
        }
        return true;
    }

    /** Zerlegt nach jedem Zeilenvorschub; jedes Stück behält sein Zeilenende. */
    private static List<byte[]> split(
            final byte[] content
    ) {
        final List<byte[]> lines = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < content.length; index += 1) {
            if (content[index] == LINE_FEED) {
                lines.add(Arrays.copyOfRange(content, start, index + 1));
                start = index + 1;
            }
        }
        if (start < content.length) {
            lines.add(Arrays.copyOfRange(content, start, content.length));
        }
        return lines;
    }
}
