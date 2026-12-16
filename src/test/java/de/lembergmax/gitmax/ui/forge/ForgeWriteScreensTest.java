package de.lembergmax.gitmax.ui.forge;

import static de.lembergmax.gitmax.ui.forge.ForgeFixture.row;
import static de.lembergmax.gitmax.ui.forge.ForgeFixture.text;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.json.JSONException;
import org.json.JSONObject;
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

import java.util.List;

/** Prüft Kommentieren und Mergen in der Detailansicht gegen einen Test-Server. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class ForgeWriteScreensTest {

    private static final String PULL = "{\"number\":5,\"title\":\"Neue Liste\",\"state\":\"open\",\"mergeable_state\":\"clean\","
            + "\"html_url\":\"https://github.com/max/app/pull/5\",\"user\":{\"login\":\"anna\"},"
            + "\"head\":{\"ref\":\"feature\",\"sha\":\"abc\",\"repo\":{\"full_name\":\"max/app\"}},"
            + "\"base\":{\"ref\":\"main\",\"repo\":{\"full_name\":\"max/app\"}}}";
    private static final String COMMENTS = "GET /repos/max/app/issues/5/comments";
    private static final String MERGE = "PUT /repos/max/app/pulls/5/merge";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final ForgeFixture fixture = new ForgeFixture();
    private FakeServer server;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        pull(PULL);
        server.on("/repos/max/app", FakeServer.Reply.ok("{\"default_branch\":\"main\",\"allow_rebase_merge\":false}"));
        server.on("/repos/max/app/commits/abc/check-runs",
                FakeServer.Reply.ok("{\"check_runs\":[{\"status\":\"completed\",\"conclusion\":\"success\"}]}"));
        server.on("/repos/max/app/commits/abc/status", FakeServer.Reply.ok("{\"total_count\":0}"));
        server.on(COMMENTS, FakeServer.Reply.ok("[]"));
        server.on("/repos/max/app/pulls/5/reviews", FakeServer.Reply.ok("[]"));
        server.on("/repos/max/app/pulls/5/comments", FakeServer.Reply.ok("[]"));
        fixture.connect(server, ProviderType.GITHUB, folder);
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void aCommentIsSentOnceAndThenShown() {
        server.on("POST /repos/max/app/issues/5/comments", FakeServer.Reply.status(201, "{}"));
        final FragmentScenario<ForgeDetailFragment> scenario = open(true);
        scenario.onFragment(fragment -> {
            final View view = fragment.requireView();
            Screens.await(() -> view.findViewById(R.id.comment_bar).getVisibility() == View.VISIBLE);
            final Button send = view.findViewById(R.id.send);
            assertFalse(send.isEnabled());
            server.on(COMMENTS, FakeServer.Reply.ok("[{\"body\":\"Sieht gut aus\",\"user\":{\"login\":\"max\"}}]"));

            type(view, "  Sieht gut aus  ");
            assertTrue(send.isEnabled());
            send.performClick();
            // Ein zweiter Tipp, solange gesendet wird, sendet nicht noch einmal.
            send.performClick();

            final RecyclerView list = view.findViewById(R.id.list);
            Screens.await(() -> row(list, 1) != null && text(row(list, 1), R.id.body).equals("Sieht gut aus"));
            assertEquals("", text(view, R.id.comment));
            assertEquals(1, sent("POST").size());
            assertEquals("Sieht gut aus", field(sent("POST").get(0).body(), "body"));
        });
    }

    @Test
    public void theDraftOfACommentSurvivesARotation() {
        final FragmentScenario<ForgeDetailFragment> scenario = open(true);
        scenario.onFragment(fragment -> {
            Screens.await(() -> fragment.requireView().findViewById(R.id.comment_bar).getVisibility() == View.VISIBLE);
            type(fragment.requireView(), "Halb fertig");
        });

        scenario.recreate();

        scenario.onFragment(fragment -> {
            final View view = fragment.requireView();
            Screens.await(() -> view.findViewById(R.id.comment_bar).getVisibility() == View.VISIBLE);
            assertEquals("Halb fertig", text(view, R.id.comment));
        });
    }

    @Test
    public void aRefusedCommentKeepsTheTextAndSaysWhichRightIsMissing() {
        server.on("POST /repos/max/app/issues/5/comments", FakeServer.Reply.status(403, "{}"));

        open(false).onFragment(fragment -> {
            final View view = fragment.requireView();
            Screens.await(() -> view.findViewById(R.id.comment_bar).getVisibility() == View.VISIBLE);
            type(view, "Hallo");

            view.findViewById(R.id.send).performClick();

            final TextInputLayout layout = view.findViewById(R.id.comment_layout);
            Screens.await(() -> layout.getError() != null);
            assertEquals(fragment.getString(R.string.forge_permission_comment_github), layout.getError().toString());
            assertEquals("Hallo", text(view, R.id.comment));
            assertTrue(view.findViewById(R.id.send).isEnabled());
        });
    }

    @Test
    public void mergingNeedsAConfirmationThatSurvivesARotationAndSendsTheShownCommit() {
        server.on(MERGE, FakeServer.Reply.ok("{\"merged\":true}"));
        server.on("DELETE /repos/max/app/git/refs/heads/feature", FakeServer.Reply.status(204, ""));
        final FragmentScenario<ForgeDetailFragment> scenario = open(true);
        scenario.onFragment(fragment -> {
            clickMerge(fragment.requireView());
            final AlertDialog dialog = dialog();
            assertTrue(shown(dialog, R.id.summary).contains("Neue Liste"));
            assertTrue(shown(dialog, R.id.summary).contains("feature → main"));
            assertEquals(fragment.getString(R.string.forge_ci_passed), shown(dialog, R.id.checks));
            assertEquals(View.GONE, dialog.findViewById(R.id.warning).getVisibility());
            // Rebase ist im Projekt abgeschaltet, Merge-Commit vorgewählt, das Löschen aus.
            assertEquals(View.GONE, dialog.findViewById(R.id.method_rebase).getVisibility());
            assertTrue(((RadioButton) dialog.findViewById(R.id.method_merge)).isChecked());
            final CheckBox delete = dialog.findViewById(R.id.delete_branch);
            assertFalse(delete.isChecked());
            ((RadioButton) dialog.findViewById(R.id.method_squash)).setChecked(true);
            delete.setChecked(true);
        });

        scenario.recreate();

        scenario.onFragment(fragment -> {
            final AlertDialog dialog = dialog();
            assertTrue(((RadioButton) dialog.findViewById(R.id.method_squash)).isChecked());
            assertTrue(((CheckBox) dialog.findViewById(R.id.delete_branch)).isChecked());
            pull(PULL.replace("\"state\":\"open\"", "\"state\":\"closed\",\"merged\":true"));
            assertTrue(sent("PUT").isEmpty());

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> row(list, 0) != null && row(list, 0).findViewById(R.id.state_note).getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.forge_state_merged), text(row(list, 0), R.id.state_note));
            assertEquals(View.GONE, row(list, 0).findViewById(R.id.merge).getVisibility());
            assertEquals(1, sent("PUT").size());
            assertEquals("abc", field(sent("PUT").get(0).body(), "sha"));
            assertEquals("squash", field(sent("PUT").get(0).body(), "merge_method"));
            assertEquals(1, sent("DELETE").size());
        });
    }

    @Test
    public void aBranchThatMovedSinceItWasShownIsNotMerged() {
        open(true).onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> button(list) != null);
            pull(PULL.replace("\"sha\":\"abc\"", "\"sha\":\"def\""));
            server.on("/repos/max/app/commits/def/check-runs", FakeServer.Reply.ok("{\"check_runs\":[]}"));
            server.on("/repos/max/app/commits/def/status", FakeServer.Reply.ok("{\"total_count\":0}"));

            button(list).performClick();

            assertError(list, fragment.getString(R.string.forge_changed));
            assertTrue(sent("PUT").isEmpty());
        });
    }

    @Test
    public void aRequestThatWasClosedMeanwhileIsNotMerged() {
        open(true).onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> button(list) != null);
            pull(PULL.replace("\"state\":\"open\"", "\"state\":\"closed\""));

            button(list).performClick();

            assertError(list, fragment.getString(R.string.forge_no_longer_open));
            assertEquals(View.GONE, row(list, 0).findViewById(R.id.merge).getVisibility());
        });
    }

    @Test
    public void aConflictIsNamedInTheConfirmationAndAfterTheRefusal() {
        pull(PULL.replace("\"mergeable_state\":\"clean\"", "\"mergeable_state\":\"dirty\""));
        server.on(MERGE, FakeServer.Reply.status(405, "{\"message\":\"Pull Request is not mergeable\"}"));

        open(true).onFragment(fragment -> {
            final View view = fragment.requireView();
            clickMerge(view);
            final String conflict = fragment.getString(R.string.forge_blocker_conflict, "main");
            assertEquals(conflict, shown(dialog(), R.id.warning));

            dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            assertError(view.findViewById(R.id.list), conflict);
            assertTrue(sent("DELETE").isEmpty());
        });
    }

    @Test
    public void aCommitThatArrivedDuringTheMergeAsksToCheckAgain() {
        server.on(MERGE, FakeServer.Reply.status(409, "{\"message\":\"Head branch was modified.\"}"));

        open(true).onFragment(fragment -> {
            final View view = fragment.requireView();
            clickMerge(view);

            dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            assertError(view.findViewById(R.id.list), fragment.getString(R.string.forge_changed));
        });
    }

    @Test
    public void anUnclearAnswerIsNotToBeRepeatedBlindly() {
        server.on(MERGE, FakeServer.Reply.status(502, "{}"));

        open(true).onFragment(fragment -> {
            final View view = fragment.requireView();
            clickMerge(view);

            dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            assertError(view.findViewById(R.id.list), fragment.getString(R.string.forge_uncertain));
            assertEquals(1, sent("PUT").size());
        });
    }

    @Test
    public void aDraftCannotBeMerged() {
        pull(PULL.replace("\"state\":\"open\"", "\"state\":\"open\",\"draft\":true"));

        open(true).onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> row(list, 0) != null && row(list, 0).findViewById(R.id.state_note).getVisibility() == View.VISIBLE);

            assertEquals(fragment.getString(R.string.forge_blocker_draft), text(row(list, 0), R.id.state_note));
            assertEquals(View.GONE, row(list, 0).findViewById(R.id.merge).getVisibility());
        });
    }

    @Test
    public void anIssueCanBeCommentedButNotMerged() {
        open(false).onFragment(fragment -> {
            final View view = fragment.requireView();
            Screens.await(() -> view.findViewById(R.id.comment_bar).getVisibility() == View.VISIBLE);
            final RecyclerView list = view.findViewById(R.id.list);

            assertEquals(View.GONE, row(list, 0).findViewById(R.id.merge).getVisibility());
        });
    }

    private void pull(
            final String reply
    ) {
        server.on("/repos/max/app/pulls/5", FakeServer.Reply.ok(reply));
    }

    private FragmentScenario<ForgeDetailFragment> open(
            final boolean changeRequest
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString("account", "konto");
        arguments.putBoolean("request", changeRequest);
        arguments.putString("project", "max/app");
        arguments.putLong("number", 5L);
        return Screens.launch(ForgeDetailFragment.class, arguments);
    }

    private static Button button(
            final RecyclerView list
    ) {
        final View header = row(list, 0);
        if (header == null || header.findViewById(R.id.merge).getVisibility() != View.VISIBLE) {
            return null;
        }
        return header.findViewById(R.id.merge);
    }

    private static void clickMerge(
            final View view
    ) {
        final RecyclerView list = view.findViewById(R.id.list);
        Screens.await(() -> button(list) != null);
        button(list).performClick();
        Screens.await(() -> ShadowDialog.getLatestDialog() != null && ShadowDialog.getLatestDialog().isShowing());
    }

    private static AlertDialog dialog() {
        ShadowLooper.idleMainLooper();
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private static String shown(
            final AlertDialog dialog,
            final int id
    ) {
        return ((TextView) dialog.findViewById(id)).getText().toString();
    }

    private static void assertError(
            final RecyclerView list,
            final String expected
    ) {
        Screens.await(() -> row(list, 0) != null && row(list, 0).findViewById(R.id.write_error).getVisibility() == View.VISIBLE
                && text(row(list, 0), R.id.write_error).equals(expected));
    }

    private static void type(
            final View view,
            final String value
    ) {
        ((EditText) view.findViewById(R.id.comment)).setText(value);
    }

    private List<FakeServer.Recorded> sent(
            final String method
    ) {
        return server.requests().stream().filter(request -> request.method().equals(method)).toList();
    }

    private static String field(
            final String json,
            final String name
    ) {
        try {
            return new JSONObject(json).getString(name);
        } catch (final JSONException unreadable) {
            throw new AssertionError(unreadable);
        }
    }
}
