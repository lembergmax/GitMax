package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.AppVersion;
import de.lembergmax.gitmax.domain.model.AppRelease;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Fragt GitHub nach dem jüngsten Release der App, ohne Anmeldung und ohne Daten des Nutzers. Entwürfe und Vorabversionen liefert
 * diese Adresse nicht.
 */
public final class GithubReleases {

    /** Das jüngste Release von GitMax. */
    public static final String LATEST = "https://api.github.com/repos/lembergmax/GitMax/releases/latest";

    /** GitHub erlaubt ohne Anmeldung nur 60 Anfragen je Stunde und Adresse. */
    public static final class RateLimitedException extends IOException {

        private RateLimitedException(
                final int status
        ) {
            super("GitHub rate limit, HTTP " + status);
        }
    }

    private static final int TIMEOUT_MS = 20_000;
    private static final String APK_SUFFIX = ".apk";
    private static final String DIGEST_PREFIX = "sha256:";

    private final String url;

    public GithubReleases(
            @NonNull final String url
    ) {
        this.url = Objects.requireNonNull(url, "url");
    }

    /** Leer, solange es kein Release mit APK und lesbarer Versionsnummer gibt. */
    @NonNull
    public Optional<AppRelease> latest() throws IOException {
        final Http.Response response = Http.get(url,
                Map.of("Accept", "application/vnd.github+json", "X-GitHub-Api-Version", "2022-11-28"), TIMEOUT_MS);
        if (response.status() == 404) {
            return Optional.empty();
        }
        if (response.status() == 403 || response.status() == 429) {
            throw new RateLimitedException(response.status());
        }
        if (!response.isSuccess()) {
            throw new IOException("GitHub answered HTTP " + response.status());
        }
        try {
            return read(new JSONObject(response.body()));
        } catch (final JSONException unreadable) {
            throw new IOException("GitHub sent an unreadable answer", unreadable);
        }
    }

    private static Optional<AppRelease> read(
            final JSONObject release
    ) throws JSONException {
        final Optional<AppVersion> version = AppVersion.parse(release.optString("tag_name"));
        final JSONArray assets = release.optJSONArray("assets");
        if (version.isEmpty() || assets == null) {
            return Optional.empty();
        }
        for (int index = 0; index < assets.length(); index += 1) {
            final JSONObject asset = assets.getJSONObject(index);
            if (!asset.optString("name").endsWith(APK_SUFFIX)) {
                continue;
            }
            final String digest = asset.isNull("digest") ? "" : asset.optString("digest");
            return Optional.of(new AppRelease(version.get(), asset.getString("browser_download_url"), asset.getLong("size"),
                    digest.startsWith(DIGEST_PREFIX) ? digest.substring(DIGEST_PREFIX.length()) : ""));
        }
        return Optional.empty();
    }
}
