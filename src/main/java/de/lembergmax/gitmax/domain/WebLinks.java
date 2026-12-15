package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.ProviderType;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Adressen der Webseiten eines Repos beim Anbieter: das Repo, ein Commit, eine Datei. GitHub und GitLab bauen sie gleich, nur
 * steht bei GitLab ein {@code /-/} vor dem Teil hinter dem Repo.
 */
public final class WebLinks {

    private static final String GIT_SUFFIX = ".git";

    private WebLinks() {
    }

    /**
     * Die Seite des Repos.
     *
     * @param secure {@code false} nur für einen Server, der ausdrücklich ohne HTTPS verknüpft ist
     */
    @NonNull
    public static String repo(
            @NonNull final RemoteUrl url,
            final boolean secure
    ) {
        Objects.requireNonNull(url, "url");
        final String web = url.toWebUrl(secure);
        return web.endsWith(GIT_SUFFIX) ? web.substring(0, web.length() - GIT_SUFFIX.length()) : web;
    }

    /** Die Seite eines Commits. */
    @NonNull
    public static String commit(
            @NonNull final String repoPage,
            @NonNull final ProviderType provider,
            @NonNull final String commitId
    ) {
        return behindRepo(repoPage, provider) + "/commit/" + segment(commitId);
    }

    /** Die Seite einer Datei auf einem Branch, Tag oder Commit. */
    @NonNull
    public static String file(
            @NonNull final String repoPage,
            @NonNull final ProviderType provider,
            @NonNull final String ref,
            @NonNull final String path
    ) {
        final StringBuilder link = new StringBuilder(behindRepo(repoPage, provider)).append("/blob/").append(segment(ref));
        for (final String part : path.split("/")) {
            if (!part.isEmpty()) {
                link.append('/').append(segment(part));
            }
        }
        return link.toString();
    }

    /**
     * Der Anbieter hinter einer Adresse: der des Kontos, das zu diesem Host gehört; ohne Konto hält ein Host, der „gitlab“ im
     * Namen trägt, für GitLab, jeder andere für GitHub.
     */
    @NonNull
    public static ProviderType providerFor(
            @NonNull final RemoteUrl url,
            @NonNull final List<AccountEndpoint> endpoints
    ) {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(endpoints, "endpoints");
        for (final AccountEndpoint endpoint : endpoints) {
            if (hostName(endpoint.host()).equalsIgnoreCase(url.host())) {
                return endpoint.provider();
            }
        }
        return url.host().toLowerCase(Locale.ROOT).contains("gitlab") ? ProviderType.GITLAB : ProviderType.GITHUB;
    }

    private static String behindRepo(
            final String repoPage,
            final ProviderType provider
    ) {
        return provider == ProviderType.GITLAB ? repoPage + "/-" : repoPage;
    }

    private static String hostName(
            final String hostWithPort
    ) {
        final int colon = hostWithPort.indexOf(':');
        return colon < 0 ? hostWithPort : hostWithPort.substring(0, colon);
    }

    private static String segment(
            final String text
    ) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
