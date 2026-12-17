package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.BranchCleanup;
import de.lembergmax.gitmax.domain.model.CiState;
import de.lembergmax.gitmax.domain.model.ForgeComment;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ForgeSettings;
import de.lembergmax.gitmax.domain.model.MergeBlocker;
import de.lembergmax.gitmax.domain.model.MergeCommand;
import de.lembergmax.gitmax.domain.model.MergeMethod;
import de.lembergmax.gitmax.domain.model.NewChangeRequest;
import de.lembergmax.gitmax.domain.model.RequestState;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** {@link ForgeClient} für GitLab, öffentlich und selbst gehostet. */
final class GitlabForge implements ForgeClient {

    /** So beginnt ein Titel, den GitLab als Entwurf führt. */
    private static final String DRAFT_PREFIX = "Draft: ";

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
        final RequestState state;
        switch (full.optString("state")) {
            case "merged":
                state = RequestState.MERGED;
                break;
            case "closed":
                state = RequestState.CLOSED;
                break;
            default:
                state = RequestState.OPEN;
                break;
        }
        return new ForgeDetails(item(full, item.project(), true), ciState(full.optJSONObject("head_pipeline")), state,
                blocker(full), full.optBoolean("force_remove_source_branch"));
    }

    private static MergeBlocker blocker(
            final JSONObject request
    ) {
        switch (request.optString("detailed_merge_status")) {
            case "":
                // Ältere Server kennen nur diese beiden Angaben.
                return request.optBoolean("has_conflicts") || "cannot_be_merged".equals(request.optString("merge_status"))
                        ? MergeBlocker.CONFLICT : MergeBlocker.NONE;
            case "mergeable":
                return MergeBlocker.NONE;
            case "conflict":
                return MergeBlocker.CONFLICT;
            case "ci_must_pass":
            case "ci_still_running":
            case "status_checks_must_pass":
            case "security_policy_pipeline_check":
            case "security_policy_violations":
                return MergeBlocker.CHECKS;
            case "not_approved":
            case "requested_changes":
            case "discussions_not_resolved":
                return MergeBlocker.REVIEW;
            case "need_rebase":
                return MergeBlocker.BEHIND;
            case "draft_status":
                return MergeBlocker.DRAFT;
            case "checking":
            case "unchecked":
            case "preparing":
            case "approvals_syncing":
                return MergeBlocker.PENDING;
            default:
                return MergeBlocker.BLOCKED;
        }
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

    @NonNull
    @Override
    public ForgeSettings settings(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        final String context = "GitLab project";
        final JSONObject answer = BaseProviderClient.parseObject(
                ForgeRequests.body(project(endpoint, project), headers(token), token, context), context);
        final String squash = answer.optString("squash_option");
        final List<MergeMethod> methods = new ArrayList<>();
        if ("always".equals(squash)) {
            methods.add(MergeMethod.SQUASH);
        } else {
            // Wie gemergt wird, legt das Projekt fest; bei „ff“ gibt es keinen Merge-Commit.
            methods.add("ff".equals(answer.optString("merge_method")) ? MergeMethod.REBASE : MergeMethod.MERGE);
            if (!"never".equals(squash)) {
                methods.add(MergeMethod.SQUASH);
            }
        }
        return new ForgeSettings(Json.stringOr(answer, "default_branch", ""), methods, false);
    }

    @NonNull
    @Override
    public List<String> branches(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        return names(array(project(endpoint, project) + "/repository/branches?per_page=" + ForgeRequests.PAGE,
                token, "GitLab branches"));
    }

    @NonNull
    @Override
    public Optional<String> branchHead(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            @NonNull final String branch
    ) throws ProviderException {
        // Gesucht statt im Pfad genannt: Proxys, die %2F entschlüsseln, fänden sonst keinen Branch mit Schrägstrich.
        final JSONArray items = array(project(endpoint, project) + "/repository/branches?per_page=" + ForgeRequests.PAGE
                + "&search=" + ForgeRequests.encode("^" + branch), token, "GitLab branch");
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null && branch.equals(Json.string(item, "name"))) {
                final JSONObject commit = item.optJSONObject("commit");
                return Optional.ofNullable(commit == null ? null : Json.string(commit, "id"));
            }
        }
        return Optional.empty();
    }

    @NonNull
    @Override
    public ForgeItem create(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            @NonNull final NewChangeRequest request
    ) throws ProviderException, ForgeRefusedException {
        final String context = "GitLab create merge request";
        final boolean prefix = request.draft()
                && !request.title().regionMatches(true, 0, DRAFT_PREFIX, 0, DRAFT_PREFIX.length() - 1);
        final JSONObject body = new JSONObject();
        try {
            body.put("source_branch", request.sourceBranch());
            body.put("target_branch", request.targetBranch());
            body.put("title", prefix ? DRAFT_PREFIX + request.title() : request.title());
            body.put("description", request.description());
        } catch (final JSONException impossible) {
            throw ProviderErrors.malformed(context, impossible);
        }
        final Http.Response response = ForgeRequests.write("POST", project(endpoint, project) + "/merge_requests",
                headers(token), body.toString(), token, context);
        if (!response.isSuccess()) {
            throw ForgeRefusals.of(response, context, token, GitlabForge::createRefusal);
        }
        return item(BaseProviderClient.parseObject(response.body(), context), project.path(), true);
    }

    private static ForgeRefusedException.Reason createRefusal(
            final int status,
            final String message
    ) {
        if (message.contains("already exists")) {
            return ForgeRefusedException.Reason.ALREADY_OPEN;
        }
        if (message.contains("branch") && (message.contains("not exist") || message.contains("is invalid")
                || message.contains("not found"))) {
            return ForgeRefusedException.Reason.BRANCH_UNKNOWN;
        }
        return ForgeRefusedException.Reason.REJECTED;
    }

    @Override
    public void comment(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeItem item,
            @NonNull final String body
    ) throws ProviderException, ForgeRefusedException {
        final String context = "GitLab note";
        final JSONObject payload = new JSONObject();
        try {
            payload.put("body", body);
        } catch (final JSONException impossible) {
            throw ProviderErrors.malformed(context, impossible);
        }
        final Http.Response response = ForgeRequests.write("POST",
                project(endpoint, item) + (item.changeRequest() ? "/merge_requests/" : "/issues/") + item.number() + "/notes",
                headers(token), payload.toString(), token, context);
        if (!response.isSuccess()) {
            throw ForgeRefusals.of(response, context, token, (status, message) -> ForgeRefusedException.Reason.REJECTED);
        }
    }

    @NonNull
    @Override
    public BranchCleanup merge(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeItem item,
            @NonNull final MergeCommand command
    ) throws ProviderException, ForgeRefusedException {
        final String context = "GitLab merge";
        // Der Branch eines fremden Projekts wird nie angerührt.
        final boolean delete = command.deleteSourceBranch() && !item.fromFork();
        final JSONObject payload = new JSONObject();
        try {
            payload.put("sha", command.expectedSha());
            payload.put("squash", command.method() == MergeMethod.SQUASH);
            payload.put("should_remove_source_branch", delete);
        } catch (final JSONException impossible) {
            throw ProviderErrors.malformed(context, impossible);
        }
        final Http.Response response = ForgeRequests.write("PUT",
                project(endpoint, item) + "/merge_requests/" + item.number() + "/merge", headers(token), payload.toString(),
                token, context);
        if (response.status() == 401) {
            // GitLab antwortet so auch, wenn nur das Recht zum Mergen fehlt. Lässt sich der Request noch lesen, ist das Token
            // gültig; sonst wirft das Lesen die Ablehnung des Tokens.
            details(endpoint, token, item);
            throw new ForgeRefusedException(ForgeRefusedException.Reason.NO_PERMISSION, context,
                    ForgeRefusals.detail(response.body(), token));
        }
        if (!response.isSuccess()) {
            throw ForgeRefusals.of(response, context, token, GitlabForge::mergeRefusal);
        }
        if (!command.deleteSourceBranch()) {
            return BranchCleanup.NONE;
        }
        return delete ? BranchCleanup.REQUESTED : BranchCleanup.FAILED;
    }

    private static ForgeRefusedException.Reason mergeRefusal(
            final int status,
            final String message
    ) {
        switch (status) {
            case 405:
            case 406:
            case 422:
                return ForgeRefusedException.Reason.NOT_MERGEABLE;
            case 409:
                return ForgeRefusedException.Reason.HEAD_CHANGED;
            default:
                return ForgeRefusedException.Reason.REJECTED;
        }
    }

    private static List<String> names(
            final JSONArray items
    ) {
        final List<String> names = new ArrayList<>();
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null) {
                names.add(Json.stringOr(item, "name", ""));
            }
        }
        return names;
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
