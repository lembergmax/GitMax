package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.DiffLine;
import de.lembergmax.gitmax.domain.model.LineEnding;
import de.lembergmax.gitmax.domain.model.PatchHunk;
import de.lembergmax.gitmax.domain.model.PatchLine;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/** Zusammensetzen und Anzeigen zweier Fassungen mit vorgegebenen Unterschieden. */
public final class LinePatchTest {

    private static final LinePatch.Change SECOND_LINE = new LinePatch.Change(1, 2, 1, 2);

    @Test
    public void noChosenLineGivesTheOldAndAllChosenTheNewVersion() {
        final LinePatch patch = patch("a\nb\nc\n", "a\nB\nc\n", SECOND_LINE);

        assertEquals(2, patch.changeCount());
        assertApplied(patch, Set.of(), "a\nb\nc\n");
        assertApplied(patch, Set.of(0, 1), "a\nB\nc\n");
        assertApplied(patch, Set.of(0), "a\nc\n");
        assertApplied(patch, Set.of(1), "a\nb\nB\nc\n");
    }

    @Test
    public void theRemainingAdditionsFollowTheLastReplacedLine() {
        final LinePatch patch = patch("a\nb\nc\n", "X\nY\nZ\n", new LinePatch.Change(0, 3, 0, 3));

        // Nummern: a=0, b=1, c=2, X=3, Y=4, Z=5
        assertApplied(patch, Set.of(0, 3, 4, 5), "X\nY\nZ\nb\nc\n");
        assertApplied(patch, Set.of(0, 2, 3, 4, 5), "X\nb\nY\nZ\n");
        assertApplied(patch, Set.of(0, 1, 2, 3), "X\n");
        assertApplied(patch, Set.of(0, 1, 4), "Y\nc\n");
    }

    @Test
    public void unknownNumbersAreRefused() {
        final LinePatch patch = patch("a\n", "b\n", new LinePatch.Change(0, 1, 0, 1));

        assertThrows(IllegalArgumentException.class, () -> patch.apply(Set.of(2)));
        assertThrows(IllegalArgumentException.class, () -> patch.apply(Set.of(-1)));
    }

    @Test
    public void aMissingNewlineIsAddedWithTheUsualEnding() {
        final LinePatch crlf = patch("a\r\nb", "a\r\nb\r\nc\r\n", new LinePatch.Change(1, 2, 1, 3));
        assertApplied(crlf, Set.of(2), "a\r\nb\r\nc\r\n");

        // Keine neue Zeile hat ein Ende: Es gilt das der alten Fassung.
        final LinePatch fromOld = patch("x\r\ny", "z", new LinePatch.Change(0, 2, 0, 1));
        assertApplied(fromOld, Set.of(2), "x\r\ny\r\nz");

        final LinePatch plain = patch("a", "b", new LinePatch.Change(0, 1, 0, 1));
        assertApplied(plain, Set.of(1), "a\nb");
    }

    @Test
    public void hunksShowNumbersTextAndEndings() {
        final LinePatch patch = patch("﻿a\r\nb\n", "﻿a\r\nB", SECOND_LINE);

        final List<PatchHunk> hunks = patch.hunks(3);

        assertEquals(1, hunks.size());
        assertEquals("@@ -1,2 +1,2 @@", hunks.get(0).header());
        assertEquals(List.of(
                        new PatchLine(new DiffLine(DiffLine.Type.CONTEXT, 1, 1, "a"), PatchLine.UNCHANGED, LineEnding.CRLF, true),
                        new PatchLine(new DiffLine(DiffLine.Type.REMOVED, 2, 0, "b"), 0, LineEnding.LF, false),
                        new PatchLine(new DiffLine(DiffLine.Type.ADDED, 0, 2, "B"), 1, LineEnding.NONE, false)),
                hunks.get(0).lines());
        assertEquals(Set.of(0, 1), hunks.get(0).changes());
        assertFalse(hunks.get(0).lines().get(0).isSelectable());
        assertTrue(hunks.get(0).lines().get(1).isSelectable());
    }

    @Test
    public void farApartChangesGetTheirOwnHunkAndCloseOnesShareIt() {
        final String older = "1\n2\n3\n4\n5\n6\n7\n8\n9\n10\n11\n12\n";
        final LinePatch apart = patch(older, "x\n2\n3\n4\n5\n6\n7\n8\n9\n10\n11\ny\n",
                new LinePatch.Change(0, 1, 0, 1), new LinePatch.Change(11, 12, 11, 12));
        final LinePatch close = patch(older, "1\nx\n3\n4\n5\n6\n7\ny\n9\n10\n11\n12\n",
                new LinePatch.Change(1, 2, 1, 2), new LinePatch.Change(7, 8, 7, 8));

        assertEquals(List.of("@@ -1,4 +1,4 @@", "@@ -9,4 +9,4 @@"),
                apart.hunks(3).stream().map(PatchHunk::header).toList());
        assertEquals(List.of("@@ -1,11 +1,11 @@"), close.hunks(3).stream().map(PatchHunk::header).toList());
        assertEquals(Set.of(2, 3), apart.hunks(3).get(1).changes());
    }

    @Test
    public void headersFollowGitForEmptyAndSingleLineRanges() {
        assertEquals("@@ -0,0 +1 @@", patch("", "a\n", new LinePatch.Change(0, 0, 0, 1)).hunks(3).get(0).header());
        assertEquals("@@ -1 +0,0 @@", patch("a\n", "", new LinePatch.Change(0, 1, 0, 0)).hunks(3).get(0).header());
    }

    @Test
    public void withoutChangesThereAreNoHunks() {
        assertTrue(patch("a\n", "a\n").hunks(3).isEmpty());
        assertApplied(patch("a\nb", "a\nb"), Set.of(), "a\nb");
    }

    private static LinePatch patch(
            final String older,
            final String newer,
            final LinePatch.Change... changes
    ) {
        return new LinePatch(bytes(older), bytes(newer), List.of(changes));
    }

    private static void assertApplied(
            final LinePatch patch,
            final Set<Integer> chosen,
            final String expected
    ) {
        assertArrayEquals(expected, bytes(expected), patch.apply(chosen));
    }

    private static byte[] bytes(
            final String text
    ) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
