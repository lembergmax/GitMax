package de.lembergmax.gitmax.domain.markdown;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.syntax.SyntaxHighlighter;

import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.parser.Parser;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Zerlegt Markdown (CommonMark mit Tabellen, Aufgabenlisten und Durchstreichen) in die Abschnitte der Vorschau. Das Dokument ist
 * fremder Inhalt: Bilder werden zu Platzhaltern, HTML bleibt Text, Links gibt es nur, wohin sie führen dürfen.
 */
public final class MarkdownParser {

    /** Darüber zeigt der Viewer nur den Quelltext; dieselbe Grenze wie bei der Syntaxfärbung. */
    public static final int MAX_CHARS = SyntaxHighlighter.MAX_CHARS;

    /**
     * Höchstzahl Zellen aller Tabellen zusammen. Der Parser füllt jede Zeile bis zur Spaltenzahl des Kopfes mit leeren Zellen
     * auf; ein breiter Kopf über Zehntausenden kurzen Zeilen ergäbe sonst aus 200 000 Zeichen Hunderte Millionen Objekte.
     */
    private static final int MAX_TABLE_CELLS = 50_000;

    /** Tiefer verschachtelt wird nicht gelesen; das begrenzt auch die Rekursion beim Ablaufen des Baums. */
    private static final int MAX_NESTING = 32;

    private static final Parser COMMONMARK = Parser.builder()
            .extensions(List.of(TablesExtension.create(), StrikethroughExtension.create(), TaskListItemsExtension.create()))
            .maxOpenBlockParsers(MAX_NESTING)
            .maxInlineNesting(MAX_NESTING)
            .build();

    private MarkdownParser() {
    }

    /** {@code true} für Dateien, die eine Vorschau haben: {@code .md} und {@code .markdown}. */
    public static boolean isMarkdownFile(
            @NonNull final String fileName
    ) {
        final String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith(".md") || lower.endsWith(".markdown");
    }

    /**
     * Die Abschnitte eines Dokuments.
     *
     * @param source       Quelltext
     * @param documentPath Pfad des Dokuments im Repo, für relative Links
     * @param imageLabel   der Platzhalter eines Bildes zu seinem Alt-Text, der leer sein kann
     * @return leer, wenn das Dokument oder seine Tabellen zu groß für eine Vorschau sind
     */
    @NonNull
    public static Optional<List<MarkdownBlock>> parse(
            @NonNull final String source,
            @NonNull final String documentPath,
            @NonNull final UnaryOperator<String> imageLabel
    ) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(documentPath, "documentPath");
        Objects.requireNonNull(imageLabel, "imageLabel");
        if (source.length() > MAX_CHARS || tableCells(source) > MAX_TABLE_CELLS) {
            return Optional.empty();
        }
        final MarkdownWalker walker = new MarkdownWalker(documentPath, imageLabel);
        return Optional.of(walker.walk(COMMONMARK.parse(source)));
    }

    /** Obergrenze der Zellen, ohne zu parsen: je Trennzeile ihre Spalten mal die Zeilen bis zur nächsten Leerzeile. */
    private static long tableCells(
            final String source
    ) {
        long cells = 0;
        int columns = 0;
        int from = 0;
        while (from < source.length()) {
            int to = from;
            while (to < source.length() && source.charAt(to) != '\n' && source.charAt(to) != '\r') {
                to += 1;
            }
            if (isBlank(source, from, to)) {
                columns = 0;
            } else {
                columns = Math.max(columns, delimiterColumns(source, from, to));
                cells += columns;
            }
            from = source.startsWith("\r\n", to) ? to + 2 : to + 1;
        }
        return cells;
    }

    /** Leer ist auch eine Zeile, die nur die Zeichen eines Zitats trägt. */
    private static boolean isBlank(
            final String source,
            final int from,
            final int to
    ) {
        for (int index = from; index < to; index += 1) {
            final char current = source.charAt(index);
            if (current != '>' && !Character.isWhitespace(current)) {
                return false;
            }
        }
        return true;
    }

    /** Die Spaltenzahl, wenn die Zeile die Trennzeile einer Tabelle sein kann ({@code |---|:--:|}), sonst 0. */
    private static int delimiterColumns(
            final String source,
            final int from,
            final int to
    ) {
        int columns = 0;
        boolean dash = false;
        boolean pipe = false;
        for (int index = from; index < to; index += 1) {
            final char current = source.charAt(index);
            if (current == '|') {
                columns += dash ? 1 : 0;
                dash = false;
                pipe = true;
            } else if (current == '-') {
                dash = true;
            } else if (current != ':' && current != '>' && !Character.isWhitespace(current)) {
                return 0;
            }
        }
        // Ohne „|“ ist es eine Trennlinie oder höchstens eine Tabelle mit einer Spalte, die nichts aufbläht.
        return pipe ? columns + (dash ? 1 : 0) : 0;
    }
}
