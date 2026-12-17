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
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@link ReleaseClient} für GitLab, öffentlich und selbst gehostet. Die Dateien eines Releases sind dort Verweise, die auch auf
 * fremde Server zeigen können; GitLab nennt weder ihre Größe noch eine Prüfsumme. Die automatisch erzeugten Quelltext-Archive
 * werden nicht angeboten.
 */
final class GitlabReleaseClient implements ReleaseClient {

    private static final String CONTEXT = "GitLab releases";

    /** Eine hochgeladene Datei eines Projekts, mit dem Pfad oder der Nummer des Projekts. */
    private static final Pattern UPLOAD = Pattern.compile(
            "^/(?:-/project/(?<id>\\d+)|(?<project>.+?))(?:/-)?/uploads/(?<secret>[0-9a-f]{32})/(?<file>[^/]+)$");
    /** Die Artefakte eines bestimmten Jobs: das Archiv oder eine Datei daraus. */
    private static final Pattern JOB_ARTIFACTS = Pattern.compile(
            "^/(?<project>.+?)/-/jobs/(?<job>\\d+)/artifacts/(?:download|(?:raw|file)/(?<file>.+))$");
    /** Die Artefakte des letzten Jobs eines Namens auf einem Branch oder Tag; der Name steht in der Abfrage. */
    private static final Pattern LATEST_ARTIFACTS = Pattern.compile(
            "^/(?<project>.+?)/-/jobs/artifacts/(?<ref>.+?)/(?:download|raw/(?<file>.+))$");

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
        final String url = BaseProviderClient.alignScheme(asset.url(), endpoint);
        return new DownloadPlan(
                token.isEmpty() ? url : apiAddress(endpoint, url).orElse(url),
                Map.of("Accept", "*/*"),
                token.isEmpty() ? Map.of() : Map.of("PRIVATE-TOKEN", token),
                token.isEmpty() ? "" : endpoint.apiBaseUrl(),
                asset.fileName(),
                asset.size(),
                asset.sha256());
    }

    /**
     * Seiten der Weboberfläche nehmen keinen Token an: Bei privaten Projekten käme statt der Datei die Anmeldeseite. Für
     * hochgeladene Dateien (ab GitLab 17.4) und Job-Artefakte gibt es dieselbe Datei über die API; dorthin wird umgeschrieben,
     * wenn der Verweis auf den Server des Kontos zeigt.
     */
    private static Optional<String> apiAddress(
            final AccountEndpoint endpoint,
            final String url
    ) {
        final String web = endpoint.webBaseUrl() + "/";
        if (!url.regionMatches(true, 0, web, 0, web.length())) {
            return Optional.empty();
        }
        final URI address;
        try {
            address = new URI(url);
        } catch (final URISyntaxException malformed) {
            return Optional.empty();
        }
        final String path = address.getRawPath();
        final String projects = endpoint.apiBaseUrl() + "/projects/";
        final Matcher upload = UPLOAD.matcher(path);
        if (upload.matches()) {
            final String project = upload.group("id") != null ? upload.group("id") : encodedAgain(upload.group("project"));
            return Optional.of(projects + project + "/uploads/" + upload.group("secret") + "/" + upload.group("file"));
        }
        final Matcher job = JOB_ARTIFACTS.matcher(path);
        if (job.matches()) {
            final String file = job.group("file");
            return Optional.of(projects + encodedAgain(job.group("project")) + "/jobs/" + job.group("job") + "/artifacts"
                    + (file == null ? "" : "/" + file));
        }
        final Matcher latest = LATEST_ARTIFACTS.matcher(path);
        final String query = address.getRawQuery();
        if (latest.matches() && query != null && query.startsWith("job=")) {
            final String file = latest.group("file");
            return Optional.of(projects + encodedAgain(latest.group("project")) + "/jobs/artifacts/"
                    + encodedAgain(latest.group("ref")) + (file == null ? "/download" : "/raw/" + file) + "?" + query);
        }
        return Optional.empty();
    }

    /** Ein Stück eines Pfads als ein einziger Wert: Schrägstriche werden zu {@code %2F}. */
    private static String encodedAgain(
            final String encodedPath
    ) {
        return ForgeRequests.encode(URI.create("/" + encodedPath).getPath().substring(1));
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
