package de.lembergmax.gitmax.ui.forge;

import static de.lembergmax.gitmax.ui.forge.ForgeFixture.row;
import static de.lembergmax.gitmax.ui.forge.ForgeFixture.text;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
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
import org.robolectric.shadows.ShadowLooper;

/** Prüft die Bestätigung zum Mergen bei GitLab: Fast-forward statt Rebase, Hinweise des Projekts, fehlendes Recht. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class ForgeGitlabScreensTest {

    private static final String REQUEST = "/projects/max%2Fapp/merge_requests/5";
    private static final String MERGE_REQUEST = "{\"iid\":5,\"title\":\"MR\",\"state\":\"opened\",\"sha\":\"abc\","
            + "\"source_branch\":\"feature\",\"target_branch\":\"main\",\"source_project_id\":1,\"target_project_id\":1,"
            + "\"detailed_merge_status\":\"ci_must_pass\",\"force_remove_source_branch\":true,"
            + "\"head_pipeline\":{\"status\":\"failed\"}}";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final ForgeFixture fixture = new ForgeFixture();
    private FakeServer server;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        server.on(REQUEST, FakeServer.Reply.ok(MERGE_REQUEST));
        server.on(REQUEST + "/notes", FakeServer.Reply.ok("[]"));
        server.on("/projects/max%2Fapp", FakeServer.Reply.ok("{\"default_branch\":\"main\",\"merge_method\":\"ff\","
                + "\"squash_option\":\"never\"}"));
        server.on("PUT " + REQUEST + "/merge", FakeServer.Reply.status(401, "{}"));
        fixture.connect(server, ProviderType.GITLAB, folder);
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void theConfirmationFollowsTheProjectAndAMissingRightNamesTheScope() {
        final Bundle arguments = new Bundle();
        arguments.putString("account", "konto");
        arguments.putBoolean("request", true);
        arguments.putString("project", "max/app");
        arguments.putLong("number", 5L);

        Screens.launch(ForgeDetailFragment.class, arguments).onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> row(list, 0) != null && row(list, 0).findViewById(R.id.merge).getVisibility() == View.VISIBLE);
            row(list, 0).findViewById(R.id.merge).performClick();
            Screens.await(() -> ShadowDialog.getLatestDialog() != null && ShadowDialog.getLatestDialog().isShowing());
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();

            assertEquals(fragment.getString(R.string.forge_ci_failed), shown(dialog, R.id.checks));
            assertEquals(fragment.getString(R.string.forge_blocker_checks), shown(dialog, R.id.warning));
            assertEquals(View.GONE, dialog.findViewById(R.id.method_merge).getVisibility());
            assertEquals(View.GONE, dialog.findViewById(R.id.method_squash).getVisibility());
            assertEquals(fragment.getString(R.string.forge_method_fast_forward), shown(dialog, R.id.method_rebase));
            assertEquals(fragment.getString(R.string.forge_merge_request_deletes), shown(dialog, R.id.note));

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            ShadowLooper.idleMainLooper();
            Screens.await(() -> row(list, 0).findViewById(R.id.write_error).getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.forge_permission_gitlab), text(row(list, 0), R.id.write_error));
            assertTrue(server.requests().stream().anyMatch(sent -> sent.method().equals("PUT")
                    && sent.body().contains("\"should_remove_source_branch\":false")));
        });
    }

    private static String shown(
            final AlertDialog dialog,
            final int id
    ) {
        return ((TextView) dialog.findViewById(id)).getText().toString();
    }
}
