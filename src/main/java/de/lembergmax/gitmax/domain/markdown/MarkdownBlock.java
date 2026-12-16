package de.lembergmax.gitmax.domain.markdown;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Ein Abschnitt der Vorschau, so klein, dass er als eine Zeile einer Liste gezeichnet werden kann. Verschachtelung steckt in
 * {@link Placement}, nicht in Unterlisten.
 *
 * @param type      Art des Abschnitts
 * @param level     Ebene einer Überschrift (1 bis 6), sonst 0
 * @param placement Lage in Zitaten und Listen
 * @param runs      der Inhalt; leer bei {@link Type#RULE}
 */
public record MarkdownBlock(
        @NonNull Type type,
        int level,
        @NonNull Placement placement,
        @NonNull List<MarkdownRun> runs
) {

    /** Art eines Abschnitts. */
    public enum Type {
        PARAGRAPH,
        HEADING,
        /** Code-Block; wird ohne Umbruch gezeigt. */
        CODE,
        /** Tabelle als Text fester Breite; wird ohne Umbruch gezeigt. */
        TABLE,
        /** HTML als Text; wird nie ausgeführt. */
        HTML,
        RULE
    }

    /**
     * Das Zeichen vor einem Listenpunkt.
     *
     * @param kind   Art
     * @param number Nummer bei {@link Kind#NUMBER}, sonst 0
     */
    public record Marker(
            @NonNull Kind kind,
            int number
    ) {

        /** Art eines Zeichens. */
        public enum Kind {
            BULLET,
            NUMBER,
            TASK_OPEN,
            TASK_DONE
        }
    }

    /**
     * Wo der Abschnitt steht.
     *
     * @param quotes    Tiefe der Zitate
     * @param lists     Tiefe der Listen
     * @param marker    Zeichen des Listenpunkts, nur beim ersten Abschnitt des Punkts
     * @param continued {@code true}: Fortsetzung eines zerteilten Abschnitts, ohne Abstand nach oben
     */
    public record Placement(
            int quotes,
            int lists,
            @NonNull Optional<Marker> marker,
            boolean continued
    ) {

        /** Ganz außen, ohne Zeichen. */
        public static final Placement TOP = new Placement(0, 0, Optional.empty(), false);
    }

    public MarkdownBlock {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(placement, "placement");
        runs = List.copyOf(runs);
    }

    /** Der reine Text ohne Auszeichnung. */
    @NonNull
    public String text() {
        final StringBuilder text = new StringBuilder();
        for (final MarkdownRun run : runs) {
            text.append(run.text());
        }
        return text.toString();
    }

    /** {@code true} für Abschnitte, die nicht umbrechen, sondern waagerecht scrollen. */
    public boolean isPreformatted() {
        return type == Type.CODE || type == Type.TABLE || type == Type.HTML;
    }
}
