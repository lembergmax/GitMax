package de.lembergmax.gitmax.domain.markdown;

import androidx.annotation.NonNull;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Ein Stück Text mit gleicher Auszeichnung.
 *
 * @param text   der Text; bei {@link Style#IMAGE} der Alt-Text des Bildes, der auch leer sein kann
 * @param styles Auszeichnungen
 * @param link   Ziel, falls der Text ein Link ist, der geöffnet werden darf
 */
public record MarkdownRun(
        @NonNull String text,
        @NonNull Set<Style> styles,
        @NonNull Optional<MarkdownLink> link
) {

    /** Auszeichnung eines Textstücks. */
    public enum Style {
        BOLD,
        ITALIC,
        STRIKETHROUGH,
        CODE,
        /** Platzhalter eines Bildes; Bilder werden nie geladen. */
        IMAGE
    }

    public MarkdownRun {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(link, "link");
        styles = Set.copyOf(styles);
    }

    /** Text ohne Auszeichnung. */
    @NonNull
    public static MarkdownRun plain(
            @NonNull final String text
    ) {
        return new MarkdownRun(text, Set.of(), Optional.empty());
    }

    /** Derselbe Auszug mit derselben Auszeichnung. */
    @NonNull
    public MarkdownRun slice(
            final int from,
            final int to
    ) {
        return from == 0 && to == text.length() ? this : new MarkdownRun(text.substring(from, to), styles, link);
    }

    /** {@code true}, wenn sich beide Stücke ohne Verlust zu einem verbinden lassen. */
    boolean sameStyleAs(
            final MarkdownRun other
    ) {
        return !styles.contains(Style.IMAGE) && styles.equals(other.styles) && link.equals(other.link);
    }
}
