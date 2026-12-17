package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.ProviderType;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Ein öffentliches Repo auf github.com oder gitlab.com, dessen Releases sich ohne Konto ansehen lassen. Die Adresse ist eine
 * Eingabe von außen und wird so streng geprüft wie ein geteilter Text ({@link ShareTarget}): nur {@code https://}, genau einer
 * der beiden Hosts, kein Port, keine Zugangsdaten, begrenzte Länge, nur Zeichen, die in einem Repo-Pfad vorkommen.
 *
 * @param provider Anbieter
 * @param path     {@code besitzer/repo}, bei GitLab auch {@code gruppe/untergruppe/repo}
 */
public record ReleaseAddress(
        @NonNull ProviderType provider,
        @NonNull String path
) {

    private static final int MAX_LENGTH = 2048;
    /** GitLab erlaubt zwanzig Ebenen Gruppen über dem Projekt. */
    private static final int MAX_SEGMENTS = 21;
    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9_.-]+");
    private static final String GIT_SUFFIX = ".git";
    /** GitLab hängt Seitenpfade hinter dieses Segment ({@code /-/releases}). */
    private static final String GITLAB_PAGES = "-";

    public ReleaseAddress {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(path, "path");
    }

    /**
     * @return das Repo hinter der Adresse, auch wenn sie eine Seite darin meint (etwa {@code …/releases/tag/v1}); sonst leer
     */
    @NonNull
    public static Optional<ReleaseAddress> parse(
            final String input
    ) {
        if (input == null || input.length() > MAX_LENGTH) {
            return Optional.empty();
        }
        final URI uri;
        try {
            uri = new URI(input.trim());
        } catch (final URISyntaxException malformed) {
            return Optional.empty();
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getPort() != -1 || uri.getRawUserInfo() != null) {
            return Optional.empty();
        }
        return providerOf(uri.getHost()).flatMap(provider ->
                repoPath(provider, uri.getRawPath()).map(path -> new ReleaseAddress(provider, path)));
    }

    private static Optional<ProviderType> providerOf(
            final String host
    ) {
        for (final ProviderType provider : ProviderType.values()) {
            if (provider.defaultHost().equalsIgnoreCase(host)) {
                return Optional.of(provider);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> repoPath(
            final ProviderType provider,
            final String rawPath
    ) {
        final List<String> segments = new ArrayList<>();
        for (final String segment : rawPath.split("/")) {
            if (provider == ProviderType.GITLAB && segment.equals(GITLAB_PAGES)) {
                break;
            }
            // Das erste Element ist leer, weil der Pfad mit einem Schrägstrich beginnt.
            if (!segment.isEmpty() || !segments.isEmpty()) {
                segments.add(segment);
            }
            if (provider == ProviderType.GITHUB && segments.size() == 2) {
                break;
            }
        }
        if (segments.size() < 2 || segments.size() > MAX_SEGMENTS) {
            return Optional.empty();
        }
        final int last = segments.size() - 1;
        final String name = segments.get(last);
        if (name.endsWith(GIT_SUFFIX)) {
            segments.set(last, name.substring(0, name.length() - GIT_SUFFIX.length()));
        }
        for (final String segment : segments) {
            if (!SEGMENT.matcher(segment).matches() || segment.equals(".") || segment.equals("..")) {
                return Optional.empty();
            }
        }
        return Optional.of(String.join("/", segments));
    }
}
