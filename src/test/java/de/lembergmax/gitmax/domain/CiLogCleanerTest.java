package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.CiLog;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** Prüft, dass aus einem fremden Protokoll reiner, begrenzter Text wird. */
public final class CiLogCleanerTest {

    @Test
    public void colorsCursorMovesAndTitlesAreRemoved() {
        final CiLog log = clean("\u001B[31;1mrot\u001B[0m \u001B[2Kweg\n"
                + "\u001B]0;Fenstertitel\u0007Text\u001B]8;;https://example.invalid\u001B\\Link\u001B]8;;\u001B\\\n"
                + "\u001B(Bplain \u001B=ende \u001BPq#0\u001B\\nach\n"
                + "\u009B32mC1\u009D2;x\u0007Ende\n");

        assertEquals(List.of("rot weg", "TextLink", "plain ende nach", "C1Ende"), texts(log));
        assertFalse(log.truncated());
    }

    @Test
    public void controlCharactersAndDirectionOverridesAreRemovedButTabsStay() {
        final CiLog log = clean("a\u0000b\u0008c\u001Bd\u007Fe\u0085f\tg‮h⁦i⁩\n");

        assertEquals(List.of("abcef\tghi"), texts(log));
    }

    @Test
    public void aCarriageReturnOverwritesTheLineLikeATerminal() {
        final CiLog log = clean("10 %\r50 %\r100 %\r\nfertig\r\n\r\n");

        assertEquals(List.of("100 %", "fertig", ""), texts(log));
    }

    @Test
    public void theSectionMarksOfGitlabDisappear() {
        final CiLog log = clean("\u001B[0Ksection_start:1560896352:restore_cache[collapsed=true]\r\u001B[0K\u001B[32;1mRestoring\u001B[0;m\n"
                + "\u001B[0Ksection_end:1560896353:restore_cache\r\u001B[0K\n"
                + "section_start:1:x steht so im Text\n");

        assertEquals(List.of("Restoring", "", "section_start:1:x steht so im Text"), texts(log));
    }

    @Test
    public void aByteOrderMarkAndTheLastLineBreakAreNotShown() {
        assertEquals(List.of("eins", "zwei"), texts(clean("﻿eins\nzwei\n")));
        assertEquals(List.of("eins", "zwei"), texts(clean("eins\nzwei")));
        assertEquals(List.of(), texts(clean("")));
    }

    @Test
    public void aCutLogDropsItsFirstHalfLine() {
        final CiLog log = CiLogCleaner.clean(bytes("lbe Zeile\nganz\nauch ganz\n"), true);

        assertEquals(List.of("ganz", "auch ganz"), texts(log));
        assertTrue(log.truncated());
    }

    @Test
    public void aCutLogWithoutALineBreakKeepsWhatThereIs() {
        assertEquals(List.of("Rest einer riesigen Zeile"),
                texts(CiLogCleaner.clean(bytes("Rest einer riesigen Zeile"), true)));
        assertEquals(List.of("Rest"), texts(CiLogCleaner.clean(bytes("Rest\n"), true)));
    }

    @Test
    public void onlyTheLastLinesRemain() {
        final StringBuilder text = new StringBuilder();
        for (int line = 1; line <= CiLogCleaner.MAX_LINES + 2; line += 1) {
            text.append("Zeile ").append(line).append('\n');
        }

        final CiLog log = clean(text.toString());

        assertEquals(CiLogCleaner.MAX_LINES, log.rows().size());
        assertEquals("Zeile 3", log.rows().get(0).text());
        assertEquals("Zeile " + (CiLogCleaner.MAX_LINES + 2), log.rows().get(log.rows().size() - 1).text());
        assertTrue(log.truncated());
    }

    @Test
    public void exactlyTheLimitIsNotCalledTruncated() {
        assertFalse(clean("x\n".repeat(CiLogCleaner.MAX_LINES)).truncated());
    }

    @Test
    public void aLongLineIsSpreadOverRowsAndCopiedAsOne() {
        final String emoji = "😀";
        final String line = "a".repeat(CiLogCleaner.MAX_ROW - 1) + emoji + "b".repeat(CiLogCleaner.MAX_ROW);

        final CiLog log = clean("vor\n" + line + "\nnach\n");

        assertEquals(5, log.rows().size());
        assertEquals("a".repeat(CiLogCleaner.MAX_ROW - 1), log.rows().get(1).text());
        assertTrue(log.rows().get(2).text().startsWith(emoji));
        assertFalse(log.rows().get(1).continued());
        assertTrue(log.rows().get(2).continued());
        assertTrue(log.rows().get(3).continued());
        assertEquals("vor\n" + line + "\nnach", log.text(0, 4));
        assertEquals("vor\n" + line + "\nnach", log.text(-3, 99));
    }

    @Test
    public void copyingARangeKeepsEmptyLines() {
        final CiLog log = clean("\nzwei\n\nvier\n");

        assertEquals("\nzwei\n\nvier", log.text(0, 3));
        assertEquals("zwei\n", log.text(1, 2));
    }

    private static CiLog clean(
            final String text
    ) {
        return CiLogCleaner.clean(bytes(text), false);
    }

    private static byte[] bytes(
            final String text
    ) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static List<String> texts(
            final CiLog log
    ) {
        return log.rows().stream().map(CiLog.Row::text).toList();
    }
}
