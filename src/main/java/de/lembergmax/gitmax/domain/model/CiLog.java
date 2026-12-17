package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Das Protokoll eines Jobs als reiner Text, fertig zum Anzeigen.
 *
 * @param rows      die Zeilen; sehr lange Zeilen sind auf mehrere verteilt
 * @param truncated der Anfang fehlt, weil das Protokoll größer ist, als GitMax zeigt
 */
public record CiLog(
        @NonNull List<Row> rows,
        boolean truncated
) {

    /**
     * Eine angezeigte Zeile.
     *
     * @param text      ohne Steuerzeichen
     * @param continued sie setzt die Zeile davor fort und gehört beim Kopieren ohne Umbruch an sie
     */
    public record Row(
            @NonNull String text,
            boolean continued
    ) {

        public Row {
            Objects.requireNonNull(text, "text");
        }
    }

    public CiLog {
        rows = List.copyOf(Objects.requireNonNull(rows, "rows"));
    }

    /** Der Text der Zeilen {@code first} bis {@code last} (beide eingeschlossen), wie er im Protokoll steht. */
    @NonNull
    public String text(
            final int first,
            final int last
    ) {
        final StringBuilder text = new StringBuilder();
        final int start = Math.max(0, first);
        final int end = Math.min(last, rows.size() - 1);
        for (int index = start; index <= end; index += 1) {
            final Row row = rows.get(index);
            if (index > start && !row.continued()) {
                text.append('\n');
            }
            text.append(row.text());
        }
        return text.toString();
    }
}
