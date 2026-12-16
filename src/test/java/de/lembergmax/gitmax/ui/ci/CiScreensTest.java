package de.lembergmax.gitmax.ui.ci;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.navigation.testing.TestNavHostController;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentCiBinding;
import de.lembergmax.gitmax.domain.CiLogCleaner;
import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.domain.model.CiStatus;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Prüft die CI-Bildschirme gegen einen Test-Server: Läufe, ein Lauf mit Jobs und Neustart, das Protokoll. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class CiScreensTest {

    private static final String RUNS = "/repos/max/app/actions/runs";
    private static final String RUN = "{\"id\":900,\"name\":\"CI\",\"display_title\":\"Fix the list\",\"head_branch\":\"main\","
            + "\"head_sha\":\"0123456789\",\"status\":\"completed\",\"conclusion\":\"failure\","
            + "\"html_url\":\"https://github.com/max/app/actions/runs/900\"}";
    private static final String JOBS = "{\"jobs\":[{\"id\":32,\"name\":\"test\",\"status\":\"completed\",\"conclusion\":\"failure\","
            + "\"html_url\":\"https://github.com/max/app/actions/runs/900/job/32\"}]}";
    private static final String LOG_PATH = "/repos/max/app/actions/jobs/32/logs";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final CiFixture fixture = new CiFixture();
    private FakeServer server;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        fixture.connect(server, ProviderType.GITHUB, folder);
        server.on(RUNS, FakeServer.Reply.ok("{\"workflow_runs\":[" + RUN + "]}"));
        server.on(RUNS + "/900", FakeServer.Reply.ok(RUN));
        server.on(RUNS + "/900/jobs", FakeServer.Reply.ok(JOBS));
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void theRunsOfARepoAreListedAndLeadToTheRun() {
        Screens.launch(CiRunsFragment.class, CiArguments.repo(fixture.repo)).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.ciRunsFragment);
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> CiFixture.row(binding.list, 0) != null);
            final View row = CiFixture.row(binding.list, 0);
            assertEquals("Fix the list", CiFixture.text(row, R.id.title));
            assertEquals("CI · main · 0123456", CiFixture.text(row, R.id.meta));
            assertEquals(fragment.getString(R.string.ci_status_failed), row.findViewById(R.id.icon).getContentDescription());
            assertEquals(fragment.getString(R.string.ci_title_github), binding.toolbar.getTitle().toString());
            assertEquals("max/app", binding.toolbar.getSubtitle().toString());

            row.performClick();

            assertEquals(R.id.ciRunFragment, navigation.getCurrentDestination().getId());
            final Bundle arguments = navigation.getBackStack().get(navigation.getBackStack().size() - 1).getArguments();
            assertEquals(900L, CiArguments.runId(arguments));
            assertEquals("max/app", CiArguments.target(arguments).orElseThrow().project().path());
        });
    }

    @Test
    public void theRunsOfARequestAreAskedForByItsHeadCommit() {
        final ForgeItem item = new ForgeItem(true, "max/app", "", 5L, "", "", "", false, 0L, "", "", "", "abc", false);
        server.on(RUNS, FakeServer.Reply.ok("{\"workflow_runs\":[]}"));

        Screens.launch(CiRunsFragment.class, CiArguments.request("konto", item)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.ci_empty_title), binding.emptyTitle.getText().toString());
            assertEquals(View.GONE, binding.retry.getVisibility());
            assertEquals("max/app #5", binding.toolbar.getSubtitle().toString());
            assertTrue(server.requests().stream().anyMatch(request -> request.pathAndQuery().startsWith(RUNS + "?head_sha=abc&")));
        });
    }

    @Test
    public void aTokenWithoutTheRightToReadIsToldWhatItNeeds() {
        server.on(RUNS, FakeServer.Reply.status(403, "{\"message\":\"Resource not accessible by personal access token\"}"));

        Screens.launch(CiRunsFragment.class, CiArguments.repo(fixture.repo)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.ci_permission_read_github), binding.emptyBody.getText().toString());
            assertEquals(View.VISIBLE, binding.retry.getVisibility());

            server.on(RUNS, FakeServer.Reply.ok("{\"workflow_runs\":[" + RUN + "]}"));
            binding.retry.performClick();

            Screens.await(() -> CiFixture.row(binding.list, 0) != null && binding.list.getVisibility() == View.VISIBLE);
        });
    }

    @Test
    public void aFolderOutsideTheWorkspacesIsNeverAskedFor() throws Exception {
        final File outside = folder.newFolder("fremd");

        Screens.launch(CiRunFragment.class, CiArguments.run(outside, 900L)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.ci_repo_gone), binding.emptyBody.getText().toString());
            assertTrue(server.requests().stream().noneMatch(request -> request.pathAndQuery().startsWith("/repos/")));
        });
    }

    @Test
    public void theRunShowsItsJobsAndRestartsOnlyAfterTheConfirmation() {
        server.on("POST " + RUNS + "/900/rerun-failed-jobs", FakeServer.Reply.status(201, "{}"));

        Screens.launch(CiRunFragment.class, CiArguments.run(fixture.target(), 900L)).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.ciRunFragment);
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> CiFixture.row(binding.list, 1) != null);
            final View header = CiFixture.row(binding.list, 0);
            final View job = CiFixture.row(binding.list, 1);
            assertEquals("Fix the list", CiFixture.text(header, R.id.title));
            assertEquals(fragment.getString(R.string.ci_status_failed), CiFixture.text(header, R.id.status));
            assertEquals("test", CiFixture.text(job, R.id.title));
            // GitHub startet nur alle gescheiterten Jobs zusammen.
            assertEquals(View.GONE, job.findViewById(R.id.restart).getVisibility());
            assertTrue(binding.toolbar.getMenu().findItem(R.id.action_open_web).isVisible());

            header.findViewById(R.id.restart).performClick();
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(dialog);
            assertTrue(server.requests().stream().noneMatch(request -> request.method().equals("POST")));

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> server.requests().stream().anyMatch(request -> request.method().equals("POST")));
            Screens.await(() -> server.requests().stream().filter(request -> request.pathAndQuery().equals(RUNS + "/900")).count() == 2);

            Screens.await(() -> binding.progress.getVisibility() != View.VISIBLE);
            CiFixture.row(binding.list, 1).performClick();
            assertEquals(R.id.ciLogFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void aRefusedRestartSaysWhatTheTokenNeeds() {
        server.on("POST " + RUNS + "/900/rerun-failed-jobs",
                FakeServer.Reply.status(403, "{\"message\":\"Resource not accessible by personal access token\"}"));

        Screens.launch(CiRunFragment.class, CiArguments.run(fixture.target(), 900L)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> CiFixture.row(binding.list, 0) != null);
            CiFixture.row(binding.list, 0).findViewById(R.id.restart).performClick();
            ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> CiFixture.row(binding.list, 0).findViewById(R.id.write_error).getVisibility() == View.VISIBLE);
            final String error = CiFixture.text(CiFixture.row(binding.list, 0), R.id.write_error);
            assertTrue(error, error.startsWith(fragment.getString(R.string.ci_permission_restart_github)));
            assertTrue(error, error.contains("Resource not accessible"));
        });
    }

    @Test
    public void theLogOfAFailedJobIsShownFromItsEndAndCopiesWhatIsOnScreen() {
        final String log = IntStream.rangeClosed(1, 400).mapToObj(line -> "\u001B[32mZeile " + line + "\u001B[0m")
                .collect(Collectors.joining("\n"));
        server.on(LOG_PATH, FakeServer.Reply.ok(log));

        Screens.launch(CiLogFragment.class, logArguments(CiStatus.FAILED)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            final LinearLayoutManager layout = (LinearLayoutManager) binding.list.getLayoutManager();
            Screens.await(() -> binding.list.getAdapter().getItemCount() == 400);
            CiFixture.layout(binding.list, 600);

            assertEquals(399, layout.findLastVisibleItemPosition());
            assertEquals("test", binding.toolbar.getTitle().toString());
            assertEquals(fragment.getString(R.string.ci_status_failed), binding.toolbar.getSubtitle().toString());
            assertEquals(View.GONE, binding.notice.getVisibility());

            assertTrue(binding.toolbar.getMenu().performIdentifierAction(R.id.action_copy_log, 0));

            final ClipboardManager clipboard = fragment.requireContext().getSystemService(ClipboardManager.class);
            final String copied = clipboard.getPrimaryClip().getItemAt(0).getText().toString();
            final int first = layout.findFirstVisibleItemPosition();
            assertTrue(first > 0);
            assertTrue(copied, copied.startsWith("Zeile " + (first + 1) + "\n"));
            assertTrue(copied, copied.endsWith("\nZeile 400"));
            assertEquals(400 - first, copied.split("\n").length);
        });
    }

    @Test
    public void aPassedJobStartsAtTheTopAndALongLogSaysItIsCut() {
        final String log = IntStream.rangeClosed(1, CiLogCleaner.MAX_LINES + 10).mapToObj(line -> "Zeile " + line)
                .collect(Collectors.joining("\n"));
        server.on(LOG_PATH, FakeServer.Reply.ok(log));

        Screens.launch(CiLogFragment.class, logArguments(CiStatus.PASSED)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> binding.list.getAdapter().getItemCount() == CiLogCleaner.MAX_LINES);
            CiFixture.layout(binding.list, 600);

            assertEquals(0, ((LinearLayoutManager) binding.list.getLayoutManager()).findFirstVisibleItemPosition());
            assertEquals(View.VISIBLE, binding.notice.getVisibility());

            final RecyclerView.Adapter<?> adapter = binding.list.getAdapter();
            final int reads = server.requests().size();
            binding.toolbar.getMenu().performIdentifierAction(R.id.action_reload, 0);
            Screens.await(() -> server.requests().size() > reads && binding.progress.getVisibility() != View.VISIBLE);
            assertEquals(CiLogCleaner.MAX_LINES, adapter.getItemCount());
        });
    }

    @Test
    public void aRunningJobHasNoLogYetOnGithub() {
        Screens.launch(CiLogFragment.class, logArguments(CiStatus.RUNNING)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.ci_log_pending), binding.emptyBody.getText().toString());
            assertFalse(binding.toolbar.getMenu().findItem(R.id.action_copy_log).isVisible());

            server.on(LOG_PATH, FakeServer.Reply.ok(""));
            binding.retry.performClick();
            Screens.await(() -> binding.emptyTitle.getText().toString().equals(fragment.getString(R.string.ci_log_empty_title)));
        });
    }

    @Test
    public void theBrowserOpensOnlyWebAddresses() {
        server.on(LOG_PATH, FakeServer.Reply.status(404, "{}"));

        Screens.launch(CiLogFragment.class, logArguments(CiStatus.FAILED)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.ci_log_missing), binding.emptyBody.getText().toString());

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_open_web, 0);
            final Intent opened = shadowOf(fragment.requireActivity()).getNextStartedActivity();
            assertEquals("https://github.com/max/app/actions/runs/900/job/32", opened.getDataString());

            CiTexts.openWeb(binding.getRoot(), "intent://anderswo");
            assertNull(shadowOf(fragment.requireActivity()).getNextStartedActivity());
        });
    }

    private Bundle logArguments(
            final CiStatus status
    ) {
        return CiArguments.job(fixture.target(), new CiJob(32L, "test", "", status, 0L, 0L, false,
                "https://github.com/max/app/actions/runs/900/job/32"));
    }
}
