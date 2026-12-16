package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.DownloadPlan;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.Release;
import de.lembergmax.gitmax.domain.model.ReleaseAsset;

import org.json.JSONObject;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@link ReleaseClient} für GitLab, öffentlich und selbst gehostet. Die Dateien eines Releases sind dort Verweise, die auch auf
 * fremde Server zeigen können; GitLab nennt weder ihre Größe noch eine Prüfsumme. Die automatisch erzeugten Quelltext-Archive
 * werden nicht angeboten.
 */
final class GitlabReleaseClient implements ReleaseClient {

    private static final String CONTEXT = "GitLab releases";

    @NonNull
    @Override
    public List<Release> releases(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        final String url = endpoint.apiBaseUrl() + "/projects/"
                + ForgeRequests.encode(project.id().isEmpty() ? project.path() : project.id()) + "/releases?per_page=" + PAGE;
        final String body = ForgeRequests.body(url, headers(token), token, CONTEXT);
        final List<Release> releases = new ArrayList<>();
        for (final JSONObject release : ReleaseJson.objects(BaseProviderClient.parseArray(body, CONTEXT))) {
            final String released = Json.string(release, "released_at");
            releases.add(new Release(
                    Json.stringOr(release, "tag_name", ""),
                    Json.stringOr(release, "name", ""),
                    ReleaseJson.notes(release, "description"),
                    BaseProviderClient.parseMillis(released != null ? released : Json.string(release, "created_at")),
                    false,
                    false,
                    release.optBoolean("upcoming_release"),
                    links(endpoint, release.optJSONObject("assets"))));
        }
        return releases;
    }

    @NonNull
    @Override
    public DownloadPlan plan(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            @NonNull final ReleaseAsset asset
    ) {
        // Ein GitLab hinter einem Proxy nennt oft das falsche Schema (siehe BaseProviderClient.alignScheme).
        return new DownloadPlan(
                BaseProviderClient.alignScheme(asset.url(), endpoint),
                Map.of("Accept", "*/*"),
                token.isEmpty() ? Map.of() : Map.of("PRIVATE-TOKEN", token),
                token.isEmpty() ? "" : endpoint.apiBaseUrl(),
                asset.fileName(),
                asset.size(),
                asset.sha256());
    }

    private static List<ReleaseAsset> links(
            final AccountEndpoint endpoint,
            final JSONObject assets
    ) {
        final List<ReleaseAsset> links = new ArrayList<>();
        for (final JSONObject link : ReleaseJson.objects(assets == null ? null : assets.optJSONArray("links"))) {
            String url = Json.stringOr(link, "url", "");
            if (url.startsWith("/")) {
                url = endpoint.webBaseUrl() + url;
            }
            final String label = Json.stringOr(link, "name", "");
            links.add(new ReleaseAsset(String.valueOf(link.optLong("id")), label, fileName(url, label),
                    ReleaseAsset.UNKNOWN_SIZE, url, ""));
        }
        return links;
    }

    /**
     * Der Name des Links ist frei gewählt („Linux-Build“). Als Dateiname taugt der letzte Pfadteil der Adresse, solange er eine
     * Endung hat; sonst ein Name mit Endung, sonst doch der Pfadteil.
     */
    private static String fileName(
            final String url,
            final String label
    ) {
        String path = "";
        try {
            final String decoded = new URI(url).getPath();
            path = decoded == null ? "" : decoded;
        } catch (final URISyntaxException malformed) {
            // Ohne lesbare Adresse bleibt der Name des Links.
        }
        final String segment = path.substring(path.lastIndexOf('/') + 1);
        if (segment.indexOf('.') > 0 || label.indexOf('.') <= 0 && !segment.isEmpty()) {
            return segment;
        }
        return label;
    }

    private static Map<String, String> headers(
            final String token
    ) {
        return token.isEmpty()
                ? Map.of("Accept", "application/json")
                : Map.of("Accept", "application/json", "PRIVATE-TOKEN", token);
    }
}
