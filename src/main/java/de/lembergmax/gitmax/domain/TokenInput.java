package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Bereinigt und prüft einen eingefügten Zugangs-Token (Personal Access Token).
 *
 * <p>Aus Webseiten kopierte Token tragen oft unsichtbare Zeichen mit (geschütztes Leerzeichen, Zero-Width-Space,
 * Zeilenumbruch). {@code trim()} entfernt sie nicht, und ein HTTP-Header mit solchen Zeichen scheitert mit einer Meldung, die
 * den Token enthält. Echte Token von GitHub und GitLab bestehen nur aus sichtbarem ASCII.</p>
 */
public final class TokenInput {

    private static final char FIRST_VISIBLE_ASCII = '!';
    private static final char LAST_VISIBLE_ASCII = '~';

    private TokenInput() {
    }

    /** Der Token ohne Leer-, Steuer- und unsichtbare Formatzeichen (an jeder Stelle, nicht nur am Rand). */
    @NonNull
    public static String clean(
            @NonNull final String raw
    ) {
        Objects.requireNonNull(raw, "raw");
        final StringBuilder cleaned = new StringBuilder(raw.length());
        raw.codePoints()
                .filter(codePoint -> !isInvisible(codePoint))
                .forEach(cleaned::appendCodePoint);
        return cleaned.toString();
    }

    /** {@code true}, wenn ein bereinigter Token nicht leer ist und nur aus sichtbarem ASCII besteht. */
    public static boolean isUsable(
            @NonNull final String cleaned
    ) {
        Objects.requireNonNull(cleaned, "cleaned");
        return !cleaned.isEmpty() && cleaned.chars().allMatch(TokenInput::isVisibleAscii);
    }

    private static boolean isInvisible(
            final int codePoint
    ) {
        return Character.isWhitespace(codePoint)
                || Character.isSpaceChar(codePoint)
                || Character.isISOControl(codePoint)
                || Character.getType(codePoint) == Character.FORMAT;
    }

    private static boolean isVisibleAscii(
            final int character
    ) {
        return character >= FIRST_VISIBLE_ASCII && character <= LAST_VISIBLE_ASCII;
    }
}
