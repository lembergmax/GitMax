package de.lembergmax.gitmax.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
