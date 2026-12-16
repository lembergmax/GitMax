package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.SearchHit;

import org.junit.Test;

import java.util.List;

/** Prüft die Zeilensuche: Zeilennummern, Schreibweise, wörtliche Suche und den Ausschnitt der Zeile. */
public final class LineSearchTest {

    private static final int NO_LIMIT = 100;

    @Test
    public void everyMatchingLineAppearsOnceWithItsNumber() {
        final List<SearchHit> hits = find("Baum", "Ast\nBaum und Baum\n\nWald\nein Baum", false);

        assertEquals(List.of(2, 5), hits.stream().map(SearchHit::line).toList());
        assertEquals("Baum und Baum", hits.get(0).excerpt());
        assertMatch("Baum", hits.get(0));
        assertMatch("Baum", hits.get(1));
        assertEquals("datei.txt", hits.get(1).path());
    }

    @Test
    public void caseIsIgnoredUnlessAskedFor() {
        final String text = "apfel\nApfel\nÄPFEL und äpfel";

        assertEquals(2, find("APFEL", text, false).size());
        assertEquals(List.of(2), find("Apfel", text, true).stream().map(SearchHit::line).toList());
        assertEquals(1, find("äpfel", text, false).size());
    }

    @Test
    public void theSearchTextIsTakenLiterally() {
        final String text = "a.b(\naxb(\nx\\Ey";

        assertEquals(List.of(1), find("a.b(", text, false).stream().map(SearchHit::line).toList());
        assertEquals(List.of(3), find("\\E", text, false).stream().map(SearchHit::line).toList());
    }

    @Test
    public void charactersThatGrowInLowerCaseDoNotShiftTheMatch() {
        final List<SearchHit> hits = find("ziel", "İİİİ Ziel", false);

        assertEquals("İİİİ Ziel", hits.get(0).excerpt());
        assertMatch("Ziel", hits.get(0));
    }

    @Test
    public void indentationAndCarriageReturnsStayOutOfTheExcerpt() {
        final List<SearchHit> hits = find("wert", "eins\r\n\t    wert = 1\r\n", false);

        assertEquals("wert = 1", hits.get(0).excerpt());
        assertEquals(2, hits.get(0).line());
        assertEquals(0, hits.get(0).matchStart());
    }

    @Test
    public void searchedIndentationStays() {
        final List<SearchHit> hits = find("  x", "    x = 1", false);

        assertEquals("  x = 1", hits.get(0).excerpt());
        assertEquals(0, hits.get(0).matchStart());
        assertEquals(3, hits.get(0).matchEnd());
    }

    @Test
    public void aLongLineIsCutToAWindowAroundTheMatch() {
        final String line = "a".repeat(500) + "NADEL" + "b".repeat(500);

        final SearchHit hit = find("NADEL", line, false).get(0);

        assertEquals(LineSearch.MAX_EXCERPT + 2, hit.excerpt().length());
        assertTrue(hit.excerpt().startsWith("…"));
        assertTrue(hit.excerpt().endsWith("…"));
        assertMatch("NADEL", hit);
    }

    @Test
    public void aMatchAtTheEndOfALongLineKeepsAFullWindow() {
        final String line = "a".repeat(500) + "NADEL";

        final SearchHit hit = find("NADEL", line, false).get(0);

        assertEquals(LineSearch.MAX_EXCERPT + 1, hit.excerpt().length());
        assertTrue(hit.excerpt().startsWith("…"));
        assertTrue(hit.excerpt().endsWith("NADEL"));
        assertMatch("NADEL", hit);
    }

    @Test
    public void aMatchAtTheStartOfALongLineHasNoLeadingDots() {
        final SearchHit hit = find("NADEL", "NADEL" + "b".repeat(500), false).get(0);

        assertTrue(hit.excerpt().startsWith("NADEL"));
        assertTrue(hit.excerpt().endsWith("…"));
        assertEquals(0, hit.matchStart());
    }

    @Test
    public void aMatchLongerThanTheWindowIsMarkedUpToItsEnd() {
        final String needle = "x".repeat(LineSearch.MAX_EXCERPT + 40);

        final SearchHit hit = find(needle, needle, false).get(0);

        assertEquals(0, hit.matchStart());
        assertEquals(LineSearch.MAX_EXCERPT, hit.matchEnd());
    }

    @Test
    public void theWindowNeverSplitsAnEmoji() {
        final String emoji = "😀";
        // Bei ungeradem Vorlauf läge die Grenze des Fensters mitten in einem Zeichen.
        final String line = emoji.repeat(100) + "a" + "NADEL" + emoji.repeat(100);

        final SearchHit hit = find("NADEL", line, false).get(0);
        final String inner = hit.excerpt().substring(1, hit.excerpt().length() - 1);

        assertTrue(Character.isHighSurrogate(inner.charAt(0)));
        assertTrue(Character.isLowSurrogate(inner.charAt(inner.length() - 1)));
        assertMatch("NADEL", hit);
    }

    @Test
    public void theLimitStopsTheSearch() {
        final List<SearchHit> hits = new LineSearch("x", false).find("datei.txt", "x\n".repeat(10), 3);

        assertEquals(List.of(1, 2, 3), hits.stream().map(SearchHit::line).toList());
    }

    @Test
    public void textWithoutAMatchGivesNothing() {
        assertTrue(find("fehlt", "", false).isEmpty());
        assertTrue(find("fehlt", "eins\nzwei\n", false).isEmpty());
    }

    @Test
    public void anEmptySearchTextIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new LineSearch("", false));
    }

    private static List<SearchHit> find(
            final String needle,
            final String text,
            final boolean caseSensitive
    ) {
        return new LineSearch(needle, caseSensitive).find("datei.txt", text, NO_LIMIT);
    }

    private static void assertMatch(
            final String expected,
            final SearchHit hit
    ) {
        assertEquals(expected, hit.excerpt().substring(hit.matchStart(), hit.matchEnd()));
    }
}
