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

/** Prüft GitLab-Pipelines gegen einen Test-Server mit den Antwortformen der REST-API. */
public final class GitlabCiTest {

    private static final String TOKEN = "geheim";
    private static final ForgeProject PROJECT = new ForgeProject("gruppe/app", "42");
    private static final String PIPELINES = "/projects/42/pipelines";
    private static final String PIPELINE = "{\"id\":500,\"iid\":7,\"project_id\":42,\"status\":\"failed\",\"ref\":\"main\","
            + "\"sha\":\"abcdef0123456789\",\"name\":null,\"created_at\":\"2026-12-16T11:00:00.000+01:00\","
            + "\"updated_at\":\"2026-12-16T11:05:00.000+01:00\",\"web_url\":\"http://gitlab.invalid/gruppe/app/-/pipelines/500\"}";

    private FakeServer server;
    private AccountEndpoint endpoint;
    private final CiClient ci = CiClient.forProvider(ProviderType.GITLAB);

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        endpoint = new AccountEndpoint(ProviderType.GITLAB, "127.0.0.1", server.url());
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void pipelinesCarryBranchCommitResultAndTimes() throws Exception {
        server.on(PIPELINES, FakeServer.Reply.ok("[" + PIPELINE + ","
                + "{\"id\":501,\"status\":\"running\",\"ref\":\"refs/merge-requests/12/head\",\"name\":\"Nightly\"}]"));

        final List<CiRun> runs = ci.runs(endpoint, TOKEN, PROJECT);

        assertEquals("#7", runs.get(0).headline());
        assertEquals("main", runs.get(0).branch());
        assertEquals("abcdef0", runs.get(0).shortSha());
        assertEquals(CiStatus.FAILED, runs.get(0).status());
        assertEquals(Instant.parse("2026-12-16T10:05:00Z").toEpochMilli(), runs.get(0).updatedMillis());
        assertEquals("Nightly", runs.get(1).headline());
        assertEquals("!12", runs.get(1).branch());
        assertEquals(CiStatus.RUNNING, runs.get(1).status());
        assertEquals("geheim", server.requests().get(0).header("PRIVATE-TOKEN"));
        assertEquals(PIPELINES + "?per_page=30", server.requests().get(0).pathAndQuery());
    }

    @Test
    public void everyStatusOfGitlabHasAState() throws Exception {
        final String[][] cases = {
                {"created", "QUEUED"}, {"waiting_for_resource", "QUEUED"}, {"waiting_for_callback", "QUEUED"},
                {"preparing", "QUEUED"}, {"pending", "QUEUED"}, {"scheduled", "QUEUED"}, {"running", "RUNNING"},
                {"success", "PASSED"}, {"failed", "FAILED"}, {"canceling", "CANCELLED"}, {"canceled", "CANCELLED"},
                {"skipped", "SKIPPED"}, {"manual", "MANUAL"}, {"new_thing", "UNKNOWN"}};
        for (final String[] each : cases) {
            server.on(PIPELINES + "/1", FakeServer.Reply.ok("{\"id\":1,\"status\":\"" + each[0] + "\"}"));

            assertEquals(each[0], CiStatus.valueOf(each[1]), ci.run(endpoint, TOKEN, PROJECT, 1L).status());
        }
    }

    @Test
    public void alertsAskForFailedPipelinesByTheirLastChange() throws Exception {
        server.on(PIPELINES, FakeServer.Reply.ok("[" + PIPELINE + "]"));

        assertEquals(1, ci.failedRuns(endpoint, TOKEN, PROJECT).size());

        assertEquals(PIPELINES + "?status=failed&order_by=updated_at&per_page=30", server.requests().get(0).pathAndQuery());
    }

    @Test
    public void aRequestHasItsOwnPipelineList() throws Exception {
        server.on("/projects/42/merge_requests/12/pipelines", FakeServer.Reply.ok("[" + PIPELINE + "]"));

        final ForgeItem request = new ForgeItem(true, "gruppe/app", "42", 12L, "", "", "", false, 0L, "", "", "", "", false);

        assertEquals(500L, ci.requestRuns(endpoint, TOKEN, request).get(0).id());
    }

    @Test
    public void withoutANumberTheProjectIsNamedByItsPath() throws Exception {
        server.on("/projects/gruppe%2Fapp/pipelines", FakeServer.Reply.ok("[]"));

        assertTrue(ci.runs(endpoint, TOKEN, new ForgeProject("gruppe/app", "")).isEmpty());
    }

    @Test
    public void jobsAreSortedByStageOrderAndKnowWhetherTheyMayFail() throws Exception {
        server.on(PIPELINES + "/500/jobs", FakeServer.Reply.ok("["
                + "{\"id\":62,\"name\":\"deploy\",\"stage\":\"ship\",\"status\":\"manual\",\"allow_failure\":true},"
                + "{\"id\":61,\"name\":\"test\",\"stage\":\"check\",\"status\":\"failed\",\"allow_failure\":false,"
                + "\"started_at\":\"2026-12-16T10:00:00Z\",\"finished_at\":\"2026-12-16T10:00:30Z\",\"web_url\":\"http://x/61\"}]"));

        final List<CiJob> jobs = ci.jobs(endpoint, TOKEN, PROJECT, 500L);

        assertEquals("test", jobs.get(0).name());
        assertEquals("check", jobs.get(0).stage());
        assertEquals(30_000L, jobs.get(0).finishedMillis() - jobs.get(0).startedMillis());
        assertTrue(jobs.get(1).allowedToFail());
        assertEquals(CiStatus.MANUAL, jobs.get(1).status());
    }

    @Test
    public void theTraceIsPlainTextAndAForeignStorageGetsNoToken() throws Exception {
        try (FakeServer storage = new FakeServer()) {
            server.on("/projects/42/jobs/61/trace", FakeServer.Reply.ok("Running with gitlab-runner\n"));
            server.on("/projects/42/jobs/62/trace",
                    FakeServer.Reply.status(302, "", Map.of("Location", storage.url() + "/bucket/62")));
            storage.on("/bucket/62", FakeServer.Reply.ok("aus dem Speicher\n"));

            assertEquals("Running with gitlab-runner\n", log(61L));
            assertEquals("aus dem Speicher\n", log(62L));

            assertNull(storage.requests().get(0).header("PRIVATE-TOKEN"));
        }
    }

    @Test
    public void restartingUsesTheRetryOfPipelineAndJob() throws Exception {
        server.on("POST " + PIPELINES + "/500/retry", FakeServer.Reply.status(201, PIPELINE));
        server.on("POST /projects/42/jobs/61/retry", FakeServer.Reply.status(201, "{\"id\":63}"));

        ci.restartFailedJobs(endpoint, TOKEN, PROJECT, 500L);
        ci.restartJob(endpoint, TOKEN, PROJECT, 61L);

        assertEquals(List.of(PIPELINES + "/500/retry", "/projects/42/jobs/61/retry"),
                server.requests().stream().map(FakeServer.Recorded::pathAndQuery).toList());
    }

    @Test
    public void aJobThatCannotBeRetriedIsNotAQuestionOfRights() throws Exception {
        server.on("POST /projects/42/jobs/61/retry",
                FakeServer.Reply.status(403, "{\"message\":\"403 Forbidden - Job is not retryable\"}"));
        assertEquals(ForgeRefusedException.Reason.REJECTED, jobRefusal().reason());

        server.on("POST /projects/42/jobs/61/retry", FakeServer.Reply.status(403, "{\"message\":\"403 Forbidden\"}"));
        assertEquals(ForgeRefusedException.Reason.NO_PERMISSION, jobRefusal().reason());
    }

    @Test
    public void a401OnAWriteMeansMissingRightsAsLongAsReadingStillWorks() throws Exception {
        server.on("POST /projects/42/jobs/61/retry", FakeServer.Reply.status(401, "{\"message\":\"401 Unauthorized\"}"));
        server.on("/projects/42", FakeServer.Reply.ok("{\"id\":42}"));
        server.on("POST " + PIPELINES + "/500/retry", FakeServer.Reply.status(401, "{}"));
        server.on(PIPELINES + "/500", FakeServer.Reply.ok(PIPELINE));

        assertEquals(ForgeRefusedException.Reason.NO_PERMISSION, jobRefusal().reason());
        assertEquals(ForgeRefusedException.Reason.NO_PERMISSION, assertThrows(ForgeRefusedException.class,
                () -> ci.restartFailedJobs(endpoint, TOKEN, PROJECT, 500L)).reason());

        server.on("/projects/42", FakeServer.Reply.status(401, "{}"));
        assertEquals(ProviderException.Kind.UNAUTHORIZED,
                assertThrows(ProviderException.class, () -> ci.restartJob(endpoint, TOKEN, PROJECT, 61L)).kind());
    }

    private ForgeRefusedException jobRefusal() {
        return assertThrows(ForgeRefusedException.class, () -> ci.restartJob(endpoint, TOKEN, PROJECT, 61L));
    }

    private String log(
            final long job
    ) throws ProviderException {
        return new String(ci.log(endpoint, TOKEN, PROJECT, job, () -> false).orElseThrow().bytes(), StandardCharsets.UTF_8);
    }
}
