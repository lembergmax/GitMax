package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.CiLog;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Macht aus dem Ende eines Job-Protokolls anzeigbaren, reinen Text. Das Protokoll ist fremder Text: Terminal-Steuerfolgen und
 * Steuerzeichen (auch die, die die Leserichtung umdrehen) fallen weg, ein Wagenrücklauf überschreibt wie im Terminal den Anfang
 * der Zeile, und gezeigt werden höchstens die letzten {@value #MAX_LINES} Zeilen.
 */
public final class CiLogCleaner {

    /** So viele Zeilen bleiben höchstens übrig, die ältesten fallen weg. */
    public static final int MAX_LINES = 5_000;

    /** Längere Zeilen werden verteilt: Das Layout einer riesigen Zeile hielte die Oberfläche an. */
    public static final int MAX_ROW = 1_000;

    private static final String ESC = "\u001B";

    /** CSI (Farben, Cursor), OSC (Titel, Links), sonstige Zeichenfolgen mit Abschluss und zweiteilige Escape-Folgen. */
    private static final Pattern ANSI = Pattern.compile(
            "(?:" + ESC + "\\[|\u009B)[0-?]*[ -/]*[@-~]"
                    + "|(?:" + ESC + "\\]|\u009D)[^\u0007" + ESC + "\n]*(?:\u0007|" + ESC + "\\\\)?"
                    + "|" + ESC + "[P_^X][^" + ESC + "\n]*(?:" + ESC + "\\\\)?"
                    + "|" + ESC + "[ -/]*[0-~]");

    /** Die Marken, mit denen GitLab Abschnitte des Protokolls einklappt. */
    private static final Pattern GITLAB_SECTION =
            Pattern.compile("section_(?:start|end):[0-9]+:[A-Za-z0-9_.-]+(?:\\[[^\\]\r\n]*\\])?\r");

    private CiLogCleaner() {
    }

    /**
     * @param bytes das Ende des Protokolls (UTF-8)
     * @param cut   davor fehlt etwas; die erste, angeschnittene Zeile fällt dann weg
     */
    @NonNull
    public static CiLog clean(
            @NonNull final byte[] bytes,
            final boolean cut
    ) {
        Objects.requireNonNull(bytes, "bytes");
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (cut) {
            final int firstBreak = text.indexOf('\n');
            // Ein Protokoll ohne einen einzigen Umbruch bliebe sonst leer.
            if (firstBreak >= 0 && firstBreak < text.length() - 1) {
                text = text.substring(firstBreak + 1);
            }
        }
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        text = GITLAB_SECTION.matcher(ANSI.matcher(text).replaceAll("")).replaceAll("");
        boolean truncated = cut;
        final ArrayDeque<String> lines = new ArrayDeque<>();
        int start = 0;
        while (start < text.length()) {
            final int next = text.indexOf('\n', start);
            final int end = next < 0 ? text.length() : next;
            lines.addLast(visible(text.substring(start, end)));
            if (lines.size() > MAX_LINES) {
                lines.pollFirst();
                truncated = true;
            }
            start = end + 1;
        }
        return new CiLog(rows(lines), truncated);
    }

    /** Was das Terminal am Ende von dieser Zeile zeigte, ohne Steuerzeichen. */
    private static String visible(
            final String line
    ) {
        int end = line.length();
        while (end > 0 && line.charAt(end - 1) == '\r') {
            end -= 1;
        }
        final int start = line.lastIndexOf('\r', end - 1) + 1;
        final StringBuilder shown = new StringBuilder(end - start);
        for (int index = start; index < end; index += 1) {
            final char character = line.charAt(index);
            if (!isControl(character)) {
                shown.append(character);
            }
        }
        return shown.toString();
    }

    private static boolean isControl(
            final char character
    ) {
        return character < ' ' && character != '\t'
                || character >= '\u007F' && character <= '\u009F'
                || character >= '\u202A' && character <= '\u202E'
                || character >= '\u2066' && character <= '\u2069';
    }

    private static List<CiLog.Row> rows(
            final Iterable<String> lines
    ) {
        final List<CiLog.Row> rows = new ArrayList<>();
        for (final String line : lines) {
            if (line.length() <= MAX_ROW) {
                rows.add(new CiLog.Row(line, false));
                continue;
            }
            int start = 0;
            while (start < line.length()) {
                int end = Math.min(line.length(), start + MAX_ROW);
                // Ein Zeichen aus zwei Hälften (etwa ein Emoji) bleibt beisammen.
                if (end < line.length() && Character.isHighSurrogate(line.charAt(end - 1))) {
                    end -= 1;
                }
                rows.add(new CiLog.Row(line.substring(start, end), start > 0));
                start = end;
            }
        }
        return rows;
    }
}
