package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.SearchHit;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Findet die Zeilen eines Textes, die den Suchtext enthalten. Der Suchtext gilt wörtlich. Gesucht wird mit einem Muster statt mit
 * {@code toLowerCase}: Umwandlungen wie „İ“ ändern die Länge eines Textes, die Fundstellen lägen dann daneben.
 */
public final class LineSearch {

    /** Längster Ausschnitt einer Zeile, ohne die Auslassungszeichen. */
    public static final int MAX_EXCERPT = 160;

    /** So viel Zeile steht bei langen Zeilen vor dem Treffer. */
    private static final int LEAD = 40;

    private static final String ELLIPSIS = "…";

    private final Pattern pattern;

    public LineSearch(
            @NonNull final String needle,
            final boolean caseSensitive
    ) {
        Objects.requireNonNull(needle, "needle");
        if (needle.isEmpty()) {
            throw new IllegalArgumentException("The search text is empty");
        }
        final int flags = caseSensitive ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        this.pattern = Pattern.compile(Pattern.quote(needle), flags);
    }

    /**
     * Ein Treffer je Zeile; Zeilen enden an {@code \n}.
     *
     * @param path  Datei, die in den Treffern steht
     * @param limit höchstens so viele Treffer
     */
    @NonNull
    public List<SearchHit> find(
            @NonNull final String path,
            @NonNull final String text,
            final int limit
    ) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final List<SearchHit> hits = new ArrayList<>();
        final Matcher matcher = pattern.matcher(text);
        int line = 1;
        int counted = 0;
        int lineEnd = -1;
        // Fortlaufend suchen statt ab einer Stelle neu anzusetzen: Android kopiert beim Neuansetzen den ganzen Text.
        while (hits.size() < limit && matcher.find()) {
            final int start = matcher.start();
            if (start <= lineEnd) {
                continue;
            }
            for (int newline = text.indexOf('\n', counted); newline >= 0 && newline < start; newline = text.indexOf('\n', newline + 1)) {
                line += 1;
            }
            counted = start;
            final int lineStart = text.lastIndexOf('\n', start - 1) + 1;
            final int newline = text.indexOf('\n', start);
            lineEnd = newline < 0 ? text.length() : newline;
            hits.add(hit(path, line, text, lineStart, lineEnd, start, matcher.end()));
        }
        return hits;
    }

    /** Schneidet die Zeile für die Liste zu: ohne Einrückung, bei Überlänge ein Fenster um den Treffer. */
    private static SearchHit hit(
            final String path,
            final int line,
            final String text,
            final int lineStart,
            final int lineEnd,
            final int matchStart,
            final int matchEnd
    ) {
        final int end = lineEnd > lineStart && text.charAt(lineEnd - 1) == '\r' ? lineEnd - 1 : lineEnd;
        int begin = lineStart;
        while (begin < matchStart && Character.isWhitespace(text.charAt(begin))) {
            begin += 1;
        }
        int from = begin;
        if (end - begin > MAX_EXCERPT) {
            from = Math.max(begin, Math.min(matchStart - LEAD, end - MAX_EXCERPT));
        }
        int to = Math.min(end, from + MAX_EXCERPT);
        // Nie mitten durch ein Zeichen aus zwei Einheiten (Emoji) schneiden.
        if (from > begin && Character.isLowSurrogate(text.charAt(from))) {
            from -= 1;
        }
        if (to < end && Character.isLowSurrogate(text.charAt(to))) {
            to += 1;
        }
        final String before = from > begin ? ELLIPSIS : "";
        final String after = to < end ? ELLIPSIS : "";
        return new SearchHit(path, line, before + text.substring(from, to) + after,
                before.length() + Math.min(matchStart, to) - from,
                before.length() + Math.min(matchEnd, to) - from);
    }
}
