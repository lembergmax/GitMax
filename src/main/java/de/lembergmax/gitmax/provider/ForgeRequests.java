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

    /**
     * Ein schreibender Zugriff ({@code POST}, {@code PUT}, {@code DELETE}); die Antwort auch bei Fehlerstatus. Weiterleitungen
     * werden dabei nie verfolgt und nichts wird von selbst wiederholt.
     *
     * @param json Rumpf als JSON, leer bei {@code DELETE}
     */
    @NonNull
    static Http.Response write(
            @NonNull final String method,
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            @NonNull final String json,
            @NonNull final String token,
            @NonNull final String context
    ) throws ProviderException {
        try {
            switch (method) {
                case "POST":
                    return Http.postJson(url, headers, json, TIMEOUT_MS);
                case "PUT":
                    return Http.putJson(url, headers, json, TIMEOUT_MS);
                default:
                    return Http.delete(url, headers, TIMEOUT_MS);
            }
        } catch (final IOException failure) {
            throw ProviderErrors.network(context, failure, token);
        }
    }

    @NonNull
    static String encode(
            @NonNull final String value
    ) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
