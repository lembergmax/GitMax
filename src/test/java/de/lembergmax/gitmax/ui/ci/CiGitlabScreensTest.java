package de.lembergmax.gitmax.ui.ci;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.Lifecycle;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentCiBinding;
import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.domain.model.CiStatus;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.repository.CiRepository;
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

/** Prüft die CI-Bildschirme mit GitLab: alle Zustände, der Neustart einzelner Jobs und Fehlerfälle. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class CiGitlabScreensTest {

    private static final String PIPELINES = "/projects/max%2Fapp/pipelines";
    private static final String PIPELINE = "{\"id\":500,\"iid\":7,\"status\":\"success\",\"ref\":\"main\",\"sha\":\"abcdef0123\","
            + "\"created_at\":\"2026-12-16T10:00:00Z\",\"web_url\":\"http://127.0.0.1/max/app/-/pipelines/500\"}";
    private static final String[] JOB_STATES = {"failed", "manual", "success", "running", "canceled", "skipped", "pending", "odd"};

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final CiFixture fixture = new CiFixture();
    private FakeServer server;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        fixture.connect(server, ProviderType.GITLAB, folder);
        server.on(PIPELINES, FakeServer.Reply.ok("[" + PIPELINE + "]"));
        server.on(PIPELINES + "/500", FakeServer.Reply.ok(PIPELINE));
        final StringBuilder jobs = new StringBuilder("[");
        for (int index = 0; index < JOB_STATES.length; index += 1) {
            jobs.append(index == 0 ? "" : ",").append("{\"id\":").append(61 + index).append(",\"name\":\"job-").append(JOB_STATES[index])
                    .append("\",\"stage\":\"check\",\"status\":\"").append(JOB_STATES[index]).append("\",\"allow_failure\":")
                    .append(index == 0).append(",\"started_at\":\"2026-12-16T10:00:00Z\",\"finished_at\":\"2026-12-16T10:01:05Z\"}");
        }
        server.on(PIPELINES + "/500/jobs", FakeServer.Reply.ok(jobs.append(']').toString()));
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void everyJobShowsItsStateAndOnlyStoppedOnesCanBeRestarted() {
        Screens.launch(CiRunFragment.class, CiArguments.run(fixture.target(), 500L)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> CiFixture.row(binding.list, JOB_STATES.length) != null);
            final View header = CiFixture.row(binding.list, 0);
            assertEquals("#7", CiFixture.text(header, R.id.title));
            assertEquals(fragment.getString(R.string.ci_status_passed), CiFixture.text(header, R.id.status));
            assertEquals(View.GONE, header.findViewById(R.id.restart).getVisibility());
            assertEquals(fragment.getString(R.string.ci_title_gitlab), binding.toolbar.getTitle().toString());

            final int[] labels = {R.string.ci_status_failed, R.string.ci_status_manual, R.string.ci_status_passed,
                    R.string.ci_status_running, R.string.ci_status_cancelled, R.string.ci_status_skipped, R.string.ci_status_queued,
                    R.string.ci_status_unknown};
            for (int index = 0; index < labels.length; index += 1) {
                final View job = CiFixture.row(binding.list, index + 1);
                final String meta = CiFixture.text(job, R.id.meta);
                assertTrue(meta, meta.startsWith(fragment.getString(labels[index]) + " · check · 01:05"));
                final boolean restartable = JOB_STATES[index].equals("failed") || JOB_STATES[index].equals("canceled");
                assertEquals(meta, restartable ? View.VISIBLE : View.GONE, job.findViewById(R.id.restart).getVisibility());
            }
            assertTrue(CiFixture.text(CiFixture.row(binding.list, 1), R.id.meta)
                    .endsWith(fragment.getString(R.string.ci_job_allowed_to_fail)));
            assertEquals(fragment.getString(R.string.ci_restart_job, "job-failed"),
                    CiFixture.row(binding.list, 1).findViewById(R.id.restart).getContentDescription().toString());

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_open_web, 0);
            final Intent opened = shadowOf(fragment.requireActivity()).getNextStartedActivity();
            assertEquals("http://127.0.0.1/max/app/-/pipelines/500", opened.getDataString());
        });
    }

    @Test
    public void oneJobIsRestartedAfterTheConfirmation() {
        server.on("POST /projects/max%2Fapp/jobs/61/retry", FakeServer.Reply.status(201, "{\"id\":99}"));

        Screens.launch(CiRunFragment.class, CiArguments.run(fixture.target(), 500L)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> CiFixture.row(binding.list, 1) != null);
            CiFixture.row(binding.list, 1).findViewById(R.id.restart).performClick();
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(dialog);

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> server.requests().stream()
                    .anyMatch(request -> request.method().equals("POST")
                            && request.pathAndQuery().equals("/projects/max%2Fapp/jobs/61/retry")));
            Screens.await(() -> server.requests().stream()
                    .filter(request -> request.pathAndQuery().equals(PIPELINES + "/500")).count() == 2);
        });
    }

    @Test
    public void aFailingServerAndAMissingRightAreToldApart() {
        server.on("POST /projects/max%2Fapp/jobs/61/retry", FakeServer.Reply.status(502, "{}"));

        Screens.launch(CiRunFragment.class, CiArguments.run(fixture.target(), 500L)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> CiFixture.row(binding.list, 1) != null);

            restartFirstJob(binding);
            Screens.await(() -> error(binding).equals(fragment.getString(R.string.error_server)));

            server.on("POST /projects/max%2Fapp/jobs/61/retry", FakeServer.Reply.status(403, "{}"));
            restartFirstJob(binding);
            Screens.await(() -> error(binding).equals(fragment.getString(R.string.ci_permission_restart_gitlab)));

            // Neu laden räumt den Hinweis weg.
            binding.toolbar.getMenu().performIdentifierAction(R.id.action_reload, 0);
            Screens.await(() -> error(binding).isEmpty() && binding.progress.getVisibility() != View.VISIBLE);
        });
    }

    @Test
    public void theListReloadsFromTheMenuAndNamesAMissingRight() {
        Screens.launch(CiRunsFragment.class, CiArguments.repo(fixture.repo)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> CiFixture.row(binding.list, 0) != null);
            assertEquals("main · abcdef0", CiFixture.text(CiFixture.row(binding.list, 0), R.id.meta).substring(0, 14));

            server.on(PIPELINES, FakeServer.Reply.status(403, "{}"));
            binding.toolbar.getMenu().performIdentifierAction(R.id.action_reload, 0);

            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.ci_permission_read_gitlab), binding.emptyBody.getText().toString());
        });
    }

    @Test
    public void aRemovedAccountAndAnUnreadableRunSayWhy() {
        final CiRepository.Target gone = new CiRepository.Target("weg", new ForgeProject("max/app", ""));

        Screens.launch(CiRunFragment.class, CiArguments.run(gone, 500L)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.forge_no_account), binding.emptyBody.getText().toString());
        });
        Screens.launch(CiRunFragment.class, CiArguments.run(fixture.target(), 1L)).onFragment(fragment -> {
            final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.forge_repo_not_found), binding.emptyBody.getText().toString());
        });
    }

    @Test
    public void leavingTheLogEndsItsViewModel() {
        server.on("/projects/max%2Fapp/jobs/61/trace", FakeServer.Reply.ok("läuft\n"));
        final CiJob job = new CiJob(61L, "test", "check", CiStatus.RUNNING, 0L, 0L, false, "");

        try (var scenario = Screens.launch(CiLogFragment.class, CiArguments.job(fixture.target(), job))) {
            scenario.onFragment(fragment -> {
                final FragmentCiBinding binding = FragmentCiBinding.bind(fragment.requireView());
                Screens.await(() -> binding.list.getAdapter().getItemCount() == 1);
            });
            scenario.moveToState(Lifecycle.State.DESTROYED);
        }
    }

    private static void restartFirstJob(
            final FragmentCiBinding binding
    ) {
        Screens.await(() -> CiFixture.row(binding.list, 1).findViewById(R.id.restart).isEnabled());
        CiFixture.row(binding.list, 1).findViewById(R.id.restart).performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    }

    private static String error(
            final FragmentCiBinding binding
    ) {
        return CiFixture.text(CiFixture.row(binding.list, 0), R.id.write_error);
    }
}
