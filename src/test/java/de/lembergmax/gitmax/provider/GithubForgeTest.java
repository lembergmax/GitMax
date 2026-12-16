package de.lembergmax.gitmax.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CiState;
import de.lembergmax.gitmax.domain.model.ForgeComment;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ProviderType;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

public final class GithubForgeTest {

    private static final String TOKEN = "geheim";
    private static final ForgeProject PROJECT = new ForgeProject("max/app", "");
    private static final String PULL = "{\"number\":18,\"title\":\"Update check\",\"draft\":true,\"created_at\":\"2026-12-16T12:00:00Z\","
            + "\"html_url\":\"https://github.com/max/app/pull/18\",\"body\":\"Text\",\"user\":{\"login\":\"max\"},"
            + "\"head\":{\"ref\":\"feature/x\",\"sha\":\"abc\",\"repo\":{\"full_name\":\"max/app\"}},"
            + "\"base\":{\"ref\":\"main\",\"repo\":{\"full_name\":\"max/app\"}}}";

    private FakeServer server;
    private AccountEndpoint endpoint;
    private final ForgeClient forge = ForgeClient.forProvider(ProviderType.GITHUB);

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
    public void pullRequestsCarryBranchesAndTellForksApart() throws Exception {
        final String fork = PULL.replace("\"number\":18", "\"number\":19")
                .replace("\"sha\":\"abc\",\"repo\":{\"full_name\":\"max/app\"}", "\"sha\":\"def\",\"repo\":{\"full_name\":\"anna/app\"}");
        final String gone = PULL.replace("\"number\":18", "\"number\":20")
                .replace("\"sha\":\"abc\",\"repo\":{\"full_name\":\"max/app\"}", "\"sha\":\"ghi\",\"repo\":null");
        server.on("/repos/max/app/pulls", FakeServer.Reply.ok("[" + PULL + "," + fork + "," + gone + "]"));

        final List<ForgeItem> pulls = forge.openChangeRequests(endpoint, TOKEN, PROJECT);

        final ForgeItem first = pulls.get(0);
        assertTrue(first.changeRequest());
        assertEquals(18L, first.number());
        assertEquals("max/app", first.project());
        assertEquals("feature/x", first.sourceBranch());
        assertEquals("main", first.targetBranch());
        assertEquals("abc", first.headSha());
        assertTrue(first.draft());
        assertEquals("max", first.author());
        assertFalse(first.fromFork());
        assertTrue(pulls.get(1).fromFork());
        assertTrue(pulls.get(2).fromFork());
        assertEquals("Bearer " + TOKEN, server.requests().get(0).header("Authorization"));
    }

    @Test
    public void issuesLeaveOutThePullRequestsAndDisabledIssuesAreEmpty() throws Exception {
        server.on("/repos/max/app/issues", FakeServer.Reply.ok("[{\"number\":1,\"title\":\"Bug\",\"user\":{\"login\":\"anna\"}},"
                + "{\"number\":2,\"title\":\"PR\",\"pull_request\":{}}]"));
        final List<ForgeItem> issues = forge.openIssues(endpoint, TOKEN, PROJECT);
        assertEquals(1, issues.size());
        assertFalse(issues.get(0).changeRequest());
        assertEquals("anna", issues.get(0).author());

        server.on("/repos/max/app/issues", FakeServer.Reply.status(410, "{}"));

        assertTrue(forge.openIssues(endpoint, TOKEN, PROJECT).isEmpty());
    }

    @Test
    public void myPullRequestsComeFromBothSearchesOnce() throws Exception {
        server.on("/search/issues", FakeServer.Reply.ok("{\"items\":[{\"number\":3,\"title\":\"Mine\","
                + "\"html_url\":\"https://github.com/anna/lib/pull/3\",\"repository_url\":\"" + server.url() + "/repos/anna/lib\"}]}"));

        final List<ForgeItem> mine = forge.myChangeRequests(endpoint, TOKEN, "max");

        assertEquals(1, mine.size());
        assertEquals("anna/lib", mine.get(0).project());
        assertEquals("", mine.get(0).headSha());
        assertEquals(2, server.requests().size());
        assertTrue(server.requests().get(0).pathAndQuery().contains("involves%3Amax"));
        assertTrue(server.requests().get(1).pathAndQuery().contains("user%3Amax"));
    }

    @Test
    public void theCiStateCombinesCheckRunsAndStatuses() throws Exception {
        server.on("/repos/max/app/pulls/18", FakeServer.Reply.ok(PULL));
        final String noStatus = "{\"state\":\"pending\",\"total_count\":0}";

        assertEquals(CiState.PASSED, ci("[{\"status\":\"completed\",\"conclusion\":\"success\"}]", noStatus));
        assertEquals(CiState.FAILED, ci("[{\"status\":\"completed\",\"conclusion\":\"success\"},"
                + "{\"status\":\"completed\",\"conclusion\":\"failure\"},{\"status\":\"in_progress\"}]", noStatus));
        assertEquals(CiState.RUNNING, ci("[{\"status\":\"queued\"}]", noStatus));
        assertEquals(CiState.NONE, ci("[]", noStatus));
        assertEquals(CiState.NONE, ci("[{\"status\":\"completed\",\"conclusion\":\"skipped\"}]", noStatus));
        assertEquals(CiState.FAILED, ci("[]", "{\"state\":\"failure\",\"total_count\":1}"));
        assertEquals(CiState.RUNNING, ci("[]", "{\"state\":\"pending\",\"total_count\":1}"));
        assertEquals(CiState.PASSED, ci("[]", "{\"state\":\"success\",\"total_count\":2}"));
    }

    @Test
    public void aTokenWithoutTheRightToReadChecksLeavesTheCiUnknown() throws Exception {
        server.on("/repos/max/app/pulls/18", FakeServer.Reply.ok(PULL));
        server.on("/repos/max/app/commits/abc/check-runs", FakeServer.Reply.status(403, "{}"));

        final ForgeDetails details = forge.details(endpoint, TOKEN, request(true));

        assertEquals(CiState.UNKNOWN, details.ci());
        assertEquals("main", details.item().targetBranch());
    }

    @Test
    public void theConversationMergesCommentsReviewsAndCodeComments() throws Exception {
        server.on("/repos/max/app/issues/18/comments", FakeServer.Reply.ok(
                "[{\"body\":\"Zweiter\",\"created_at\":\"2026-12-16T12:00:00Z\",\"user\":{\"login\":\"max\"}}]"));
        server.on("/repos/max/app/pulls/18/reviews", FakeServer.Reply.ok(
                "[{\"state\":\"APPROVED\",\"body\":\"\",\"submitted_at\":\"2026-12-16T13:00:00Z\",\"user\":{\"login\":\"anna\"}},"
                        + "{\"state\":\"COMMENTED\",\"body\":\"\",\"submitted_at\":\"2026-12-16T10:00:00Z\"},"
                        + "{\"state\":\"CHANGES_REQUESTED\",\"body\":\"Bitte nicht\",\"submitted_at\":\"2026-12-16T11:00:00Z\"}]"));
        server.on("/repos/max/app/pulls/18/comments", FakeServer.Reply.ok(
                "[{\"body\":\"Hier\",\"path\":\"a.java\",\"created_at\":\"2026-12-16T09:00:00Z\"}]"));

        final List<ForgeComment> comments = forge.comments(endpoint, TOKEN, request(true));

        assertEquals(List.of("Hier", "Bitte nicht", "Zweiter", ""), comments.stream().map(ForgeComment::body).toList());
        assertEquals("a.java", comments.get(0).path());
        assertEquals(ForgeComment.Kind.CHANGES_REQUESTED, comments.get(1).kind());
        assertEquals(ForgeComment.Kind.APPROVED, comments.get(3).kind());
    }

    @Test
    public void anIssueAsksOnlyForItsComments() throws Exception {
        server.on("/repos/max/app/issues/18/comments", FakeServer.Reply.ok("[]"));

        assertTrue(forge.comments(endpoint, TOKEN, request(false)).isEmpty());
        assertEquals(1, server.requests().size());
    }

    @Test
    public void refusalsReachTheCaller() {
        server.on("/repos/max/app/pulls", FakeServer.Reply.status(401, "{}"));

        assertEquals(ProviderException.Kind.UNAUTHORIZED,
                assertThrows(ProviderException.class, () -> forge.openChangeRequests(endpoint, TOKEN, PROJECT)).kind());
    }

    private CiState ci(
            final String runs,
            final String status
    ) throws ProviderException {
        server.on("/repos/max/app/commits/abc/check-runs", FakeServer.Reply.ok("{\"check_runs\":" + runs + "}"));
        server.on("/repos/max/app/commits/abc/status", FakeServer.Reply.ok(status));
        return forge.details(endpoint, TOKEN, request(true)).ci();
    }

    private static ForgeItem request(
            final boolean changeRequest
    ) {
        return new ForgeItem(changeRequest, "max/app", "", 18L, "", "", "", false, 0L, "", "", "", "", false);
    }
}
