package de.lembergmax.gitmax.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Prüft, dass aus den Antwortformen beider Anbieter eine lesbare, kurze Zeile ohne Token wird. */
public final class ForgeRefusalsTest {

    @Test
    public void theTextsOfEveryShapeAreCollected() {
        assertEquals("Validation Failed already exists head invalid", ForgeRefusals.detail(
                "{\"message\":\"Validation Failed\",\"errors\":[{\"message\":\"already exists\"},"
                        + "{\"field\":\"head\",\"code\":\"invalid\"}]}", "geheim"));
        assertEquals("first second", ForgeRefusals.detail("{\"message\":[\"first\",\"second\"]}", "geheim"));
        assertEquals("taken", ForgeRefusals.detail("{\"message\":{\"name\":[\"taken\"]}}", "geheim"));
        assertEquals("insufficient_scope needs api", ForgeRefusals.detail(
                "{\"error\":\"insufficient_scope\",\"error_description\":\"needs api\"}", "geheim"));
    }

    @Test
    public void anythingElseGivesAnEmptyLine() {
        assertEquals("", ForgeRefusals.detail("", "geheim"));
        assertEquals("", ForgeRefusals.detail("<html>Bad gateway</html>", "geheim"));
        assertEquals("", ForgeRefusals.detail("[\"liste\"]", "geheim"));
        assertEquals("", ForgeRefusals.detail("{}", "geheim"));
        assertEquals("", ForgeRefusals.detail("{\"message\":5}", "geheim"));
    }

    @Test
    public void theTokenIsRemovedAndLongTextsAreCut() {
        assertEquals("a *** b", ForgeRefusals.detail("{\"message\":\"a geheim b\"}", "geheim"));
        assertEquals("a b", ForgeRefusals.detail("{\"message\":\"a\\n\\n  b\"}", "geheim"));
        final String line = ForgeRefusals.detail("{\"message\":\"" + "x".repeat(1_000) + "\"}", "geheim");
        assertEquals(301, line.length());
        assertTrue(line.endsWith("…"));
    }
}
