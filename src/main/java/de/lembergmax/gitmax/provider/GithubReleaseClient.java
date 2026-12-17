package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.DownloadPlan;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.Release;
import de.lembergmax.gitmax.domain.model.ReleaseAsset;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@link ReleaseClient} für GitHub und GitHub Enterprise. */
final class GithubReleaseClient implements ReleaseClient {

    private static final String CONTEXT = "GitHub releases";
    private static final String API_VERSION = "2022-11-28";
    private static final String OCTET_STREAM = "application/octet-stream";
    private static final Pattern DIGEST = Pattern.compile("sha256:([0-9a-fA-F]{64})");

    @NonNull
    @Override
    public List<Release> releases(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        final String body = ForgeRequests.body(repo(endpoint, project) + "/releases?per_page=" + PAGE, headers(token), token,
                CONTEXT);
        final List<Release> releases = new ArrayList<>();
        for (final JSONObject release : ReleaseJson.objects(BaseProviderClient.parseArray(body, CONTEXT))) {
            final String published = Json.string(release, "published_at");
            releases.add(new Release(
                    Json.stringOr(release, "tag_name", ""),
                    Json.stringOr(release, "name", ""),
                    ReleaseJson.notes(release, "body"),
                    BaseProviderClient.parseMillis(published != null ? published : Json.string(release, "created_at")),
                    release.optBoolean("prerelease"),
                    release.optBoolean("draft"),
                    false,
                    assets(release)));
        }
        return releases;
    }

    /**
     * Mit Token lädt GitMax über die API-Adresse der Datei: Nur sie nimmt die Anmeldung an und gibt auch Dateien privater Repos her;
     * GitHub leitet von dort auf einen anderen Host um, an den der Token nicht mitgeht. Ohne Token reicht die öffentliche Adresse,
     * die kein Anfragelimit verbraucht.
     */
    @NonNull
    @Override
    public DownloadPlan plan(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            @NonNull final ReleaseAsset asset
    ) {
        final Map<String, String> headers = Map.of("Accept", OCTET_STREAM, "X-GitHub-Api-Version", API_VERSION);
        if (token.isEmpty()) {
            return new DownloadPlan(asset.url(), headers, Map.of(), "", asset.fileName(), asset.size(), asset.sha256());
        }
        return new DownloadPlan(repo(endpoint, project) + "/releases/assets/" + ForgeRequests.encode(asset.id()), headers,
                Map.of("Authorization", "Bearer " + token), endpoint.apiBaseUrl(), asset.fileName(), asset.size(), asset.sha256());
    }

    private static List<ReleaseAsset> assets(
            final JSONObject release
    ) {
        final List<ReleaseAsset> assets = new ArrayList<>();
        for (final JSONObject asset : ReleaseJson.objects(release.optJSONArray("assets"))) {
            // „open“ heißt, dass das Hochladen nie fertig wurde.
            if (!"uploaded".equals(Json.stringOr(asset, "state", "uploaded"))) {
                continue;
            }
            final String name = Json.stringOr(asset, "name", "");
            final Matcher digest = DIGEST.matcher(Json.stringOr(asset, "digest", ""));
            assets.add(new ReleaseAsset(
                    String.valueOf(asset.optLong("id")),
                    name,
                    name,
                    asset.optLong("size", ReleaseAsset.UNKNOWN_SIZE),
                    Json.stringOr(asset, "browser_download_url", ""),
                    digest.matches() ? digest.group(1) : ""));
        }
        return assets;
    }

    private static String repo(
            final AccountEndpoint endpoint,
            final ForgeProject project
    ) {
        final StringJoiner path = new StringJoiner("/", endpoint.apiBaseUrl() + "/repos/", "");
        for (final String segment : project.path().split("/")) {
            path.add(ForgeRequests.encode(segment));
        }
        return path.toString();
    }

    private static Map<String, String> headers(
            final String token
    ) {
        return token.isEmpty()
                ? Map.of("Accept", "application/vnd.github+json", "X-GitHub-Api-Version", API_VERSION)
                : Map.of("Accept", "application/vnd.github+json", "X-GitHub-Api-Version", API_VERSION,
                        "Authorization", "Bearer " + token);
    }
}
