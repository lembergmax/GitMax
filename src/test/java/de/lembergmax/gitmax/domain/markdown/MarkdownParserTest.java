package de.lembergmax.gitmax.domain.markdown;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Prüft die Umsetzung von Markdown in die Abschnitte der Vorschau. */
public final class MarkdownParserTest {

    private static List<MarkdownBlock> parse(
            final String source
    ) {
        return MarkdownParser.parse(source, "docs/README.md", alt -> "[" + alt + "]").orElseThrow();
    }

    private static MarkdownBlock only(
            final String source
    ) {
        final List<MarkdownBlock> blocks = parse(source);
        assertEquals(blocks.toString(), 1, blocks.size());
        return blocks.get(0);
    }

    /** Der reine Text eines Abschnitts ohne Auszeichnung. */
    private static String text(
            final MarkdownBlock block
    ) {
        return block.runs().stream().map(MarkdownRun::text).collect(Collectors.joining());
    }

    private static List<String> texts(
            final List<MarkdownBlock> blocks
    ) {
        return blocks.stream().map(MarkdownParserTest::text).collect(Collectors.toList());
    }

    private static MarkdownRun run(
            final MarkdownBlock block,
            final String text
    ) {
        return block.runs().stream().filter(run -> run.text().equals(text)).findFirst()
                .orElseThrow(() -> new AssertionError("No run „" + text + "“ in " + block.runs()));
    }

    @Test
    public void headingsAndParagraphsKeepTheirLevel() {
        final List<MarkdownBlock> blocks = parse("# Titel\n\nErste Zeile\nzweite Zeile  \ndritte\n\n### Drei\n\nUnten\n---\n");

        assertEquals(List.of("Titel", "Erste Zeile zweite Zeile\ndritte", "Drei", "Unten"), texts(blocks));
        assertEquals(MarkdownBlock.Type.HEADING, blocks.get(0).type());
        assertEquals(1, blocks.get(0).level());
        assertEquals(MarkdownBlock.Type.PARAGRAPH, blocks.get(1).type());
        assertEquals(3, blocks.get(2).level());
        assertEquals(2, blocks.get(3).level());
    }

    @Test
    public void inlineStylesNestAndCombine() {
        final MarkdownBlock block = only("a **fett _und kursiv_** ~~weg~~ `x*y` z");

        assertEquals("a fett und kursiv weg x*y z", text(block));
        assertEquals(Set.of(MarkdownRun.Style.BOLD), run(block, "fett ").styles());
        assertEquals(Set.of(MarkdownRun.Style.BOLD, MarkdownRun.Style.ITALIC), run(block, "und kursiv").styles());
        assertEquals(Set.of(MarkdownRun.Style.STRIKETHROUGH), run(block, "weg").styles());
        assertEquals(Set.of(MarkdownRun.Style.CODE), run(block, "x*y").styles());
        assertEquals(Set.of(), run(block, " z").styles());
    }

    @Test
    public void codeBlocksKeepTheirLinesAndIndentation() {
        final List<MarkdownBlock> blocks = parse("```java\nif (a) {\n    <b>\n\n}\n```\n\n    eingerückt\n");

        assertEquals(MarkdownBlock.Type.CODE, blocks.get(0).type());
        assertEquals("if (a) {\n    <b>\n\n}", text(blocks.get(0)));
        assertEquals("eingerückt", text(blocks.get(1)));
        assertTrue(blocks.get(1).isPreformatted());
    }

    @Test
    public void listsCarryMarkersAndDepth() {
        final List<MarkdownBlock> blocks = parse("- eins\n- zwei\n  1. a\n  2. b\n\n     noch zu b\n\n3. drei\n4. vier\n");

        assertEquals(List.of("eins", "zwei", "a", "b", "noch zu b", "drei", "vier"), texts(blocks));
        assertEquals(MarkdownBlock.Marker.Kind.BULLET, blocks.get(0).placement().marker().orElseThrow().kind());
        assertEquals(1, blocks.get(0).placement().lists());
        assertEquals(new MarkdownBlock.Marker(MarkdownBlock.Marker.Kind.NUMBER, 2), blocks.get(3).placement().marker().orElseThrow());
        assertEquals(2, blocks.get(3).placement().lists());
        // Der zweite Absatz desselben Punkts hat kein eigenes Zeichen, bleibt aber eingerückt.
        assertEquals(Optional.empty(), blocks.get(4).placement().marker());
        assertEquals(2, blocks.get(4).placement().lists());
        assertEquals(3, blocks.get(5).placement().marker().orElseThrow().number());
    }

    @Test
    public void taskListsKnowWhatIsDone() {
        final List<MarkdownBlock> blocks = parse("- [ ] offen\n- [x] fertig\n- [X] auch\n- [link](x.md)\n");

        assertEquals(List.of("offen", "fertig", "auch", "link"), texts(blocks));
        assertEquals(MarkdownBlock.Marker.Kind.TASK_OPEN, blocks.get(0).placement().marker().orElseThrow().kind());
        assertEquals(MarkdownBlock.Marker.Kind.TASK_DONE, blocks.get(1).placement().marker().orElseThrow().kind());
        assertEquals(MarkdownBlock.Marker.Kind.TASK_DONE, blocks.get(2).placement().marker().orElseThrow().kind());
        assertEquals(MarkdownBlock.Marker.Kind.BULLET, blocks.get(3).placement().marker().orElseThrow().kind());
    }

    @Test
    public void anItemWithoutOwnTextKeepsItsMarker() {
        final List<MarkdownBlock> blocks = parse("- - innen\n-\n- > zitiert\n");

        assertEquals(List.of("", "innen", "", "zitiert"), texts(blocks));
        assertEquals(1, blocks.get(0).placement().lists());
        assertEquals(2, blocks.get(1).placement().lists());
        assertTrue(blocks.get(2).placement().marker().isPresent());
        assertEquals(1, blocks.get(3).placement().quotes());
        assertTrue(blocks.get(3).placement().marker().isPresent());
    }

    @Test
    public void quotesNestAndRulesStandAlone() {
        final List<MarkdownBlock> blocks = parse("> außen\n> > innen\n\n***\n");

        assertEquals(1, blocks.get(0).placement().quotes());
        assertEquals(2, blocks.get(1).placement().quotes());
        assertEquals(MarkdownBlock.Type.RULE, blocks.get(2).type());
        assertEquals(0, blocks.get(2).placement().quotes());
    }

    @Test
    public void tablesBecomeAlignedText() {
        final MarkdownBlock table = only("| Name | Zahl | Mitte |\n|:-----|-----:|:---:|\n| a | 1 | x |\n| `bc` \\| d | 12345 | yz |\n");

        assertEquals(MarkdownBlock.Type.TABLE, table.type());
        assertEquals("""
                Name   │  Zahl │ Mitte
                ───────┼───────┼──────
                a      │     1 │   x
                bc | d │ 12345 │  yz""", text(table));
        assertTrue(run(table, "Name").styles().contains(MarkdownRun.Style.BOLD));
        assertEquals(Set.of(MarkdownRun.Style.CODE), run(table, "bc").styles());
    }

    @Test
    public void longCellsAreWrappedInsideTheirColumn() {
        final String word = "wort ".repeat(12).strip();
        final MarkdownBlock table = only("| A | B |\n|---|---|\n| " + word + " | x<br>y |\n| " + "z".repeat(40) + " | |\n");

        final List<String> lines = text(table).lines().toList();
        assertEquals("wort wort wort wort wort wort    │ x", lines.get(2));
        assertEquals("wort wort wort wort wort wort    │ y", lines.get(3));
        assertEquals("z".repeat(32) + " │ ", lines.get(4));
        assertEquals("z".repeat(8) + " ".repeat(24) + " │ ", lines.get(5));
    }

    @Test
    public void imagesBecomePlaceholdersAndKeepOnlyTheOuterLink() {
        final MarkdownBlock block = only("![Logo](https://example.invalid/track.png) [![CI](b.svg)](https://ci.invalid) ![](c.png)");

        assertEquals("[Logo] [CI] []", text(block));
        assertEquals(Set.of(MarkdownRun.Style.IMAGE), run(block, "[Logo]").styles());
        assertEquals(Optional.empty(), run(block, "[Logo]").link());
        assertEquals(Optional.of(new MarkdownLink.Web("https://ci.invalid")), run(block, "[CI]").link());
        assertFalse(block.runs().toString().contains("track.png"));
    }

    @Test
    public void linksOnlyExistWhereTheyMayLead() {
        final MarkdownBlock block = only("[web](https://example.invalid) [datei](../src/A.java) [js](javascript:x) "
                + "[raus](../../x) <https://auto.invalid> [ref][r]\n\n[r]: api.md\n");

        assertEquals(Optional.of(new MarkdownLink.Web("https://example.invalid")), run(block, "web").link());
        assertEquals(Optional.of(new MarkdownLink.RepoFile("src/A.java")), run(block, "datei").link());
        assertEquals(Optional.of(new MarkdownLink.Web("https://auto.invalid")), run(block, "https://auto.invalid").link());
        assertEquals(Optional.of(new MarkdownLink.RepoFile("docs/api.md")), run(block, "ref").link());
        assertTrue(text(block).contains("js raus"));
        assertEquals(4, block.runs().stream().filter(run -> run.link().isPresent()).count());
    }

    @Test
    public void htmlIsShownAsTextAndCommentsAreDropped() {
        final List<MarkdownBlock> blocks = parse("<!-- geheim -->\n\n<div onclick=\"x()\">\n<script>alert(1)</script>\n</div>\n\n"
                + "H<sub>2</sub>O<!-- weg --><br/>neu\n");

        assertEquals(2, blocks.size());
        assertEquals(MarkdownBlock.Type.HTML, blocks.get(0).type());
        assertEquals("<div onclick=\"x()\">\n<script>alert(1)</script>\n</div>", text(blocks.get(0)));
        assertEquals("H<sub>2</sub>O\nneu", text(blocks.get(1)));
    }

    @Test
    public void onlyMarkdownNamesHaveAPreview() {
        assertTrue(MarkdownParser.isMarkdownFile("README.md"));
        assertTrue(MarkdownParser.isMarkdownFile("notes.MarkDown"));
        assertFalse(MarkdownParser.isMarkdownFile("readme.mdx"));
        assertFalse(MarkdownParser.isMarkdownFile("md"));
    }

    @Test
    public void tooLargeSourcesHaveNoPreview() {
        assertTrue(MarkdownParser.parse("a".repeat(MarkdownParser.MAX_CHARS), "a.md", alt -> alt).isPresent());
        assertTrue(MarkdownParser.parse("a".repeat(MarkdownParser.MAX_CHARS + 1), "a.md", alt -> alt).isEmpty());
    }

    @Test
    public void tablesThatWouldExplodeAreRefusedBeforeParsing() {
        // Jede kurze Zeile würde auf 500 Spalten aufgefüllt: Millionen Zellen aus wenigen Zeichen.
        final String header = "|a".repeat(500) + "|\n" + "|-".repeat(500) + "|\n";
        final String bomb = header + "x\n".repeat(20_000);

        for (final String source : List.of(bomb, bomb.replace("\n", "\r\n"), "> " + bomb.replace("\n", "\n> "))) {
            assertTrue(MarkdownParser.parse(source, "a.md", alt -> alt).isEmpty());
        }
        assertTrue("Eine gewöhnliche Tabelle geht", MarkdownParser.parse(header + "x\n".repeat(50), "a.md", alt -> alt).isPresent());
        assertTrue("Trennlinien sind keine Tabellen",
                MarkdownParser.parse("- - -\n\n---\n".repeat(2_000), "a.md", alt -> alt).isPresent());
    }

    @Test
    public void deepNestingNeitherCrashesNorLosesTheText() {
        for (final String source : List.of("> ".repeat(20_000) + "tief", "- ".repeat(20_000) + "tief",
                "*a **a ".repeat(5_000) + "tief" + " a** a*".repeat(5_000), "[".repeat(50_000) + "tief" + "]".repeat(50_000))) {
            assertTrue(texts(parse(source)).stream().anyMatch(text -> text.contains("tief")));
        }
    }

    @Test
    public void longParagraphsAreSplitBetweenWords() {
        final List<MarkdownBlock> blocks = parse("- " + "Wort ".repeat(3_000));

        assertTrue(blocks.size() >= 4);
        for (final MarkdownBlock block : blocks) {
            assertTrue(text(block).length() <= MarkdownChunks.TEXT_CHARS);
            assertTrue(text(block).startsWith("Wort"));
        }
        assertFalse(blocks.get(0).placement().continued());
        assertTrue(blocks.get(0).placement().marker().isPresent());
        assertTrue(blocks.get(1).placement().continued());
        assertEquals(Optional.empty(), blocks.get(1).placement().marker());
        assertEquals("Wort ".repeat(3_000).strip(), String.join("", texts(blocks)));
    }

    @Test
    public void manyStylesAreSpreadOverSeveralBlocks() {
        final List<MarkdownBlock> blocks = parse("**a** *b* ".repeat(1_000));

        assertTrue(blocks.size() > 1);
        assertTrue(blocks.stream().allMatch(block -> block.runs().size() <= MarkdownChunks.MAX_RUNS));
        assertEquals("a b ".repeat(1_000).strip().replace(" ", ""), String.join("", texts(blocks)).replace(" ", ""));
    }

    @Test
    public void longCodeIsSplitAfterWholeLines() {
        final String code = "zeile\n".repeat(200) + "x".repeat(5_000) + "\n\nende\n";

        final List<MarkdownBlock> blocks = parse("```\n" + code + "```\n");

        assertTrue(blocks.size() >= 6);
        assertTrue(blocks.stream().allMatch(block -> block.type() == MarkdownBlock.Type.CODE));
        assertTrue(blocks.stream().allMatch(block -> text(block).lines().count() <= MarkdownChunks.BLOCK_LINES));
        assertTrue(blocks.stream().allMatch(block -> text(block).lines().allMatch(line -> line.length() <= MarkdownChunks.LINE_CHARS)));
        assertEquals(code.replace("\n", ""), String.join("", texts(blocks)).replace("\n", ""));
    }

    @Test
    public void emojisAreNeverCutInHalf() {
        final List<MarkdownBlock> blocks = parse("😀".repeat(5_000) + "\n\n```\n" + "a" + "😀".repeat(3_000) + "\n```\n");

        for (final MarkdownBlock block : blocks) {
            assertFalse(Character.isHighSurrogate(text(block).charAt(text(block).length() - 1)));
            assertFalse(Character.isLowSurrogate(text(block).charAt(0)));
        }
    }

    @Test
    public void anEmptyDocumentHasNoBlocks() {
        assertEquals(List.of(), parse(""));
        assertEquals(List.of(), parse("\n\n<!-- nur ein Kommentar -->\n"));
    }
}
