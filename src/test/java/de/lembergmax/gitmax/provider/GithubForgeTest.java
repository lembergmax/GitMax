package de.lembergmax.gitmax.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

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
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.RequestState;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Map;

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

    private static final NewChangeRequest NEW = new NewChangeRequest("Liste", "Schneller", "feature/x", "main", true);

    @Test
    public void theDetailsTellTheStateAndWhatBlocksAMerge() throws Exception {
        server.on("/repos/max/app/commits/abc/check-runs", FakeServer.Reply.ok("{\"check_runs\":[]}"));
        server.on("/repos/max/app/commits/abc/status", FakeServer.Reply.ok("{\"total_count\":0}"));

        assertDetails("\"state\":\"open\",\"mergeable_state\":\"clean\"", RequestState.OPEN, MergeBlocker.NONE);
        assertDetails("\"state\":\"open\",\"mergeable_state\":\"unstable\"", RequestState.OPEN, MergeBlocker.NONE);
        assertDetails("\"state\":\"open\",\"mergeable_state\":\"dirty\"", RequestState.OPEN, MergeBlocker.CONFLICT);
        assertDetails("\"state\":\"open\",\"mergeable_state\":\"blocked\"", RequestState.OPEN, MergeBlocker.BLOCKED);
        assertDetails("\"state\":\"open\",\"mergeable_state\":\"behind\"", RequestState.OPEN, MergeBlocker.BEHIND);
        assertDetails("\"state\":\"open\",\"mergeable_state\":\"draft\"", RequestState.OPEN, MergeBlocker.DRAFT);
        assertDetails("\"state\":\"open\",\"mergeable_state\":\"unknown\"", RequestState.OPEN, MergeBlocker.PENDING);
        assertDetails("\"state\":\"closed\",\"merged\":false", RequestState.CLOSED, MergeBlocker.NONE);
        assertDetails("\"state\":\"closed\",\"merged\":true", RequestState.MERGED, MergeBlocker.NONE);
    }

    @Test
    public void theSettingsNameTheDefaultBranchAndTheAllowedMethods() throws Exception {
        server.on("/repos/max/app", FakeServer.Reply.ok("{\"default_branch\":\"develop\",\"allow_merge_commit\":false,"
                + "\"allow_squash_merge\":true,\"allow_rebase_merge\":true,\"delete_branch_on_merge\":true}"));

        final ForgeSettings settings = forge.settings(endpoint, TOKEN, PROJECT);

        assertEquals("develop", settings.defaultBranch());
        assertEquals(List.of(MergeMethod.SQUASH, MergeMethod.REBASE), settings.mergeMethods());
        assertTrue(settings.deletesMergedBranches());

        // Ohne Recht, die Schalter zu sehen, bleiben alle Arten; der Server entscheidet beim Mergen.
        server.on("/repos/max/app", FakeServer.Reply.ok("{}"));
        assertEquals(List.of(MergeMethod.MERGE, MergeMethod.SQUASH, MergeMethod.REBASE),
                forge.settings(endpoint, TOKEN, PROJECT).mergeMethods());
        assertFalse(forge.settings(endpoint, TOKEN, PROJECT).deletesMergedBranches());

        server.on("/repos/max/app", FakeServer.Reply.ok("{\"allow_merge_commit\":false,\"allow_squash_merge\":false,"
                + "\"allow_rebase_merge\":false}"));
        assertEquals(List.of(MergeMethod.MERGE), forge.settings(endpoint, TOKEN, PROJECT).mergeMethods());
    }

    @Test
    public void branchesAndTheirHeadsAreRead() throws Exception {
        server.on("/repos/max/app/branches", FakeServer.Reply.ok("[{\"name\":\"main\"},{\"name\":\"feature/x\"}]"));
        server.on("/repos/max/app/git/ref/heads/feature/x", FakeServer.Reply.ok("{\"object\":{\"sha\":\"abc\"}}"));
        server.on("/repos/max/app/git/ref/heads/broken", FakeServer.Reply.status(500, "{}"));

        assertEquals(List.of("main", "feature/x"), forge.branches(endpoint, TOKEN, PROJECT));
        assertEquals("abc", forge.branchHead(endpoint, TOKEN, PROJECT, "feature/x").orElseThrow());
        assertFalse(forge.branchHead(endpoint, TOKEN, PROJECT, "weg").isPresent());
        assertEquals(ProviderException.Kind.SERVER, assertThrows(ProviderException.class,
                () -> forge.branchHead(endpoint, TOKEN, PROJECT, "broken")).kind());
    }

    @Test
    public void aPullRequestIsCreatedWithTheDraftFlag() throws Exception {
        server.on("POST /repos/max/app/pulls", FakeServer.Reply.status(201, PULL));

        final ForgeItem made = forge.create(endpoint, TOKEN, PROJECT, NEW);

        assertEquals(18L, made.number());
        assertEquals("abc", made.headSha());
        final FakeServer.Recorded sent = server.requests().get(0);
        assertEquals("POST", sent.method());
        assertEquals("Bearer " + TOKEN, sent.header("Authorization"));
        final JSONObject body = new JSONObject(sent.body());
        assertEquals("Liste", body.getString("title"));
        assertEquals("feature/x", body.getString("head"));
        assertEquals("main", body.getString("base"));
        assertEquals("Schneller", body.getString("body"));
        assertTrue(body.getBoolean("draft"));
        assertEquals(1, server.requests().size());
    }

    @Test
    public void refusedCreationsSayWhy() {
        assertCreateRefused(422, "{\"message\":\"Validation Failed\",\"errors\":[{\"message\":\"A pull request already exists "
                + "for max:feature/x.\"}]}", ForgeRefusedException.Reason.ALREADY_OPEN);
        assertCreateRefused(422, "{\"message\":\"Validation Failed\",\"errors\":[{\"message\":\"No commits between main and "
                + "feature/x\"}]}", ForgeRefusedException.Reason.NO_COMMITS);
        assertCreateRefused(422, "{\"message\":\"Draft pull requests are not supported in this repository.\"}",
                ForgeRefusedException.Reason.DRAFT_UNSUPPORTED);
        assertCreateRefused(422, "{\"message\":\"Validation Failed\",\"errors\":[{\"resource\":\"PullRequest\","
                + "\"field\":\"base\",\"code\":\"invalid\"}]}", ForgeRefusedException.Reason.BRANCH_UNKNOWN);
        assertCreateRefused(422, "{\"message\":\"Validation Failed\",\"errors\":[{\"field\":\"head\",\"code\":\"invalid\"}]}",
                ForgeRefusedException.Reason.BRANCH_UNKNOWN);
        assertCreateRefused(422, "{\"message\":\"Something else\"}", ForgeRefusedException.Reason.REJECTED);
        assertCreateRefused(403, "{\"message\":\"Resource not accessible by personal access token\"}",
                ForgeRefusedException.Reason.NO_PERMISSION);
        assertCreateRefused(404, "{\"message\":\"Not Found\"}", ForgeRefusedException.Reason.NO_PERMISSION);
    }

    @Test
    public void aRejectedTokenALimitOrAServerErrorOnAWriteAreNotRefusals() {
        assertCreateFails(401, "{}", Map.of(), ProviderException.Kind.UNAUTHORIZED);
        assertCreateFails(429, "{}", Map.of("Retry-After", "60"), ProviderException.Kind.RATE_LIMITED);
        assertCreateFails(403, "{}", Map.of("X-RateLimit-Remaining", "0"), ProviderException.Kind.RATE_LIMITED);
        assertCreateFails(502, "{}", Map.of(), ProviderException.Kind.SERVER);
        // Eine Weiterleitung wird nicht verfolgt: Die Anfrage ging nicht durch.
        assertCreateFails(307, "", Map.of("Location", "/anderswo"), ProviderException.Kind.MALFORMED);
        assertEquals(5, server.requests().size());
    }

    @Test
    public void theRefusalNamesWhatTheServerSaidWithoutTheToken() {
        server.on("POST /repos/max/app/pulls", FakeServer.Reply.status(422, "{\"message\":\"bad " + TOKEN + " value\"}"));

        final ForgeRefusedException refused = assertThrows(ForgeRefusedException.class,
                () -> forge.create(endpoint, TOKEN, PROJECT, NEW));

        assertEquals("bad *** value", refused.detail());
        assertFalse(refused.getMessage().contains(TOKEN));
    }

    @Test
    public void aCommentGoesToTheConversationOfRequestsAndIssues() throws Exception {
        server.on("POST /repos/max/app/issues/18/comments", FakeServer.Reply.status(201, "{}"));

        forge.comment(endpoint, TOKEN, request(true), "Danke \"sehr\"");
        forge.comment(endpoint, TOKEN, request(false), "Auch");

        assertEquals(2, server.requests().size());
        assertEquals("Danke \"sehr\"", new JSONObject(server.requests().get(0).body()).getString("body"));
        assertEquals("POST", server.requests().get(1).method());

        server.on("POST /repos/max/app/issues/18/comments", FakeServer.Reply.status(403,
                "{\"message\":\"Resource not accessible by personal access token\"}"));
        assertEquals(ForgeRefusedException.Reason.NO_PERMISSION, assertThrows(ForgeRefusedException.class,
                () -> forge.comment(endpoint, TOKEN, request(true), "x")).reason());

        server.on("POST /repos/max/app/issues/18/comments", FakeServer.Reply.status(403,
                "{\"message\":\"Unable to create comment because issue is locked.\"}"));
        assertEquals(ForgeRefusedException.Reason.REJECTED, assertThrows(ForgeRefusedException.class,
                () -> forge.comment(endpoint, TOKEN, request(true), "x")).reason());

        server.on("POST /repos/max/app/issues/18/comments", FakeServer.Reply.status(422, "{}"));
        assertEquals(ForgeRefusedException.Reason.REJECTED, assertThrows(ForgeRefusedException.class,
                () -> forge.comment(endpoint, TOKEN, request(true), "x")).reason());
    }

    @Test
    public void mergingSendsTheShownCommitAndTheMethod() throws Exception {
        server.on("PUT /repos/max/app/pulls/18/merge", FakeServer.Reply.ok("{\"merged\":true}"));

        assertEquals(BranchCleanup.NONE, forge.merge(endpoint, TOKEN, head(), command(MergeMethod.SQUASH, false)));

        final FakeServer.Recorded sent = server.requests().get(0);
        assertEquals("PUT", sent.method());
        assertEquals("abc", new JSONObject(sent.body()).getString("sha"));
        assertEquals("squash", new JSONObject(sent.body()).getString("merge_method"));
        assertEquals(1, server.requests().size());
    }

    @Test
    public void theSourceBranchIsDeletedOnlyAfterASuccessfulMerge() throws Exception {
        server.on("PUT /repos/max/app/pulls/18/merge", FakeServer.Reply.ok("{\"merged\":true}"));
        server.on("DELETE /repos/max/app/git/refs/heads/feature/x", FakeServer.Reply.status(204, ""));

        assertEquals(BranchCleanup.DELETED, forge.merge(endpoint, TOKEN, head(), command(MergeMethod.MERGE, true)));

        assertEquals("DELETE", server.requests().get(1).method());

        // GitHub hat ihn schon selbst gelöscht.
        server.on("DELETE /repos/max/app/git/refs/heads/feature/x",
                FakeServer.Reply.status(422, "{\"message\":\"Reference does not exist\"}"));
        assertEquals(BranchCleanup.DELETED, forge.merge(endpoint, TOKEN, head(), command(MergeMethod.MERGE, true)));

        // Gemergt ist gemergt, auch wenn das Löschen nicht geht.
        server.on("DELETE /repos/max/app/git/refs/heads/feature/x", FakeServer.Reply.status(403, "{}"));
        assertEquals(BranchCleanup.FAILED, forge.merge(endpoint, TOKEN, head(), command(MergeMethod.MERGE, true)));
        server.on("DELETE /repos/max/app/git/refs/heads/feature/x", FakeServer.Reply.status(422, "{}"));
        assertEquals(BranchCleanup.FAILED, forge.merge(endpoint, TOKEN, head(), command(MergeMethod.MERGE, true)));
    }

    @Test
    public void theBranchOfAForkOrTheTargetIsNeverDeleted() throws Exception {
        server.on("PUT /repos/max/app/pulls/18/merge", FakeServer.Reply.ok("{}"));

        assertEquals(BranchCleanup.FAILED, forge.merge(endpoint, TOKEN,
                new ForgeItem(true, "max/app", "", 18L, "", "", "", false, 0L, "", "feature/x", "main", "abc", true),
                command(MergeMethod.MERGE, true)));
        assertEquals(BranchCleanup.FAILED, forge.merge(endpoint, TOKEN,
                new ForgeItem(true, "max/app", "", 18L, "", "", "", false, 0L, "", "main", "main", "abc", false),
                command(MergeMethod.MERGE, true)));
        assertEquals(BranchCleanup.FAILED, forge.merge(endpoint, TOKEN,
                new ForgeItem(true, "max/app", "", 18L, "", "", "", false, 0L, "", "", "main", "abc", false),
                command(MergeMethod.MERGE, true)));

        assertTrue(server.requests().stream().noneMatch(sent -> sent.method().equals("DELETE")));
    }

    @Test
    public void refusedMergesSayWhyAndKeepTheBranch() {
        assertMergeRefused(405, "Pull Request is not mergeable", ForgeRefusedException.Reason.NOT_MERGEABLE);
        assertMergeRefused(405, "Merge commits are not allowed on this repository.",
                ForgeRefusedException.Reason.METHOD_NOT_ALLOWED);
        assertMergeRefused(409, "Head branch was modified. Review and try the merge again.",
                ForgeRefusedException.Reason.HEAD_CHANGED);
        assertMergeRefused(422, "Head branch was modified", ForgeRefusedException.Reason.HEAD_CHANGED);
        assertMergeRefused(422, "Validation Failed", ForgeRefusedException.Reason.REJECTED);
        assertMergeRefused(403, "Resource not accessible by personal access token", ForgeRefusedException.Reason.NO_PERMISSION);
        assertMergeRefused(404, "Not Found", ForgeRefusedException.Reason.NO_PERMISSION);

        assertTrue(server.requests().stream().noneMatch(sent -> sent.method().equals("DELETE")));
    }

    private void assertDetails(
            final String fields,
            final RequestState state,
            final MergeBlocker blocker
    ) throws ProviderException {
        server.on("/repos/max/app/pulls/18", FakeServer.Reply.ok(PULL.replace("\"draft\":true", "\"draft\":true," + fields)));
        final ForgeDetails details = forge.details(endpoint, TOKEN, request(true));
        assertEquals(state, details.state());
        assertEquals(blocker, details.blocker());
        assertFalse(details.removesSourceBranch());
    }

    private void assertCreateRefused(
            final int status,
            final String body,
            final ForgeRefusedException.Reason reason
    ) {
        server.on("POST /repos/max/app/pulls", FakeServer.Reply.status(status, body));
        assertEquals(body, reason, assertThrows(ForgeRefusedException.class,
                () -> forge.create(endpoint, TOKEN, PROJECT, NEW)).reason());
    }

    private void assertCreateFails(
            final int status,
            final String body,
            final Map<String, String> headers,
            final ProviderException.Kind kind
    ) {
        server.on("POST /repos/max/app/pulls", FakeServer.Reply.status(status, body, headers));
        assertEquals(kind, assertThrows(ProviderException.class, () -> forge.create(endpoint, TOKEN, PROJECT, NEW)).kind());
    }

    private void assertMergeRefused(
            final int status,
            final String message,
            final ForgeRefusedException.Reason reason
    ) {
        server.on("PUT /repos/max/app/pulls/18/merge", FakeServer.Reply.status(status, "{\"message\":\"" + message + "\"}"));
        assertEquals(message, reason, assertThrows(ForgeRefusedException.class,
                () -> forge.merge(endpoint, TOKEN, head(), command(MergeMethod.MERGE, true))).reason());
    }

    private static ForgeItem head() {
        return new ForgeItem(true, "max/app", "", 18L, "", "", "", false, 0L, "", "feature/x", "main", "abc", false);
    }

    private static MergeCommand command(
            final MergeMethod method,
            final boolean delete
    ) {
        return new MergeCommand(method, "abc", delete);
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
