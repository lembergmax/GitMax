package de.lembergmax.gitmax.domain.markdown;

import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Der Markdown-Parser auf dem Gerät, im Build-Typ {@code minified} also mit dem von R8 geschrumpften commonmark: Er sucht seine
 * Zeichentabelle als Ressource und baut die Erweiterungen zur Laufzeit zusammen.
 */
@RunWith(AndroidJUnit4.class)
public final class MarkdownDeviceTest {

    @Test
    public void tablesTaskListsAndEntitiesSurviveOnAndroid() {
        final String source = String.join("\n",
                "# Titel &amp; mehr",
                "",
                "- [x] erledigt",
                "- [ ] offen",
                "",
                "| a | b |",
                "|---|---|",
                "| ~~1~~ | **2** |");

        final List<MarkdownBlock> blocks = MarkdownParser.parse(source, "README.md", UnaryOperator.identity()).orElseThrow();

        final String text = blocks.stream()
                .flatMap(block -> block.runs().stream())
                .map(MarkdownRun::text)
                .reduce("", String::concat);
        assertTrue(text, text.contains("Titel & mehr"));
        assertTrue(blocks.stream().anyMatch(block -> block.type() == MarkdownBlock.Type.TABLE));
        assertTrue(blocks.stream().anyMatch(block -> block.placement().marker()
                .map(marker -> marker.kind() == MarkdownBlock.Marker.Kind.TASK_DONE)
                .orElse(false)));
    }
}
