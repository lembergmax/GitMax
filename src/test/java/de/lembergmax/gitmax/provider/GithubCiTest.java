package de.lembergmax.gitmax.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.domain.model.CiStatus;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ProviderType;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Prüft GitHub Actions gegen einen Test-Server mit den Antwortformen der REST-API. */
public final class GithubCiTest {

    private static final String TOKEN = "geheim";
    private static final ForgeProject PROJECT = new ForgeProject("max/app", "");
    private static final String RUNS = "/repos/max/app/actions/runs";
    private static final String RUN = "{\"id\":900,\"name\":\"CI\",\"display_title\":\"Fix the list\",\"run_number\":12,"
            + "\"run_attempt\":1,\"head_branch\":\"main\",\"head_sha\":\"0123456789abcdef\",\"status\":\"completed\","
            + "\"conclusion\":\"failure\",\"created_at\":\"2026-12-16T10:00:00Z\",\"updated_at\":\"2026-12-16T10:05:00Z\","
            + "\"html_url\":\"https://github.com/max/app/actions/runs/900\"}";

    private FakeServer server;
    private AccountEndpoint endpoint;
    private final CiClient ci = CiClient.forProvider(ProviderType.GITHUB);

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        endpoint = new AccountEndpoint(ProviderType.GITHUB, "127.0.0.1", server.url());
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void runsCarryBranchCommitResultAndTimes() throws Exception {
        server.on(RUNS, FakeServer.Reply.ok("{\"total_count\":1,\"workflow_runs\":[" + RUN + "]}"));

        final CiRun run = ci.runs(endpoint, TOKEN, PROJECT).get(0);

        assertEquals(900L, run.id());
        assertEquals(12L, run.number());
        assertEquals("CI", run.workflow());
        assertEquals("Fix the list", run.headline());
        assertEquals("main", run.branch());
        assertEquals("0123456", run.shortSha());
        assertEquals(CiStatus.FAILED, run.status());
        assertEquals(Instant.parse("2026-12-16T10:00:00Z").toEpochMilli(), run.createdMillis());
        assertEquals(Instant.parse("2026-12-16T10:05:00Z").toEpochMilli(), run.updatedMillis());
        assertEquals("https://github.com/max/app/actions/runs/900", run.webUrl());
        assertEquals(RUNS + "?per_page=30&exclude_pull_requests=true", server.requests().get(0).pathAndQuery());
        assertEquals("Bearer geheim", server.requests().get(0).header("Authorization"));
    }

    @Test
    public void everyResultOfGithubHasAState() throws Exception {
        final String[][] cases = {
                {"queued", "null", "QUEUED"}, {"waiting", "null", "QUEUED"}, {"in_progress", "null", "RUNNING"},
                {"completed", "\"success\"", "PASSED"}, {"completed", "\"neutral\"", "PASSED"},
                {"completed", "\"failure\"", "FAILED"}, {"completed", "\"timed_out\"", "FAILED"},
                {"completed", "\"startup_failure\"", "FAILED"}, {"completed", "\"cancelled\"", "CANCELLED"},
                {"completed", "\"skipped\"", "SKIPPED"}, {"completed", "\"stale\"", "SKIPPED"},
                {"completed", "\"action_required\"", "MANUAL"}, {"completed", "\"new_thing\"", "UNKNOWN"}};
        for (final String[] each : cases) {
            server.on(RUNS + "/1", FakeServer.Reply.ok("{\"id\":1,\"status\":\"" + each[0] + "\",\"conclusion\":" + each[1] + "}"));

            assertEquals(each[0] + " " + each[1], CiStatus.valueOf(each[2]), ci.run(endpoint, TOKEN, PROJECT, 1L).status());
        }
    }

    @Test
    public void onlyFailedRunsAmongTheFinishedOnesAreReturnedForAlerts() throws Exception {
        server.on(RUNS, FakeServer.Reply.ok("{\"workflow_runs\":[" + RUN + ",{\"id\":2,\"status\":\"completed\","
                + "\"conclusion\":\"success\"},{\"id\":3,\"status\":\"completed\",\"conclusion\":\"cancelled\"}]}"));

        final List<CiRun> failed = ci.failedRuns(endpoint, TOKEN, PROJECT);

        assertEquals(1, failed.size());
        assertEquals(900L, failed.get(0).id());
        assertTrue(server.requests().get(0).pathAndQuery().startsWith(RUNS + "?status=completed&"));
    }

    @Test
    public void theRunsOfARequestAreTheRunsOfItsHeadCommit() throws Exception {
        server.on(RUNS, FakeServer.Reply.ok("{\"workflow_runs\":[" + RUN + "]}"));

        assertEquals(1, ci.requestRuns(endpoint, TOKEN, request("abc123")).size());
        assertTrue(ci.requestRuns(endpoint, TOKEN, request("")).isEmpty());

        assertEquals(1, server.requests().size());
        assertTrue(server.requests().get(0).pathAndQuery().startsWith(RUNS + "?head_sha=abc123&"));
    }

    @Test
    public void jobsComeInTheOrderTheyWereCreated() throws Exception {
        server.on(RUNS + "/900/jobs", FakeServer.Reply.ok("{\"total_count\":2,\"jobs\":["
                + "{\"id\":32,\"name\":\"test\",\"status\":\"completed\",\"conclusion\":\"failure\","
                + "\"started_at\":\"2026-12-16T10:00:00Z\",\"completed_at\":\"2026-12-16T10:01:12Z\",\"html_url\":\"https://x/32\"},"
                + "{\"id\":31,\"name\":\"build\",\"status\":\"in_progress\",\"conclusion\":null}]}"));

        final List<CiJob> jobs = ci.jobs(endpoint, TOKEN, PROJECT, 900L);

        assertEquals("build", jobs.get(0).name());
        assertEquals(CiStatus.RUNNING, jobs.get(0).status());
        assertEquals(0L, jobs.get(0).finishedMillis());
        assertEquals("test", jobs.get(1).name());
        assertEquals(CiStatus.FAILED, jobs.get(1).status());
        assertEquals(72_000L, jobs.get(1).finishedMillis() - jobs.get(1).startedMillis());
    }

    @Test
    public void theLogComesFromAForeignStorageThatNeverSeesTheToken() throws Exception {
        try (FakeServer storage = new FakeServer()) {
            server.on("/repos/max/app/actions/jobs/32/logs",
                    FakeServer.Reply.status(302, "", Map.of("Location", storage.url() + "/logs/32?sig=x")));
            storage.on("/logs/32", FakeServer.Reply.ok("2026-12-16T10:00:00Z hallo\n"));

            final LogTail tail = ci.log(endpoint, TOKEN, PROJECT, 32L, () -> false).orElseThrow();

            assertEquals("2026-12-16T10:00:00Z hallo\n", new String(tail.bytes(), StandardCharsets.UTF_8));
            assertEquals("Bearer geheim", server.requests().get(0).header("Authorization"));
            assertNull(storage.requests().get(0).header("Authorization"));
        }
    }

    @Test
    public void onlyTheEndOfAHugeLogIsKept() throws Exception {
        final String body = "a".repeat(CiClient.LOG_BYTES) + "\nende\n";
        server.on("/repos/max/app/actions/jobs/32/logs", FakeServer.Reply.ok(body));

        final LogTail tail = ci.log(endpoint, TOKEN, PROJECT, 32L, () -> false).orElseThrow();

        assertEquals(CiClient.LOG_BYTES, tail.bytes().length);
        assertTrue(tail.cut());
    }

    @Test
    public void aMissingOrExpiredLogIsNotFoundAndARefusingStorageSaysNothingAboutTheToken() throws Exception {
        try (FakeServer storage = new FakeServer()) {
            server.on("/repos/max/app/actions/jobs/1/logs", FakeServer.Reply.status(404, "{\"message\":\"Not Found\"}"));
            server.on("/repos/max/app/actions/jobs/2/logs", FakeServer.Reply.status(410, "{}"));
            server.on("/repos/max/app/actions/jobs/3/logs", FakeServer.Reply.status(403, "{}"));
            server.on("/repos/max/app/actions/jobs/4/logs",
                    FakeServer.Reply.status(302, "", Map.of("Location", storage.url() + "/abgelaufen")));
            storage.on("/abgelaufen", FakeServer.Reply.status(401, "<Error/>"));

            assertEquals(ProviderException.Kind.NOT_FOUND, logFailure(1L));
            assertEquals(ProviderException.Kind.NOT_FOUND, logFailure(2L));
            assertEquals(ProviderException.Kind.FORBIDDEN, logFailure(3L));
            // Sonst gälte der Token des Kontos als abgelehnt.
            assertEquals(ProviderException.Kind.SERVER, logFailure(4L));
        }
    }

    @Test
    public void anUnreachableServerIsANetworkProblem() {
        server.close();

        assertEquals(ProviderException.Kind.NETWORK, logFailure(1L));
    }

    @Test
    public void restartingPostsToTheRunAndNeverFollows() throws Exception {
        server.on("POST " + RUNS + "/900/rerun-failed-jobs", FakeServer.Reply.status(201, "{}"));

        ci.restartFailedJobs(endpoint, TOKEN, PROJECT, 900L);

        assertEquals("POST", server.requests().get(0).method());
        assertEquals(RUNS + "/900/rerun-failed-jobs", server.requests().get(0).pathAndQuery());
    }

    @Test
    public void aTokenWithoutTheRightIsToldApartFromARunThatCannotBeRestarted() throws Exception {
        final String path = "POST " + RUNS + "/900/rerun-failed-jobs";
        server.on(path, FakeServer.Reply.status(403, "{\"message\":\"Resource not accessible by personal access token\"}"));
        assertEquals(ForgeRefusedException.Reason.NO_PERMISSION, refusal().reason());

        server.on(path, FakeServer.Reply.status(403, "{\"message\":\"This workflow is already running\"}"));
        final ForgeRefusedException running = refusal();
        assertEquals(ForgeRefusedException.Reason.REJECTED, running.reason());
        assertEquals("This workflow is already running", running.detail());

        server.on(path, FakeServer.Reply.status(422, "{\"message\":\"nein\"}"));
        assertEquals(ForgeRefusedException.Reason.REJECTED, refusal().reason());

        server.on(path, FakeServer.Reply.status(403, "{\"message\":\"You have exceeded a secondary rate limit, retry later\"}",
                Map.of("Retry-After", "60")));
        final ProviderException limited = assertThrows(ProviderException.class,
                () -> ci.restartFailedJobs(endpoint, TOKEN, PROJECT, 900L));
        assertEquals(ProviderException.Kind.RATE_LIMITED, limited.kind());
    }

    @Test
    public void theProjectPathIsEncodedPartByPart() throws Exception {
        server.on("/repos/max/a%20b/actions/runs", FakeServer.Reply.ok("{\"workflow_runs\":[]}"));

        assertTrue(ci.runs(endpoint, TOKEN, new ForgeProject("max/a b", "")).isEmpty());
    }

    @Test(expected = UnsupportedOperationException.class)
    public void githubRestartsFailedJobsOnlyTogether() throws Exception {
        ci.restartJob(endpoint, TOKEN, PROJECT, 32L);
    }

    private ForgeRefusedException refusal() {
        return assertThrows(ForgeRefusedException.class, () -> ci.restartFailedJobs(endpoint, TOKEN, PROJECT, 900L));
    }

    private ProviderException.Kind logFailure(
            final long job
    ) {
        return assertThrows(ProviderException.class, () -> ci.log(endpoint, TOKEN, PROJECT, job, () -> false)).kind();
    }

    private static ForgeItem request(
            final String sha
    ) {
        return new ForgeItem(true, "max/app", "", 5L, "t", "a", "", false, 0L, "", "feature", "main", sha, false);
    }
}
