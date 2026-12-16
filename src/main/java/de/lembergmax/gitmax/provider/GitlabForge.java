package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CiState;
import de.lembergmax.gitmax.domain.model.ForgeComment;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@link ForgeClient} für GitLab, öffentlich und selbst gehostet. */
final class GitlabForge implements ForgeClient {

    @NonNull
    @Override
    public List<ForgeItem> openChangeRequests(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        return requests(array(project(endpoint, project) + "/merge_requests?state=opened&order_by=updated_at&per_page="
                + ForgeRequests.PAGE, token, "GitLab merge requests"), project.path());
    }

    @NonNull
    @Override
    public List<ForgeItem> openIssues(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        final JSONArray items = array(project(endpoint, project) + "/issues?state=opened&order_by=updated_at&per_page="
                + ForgeRequests.PAGE, token, "GitLab issues");
        final List<ForgeItem> result = new ArrayList<>();
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null) {
                result.add(item(item, project.path(), false));
            }
        }
        return result;
    }

    @NonNull
    @Override
    public List<ForgeItem> myChangeRequests(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final String login
    ) throws ProviderException {
        final Map<String, ForgeItem> found = new LinkedHashMap<>();
        for (final String filter : List.of("scope=created_by_me", "scope=assigned_to_me",
                "scope=all&reviewer_username=" + ForgeRequests.encode(login))) {
            final JSONArray items = array(endpoint.apiBaseUrl() + "/merge_requests?state=opened&order_by=updated_at&per_page="
                    + ForgeRequests.PAGE + "&" + filter, token, "GitLab my merge requests");
            for (final ForgeItem request : requests(items, "")) {
                found.putIfAbsent(request.webUrl(), request);
            }
        }
        return new ArrayList<>(found.values());
    }

    @NonNull
    @Override
    public ForgeDetails details(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeItem item
    ) throws ProviderException {
        final String context = "GitLab merge request";
        final JSONObject full = BaseProviderClient.parseObject(ForgeRequests.body(
                project(endpoint, item) + "/merge_requests/" + item.number(), headers(token), token, context), context);
        return new ForgeDetails(item(full, item.project(), true), ciState(full.optJSONObject("head_pipeline")));
    }

    @NonNull
    @Override
    public List<ForgeComment> comments(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeItem item
    ) throws ProviderException {
        final JSONArray notes = array(project(endpoint, item) + (item.changeRequest() ? "/merge_requests/" : "/issues/")
                + item.number() + "/notes?sort=asc&order_by=created_at&per_page=" + ForgeRequests.PAGE, token, "GitLab notes");
        final List<ForgeComment> result = new ArrayList<>();
        for (int index = 0; index < notes.length(); index += 1) {
            final JSONObject note = notes.optJSONObject(index);
            // Systemnotizen („added 1 commit“) gehören nicht zum Gespräch.
            if (note == null || note.optBoolean("system")) {
                continue;
            }
            final JSONObject position = note.optJSONObject("position");
            result.add(new ForgeComment(author(note), Json.stringOr(note, "body", ""),
                    BaseProviderClient.parseMillis(Json.string(note, "created_at")), ForgeComment.Kind.COMMENT,
                    position == null ? "" : Json.stringOr(position, "new_path", "")));
        }
        return result;
    }

    private static List<ForgeItem> requests(
            final JSONArray items,
            final String project
    ) {
        final List<ForgeItem> result = new ArrayList<>();
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null) {
                result.add(item(item, project.isEmpty() ? pathOf(item) : project, true));
            }
        }
        return result;
    }

    /** Aus {@code references.full} ({@code gruppe/projekt!12}) der Pfad des Projekts. */
    private static String pathOf(
            final JSONObject item
    ) {
        final JSONObject references = item.optJSONObject("references");
        final String full = references == null ? "" : Json.stringOr(references, "full", "");
        final int mark = full.lastIndexOf('!');
        return mark < 0 ? full : full.substring(0, mark);
    }

    private static ForgeItem item(
            final JSONObject item,
            final String project,
            final boolean changeRequest
    ) {
        final long source = item.optLong("source_project_id");
        return new ForgeItem(changeRequest, project, item.optLong("project_id") > 0L ? String.valueOf(item.optLong("project_id")) : "",
                item.optLong("iid"), Json.stringOr(item, "title", ""), author(item), Json.stringOr(item, "description", ""),
                item.optBoolean("draft") || item.optBoolean("work_in_progress"),
                BaseProviderClient.parseMillis(Json.string(item, "created_at")), Json.stringOr(item, "web_url", ""),
                Json.stringOr(item, "source_branch", ""), Json.stringOr(item, "target_branch", ""), Json.stringOr(item, "sha", ""),
                changeRequest && source != item.optLong("target_project_id"));
    }

    private static CiState ciState(
            final JSONObject pipeline
    ) {
        if (pipeline == null) {
            return CiState.NONE;
        }
        switch (pipeline.optString("status")) {
            case "success":
                return CiState.PASSED;
            case "failed":
                return CiState.FAILED;
            case "created":
            case "waiting_for_resource":
            case "preparing":
            case "pending":
            case "running":
            case "scheduled":
                return CiState.RUNNING;
            default:
                return CiState.NONE;
        }
    }

    private static String author(
            final JSONObject item
    ) {
        final JSONObject author = item.optJSONObject("author");
        return author == null ? "" : Json.stringOr(author, "username", "");
    }

    private static JSONArray array(
            final String url,
            final String token,
            final String context
    ) throws ProviderException {
        return BaseProviderClient.parseArray(ForgeRequests.body(url, headers(token), token, context), context);
    }

    /**
     * Die Nummer, wenn bekannt: Manche vorgeschalteten Proxys entschlüsseln {@code %2F} im Pfad und finden das Projekt dann
     * nicht.
     */
    private static String project(
            final AccountEndpoint endpoint,
            final ForgeProject project
    ) {
        return endpoint.apiBaseUrl() + "/projects/"
                + (project.id().isEmpty() ? ForgeRequests.encode(project.path()) : ForgeRequests.encode(project.id()));
    }

    private static String project(
            final AccountEndpoint endpoint,
            final ForgeItem item
    ) {
        return project(endpoint, new ForgeProject(item.project(), item.projectId()));
    }

    private static Map<String, String> headers(
            final String token
    ) {
        return Map.of(
                "PRIVATE-TOKEN", token,
                "Accept", "application/json");
    }
}
