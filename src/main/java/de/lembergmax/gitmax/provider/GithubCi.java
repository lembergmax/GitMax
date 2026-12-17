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

/** {@link CiClient} für GitHub Actions, auch auf GitHub Enterprise. */
final class GithubCi implements CiClient {

    private static final String RUNS_QUERY = "per_page=30&exclude_pull_requests=true";

    @NonNull
    @Override
    public List<CiRun> runs(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        return list(GithubForge.repo(endpoint, project.path()) + "/actions/runs?" + RUNS_QUERY, token);
    }

    @NonNull
    @Override
    public List<CiRun> failedRuns(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project
    ) throws ProviderException {
        // Der Filter „failure“ ließe Zeitüberschreitungen und Läufe aus, die gar nicht starteten; deshalb alle beendeten.
        return list(GithubForge.repo(endpoint, project.path()) + "/actions/runs?status=completed&" + RUNS_QUERY, token)
                .stream()
                .filter(run -> run.status() == CiStatus.FAILED)
                .toList();
    }

    @NonNull
    @Override
    public List<CiRun> requestRuns(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeItem request
    ) throws ProviderException {
        if (request.headSha().isEmpty()) {
            return List.of();
        }
        return list(GithubForge.repo(endpoint, request.project()) + "/actions/runs?head_sha="
                + ForgeRequests.encode(request.headSha()) + "&" + RUNS_QUERY, token);
    }

    @NonNull
    @Override
    public CiRun run(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            final long runId
    ) throws ProviderException {
        final String context = "GitHub run";
        return parse(BaseProviderClient.parseObject(ForgeRequests.body(
                GithubForge.repo(endpoint, project.path()) + "/actions/runs/" + runId,
                GithubForge.headers(token), token, context), context));
    }

    @NonNull
    @Override
    public List<CiJob> jobs(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            final long runId
    ) throws ProviderException {
        final String context = "GitHub jobs";
        final JSONArray items = BaseProviderClient.parseObject(ForgeRequests.body(
                GithubForge.repo(endpoint, project.path()) + "/actions/runs/" + runId + "/jobs?per_page=" + ForgeRequests.PAGE,
                GithubForge.headers(token), token, context), context).optJSONArray("jobs");
        final List<CiJob> jobs = new ArrayList<>();
        for (int index = 0; items != null && index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null) {
                jobs.add(new CiJob(item.optLong("id"), Json.stringOr(item, "name", ""), "",
                        status(item.optString("status"), item.optString("conclusion")),
                        BaseProviderClient.parseMillis(Json.string(item, "started_at")),
                        BaseProviderClient.parseMillis(Json.string(item, "completed_at")), false,
                        Json.stringOr(item, "html_url", "")));
            }
        }
        jobs.sort(Comparator.comparingLong(CiJob::id));
        return jobs;
    }

    /** GitHub leitet auf einen Dateispeicher weiter; dorthin geht der Token nicht mit. */
    @NonNull
    @Override
    public Optional<LogTail> log(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            final long jobId,
            @NonNull final BooleanSupplier cancelled
    ) throws ProviderException {
        return CiRequests.log(GithubForge.repo(endpoint, project.path()) + "/actions/jobs/" + jobId + "/logs",
                GithubForge.headers(token), token, "GitHub job log", cancelled);
    }

    @Override
    public void restartFailedJobs(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            final long runId
    ) throws ProviderException, ForgeRefusedException {
        CiRequests.restart(GithubForge.repo(endpoint, project.path()) + "/actions/runs/" + runId + "/rerun-failed-jobs",
                GithubForge.headers(token), token, "GitHub rerun", () -> run(endpoint, token, project, runId));
    }

    private static List<CiRun> list(
            final String url,
            final String token
    ) throws ProviderException {
        final String context = "GitHub runs";
        final JSONArray items = BaseProviderClient.parseObject(
                ForgeRequests.body(url, GithubForge.headers(token), token, context), context).optJSONArray("workflow_runs");
        final List<CiRun> runs = new ArrayList<>();
        for (int index = 0; items != null && index < items.length(); index += 1) {
            final JSONObject item = items.optJSONObject(index);
            if (item != null) {
                runs.add(parse(item));
            }
        }
        return runs;
    }

    private static CiRun parse(
            final JSONObject item
    ) {
        return new CiRun(item.optLong("id"), item.optLong("run_number"), Json.stringOr(item, "name", ""),
                Json.stringOr(item, "display_title", ""), Json.stringOr(item, "head_branch", ""),
                Json.stringOr(item, "head_sha", ""), status(item.optString("status"), item.optString("conclusion")),
                BaseProviderClient.parseMillis(Json.string(item, "created_at")),
                BaseProviderClient.parseMillis(Json.string(item, "updated_at")), Json.stringOr(item, "html_url", ""));
    }

    private static CiStatus status(
            final String status,
            final String conclusion
    ) {
        if (!"completed".equals(status)) {
            return "in_progress".equals(status) ? CiStatus.RUNNING : CiStatus.QUEUED;
        }
        switch (conclusion) {
            case "success":
            case "neutral":
                return CiStatus.PASSED;
            case "failure":
            case "timed_out":
            case "startup_failure":
                return CiStatus.FAILED;
            case "cancelled":
                return CiStatus.CANCELLED;
            case "skipped":
            case "stale":
                return CiStatus.SKIPPED;
            case "action_required":
                return CiStatus.MANUAL;
            default:
                return CiStatus.UNKNOWN;
        }
    }
}
