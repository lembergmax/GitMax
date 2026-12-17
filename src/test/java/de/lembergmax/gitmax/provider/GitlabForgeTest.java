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

public final class GitlabForgeTest {

    private static final String TOKEN = "geheim";
    private static final String MERGE_REQUEST = "{\"iid\":7,\"project_id\":42,\"title\":\"MR\",\"work_in_progress\":true,"
            + "\"description\":\"Text\",\"author\":{\"username\":\"max\"},\"web_url\":\"https://gitlab.example/g/p/-/merge_requests/7\","
            + "\"source_branch\":\"feature\",\"target_branch\":\"main\",\"sha\":\"abc\",\"source_project_id\":42,"
            + "\"target_project_id\":42,\"references\":{\"full\":\"gruppe/unter/p!7\"},\"created_at\":\"2026-12-16T12:00:00Z\"}";

    private FakeServer server;
    private AccountEndpoint endpoint;
    private final ForgeClient forge = ForgeClient.forProvider(ProviderType.GITLAB);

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
    public void theProjectIsAskedByNumberWhenKnownElseByItsEncodedPath() throws Exception {
        server.on("/projects/42/merge_requests", FakeServer.Reply.ok("[" + MERGE_REQUEST + "]"));
        server.on("/projects/gruppe%2Funter%2Fp/merge_requests", FakeServer.Reply.ok("[]"));

        final ForgeItem item = forge.openChangeRequests(endpoint, TOKEN, new ForgeProject("gruppe/unter/p", "42")).get(0);
        forge.openChangeRequests(endpoint, TOKEN, new ForgeProject("gruppe/unter/p", ""));

        assertEquals("42", item.projectId());
        assertEquals(7L, item.number());
        assertTrue(item.draft());
        assertFalse(item.fromFork());
        assertEquals("feature", item.sourceBranch());
        assertEquals("abc", item.headSha());
        assertEquals(TOKEN, server.requests().get(0).header("PRIVATE-TOKEN"));
        assertTrue(server.requests().get(1).pathAndQuery().startsWith("/projects/gruppe%2Funter%2Fp/merge_requests?"));
    }

    @Test
    public void issuesAreRead() throws Exception {
        server.on("/projects/42/issues", FakeServer.Reply.ok("[{\"iid\":3,\"title\":\"Bug\",\"author\":{\"username\":\"anna\"}}]"));

        final ForgeItem issue = forge.openIssues(endpoint, TOKEN, new ForgeProject("g/p", "42")).get(0);

        assertFalse(issue.changeRequest());
        assertFalse(issue.fromFork());
        assertEquals("anna", issue.author());
    }

    @Test
    public void myMergeRequestsAreTheCreatedAssignedAndReviewedOnesOnce() throws Exception {
        server.on("/merge_requests", FakeServer.Reply.ok("[" + MERGE_REQUEST.replace("\"source_project_id\":42", "\"source_project_id\":9") + "]"));

        final List<ForgeItem> mine = forge.myChangeRequests(endpoint, TOKEN, "max");

        assertEquals(1, mine.size());
        assertEquals("gruppe/unter/p", mine.get(0).project());
        assertTrue(mine.get(0).fromFork());
        assertEquals(3, server.requests().size());
        assertTrue(server.requests().get(2).pathAndQuery().contains("reviewer_username=max"));
    }

    @Test
    public void theCiStateIsThatOfTheHeadPipeline() throws Exception {
        assertEquals(CiState.PASSED, ci("{\"status\":\"success\"}"));
        assertEquals(CiState.FAILED, ci("{\"status\":\"failed\"}"));
        assertEquals(CiState.RUNNING, ci("{\"status\":\"running\"}"));
        assertEquals(CiState.RUNNING, ci("{\"status\":\"pending\"}"));
        assertEquals(CiState.NONE, ci("{\"status\":\"canceled\"}"));
        assertEquals(CiState.NONE, ci("null"));
    }

    @Test
    public void theNotesLeaveOutWhatTheSystemWrote() throws Exception {
        server.on("/projects/42/merge_requests/7/notes", FakeServer.Reply.ok(
                "[{\"body\":\"added 1 commit\",\"system\":true},"
                        + "{\"body\":\"Gut\",\"system\":false,\"author\":{\"username\":\"anna\"},\"position\":{\"new_path\":\"a.java\"}}]"));
        server.on("/projects/42/issues/7/notes", FakeServer.Reply.ok("[]"));

        final List<ForgeComment> comments = forge.comments(endpoint, TOKEN, request(true));

        assertEquals(1, comments.size());
        assertEquals("anna", comments.get(0).author());
        assertEquals("a.java", comments.get(0).path());
        assertTrue(forge.comments(endpoint, TOKEN, request(false)).isEmpty());
    }

    private static final ForgeProject PROJECT = new ForgeProject("gruppe/unter/p", "42");

    @Test
    public void theDetailsTellStateBlockerAndWhetherTheBranchGoes() throws Exception {
        assertDetails("\"state\":\"opened\",\"detailed_merge_status\":\"mergeable\"", RequestState.OPEN, MergeBlocker.NONE);
        assertDetails("\"state\":\"merged\",\"detailed_merge_status\":\"not_open\"", RequestState.MERGED, MergeBlocker.BLOCKED);
        assertDetails("\"state\":\"closed\"", RequestState.CLOSED, MergeBlocker.NONE);
        assertDetails("\"state\":\"locked\"", RequestState.OPEN, MergeBlocker.NONE);
        for (final String status : List.of("conflict")) {
            assertDetails(merge(status), RequestState.OPEN, MergeBlocker.CONFLICT);
        }
        for (final String status : List.of("ci_must_pass", "ci_still_running", "status_checks_must_pass",
                "security_policy_pipeline_check", "security_policy_violations")) {
            assertDetails(merge(status), RequestState.OPEN, MergeBlocker.CHECKS);
        }
        for (final String status : List.of("not_approved", "requested_changes", "discussions_not_resolved")) {
            assertDetails(merge(status), RequestState.OPEN, MergeBlocker.REVIEW);
        }
        for (final String status : List.of("checking", "unchecked", "preparing", "approvals_syncing")) {
            assertDetails(merge(status), RequestState.OPEN, MergeBlocker.PENDING);
        }
        assertDetails(merge("need_rebase"), RequestState.OPEN, MergeBlocker.BEHIND);
        assertDetails(merge("draft_status"), RequestState.OPEN, MergeBlocker.DRAFT);
        assertDetails(merge("merge_request_blocked"), RequestState.OPEN, MergeBlocker.BLOCKED);
        // Ältere Server kennen den genauen Stand nicht.
        assertDetails("\"has_conflicts\":true", RequestState.OPEN, MergeBlocker.CONFLICT);
        assertDetails("\"merge_status\":\"cannot_be_merged\"", RequestState.OPEN, MergeBlocker.CONFLICT);

        server.on("/projects/42/merge_requests/7", FakeServer.Reply.ok(
                MERGE_REQUEST.replace("\"iid\":7", "\"iid\":7,\"force_remove_source_branch\":true")));
        assertTrue(forge.details(endpoint, TOKEN, request(true)).removesSourceBranch());
    }

    @Test
    public void theSettingsFollowMergeMethodAndSquashOptionOfTheProject() throws Exception {
        assertMethods("\"merge_method\":\"merge\",\"squash_option\":\"default_off\"", MergeMethod.MERGE, MergeMethod.SQUASH);
        assertMethods("\"merge_method\":\"rebase_merge\",\"squash_option\":\"never\"", MergeMethod.MERGE);
        assertMethods("\"merge_method\":\"ff\",\"squash_option\":\"default_on\"", MergeMethod.REBASE, MergeMethod.SQUASH);
        assertMethods("\"merge_method\":\"ff\",\"squash_option\":\"never\"", MergeMethod.REBASE);
        assertMethods("\"merge_method\":\"merge\",\"squash_option\":\"always\"", MergeMethod.SQUASH);

        server.on("/projects/42", FakeServer.Reply.ok("{\"default_branch\":\"main\"}"));
        final ForgeSettings settings = forge.settings(endpoint, TOKEN, PROJECT);
        assertEquals("main", settings.defaultBranch());
        assertFalse(settings.deletesMergedBranches());
    }

    @Test
    public void theHeadOfABranchIsFoundByItsExactName() throws Exception {
        server.on("/projects/42/repository/branches", FakeServer.Reply.ok("[{\"name\":\"feature/x-old\",\"commit\":{\"id\":\"1\"}},"
                + "{\"name\":\"feature/x\",\"commit\":{\"id\":\"abc\"}},{\"name\":\"main\"}]"));

        assertEquals("abc", forge.branchHead(endpoint, TOKEN, PROJECT, "feature/x").orElseThrow());
        assertTrue(server.requests().get(0).pathAndQuery().contains("search=%5Efeature%2Fx"));
        assertFalse(forge.branchHead(endpoint, TOKEN, PROJECT, "weg").isPresent());
        assertFalse(forge.branchHead(endpoint, TOKEN, PROJECT, "main").isPresent());
        assertEquals(List.of("feature/x-old", "feature/x", "main"), forge.branches(endpoint, TOKEN, PROJECT));
    }

    @Test
    public void aDraftIsMarkedInTheTitleOnce() throws Exception {
        server.on("POST /projects/42/merge_requests", FakeServer.Reply.status(201, MERGE_REQUEST));

        final ForgeItem made = forge.create(endpoint, TOKEN, PROJECT, new NewChangeRequest("Liste", "Text", "feature", "main", true));
        forge.create(endpoint, TOKEN, PROJECT, new NewChangeRequest("draft: Liste", "", "feature", "main", true));
        forge.create(endpoint, TOKEN, PROJECT, new NewChangeRequest("Liste", "", "feature", "main", false));

        assertEquals(7L, made.number());
        assertEquals("gruppe/unter/p", made.project());
        final JSONObject first = new JSONObject(server.requests().get(0).body());
        assertEquals("Draft: Liste", first.getString("title"));
        assertEquals("Text", first.getString("description"));
        assertEquals("feature", first.getString("source_branch"));
        assertEquals("main", first.getString("target_branch"));
        assertEquals(TOKEN, server.requests().get(0).header("PRIVATE-TOKEN"));
        assertEquals("draft: Liste", new JSONObject(server.requests().get(1).body()).getString("title"));
        assertEquals("Liste", new JSONObject(server.requests().get(2).body()).getString("title"));
    }

    @Test
    public void refusedCreationsSayWhy() {
        assertCreateRefused(409, "{\"message\":[\"Another open merge request already exists for this source branch: !5\"]}",
                ForgeRefusedException.Reason.ALREADY_OPEN);
        assertCreateRefused(422, "{\"message\":{\"validate_branches\":[\"Source branch does not exist\"]}}",
                ForgeRefusedException.Reason.BRANCH_UNKNOWN);
        assertCreateRefused(400, "{\"error\":\"target branch is invalid\"}", ForgeRefusedException.Reason.BRANCH_UNKNOWN);
        assertCreateRefused(400, "{\"message\":\"Source Branch main not found\"}", ForgeRefusedException.Reason.BRANCH_UNKNOWN);
        assertCreateRefused(422, "{\"message\":[\"You can't use same project/branch for source and target\"]}",
                ForgeRefusedException.Reason.REJECTED);
        assertCreateRefused(403, "{\"error\":\"insufficient_scope\",\"error_description\":\"needs api\"}",
                ForgeRefusedException.Reason.NO_PERMISSION);
    }

    @Test
    public void aCommentIsANoteOfTheRequestOrIssue() throws Exception {
        server.on("POST /projects/42/merge_requests/7/notes", FakeServer.Reply.status(201, "{}"));
        server.on("POST /projects/42/issues/7/notes", FakeServer.Reply.status(201, "{}"));

        forge.comment(endpoint, TOKEN, request(true), "Gut");
        forge.comment(endpoint, TOKEN, request(false), "Auch");

        assertEquals("Gut", new JSONObject(server.requests().get(0).body()).getString("body"));
        assertEquals("/projects/42/issues/7/notes", server.requests().get(1).pathAndQuery());

        server.on("POST /projects/42/merge_requests/7/notes", FakeServer.Reply.status(400, "{\"message\":\"x\"}"));
        assertEquals(ForgeRefusedException.Reason.REJECTED,
                assertThrows(ForgeRefusedException.class, () -> forge.comment(endpoint, TOKEN, request(true), "x")).reason());
    }

    @Test
    public void mergingSendsTheShownCommitSquashAndBranchDeletion() throws Exception {
        server.on("PUT /projects/42/merge_requests/7/merge", FakeServer.Reply.ok(MERGE_REQUEST));

        assertEquals(BranchCleanup.NONE, forge.merge(endpoint, TOKEN, head(false), command(MergeMethod.MERGE, false)));
        assertEquals(BranchCleanup.REQUESTED, forge.merge(endpoint, TOKEN, head(false), command(MergeMethod.SQUASH, true)));
        assertEquals(BranchCleanup.FAILED, forge.merge(endpoint, TOKEN, head(true), command(MergeMethod.REBASE, true)));

        final JSONObject first = new JSONObject(server.requests().get(0).body());
        assertEquals("abc", first.getString("sha"));
        assertFalse(first.getBoolean("squash"));
        assertFalse(first.getBoolean("should_remove_source_branch"));
        final JSONObject second = new JSONObject(server.requests().get(1).body());
        assertTrue(second.getBoolean("squash"));
        assertTrue(second.getBoolean("should_remove_source_branch"));
        // Der Branch eines fremden Projekts bleibt.
        assertFalse(new JSONObject(server.requests().get(2).body()).getBoolean("should_remove_source_branch"));
    }

    @Test
    public void refusedMergesSayWhy() {
        assertMergeRefused(405, ForgeRefusedException.Reason.NOT_MERGEABLE);
        assertMergeRefused(406, ForgeRefusedException.Reason.NOT_MERGEABLE);
        assertMergeRefused(422, ForgeRefusedException.Reason.NOT_MERGEABLE);
        assertMergeRefused(409, ForgeRefusedException.Reason.HEAD_CHANGED);
        assertMergeRefused(400, ForgeRefusedException.Reason.REJECTED);
        assertMergeRefused(403, ForgeRefusedException.Reason.NO_PERMISSION);
    }

    @Test
    public void gitlabAnswersAMissingRightToMergeLikeARejectedToken() {
        server.on("PUT /projects/42/merge_requests/7/merge", FakeServer.Reply.status(401, "{\"message\":\"401 Unauthorized\"}"));
        server.on("/projects/42/merge_requests/7", FakeServer.Reply.ok(MERGE_REQUEST));

        final ForgeRefusedException refused = assertThrows(ForgeRefusedException.class,
                () -> forge.merge(endpoint, TOKEN, head(false), command(MergeMethod.MERGE, false)));

        assertEquals(ForgeRefusedException.Reason.NO_PERMISSION, refused.reason());

        // Ein wirklich ungültiges Token lässt auch das Lesen scheitern.
        server.on("/projects/42/merge_requests/7", FakeServer.Reply.status(401, "{}"));
        assertEquals(ProviderException.Kind.UNAUTHORIZED, assertThrows(ProviderException.class,
                () -> forge.merge(endpoint, TOKEN, head(false), command(MergeMethod.MERGE, false))).kind());
    }

    private static String merge(
            final String status
    ) {
        return "\"state\":\"opened\",\"detailed_merge_status\":\"" + status + "\"";
    }

    private void assertDetails(
            final String fields,
            final RequestState state,
            final MergeBlocker blocker
    ) throws ProviderException {
        server.on("/projects/42/merge_requests/7",
                FakeServer.Reply.ok(MERGE_REQUEST.replace("\"iid\":7", "\"iid\":7," + fields)));
        final ForgeDetails details = forge.details(endpoint, TOKEN, request(true));
        assertEquals(fields, state, details.state());
        assertEquals(fields, blocker, details.blocker());
    }

    private void assertMethods(
            final String fields,
            final MergeMethod... expected
    ) throws ProviderException {
        server.on("/projects/42", FakeServer.Reply.ok("{" + fields + "}"));
        assertEquals(fields, List.of(expected), forge.settings(endpoint, TOKEN, PROJECT).mergeMethods());
    }

    private void assertCreateRefused(
            final int status,
            final String body,
            final ForgeRefusedException.Reason reason
    ) {
        server.on("POST /projects/42/merge_requests", FakeServer.Reply.status(status, body));
        assertEquals(body, reason, assertThrows(ForgeRefusedException.class, () -> forge.create(endpoint, TOKEN, PROJECT,
                new NewChangeRequest("t", "", "feature", "main", false))).reason());
    }

    private void assertMergeRefused(
            final int status,
            final ForgeRefusedException.Reason reason
    ) {
        server.on("PUT /projects/42/merge_requests/7/merge", FakeServer.Reply.status(status, "{\"message\":\"no\"}"));
        assertEquals(String.valueOf(status), reason, assertThrows(ForgeRefusedException.class,
                () -> forge.merge(endpoint, TOKEN, head(false), command(MergeMethod.MERGE, false))).reason());
    }

    private static ForgeItem head(
            final boolean fromFork
    ) {
        return new ForgeItem(true, "gruppe/unter/p", "42", 7L, "", "", "", false, 0L, "", "feature", "main", "abc", fromFork);
    }

    private static MergeCommand command(
            final MergeMethod method,
            final boolean delete
    ) {
        return new MergeCommand(method, "abc", delete);
    }

    private CiState ci(
            final String pipeline
    ) throws ProviderException {
        server.on("/projects/42/merge_requests/7",
                FakeServer.Reply.ok(MERGE_REQUEST.replace("\"iid\":7", "\"iid\":7,\"head_pipeline\":" + pipeline)));
        final ForgeDetails details = forge.details(endpoint, TOKEN, request(true));
        assertEquals("main", details.item().targetBranch());
        return details.ci();
    }

    private static ForgeItem request(
            final boolean changeRequest
    ) {
        return new ForgeItem(changeRequest, "gruppe/unter/p", "42", 7L, "", "", "", false, 0L, "", "", "", "", false);
    }
}
