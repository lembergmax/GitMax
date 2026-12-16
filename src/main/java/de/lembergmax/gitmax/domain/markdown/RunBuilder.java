package de.lembergmax.gitmax.domain.markdown;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Sammelt Textstücke und verbindet Nachbarn mit gleicher Auszeichnung. Der Parser liefert unter Umständen Zehntausende kleiner
 * Stücke hintereinander; jedes einzeln an das vorige zu hängen, kostete quadratisch viel Zeit.
 */
final class RunBuilder {

    private final List<MarkdownRun> runs = new ArrayList<>();
    private final StringBuilder pending = new StringBuilder();
    private Set<MarkdownRun.Style> pendingStyles = Set.of();
    private Optional<MarkdownLink> pendingLink = Optional.empty();

    void add(
            final String text,
            final Set<MarkdownRun.Style> styles,
            final Optional<MarkdownLink> link
    ) {
        if (text.isEmpty()) {
            return;
        }
        if (!pendingStyles.equals(styles) || !pendingLink.equals(link)) {
            flush();
            pendingStyles = Set.copyOf(styles);
            pendingLink = link;
        }
        pending.append(text);
    }

    void add(
            final MarkdownRun run
    ) {
        if (run.styles().contains(MarkdownRun.Style.IMAGE)) {
            // Ein Bild bleibt ein eigenes Stück, auch ohne Alt-Text.
            flush();
            runs.add(run);
        } else {
            add(run.text(), run.styles(), run.link());
        }
    }

    List<MarkdownRun> build() {
        flush();
        return runs;
    }

    private void flush() {
        // Nicht isEmpty(): CharSequence kennt das erst ab Android 15.
        if (pending.length() > 0) {
            runs.add(new MarkdownRun(pending.toString(), pendingStyles, pendingLink));
            pending.setLength(0);
        }
    }
}
