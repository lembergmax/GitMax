package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.domain.model.CiStatus;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@link CiClient} für GitLab-Pipelines, öffentlich und selbst gehostet. */
final class GitlabCi implements CiClient {

    private static final String PAGE_QUERY = "per_page=30";

    /** Der Ref, unter dem Pipelines eines Merge-Requests laufen. */
    private static final Pattern MERGE_REQUEST_REF = Pattern.compile("refs/merge-requests/([0-9]+)/(?:head|merge|train)");

    @NonNull
    @Override
    public List<CiRun> runs(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        return list(GitlabForge.project(endpoint, project) + "/pipelines?" + PAGE_QUERY, token);
    }

    @NonNull
    @Override
    public List<CiRun> failedRuns(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        return list(GitlabForge.project(endpoint, project) + "/pipelines?status=failed&order_by=updated_at&" + PAGE_QUERY, token);
    }

    @NonNull
    @Override
    public List<CiRun> requestRuns(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeItem request
    ) throws ProviderException {
        return list(GitlabForge.project(endpoint, new ForgeProject(request.project(), request.projectId()))
                + "/merge_requests/" + request.number() + "/pipelines?" + PAGE_QUERY, token);
    }

    @NonNull
    @Override
    public CiRun run(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            final long runId
    ) throws ProviderException {
        final String context = "GitLab pipeline";
        return parse(BaseProviderClient.parseObject(ForgeRequests.body(
                GitlabForge.project(endpoint, project) + "/pipelines/" + runId, GitlabForge.headers(token), token, context),
                context));
    }

    @NonNull
    @Override
    public List<CiJob> jobs(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            final long runId
    ) throws ProviderException {
        final String context = "GitLab jobs";
        final JSONArray items = BaseProviderClient.parseArray(ForgeRequests.body(
                GitlabForge.project(endpoint, project) + "/pipelines/" + runId + "/jobs?per_page=" + ForgeRequests.PAGE,
                GitlabForge.headers(token), token, context), context);
        final List<CiJob> jobs = new ArrayList<>();
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null) {
                jobs.add(new CiJob(item.optLong("id"), Json.stringOr(item, "name", ""), Json.stringOr(item, "stage", ""),
                        status(item.optString("status")), BaseProviderClient.parseMillis(Json.string(item, "started_at")),
                        BaseProviderClient.parseMillis(Json.string(item, "finished_at")), item.optBoolean("allow_failure"),
                        Json.stringOr(item, "web_url", "")));
            }
        }
        // GitLab liefert die neuesten zuerst; nach Nummer entspricht die Reihenfolge den Stufen.
        jobs.sort(Comparator.comparingLong(CiJob::id));
        return jobs;
    }

    @NonNull
    @Override
    public Optional<LogTail> log(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            final long jobId,
            @NonNull final BooleanSupplier cancelled
    ) throws ProviderException {
        return CiRequests.log(GitlabForge.project(endpoint, project) + "/jobs/" + jobId + "/trace",
                GitlabForge.headers(token), token, "GitLab job log", cancelled);
    }

    @Override
    public void restartFailedJobs(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            final long runId
    ) throws ProviderException, ForgeRefusedException {
        CiRequests.restart(GitlabForge.project(endpoint, project) + "/pipelines/" + runId + "/retry",
                GitlabForge.headers(token), token, "GitLab retry pipeline", () -> run(endpoint, token, project, runId));
    }

    @Override
    public void restartJob(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            final long jobId
    ) throws ProviderException, ForgeRefusedException {
        CiRequests.restart(GitlabForge.project(endpoint, project) + "/jobs/" + jobId + "/retry", GitlabForge.headers(token),
                token, "GitLab retry job", () -> ForgeRequests.body(GitlabForge.project(endpoint, project),
                        GitlabForge.headers(token), token, "GitLab project"));
    }

    private static List<CiRun> list(
            final String url,
            final String token
    ) throws ProviderException {
        final String context = "GitLab pipelines";
        final JSONArray items = BaseProviderClient.parseArray(
                ForgeRequests.body(url, GitlabForge.headers(token), token, context), context);
        final List<CiRun> runs = new ArrayList<>();
        for (int index = 0; index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null) {
                runs.add(parse(item));
            }
        }
        return runs;
    }

    /** Die Liste nennt keinen Commit-Titel; überschrieben wird eine Pipeline dann mit ihrem Namen oder ihrer Nummer. */
    private static CiRun parse(
            final JSONObject item
    ) {
        final long iid = item.optLong("iid");
        return new CiRun(item.optLong("id"), iid, Json.stringOr(item, "name", ""), "", branch(Json.stringOr(item, "ref", "")),
                Json.stringOr(item, "sha", ""), status(item.optString("status")),
                BaseProviderClient.parseMillis(Json.string(item, "created_at")),
                BaseProviderClient.parseMillis(Json.string(item, "updated_at")), Json.stringOr(item, "web_url", ""));
    }

    /** Ein Ref eines Merge-Requests erscheint wie in der Weboberfläche als {@code !12}. */
    private static String branch(
            final String ref
    ) {
        final Matcher request = MERGE_REQUEST_REF.matcher(ref);
        return request.matches() ? "!" + request.group(1) : ref;
    }

    private static CiStatus status(
            final String status
    ) {
        switch (status) {
            case "success":
                return CiStatus.PASSED;
            case "failed":
                return CiStatus.FAILED;
            case "canceled":
            case "canceling":
                return CiStatus.CANCELLED;
            case "skipped":
                return CiStatus.SKIPPED;
            case "manual":
                return CiStatus.MANUAL;
            case "running":
                return CiStatus.RUNNING;
            case "created":
            case "waiting_for_resource":
            case "waiting_for_callback":
            case "preparing":
            case "pending":
            case "scheduled":
                return CiStatus.QUEUED;
            default:
                return CiStatus.UNKNOWN;
        }
    }
}
