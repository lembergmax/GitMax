package de.lembergmax.gitmax.domain.markdown;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Setzt eine Tabelle als Text fester Breite: Spalten ausgerichtet, lange Zellen umbrochen, Kopfzeile fett. */
final class MarkdownTables {

    /** Breiter wird keine Spalte; längere Zellen laufen in weiteren Zeilen weiter. */
    private static final int MAX_COLUMN_WIDTH = 32;
    private static final String COLUMN_GAP = " │ ";
    private static final String RULE_GAP = "─┼─";
    private static final String RULE = "─";

    /** Ausrichtung einer Spalte. */
    enum Alignment {
        LEFT,
        CENTER,
        RIGHT
    }

    /**
     * Eine Zelle.
     *
     * @param runs      Inhalt
     * @param alignment Ausrichtung der Spalte
     */
    record Cell(
            List<MarkdownRun> runs,
            Alignment alignment
    ) {
    }

    private MarkdownTables() {
    }

    /**
     * Die ganze Tabelle als eine Folge von Textstücken mit Zeilenumbrüchen.
     *
     * @param rows       Zeilen, jede mit ihren Zellen
     * @param headerRows Anzahl der Kopfzeilen am Anfang
     */
    static List<MarkdownRun> format(
            final List<List<Cell>> rows,
            final int headerRows
    ) {
        final int[] widths = widths(rows);
        final RunBuilder table = new RunBuilder();
        for (int row = 0; row < rows.size(); row += 1) {
            addRow(table, rows.get(row), widths, row < headerRows);
            if (row == headerRows - 1) {
                addRule(table, widths);
            }
        }
        final List<MarkdownRun> runs = table.build();
        return withoutLastNewline(runs);
    }

    private static int[] widths(
            final List<List<Cell>> rows
    ) {
        int columns = 0;
        for (final List<Cell> row : rows) {
            columns = Math.max(columns, row.size());
        }
        final int[] widths = new int[columns];
        for (int column = 0; column < columns; column += 1) {
            widths[column] = 1;
        }
        for (final List<Cell> row : rows) {
            for (int column = 0; column < row.size(); column += 1) {
                widths[column] = Math.min(MAX_COLUMN_WIDTH, Math.max(widths[column], longestLine(row.get(column).runs())));
            }
        }
        return widths;
    }

    private static int longestLine(
            final List<MarkdownRun> runs
    ) {
        int longest = 0;
        int current = 0;
        for (final MarkdownRun run : runs) {
            final String text = run.text();
            for (int index = 0; index < text.length(); index += Character.charCount(text.codePointAt(index))) {
                current = text.charAt(index) == '\n' ? 0 : current + 1;
                longest = Math.max(longest, current);
            }
        }
        return longest;
    }

    private static void addRow(
            final RunBuilder table,
            final List<Cell> cells,
            final int[] widths,
            final boolean header
    ) {
        final List<List<List<MarkdownRun>>> wrapped = new ArrayList<>(widths.length);
        int height = 1;
        for (int column = 0; column < widths.length; column += 1) {
            final List<List<MarkdownRun>> lines = column < cells.size() ? wrap(cells.get(column).runs(), widths[column]) : List.of();
            wrapped.add(lines);
            height = Math.max(height, lines.size());
        }
        for (int line = 0; line < height; line += 1) {
            for (int column = 0; column < widths.length; column += 1) {
                if (column > 0) {
                    add(table, COLUMN_GAP);
                }
                final List<MarkdownRun> content = line < wrapped.get(column).size() ? wrapped.get(column).get(line) : List.of();
                final Alignment alignment = column < cells.size() ? cells.get(column).alignment() : Alignment.LEFT;
                final int free = Math.max(0, widths[column] - length(content));
                final int before = alignment == Alignment.RIGHT ? free : alignment == Alignment.CENTER ? free / 2 : 0;
                add(table, " ".repeat(before));
                for (final MarkdownRun run : content) {
                    table.add(header ? bold(run) : run);
                }
                // Hinter der letzten Spalte braucht es keine Leerzeichen.
                if (column < widths.length - 1) {
                    add(table, " ".repeat(free - before));
                }
            }
            add(table, "\n");
        }
    }

    private static void addRule(
            final RunBuilder table,
            final int[] widths
    ) {
        final StringBuilder rule = new StringBuilder();
        for (int column = 0; column < widths.length; column += 1) {
            if (column > 0) {
                rule.append(RULE_GAP);
            }
            rule.append(RULE.repeat(widths[column]));
        }
        add(table, rule.append('\n').toString());
    }

    /** Die Zeilen einer Zelle: an ihren Umbrüchen, sonst zwischen Wörtern, sonst mitten im Wort. */
    private static List<List<MarkdownRun>> wrap(
            final List<MarkdownRun> runs,
            final int width
    ) {
        final StringBuilder joined = new StringBuilder();
        for (final MarkdownRun run : runs) {
            joined.append(run.text());
        }
        final String text = joined.toString();
        final int[] starts = MarkdownChunks.starts(runs);
        final List<List<MarkdownRun>> lines = new ArrayList<>();
        int from = 0;
        int first = 0;
        while (from <= text.length()) {
            int limit = from;
            for (int count = 0; count < width && limit < text.length() && text.charAt(limit) != '\n'; count += 1) {
                limit += Character.charCount(text.codePointAt(limit));
            }
            int end = limit;
            int next = limit;
            if (limit >= text.length()) {
                next = text.length() + 1;
            } else if (text.charAt(limit) == '\n' || text.charAt(limit) == ' ') {
                next = limit + 1;
            } else {
                int space = limit - 1;
                while (space > from && text.charAt(space) != ' ') {
                    space -= 1;
                }
                if (space > from) {
                    end = space;
                    next = space + 1;
                }
            }
            while (first < runs.size() && starts[first + 1] <= from) {
                first += 1;
            }
            lines.add(MarkdownChunks.slice(runs, starts, first, from, end));
            from = next;
        }
        return lines;
    }

    private static int length(
            final List<MarkdownRun> runs
    ) {
        int length = 0;
        for (final MarkdownRun run : runs) {
            length += run.text().codePointCount(0, run.text().length());
        }
        return length;
    }

    private static MarkdownRun bold(
            final MarkdownRun run
    ) {
        final Set<MarkdownRun.Style> styles = new HashSet<>(run.styles());
        styles.add(MarkdownRun.Style.BOLD);
        return new MarkdownRun(run.text(), styles, run.link());
    }

    private static void add(
            final RunBuilder table,
            final String text
    ) {
        table.add(text, Set.of(), Optional.empty());
    }

    private static List<MarkdownRun> withoutLastNewline(
            final List<MarkdownRun> runs
    ) {
        if (runs.isEmpty()) {
            return runs;
        }
        final MarkdownRun last = runs.get(runs.size() - 1);
        if (!last.text().endsWith("\n")) {
            return runs;
        }
        final List<MarkdownRun> trimmed = new ArrayList<>(runs.subList(0, runs.size() - 1));
        if (last.text().length() > 1) {
            trimmed.add(last.slice(0, last.text().length() - 1));
        }
        return trimmed;
    }
}
