package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Gemeinsames für {@link GithubForge} und {@link GitlabForge}. */
final class ForgeRequests {

    static final int PAGE = 100;
    private static final int TIMEOUT_MS = 30_000;

    private ForgeRequests() {
    }

    /** Die Antwort auch bei Fehlerstatus; nur Netzwerkfehler werfen. */
    @NonNull
    static Http.Response send(
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            @NonNull final String token,
            @NonNull final String context
    ) throws ProviderException {
        try {
            return Http.get(url, headers, TIMEOUT_MS);
        } catch (final IOException failure) {
            throw ProviderErrors.network(context, failure, token);
        }
    }

    @NonNull
    static String body(
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            @NonNull final String token,
            @NonNull final String context
    ) throws ProviderException {
        final Http.Response response = send(url, headers, token, context);
        if (!response.isSuccess()) {
            throw ProviderErrors.fromResponse(response, context, token);
        }
        return response.body();
    }

    @NonNull
    static String encode(
            @NonNull final String value
    ) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
