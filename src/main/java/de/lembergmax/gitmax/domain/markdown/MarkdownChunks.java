package de.lembergmax.gitmax.domain.markdown;

import java.util.ArrayList;
import java.util.List;

/**
 * Zerteilt lange Abschnitte. Eine Zeile der Vorschau mit zehntausenden Zeichen oder Tausenden Spans ließe den Hauptthread beim
 * Zeichnen stehen; in kleinen Teilen zeichnet die Liste nur, was zu sehen ist.
 */
final class MarkdownChunks {

    /** Höchstzahl Zeichen eines Abschnitts mit Umbruch. */
    static final int TEXT_CHARS = 4_000;
    /** Höchstzahl Textstücke (und damit Auszeichnungen) eines Abschnitts. */
    static final int MAX_RUNS = 400;
    /** Höchstzahl Zeilen eines Abschnitts ohne Umbruch. */
    static final int BLOCK_LINES = 80;
    /** Höchstzahl Zeichen eines Abschnitts ohne Umbruch. */
    static final int BLOCK_CHARS = 6_000;
    /** Längere Zeilen ohne Umbruch (minifizierter Code) werden geteilt. */
    static final int LINE_CHARS = 2_000;

    private MarkdownChunks() {
    }

    /** Teile eines Textes mit Umbruch, getrennt möglichst zwischen Wörtern. */
    static List<List<MarkdownRun>> wrapped(
            final List<MarkdownRun> runs
    ) {
        final String text = join(runs);
        final int[] starts = starts(runs);
        final List<List<MarkdownRun>> chunks = new ArrayList<>();
        int from = 0;
        int first = 0;
        while (from < text.length()) {
            while (starts[first + 1] <= from) {
                first += 1;
            }
            int to = Math.min(text.length(), from + TEXT_CHARS);
            if (first + MAX_RUNS < runs.size()) {
                to = Math.min(to, starts[first + MAX_RUNS]);
            }
            if (to < text.length()) {
                to = breakBetweenWords(text, from, to);
            }
            int end = to;
            while (end > from && text.charAt(end - 1) == '\n') {
                end -= 1;
            }
            if (end > from) {
                chunks.add(slice(runs, starts, first, from, end));
            }
            from = to;
        }
        return chunks;
    }

    /** Teile eines Textes ohne Umbruch, getrennt nach ganzen Zeilen. */
    static List<List<MarkdownRun>> lines(
            final List<MarkdownRun> runs
    ) {
        final String text = join(runs);
        final int[] starts = starts(runs);
        final List<List<MarkdownRun>> chunks = new ArrayList<>();
        int from = 0;
        int first = 0;
        while (from < text.length()) {
            while (starts[first + 1] <= from) {
                first += 1;
            }
            int to = endOfLines(text, from);
            if (first + MAX_RUNS < runs.size() && starts[first + MAX_RUNS] < to) {
                final int newline = text.lastIndexOf('\n', starts[first + MAX_RUNS] - 1);
                to = newline >= from ? newline + 1 : starts[first + MAX_RUNS];
            }
            // Der Umbruch am Ende eines Teils steckt schon darin, dass der nächste Teil darunter steht.
            chunks.add(slice(runs, starts, first, from, text.charAt(to - 1) == '\n' ? to - 1 : to));
            from = to;
        }
        return chunks;
    }

    /** Anfang jedes Stücks im gesamten Text; der letzte Eintrag ist die Gesamtlänge. */
    static int[] starts(
            final List<MarkdownRun> runs
    ) {
        final int[] starts = new int[runs.size() + 1];
        for (int index = 0; index < runs.size(); index += 1) {
            starts[index + 1] = starts[index] + runs.get(index).text().length();
        }
        return starts;
    }

    /**
     * Die Stücke im Bereich {@code [from, to)} des gesamten Textes.
     *
     * @param first ein Stück, das nicht hinter {@code from} beginnt
     */
    static List<MarkdownRun> slice(
            final List<MarkdownRun> runs,
            final int[] starts,
            final int first,
            final int from,
            final int to
    ) {
        final List<MarkdownRun> part = new ArrayList<>();
        for (int index = first; index < runs.size() && starts[index] < to; index += 1) {
            final int begin = Math.max(from, starts[index]) - starts[index];
            final int end = Math.min(to, starts[index + 1]) - starts[index];
            if (end > begin) {
                part.add(runs.get(index).slice(begin, end));
            }
        }
        return part;
    }

    private static int endOfLines(
            final String text,
            final int from
    ) {
        int to = from;
        for (int lines = 0; lines < BLOCK_LINES && to < text.length() && to - from < BLOCK_CHARS; lines += 1) {
            final int newline = text.indexOf('\n', to);
            final int lineEnd = newline < 0 ? text.length() : newline + 1;
            if (lineEnd - to > LINE_CHARS) {
                return to == from ? withoutSplitPair(text, from + LINE_CHARS) : to;
            }
            to = lineEnd;
        }
        return to;
    }

    private static int breakBetweenWords(
            final String text,
            final int from,
            final int to
    ) {
        for (int index = to - 1; index >= from + (to - from) / 2; index -= 1) {
            if (text.charAt(index) == ' ' || text.charAt(index) == '\n') {
                return index + 1;
            }
        }
        return withoutSplitPair(text, to);
    }

    /** Trennt kein Zeichen aus zwei Code-Einheiten (etwa ein Emoji). */
    private static int withoutSplitPair(
            final String text,
            final int cut
    ) {
        return Character.isHighSurrogate(text.charAt(cut - 1)) ? cut - 1 : cut;
    }

    private static String join(
            final List<MarkdownRun> runs
    ) {
        final StringBuilder text = new StringBuilder();
        for (final MarkdownRun run : runs) {
            text.append(run.text());
        }
        return text.toString();
    }
}
