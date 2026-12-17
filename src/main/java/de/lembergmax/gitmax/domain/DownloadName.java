package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Macht aus einem Dateinamen aus dem Netz einen, unter dem sich gefahrlos speichern lässt: nur der letzte Pfadteil, keine
 * Steuer- und Formatzeichen (ein Rechts-nach-links-Umschalter ließe {@code gpj.apk} wie ein Bild aussehen), keine Zeichen, die
 * der Telefonspeicher verbietet, keine versteckte Datei und nicht zu lang.
 */
public final class DownloadName {

    private static final String FALLBACK = "download";
    private static final String FORBIDDEN = ":?*\"<>|";
    /** Das Dateisystem erlaubt 255 Bytes; Android hängt bei Namensgleichheit noch einen Zähler an. */
    private static final int MAX_BYTES = 200;
    private static final int MAX_EXTENSION_CHARS = 16;

    private DownloadName() {
    }

    @NonNull
    public static String clean(
            @NonNull final String raw
    ) {
        Objects.requireNonNull(raw, "raw");
        final String last = raw.substring(Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\')) + 1);
        final StringBuilder kept = new StringBuilder(last.length());
        visible(last).codePoints()
                .forEach(point -> kept.appendCodePoint(FORBIDDEN.indexOf(point) >= 0 ? '_' : point));
        final String name = trimDotsAndSpaces(kept.toString());
        return name.length() == 0 ? FALLBACK : shorten(name);
    }

    /** Ein fremder Text zum Anzeigen: ohne Steuer- und Formatzeichen, sonst unverändert. */
    @NonNull
    public static String visible(
            @NonNull final String text
    ) {
        Objects.requireNonNull(text, "text");
        final StringBuilder kept = new StringBuilder(text.length());
        text.codePoints().filter(DownloadName::isVisible).forEach(kept::appendCodePoint);
        return kept.toString();
    }

    private static boolean isVisible(
            final int point
    ) {
        switch (Character.getType(point)) {
            case Character.CONTROL:
            case Character.FORMAT:
            case Character.LINE_SEPARATOR:
            case Character.PARAGRAPH_SEPARATOR:
            case Character.SURROGATE:
                return false;
            default:
                return true;
        }
    }

    /** Ein Punkt am Anfang versteckte die Datei, {@code .} und {@code ..} wären Ordner. */
    private static String trimDotsAndSpaces(
            final String name
    ) {
        int start = 0;
        int end = name.length();
        while (start < end && isDotOrSpace(name.charAt(start))) {
            start += 1;
        }
        while (end > start && isDotOrSpace(name.charAt(end - 1))) {
            end -= 1;
        }
        return name.substring(start, end);
    }

    private static boolean isDotOrSpace(
            final char character
    ) {
        return character == '.' || Character.isSpaceChar(character);
    }

    /** Kürzt vor der Endung, damit eine APK eine APK bleibt. */
    private static String shorten(
            final String name
    ) {
        if (bytes(name) <= MAX_BYTES) {
            return name;
        }
        final int dot = name.lastIndexOf('.');
        final boolean hasExtension = dot > 0 && name.length() - dot <= MAX_EXTENSION_CHARS;
        final String extension = hasExtension ? name.substring(dot) : "";
        String stem = hasExtension ? name.substring(0, dot) : name;
        while (bytes(stem) + bytes(extension) > MAX_BYTES) {
            stem = stem.substring(0, stem.offsetByCodePoints(stem.length(), -1));
        }
        return stem + extension;
    }

    private static int bytes(
            final String text
    ) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }
}
