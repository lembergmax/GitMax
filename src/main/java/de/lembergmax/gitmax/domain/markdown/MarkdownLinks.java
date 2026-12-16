package de.lembergmax.gitmax.domain.markdown;

import androidx.annotation.NonNull;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/** Prüft die Ziele der Links eines fremden Dokuments. */
final class MarkdownLinks {

    /** Längere Ziele sind keine Adressen mehr, die jemand lesen und prüfen könnte. */
    private static final int MAX_DESTINATION_CHARS = 4096;

    /** Schema am Anfang eines Ziels, z. B. {@code mailto:}. */
    private static final Pattern SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:.*", Pattern.DOTALL);

    private MarkdownLinks() {
    }

    /**
     * Ordnet das Ziel eines Links ein.
     *
     * @param destination  Ziel, wie es im Dokument steht
     * @param documentPath Pfad des Dokuments im Repo, für relative Ziele
     * @return leer, wenn das Ziel nicht geöffnet werden darf
     */
    @NonNull
    static Optional<MarkdownLink> resolve(
            @NonNull final String destination,
            @NonNull final String documentPath
    ) {
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(documentPath, "documentPath");
        final String trimmed = destination.strip();
        if (trimmed.isEmpty() || trimmed.length() > MAX_DESTINATION_CHARS || hasControlCharacter(trimmed)) {
            return Optional.empty();
        }
        final String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return web(trimmed);
        }
        if (SCHEME.matcher(trimmed).matches() || trimmed.startsWith("//") || trimmed.indexOf('\\') >= 0) {
            return Optional.empty();
        }
        return repoFile(trimmed, documentPath);
    }

    private static Optional<MarkdownLink> web(
            final String address
    ) {
        final int hostStart = address.indexOf("//") + 2;
        int hostEnd = hostStart;
        while (hostEnd < address.length() && "/?#".indexOf(address.charAt(hostEnd)) < 0) {
            hostEnd += 1;
        }
        final String authority = address.substring(hostStart, hostEnd);
        // „https://github.com@anderer.host“ führt nicht zu github.com: solche Adressen werden nicht geöffnet.
        if (authority.isEmpty() || authority.indexOf('@') >= 0) {
            return Optional.empty();
        }
        // Browser lesen „\“ wie „/“, und Zeichen außerhalb von ASCII (Richtungsumkehr, ähnlich aussehende Buchstaben) täuschen
        // beim Lesen: Kodiert sieht die gezeigte Adresse aus wie das, was wirklich aufgerufen wird.
        final StringBuilder encoded = new StringBuilder(address.length());
        for (final byte signed : address.getBytes(StandardCharsets.UTF_8)) {
            final int value = signed & 0xFF;
            if (value > 0x20 && value < 0x7F && value != '\\') {
                encoded.append((char) value);
            } else {
                encoded.append('%').append(String.format(Locale.ROOT, "%02X", value));
            }
        }
        return Optional.of(new MarkdownLink.Web(encoded.toString()));
    }

    private static Optional<MarkdownLink> repoFile(
            final String destination,
            final String documentPath
    ) {
        int end = destination.length();
        for (final char mark : new char[]{'#', '?'}) {
            final int at = destination.indexOf(mark);
            if (at >= 0 && at < end) {
                end = at;
            }
        }
        // Erst dekodieren, dann in Teile zerlegen: So fallen auch „%2e%2e“ und „%2F“ unter die Prüfung.
        final String path = decode(destination.substring(0, end));
        if (path.isEmpty() || path.indexOf('\\') >= 0 || hasControlCharacter(path)) {
            return Optional.empty();
        }
        final Deque<String> segments = new ArrayDeque<>();
        final int slash = documentPath.lastIndexOf('/');
        // Ein führender „/“ meint wie bei GitHub die Wurzel des Repos.
        if (!path.startsWith("/") && slash > 0) {
            for (final String segment : documentPath.substring(0, slash).split("/")) {
                segments.addLast(segment);
            }
        }
        for (final String segment : path.split("/")) {
            if (segment.equals("..")) {
                if (segments.pollLast() == null) {
                    return Optional.empty();
                }
            } else if (segment.equalsIgnoreCase(".git")) {
                return Optional.empty();
            } else if (!segment.isEmpty() && !segment.equals(".")) {
                segments.addLast(segment);
            }
        }
        return segments.isEmpty() ? Optional.empty() : Optional.of(new MarkdownLink.RepoFile(String.join("/", segments)));
    }

    private static String decode(
            final String path
    ) {
        try {
            // „+“ ist in einem Pfad ein gewöhnliches Zeichen; der Dekoder machte daraus ein Leerzeichen.
            return URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (final IllegalArgumentException notEncoded) {
            // Ein einzelnes „%“ im Dateinamen, etwa „100%.md“.
            return path;
        }
    }

    private static boolean hasControlCharacter(
            final String text
    ) {
        return text.chars().anyMatch(Character::isISOControl);
    }
}
