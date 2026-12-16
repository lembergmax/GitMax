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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** {@link ForgeClient} für GitHub und GitHub Enterprise. */
final class GithubForge implements ForgeClient {

    private static final String REPOS_MARKER = "/repos/";

    @NonNull
    @Override
    public List<ForgeItem> openChangeRequests(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        final String context = "GitHub pulls";
        final JSONArray items = array(repo(endpoint, project.path()) + "/pulls?state=open&sort=updated&direction=desc&per_page="
                + ForgeRequests.PAGE, token, context);
        final List<ForgeItem> result = new ArrayList<>();
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null) {
                result.add(pull(item, project.path()));
            }
        }
        return result;
    }

    @NonNull
    @Override
    public List<ForgeItem> openIssues(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        final String context = "GitHub issues";
        final Http.Response response = ForgeRequests.send(repo(endpoint, project.path())
                + "/issues?state=open&sort=updated&direction=desc&per_page=" + ForgeRequests.PAGE, headers(token), token, context);
        if (response.status() == 410) {
            // Issues sind für dieses Repo abgeschaltet.
            return List.of();
        }
        if (!response.isSuccess()) {
            throw ProviderErrors.fromResponse(response, context, token);
        }
        final JSONArray items = BaseProviderClient.parseArray(response.body(), context);
        final List<ForgeItem> result = new ArrayList<>();
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            // Diese Liste enthält auch die Pull-Requests.
            if (item != null && !item.has("pull_request")) {
                result.add(issue(item, project.path(), false));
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
        for (final String query : List.of("is:pr is:open involves:" + login, "is:pr is:open user:" + login)) {
            final String context = "GitHub search";
            final String body = ForgeRequests.body(endpoint.apiBaseUrl() + "/search/issues?sort=updated&per_page="
                    + ForgeRequests.PAGE + "&q=" + ForgeRequests.encode(query), headers(token), token, context);
            final JSONArray items = BaseProviderClient.parseObject(body, context).optJSONArray("items");
            for (int index = 0; items != null && index < items.length(); index += 1) {
                final JSONObject item = items.optJSONObject(index);
                if (item == null) {
                    continue;
                }
                final String url = Json.stringOr(item, "repository_url", "");
                final int start = url.indexOf(REPOS_MARKER);
                if (start >= 0) {
                    final ForgeItem request = issue(item, url.substring(start + REPOS_MARKER.length()), true);
                    found.putIfAbsent(request.webUrl(), request);
                }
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
        final String context = "GitHub pull";
        final String repo = repo(endpoint, item.project());
        final JSONObject answer = BaseProviderClient.parseObject(
                ForgeRequests.body(repo + "/pulls/" + item.number(), headers(token), token, context), context);
        final ForgeItem full = pull(answer, item.project());
        final RequestState state = answer.optBoolean("merged") ? RequestState.MERGED
                : "closed".equals(answer.optString("state")) ? RequestState.CLOSED : RequestState.OPEN;
        return new ForgeDetails(full, ciState(repo, full.headSha(), token), state, blocker(answer), false);
    }

    private static MergeBlocker blocker(
            final JSONObject pull
    ) {
        switch (pull.optString("mergeable_state")) {
            case "dirty":
                return MergeBlocker.CONFLICT;
            case "blocked":
                return MergeBlocker.BLOCKED;
            case "behind":
                return MergeBlocker.BEHIND;
            case "draft":
                return MergeBlocker.DRAFT;
            case "unknown":
                return MergeBlocker.PENDING;
            default:
                // „clean“, „has_hooks“ und „unstable“ (nicht vorgeschriebene Prüfungen rot) lassen sich mergen.
                return MergeBlocker.NONE;
        }
    }

    @NonNull
    @Override
    public List<ForgeComment> comments(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeItem item
    ) throws ProviderException {
        final String repo = repo(endpoint, item.project());
        final String page = "?per_page=" + ForgeRequests.PAGE;
        final List<ForgeComment> result = new ArrayList<>();
        addComments(result, array(repo + "/issues/" + item.number() + "/comments" + page, token, "GitHub comments"));
        if (item.changeRequest()) {
            addReviews(result, array(repo + "/pulls/" + item.number() + "/reviews" + page, token, "GitHub reviews"));
            addComments(result, array(repo + "/pulls/" + item.number() + "/comments" + page, token, "GitHub code comments"));
        }
        result.sort(Comparator.comparingLong(ForgeComment::createdMillis));
        return result;
    }

    @NonNull
    @Override
    public ForgeSettings settings(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        final String context = "GitHub repo";
        final JSONObject answer = BaseProviderClient.parseObject(
                ForgeRequests.body(repo(endpoint, project.path()), headers(token), token, context), context);
        // Die Schalter fehlen, wenn das Token sie nicht sehen darf; dann entscheidet der Server beim Mergen.
        final List<MergeMethod> methods = new ArrayList<>();
        if (answer.optBoolean("allow_merge_commit", true)) {
            methods.add(MergeMethod.MERGE);
        }
        if (answer.optBoolean("allow_squash_merge", true)) {
            methods.add(MergeMethod.SQUASH);
        }
        if (answer.optBoolean("allow_rebase_merge", true)) {
            methods.add(MergeMethod.REBASE);
        }
        return new ForgeSettings(Json.stringOr(answer, "default_branch", ""),
                methods.isEmpty() ? List.of(MergeMethod.MERGE) : methods, answer.optBoolean("delete_branch_on_merge"));
    }

    @NonNull
    @Override
    public List<String> branches(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        final JSONArray items = array(repo(endpoint, project.path()) + "/branches?per_page=" + ForgeRequests.PAGE,
                token, "GitHub branches");
        final List<String> names = new ArrayList<>();
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null) {
                names.add(Json.stringOr(item, "name", ""));
            }
        }
        return names;
    }

    @NonNull
    @Override
    public Optional<String> branchHead(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            @NonNull final String branch
    ) throws ProviderException {
        final String context = "GitHub branch";
        final Http.Response response = ForgeRequests.send(repo(endpoint, project.path()) + "/git/ref/heads/" + path(branch),
                headers(token), token, context);
        if (response.status() == 404) {
            return Optional.empty();
        }
        if (!response.isSuccess()) {
            throw ProviderErrors.fromResponse(response, context, token);
        }
        final JSONObject target = BaseProviderClient.parseObject(response.body(), context).optJSONObject("object");
        return Optional.ofNullable(target == null ? null : Json.string(target, "sha"));
    }

    @NonNull
    @Override
    public ForgeItem create(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            @NonNull final NewChangeRequest request
    ) throws ProviderException, ForgeRefusedException {
        final String context = "GitHub create pull";
        final JSONObject body = new JSONObject();
        try {
            body.put("title", request.title());
            body.put("head", request.sourceBranch());
            body.put("base", request.targetBranch());
            body.put("body", request.description());
            body.put("draft", request.draft());
        } catch (final JSONException impossible) {
            throw ProviderErrors.malformed(context, impossible);
        }
        final Http.Response response = ForgeRequests.write("POST", repo(endpoint, project.path()) + "/pulls", headers(token),
                body.toString(), token, context);
        if (!response.isSuccess()) {
            throw ForgeRefusals.of(response, context, token, GithubForge::createRefusal);
        }
        return pull(BaseProviderClient.parseObject(response.body(), context), project.path());
    }

    private static ForgeRefusedException.Reason createRefusal(
            final int status,
            final String message
    ) {
        if (message.contains("already exists")) {
            return ForgeRefusedException.Reason.ALREADY_OPEN;
        }
        if (message.contains("no commits between")) {
            return ForgeRefusedException.Reason.NO_COMMITS;
        }
        if (message.contains("draft") && message.contains("not supported")) {
            return ForgeRefusedException.Reason.DRAFT_UNSUPPORTED;
        }
        if (message.contains("head invalid") || message.contains("base invalid")) {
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
        final String context = "GitHub comment";
        final JSONObject payload = new JSONObject();
        try {
            payload.put("body", body);
        } catch (final JSONException impossible) {
            throw ProviderErrors.malformed(context, impossible);
        }
        final Http.Response response = ForgeRequests.write("POST",
                repo(endpoint, item.project()) + "/issues/" + item.number() + "/comments", headers(token), payload.toString(),
                token, context);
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
        final String context = "GitHub merge";
        final JSONObject payload = new JSONObject();
        try {
            payload.put("sha", command.expectedSha());
            payload.put("merge_method", command.method().name().toLowerCase(Locale.ROOT));
        } catch (final JSONException impossible) {
            throw ProviderErrors.malformed(context, impossible);
        }
        final String repo = repo(endpoint, item.project());
        final Http.Response response = ForgeRequests.write("PUT", repo + "/pulls/" + item.number() + "/merge", headers(token),
                payload.toString(), token, context);
        if (!response.isSuccess()) {
            throw ForgeRefusals.of(response, context, token, GithubForge::mergeRefusal);
        }
        return command.deleteSourceBranch() ? deleteSourceBranch(repo, item, token) : BranchCleanup.NONE;
    }

    private static ForgeRefusedException.Reason mergeRefusal(
            final int status,
            final String message
    ) {
        if (status == 409 || message.contains("head branch was modified")) {
            return ForgeRefusedException.Reason.HEAD_CHANGED;
        }
        if (status == 405) {
            // „Merge commits are not allowed on this repository.“, ebenso für Squash und Rebase.
            return message.contains("not allowed on this repository")
                    ? ForgeRefusedException.Reason.METHOD_NOT_ALLOWED : ForgeRefusedException.Reason.NOT_MERGEABLE;
        }
        return ForgeRefusedException.Reason.REJECTED;
    }

    /**
     * Läuft nach dem Merge und wirft deshalb nie: Gemergt ist gemergt. Ein Branch, den es schon nicht mehr gibt, gilt als
     * gelöscht.
     */
    private static BranchCleanup deleteSourceBranch(
            final String repo,
            final ForgeItem item,
            final String token
    ) {
        if (item.fromFork() || item.sourceBranch().isEmpty() || item.sourceBranch().equals(item.targetBranch())) {
            return BranchCleanup.FAILED;
        }
        try {
            final Http.Response response = ForgeRequests.write("DELETE", repo + "/git/refs/heads/" + path(item.sourceBranch()),
                    headers(token), "", token, "GitHub delete branch");
            final boolean gone = response.isSuccess()
                    || response.status() == 422 && response.body().contains("Reference does not exist");
            return gone ? BranchCleanup.DELETED : BranchCleanup.FAILED;
        } catch (final ProviderException unreachable) {
            return BranchCleanup.FAILED;
        }
    }

    private static void addComments(
            final List<ForgeComment> into,
            final JSONArray items
    ) {
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null) {
                into.add(new ForgeComment(login(item), Json.stringOr(item, "body", ""),
                        BaseProviderClient.parseMillis(Json.string(item, "created_at")), ForgeComment.Kind.COMMENT,
                        Json.stringOr(item, "path", "")));
            }
        }
    }

    /** Eine Review ohne Urteil und ohne Text ist nur die Hülle ihrer Kommentare im Code und wird ausgelassen. */
    private static void addReviews(
            final List<ForgeComment> into,
            final JSONArray items
    ) {
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item == null) {
                continue;
            }
            final String state = Json.stringOr(item, "state", "");
            final ForgeComment.Kind kind = state.equals("APPROVED") ? ForgeComment.Kind.APPROVED
                    : state.equals("CHANGES_REQUESTED") ? ForgeComment.Kind.CHANGES_REQUESTED : ForgeComment.Kind.COMMENT;
            final String body = Json.stringOr(item, "body", "");
            if (kind != ForgeComment.Kind.COMMENT || !body.isEmpty()) {
                into.add(new ForgeComment(login(item), body,
                        BaseProviderClient.parseMillis(Json.string(item, "submitted_at")), kind, ""));
            }
        }
    }

    /**
     * Actions meldet sich über Check-Läufe, ältere Dienste über Status; beides zählt. Rot, sobald etwas scheiterte, sonst
     * „läuft“, solange etwas offen ist.
     */
    private static CiState ciState(
            final String repo,
            final String sha,
            final String token
    ) {
        try {
            boolean failed = false;
            boolean running = false;
            boolean passed = false;
            final String context = "GitHub checks";
            final JSONArray runs = BaseProviderClient.parseObject(ForgeRequests.body(repo + "/commits/" + sha
                    + "/check-runs?per_page=" + ForgeRequests.PAGE, headers(token), token, context), context)
                    .optJSONArray("check_runs");
            for (int index = 0; runs != null && index < runs.length(); index += 1) {
                final JSONObject run = runs.optJSONObject(index);
                if (run == null) {
                    continue;
                }
                if (!"completed".equals(run.optString("status"))) {
                    running = true;
                    continue;
                }
                final String conclusion = run.optString("conclusion");
                if (List.of("failure", "timed_out", "action_required", "startup_failure").contains(conclusion)) {
                    failed = true;
                } else if ("success".equals(conclusion)) {
                    passed = true;
                }
            }
            final JSONObject combined = BaseProviderClient.parseObject(
                    ForgeRequests.body(repo + "/commits/" + sha + "/status", headers(token), token, context), context);
            // Ohne einen einzigen Status meldet GitHub trotzdem „pending“.
            if (combined.optInt("total_count") > 0) {
                final String state = combined.optString("state");
                failed |= state.equals("failure") || state.equals("error");
                running |= state.equals("pending");
                passed |= state.equals("success");
            }
            if (failed) {
                return CiState.FAILED;
            }
            if (running) {
                return CiState.RUNNING;
            }
            return passed ? CiState.PASSED : CiState.NONE;
        } catch (final ProviderException refused) {
            return CiState.UNKNOWN;
        }
    }

    private static ForgeItem pull(
            final JSONObject item,
            final String project
    ) {
        final JSONObject head = item.optJSONObject("head");
        final JSONObject base = item.optJSONObject("base");
        final JSONObject headRepo = head == null ? null : head.optJSONObject("repo");
        final JSONObject baseRepo = base == null ? null : base.optJSONObject("repo");
        // Ein gelöschtes Fork-Repo liefert kein „repo“; es gilt wie ein fremdes.
        final boolean fork = headRepo == null || baseRepo == null
                || !Json.stringOr(headRepo, "full_name", "").equalsIgnoreCase(Json.stringOr(baseRepo, "full_name", " "));
        return new ForgeItem(true, project, "", item.optLong("number"), Json.stringOr(item, "title", ""), login(item),
                Json.stringOr(item, "body", ""), item.optBoolean("draft"),
                BaseProviderClient.parseMillis(Json.string(item, "created_at")), Json.stringOr(item, "html_url", ""),
                head == null ? "" : Json.stringOr(head, "ref", ""), base == null ? "" : Json.stringOr(base, "ref", ""),
                head == null ? "" : Json.stringOr(head, "sha", ""), fork);
    }

    private static ForgeItem issue(
            final JSONObject item,
            final String project,
            final boolean changeRequest
    ) {
        return new ForgeItem(changeRequest, project, "", item.optLong("number"), Json.stringOr(item, "title", ""), login(item),
                Json.stringOr(item, "body", ""), item.optBoolean("draft"),
                BaseProviderClient.parseMillis(Json.string(item, "created_at")), Json.stringOr(item, "html_url", ""),
                "", "", "", false);
    }

    private static String login(
            final JSONObject item
    ) {
        final JSONObject user = item.optJSONObject("user");
        return user == null ? "" : Json.stringOr(user, "login", "");
    }

    private static JSONArray array(
            final String url,
            final String token,
            final String context
    ) throws ProviderException {
        return BaseProviderClient.parseArray(ForgeRequests.body(url, headers(token), token, context), context);
    }

    private static String repo(
            final AccountEndpoint endpoint,
            final String project
    ) {
        return endpoint.apiBaseUrl() + "/repos/" + path(project);
    }

    /** Jeder Teil einzeln verschlüsselt, die Schrägstriche bleiben. */
    private static String path(
            final String value
    ) {
        final StringBuilder path = new StringBuilder();
        for (final String segment : value.split("/")) {
            path.append(path.length() == 0 ? "" : "/").append(ForgeRequests.encode(segment));
        }
        return path.toString();
    }

    private static Map<String, String> headers(
            final String token
    ) {
        return Map.of(
                "Authorization", "Bearer " + token,
                "Accept", "application/vnd.github+json",
                "X-GitHub-Api-Version", "2022-11-28");
    }
}
