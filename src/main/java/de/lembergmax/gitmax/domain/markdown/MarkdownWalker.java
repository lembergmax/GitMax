package de.lembergmax.gitmax.domain.markdown;

import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableHead;
import org.commonmark.ext.task.list.items.TaskListItemMarker;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.Emphasis;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.Text;
import org.commonmark.node.ThematicBreak;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Läuft den Baum eines Dokuments ab und sammelt die Abschnitte ein. Ein Objekt je Dokument; die Tiefe des Baums begrenzt der
 * Parser.
 */
final class MarkdownWalker {

    private static final Pattern BREAK_TAG = Pattern.compile("(?i)<br\\s*/?>");
    private static final String COMMENT_START = "<!--";
    private static final String COMMENT_END = "-->";

    private final String documentPath;
    private final UnaryOperator<String> imageLabel;
    private final List<MarkdownBlock> blocks = new ArrayList<>();
    /** Zeichen eines Listenpunkts, das auf seinen ersten Abschnitt wartet. */
    private Optional<MarkdownBlock.Marker> marker = Optional.empty();

    MarkdownWalker(
            final String documentPath,
            final UnaryOperator<String> imageLabel
    ) {
        this.documentPath = documentPath;
        this.imageLabel = imageLabel;
    }

    List<MarkdownBlock> walk(
            final Node document
    ) {
        children(document, 0, 0);
        return List.copyOf(blocks);
    }

    private void children(
            final Node parent,
            final int quotes,
            final int lists
    ) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNext()) {
            block(node, quotes, lists);
        }
    }

    private void block(
            final Node node,
            final int quotes,
            final int lists
    ) {
        if (node instanceof final Heading heading) {
            emit(MarkdownBlock.Type.HEADING, heading.getLevel(), quotes, lists, MarkdownChunks.wrapped(inline(node)));
        } else if (node instanceof Paragraph) {
            emit(MarkdownBlock.Type.PARAGRAPH, 0, quotes, lists, MarkdownChunks.wrapped(inline(node)));
        } else if (node instanceof BlockQuote) {
            children(node, quotes + 1, lists);
        } else if (node instanceof BulletList || node instanceof OrderedList) {
            list(node, quotes, lists + 1);
        } else if (node instanceof final FencedCodeBlock fenced) {
            code(fenced.getLiteral(), quotes, lists);
        } else if (node instanceof final IndentedCodeBlock indented) {
            code(indented.getLiteral(), quotes, lists);
        } else if (node instanceof ThematicBreak) {
            emit(MarkdownBlock.Type.RULE, 0, quotes, lists, List.of(List.of()));
        } else if (node instanceof final HtmlBlock html) {
            html(html.getLiteral(), quotes, lists);
        } else if (node instanceof TableBlock) {
            table(node, quotes, lists);
        } else {
            children(node, quotes, lists);
        }
    }

    private void list(
            final Node list,
            final int quotes,
            final int depth
    ) {
        // Ein Listenpunkt, der selbst nur eine Liste enthält, behält sein Zeichen in einer eigenen Zeile.
        flushMarker(quotes, depth - 1);
        int number = list instanceof final OrderedList ordered && ordered.getMarkerStartNumber() != null
                ? ordered.getMarkerStartNumber() : 1;
        for (Node item = list.getFirstChild(); item != null; item = item.getNext()) {
            if (!(item instanceof ListItem)) {
                continue;
            }
            if (item.getFirstChild() instanceof final TaskListItemMarker task) {
                marker = Optional.of(new MarkdownBlock.Marker(
                        task.isChecked() ? MarkdownBlock.Marker.Kind.TASK_DONE : MarkdownBlock.Marker.Kind.TASK_OPEN, 0));
            } else if (list instanceof OrderedList) {
                marker = Optional.of(new MarkdownBlock.Marker(MarkdownBlock.Marker.Kind.NUMBER, number));
            } else {
                marker = Optional.of(new MarkdownBlock.Marker(MarkdownBlock.Marker.Kind.BULLET, 0));
            }
            number += 1;
            children(item, quotes, depth);
            flushMarker(quotes, depth);
        }
    }

    private void flushMarker(
            final int quotes,
            final int lists
    ) {
        if (marker.isPresent()) {
            emit(MarkdownBlock.Type.PARAGRAPH, 0, quotes, lists, List.of(List.of()));
        }
    }

    private void code(
            final String literal,
            final int quotes,
            final int lists
    ) {
        final String code = literal.endsWith("\n") ? literal.substring(0, literal.length() - 1) : literal;
        final List<List<MarkdownRun>> chunks = MarkdownChunks.lines(List.of(MarkdownRun.plain(code)));
        emit(MarkdownBlock.Type.CODE, 0, quotes, lists, chunks.isEmpty() ? List.of(List.of()) : chunks);
    }

    private void html(
            final String literal,
            final int quotes,
            final int lists
    ) {
        final String visible = withoutComments(literal).strip();
        if (!visible.isEmpty()) {
            emit(MarkdownBlock.Type.HTML, 0, quotes, lists, MarkdownChunks.lines(List.of(MarkdownRun.plain(visible))));
        }
    }

    /** Kommentare sind kein Inhalt. Von Hand gesucht: Ein Muster bräuchte für viele offene Kommentare quadratisch lange. */
    private static String withoutComments(
            final String html
    ) {
        final StringBuilder visible = new StringBuilder(html.length());
        int from = 0;
        int start = html.indexOf(COMMENT_START);
        while (start >= 0) {
            final int end = html.indexOf(COMMENT_END, start + COMMENT_START.length());
            if (end < 0) {
                break;
            }
            visible.append(html, from, start);
            from = end + COMMENT_END.length();
            start = html.indexOf(COMMENT_START, from);
        }
        return visible.append(html.substring(from)).toString();
    }

    private void table(
            final Node table,
            final int quotes,
            final int lists
    ) {
        final List<List<MarkdownTables.Cell>> rows = new ArrayList<>();
        int headerRows = 0;
        for (Node section = table.getFirstChild(); section != null; section = section.getNext()) {
            for (Node row = section.getFirstChild(); row != null; row = row.getNext()) {
                final List<MarkdownTables.Cell> cells = new ArrayList<>();
                for (Node cell = row.getFirstChild(); cell != null; cell = cell.getNext()) {
                    cells.add(new MarkdownTables.Cell(inline(cell), alignment(cell)));
                }
                rows.add(cells);
                if (section instanceof TableHead) {
                    headerRows += 1;
                }
            }
        }
        emit(MarkdownBlock.Type.TABLE, 0, quotes, lists, MarkdownChunks.lines(MarkdownTables.format(rows, headerRows)));
    }

    private static MarkdownTables.Alignment alignment(
            final Node cell
    ) {
        final TableCell.Alignment alignment = cell instanceof final TableCell tableCell ? tableCell.getAlignment() : null;
        if (alignment == TableCell.Alignment.CENTER) {
            return MarkdownTables.Alignment.CENTER;
        }
        return alignment == TableCell.Alignment.RIGHT ? MarkdownTables.Alignment.RIGHT : MarkdownTables.Alignment.LEFT;
    }

    /** Hängt die Teile eines Abschnitts an; nur der erste bekommt das Zeichen des Listenpunkts und den Abstand nach oben. */
    private void emit(
            final MarkdownBlock.Type type,
            final int level,
            final int quotes,
            final int lists,
            final List<List<MarkdownRun>> chunks
    ) {
        boolean continued = false;
        for (final List<MarkdownRun> chunk : chunks) {
            final Optional<MarkdownBlock.Marker> own = continued ? Optional.empty() : marker;
            blocks.add(new MarkdownBlock(type, level, new MarkdownBlock.Placement(quotes, lists, own, continued), chunk));
            marker = Optional.empty();
            continued = true;
        }
    }

    private List<MarkdownRun> inline(
            final Node parent
    ) {
        final RunBuilder runs = new RunBuilder();
        inline(parent, Set.of(), Optional.empty(), runs);
        return runs.build();
    }

    private void inline(
            final Node parent,
            final Set<MarkdownRun.Style> styles,
            final Optional<MarkdownLink> link,
            final RunBuilder runs
    ) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNext()) {
            if (node instanceof final Text text) {
                runs.add(text.getLiteral(), styles, link);
            } else if (node instanceof final Code code) {
                runs.add(code.getLiteral(), with(styles, MarkdownRun.Style.CODE), link);
            } else if (node instanceof Emphasis) {
                inline(node, with(styles, MarkdownRun.Style.ITALIC), link, runs);
            } else if (node instanceof StrongEmphasis) {
                inline(node, with(styles, MarkdownRun.Style.BOLD), link, runs);
            } else if (node instanceof Strikethrough) {
                inline(node, with(styles, MarkdownRun.Style.STRIKETHROUGH), link, runs);
            } else if (node instanceof final Link anchor) {
                final Optional<MarkdownLink> target = MarkdownLinks.resolve(anchor.getDestination(), documentPath);
                inline(node, styles, target.isPresent() ? target : link, runs);
            } else if (node instanceof Image) {
                // Nur der Alt-Text; die Adresse des Bildes wird nirgends gebraucht.
                final String label = imageLabel.apply(plainText(node));
                runs.add(new MarkdownRun(label, with(styles, MarkdownRun.Style.IMAGE), link));
            } else if (node instanceof SoftLineBreak) {
                runs.add(" ", styles, link);
            } else if (node instanceof HardLineBreak) {
                runs.add("\n", styles, link);
            } else if (node instanceof final HtmlInline html) {
                htmlInline(html.getLiteral(), styles, link, runs);
            } else {
                inline(node, styles, link, runs);
            }
        }
    }

    private static void htmlInline(
            final String literal,
            final Set<MarkdownRun.Style> styles,
            final Optional<MarkdownLink> link,
            final RunBuilder runs
    ) {
        if (BREAK_TAG.matcher(literal).matches()) {
            runs.add("\n", styles, link);
        } else if (!literal.startsWith(COMMENT_START)) {
            runs.add(literal, styles, link);
        }
    }

    private String plainText(
            final Node parent
    ) {
        final StringBuilder text = new StringBuilder();
        for (final MarkdownRun run : inline(parent)) {
            text.append(run.text());
        }
        return text.toString();
    }

    private static Set<MarkdownRun.Style> with(
            final Set<MarkdownRun.Style> styles,
            final MarkdownRun.Style added
    ) {
        final EnumSet<MarkdownRun.Style> combined = EnumSet.of(added);
        combined.addAll(styles);
        return combined;
    }
}
