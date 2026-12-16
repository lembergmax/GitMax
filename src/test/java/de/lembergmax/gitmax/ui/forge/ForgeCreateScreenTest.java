package de.lembergmax.gitmax.ui.forge;

import static de.lembergmax.gitmax.ui.forge.ForgeFixture.text;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.navigation.Navigation;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentForgeListBinding;
import de.lembergmax.gitmax.databinding.FragmentRepoDetailBinding;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.repo.RepoDetailFragment;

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

import java.io.File;
import java.util.List;

/** Prüft das Anlegen eines Pull-Requests samt Einstiegen, gegen einen Test-Server und ein echtes lokales Repo. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class ForgeCreateScreenTest {

    private static final String BRANCH_HEAD = "/repos/max/app/git/ref/heads/feature";
    private static final String CREATE = "POST /repos/max/app/pulls";
    private static final String CREATED = "{\"number\":8,\"title\":\"Neu\",\"head\":{\"ref\":\"feature\",\"sha\":\"abc\"},"
            + "\"base\":{\"ref\":\"main\"}}";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final ForgeFixture fixture = new ForgeFixture();
    private FakeServer server;
    private File repo;
    private File remote;

    @Before
    public void setUp() throws Exception {
        // Ohne die Erlaubnis wartete das Pushen auf eine Antwort, die hier nie kommt.
        shadowOf(fixture.app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        server = new FakeServer();
        server.on("/repos/max/app", FakeServer.Reply.ok("{\"default_branch\":\"main\"}"));
        server.on("/repos/max/app/branches", FakeServer.Reply.ok("[{\"name\":\"main\"},{\"name\":\"develop\"}]"));
        server.on("GET /repos/max/app/pulls", FakeServer.Reply.ok("[]"));
        server.on(CREATE, FakeServer.Reply.status(201, CREATED));
        fixture.connect(server, ProviderType.GITHUB, folder);
        remote = folder.newFolder("remote.git");
        repo = ForgeFixture.featureRepo(folder, remote);
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void theFormIsPrefilledAndAsksToPushABranchTheServerDoesNotHave() {
        open().onFragment(fragment -> {
            final View view = fragment.requireView();
            awaitForm(view);

            assertEquals("Add the list", text(view, R.id.title_input));
            assertEquals("main", text(view, R.id.base_input));
            assertEquals("max/app", text(view, R.id.project));
            assertEquals(fragment.getString(R.string.forge_create_from, "feature"), text(view, R.id.source));
            assertEquals(View.VISIBLE, view.findViewById(R.id.publish_banner).getVisibility());
            assertEquals(fragment.getString(R.string.forge_create_unpublished, "feature"), text(view, R.id.publish_text));
            assertFalse(view.findViewById(R.id.submit).isEnabled());
            assertTrue(view.findViewById(R.id.push).isEnabled());
        });
    }

    @Test
    public void afterPushingTheRequestIsCreatedOnceAndItsDetailsOpen() throws Exception {
        final String head = ForgeFixture.head(repo, "feature");
        open().onFragment(fragment -> {
            final View view = fragment.requireView();
            awaitForm(view);
            final TestNavHostController navigation = navigation(fragment);
            serverHas(head);

            view.findViewById(R.id.push).performClick();

            Screens.await(() -> view.findViewById(R.id.publish_banner).getVisibility() == View.GONE
                    && view.findViewById(R.id.submit).isEnabled());
            type(view, R.id.title_input, "Neue Liste");
            type(view, R.id.body_input, "Macht alles schneller.");
            ((MaterialSwitch) view.findViewById(R.id.draft)).setChecked(true);

            view.findViewById(R.id.submit).performClick();
            // Ein zweiter Tipp, solange angelegt wird, legt nichts Zweites an.
            view.findViewById(R.id.submit).performClick();

            Screens.await(() -> navigation.getCurrentDestination().getId() == R.id.forgeDetailFragment);
            assertEquals(1, posts().size());
            assertEquals("Neue Liste", field(posts().get(0).body(), "title"));
            assertEquals("feature", field(posts().get(0).body(), "head"));
            assertEquals("main", field(posts().get(0).body(), "base"));
            assertEquals("Macht alles schneller.", field(posts().get(0).body(), "body"));
            assertEquals("true", field(posts().get(0).body(), "draft"));
        });
        assertEquals(head, ForgeFixture.head(remote, "feature"));
    }

    @Test
    public void aFailedPushIsShownAndCanBeRepeated() throws Exception {
        ForgeFixture.redirect(repo, new File(folder.getRoot(), "gibt-es-nicht.git"));

        open().onFragment(fragment -> {
            final View view = fragment.requireView();
            awaitForm(view);

            view.findViewById(R.id.push).performClick();

            Screens.await(() -> view.findViewById(R.id.error).getVisibility() == View.VISIBLE);
            assertTrue(view.findViewById(R.id.push).isEnabled());
            assertTrue(posts().isEmpty());
        });
    }

    @Test
    public void newCommitsThatAreNotPushedAreNamedBeforeCreatingWithoutThem() throws Exception {
        serverHas(ForgeFixture.head(repo, "main"));

        open().onFragment(fragment -> {
            final View view = fragment.requireView();
            awaitForm(view);
            final TestNavHostController navigation = navigation(fragment);
            assertEquals(fragment.getString(R.string.forge_create_outdated, "feature"), text(view, R.id.publish_text));

            view.findViewById(R.id.submit).performClick();

            ShadowLooper.idleMainLooper();
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertEquals(fragment.getString(R.string.forge_create_push_body),
                    ((TextView) dialog.findViewById(android.R.id.message)).getText().toString());
            assertTrue(posts().isEmpty());
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();

            Screens.await(() -> navigation.getCurrentDestination().getId() == R.id.forgeDetailFragment);
            assertEquals(1, posts().size());
        });
    }

    @Test
    public void theDraftSurvivesARotation() throws Exception {
        serverHas(ForgeFixture.head(repo, "feature"));
        final FragmentScenario<ForgeCreateFragment> scenario = open();
        scenario.onFragment(fragment -> {
            final View view = fragment.requireView();
            awaitForm(view);
            type(view, R.id.title_input, "Mein Titel");
            type(view, R.id.base_input, "develop");
            type(view, R.id.body_input, "Halb fertig");
            ((MaterialSwitch) view.findViewById(R.id.draft)).setChecked(true);
        });

        scenario.recreate();

        scenario.onFragment(fragment -> {
            final View view = fragment.requireView();
            awaitForm(view);
            assertEquals("Mein Titel", text(view, R.id.title_input));
            assertEquals("develop", text(view, R.id.base_input));
            assertEquals("Halb fertig", text(view, R.id.body_input));
            assertTrue(((MaterialSwitch) view.findViewById(R.id.draft)).isChecked());
        });
    }

    @Test
    public void titleAndTargetAreCheckedBeforeAnythingIsSent() throws Exception {
        serverHas(ForgeFixture.head(repo, "feature"));

        open().onFragment(fragment -> {
            final View view = fragment.requireView();
            awaitForm(view);
            type(view, R.id.title_input, "  ");

            view.findViewById(R.id.submit).performClick();

            assertEquals(fragment.getString(R.string.forge_create_title_missing),
                    String.valueOf(((TextInputLayout) view.findViewById(R.id.title_layout)).getError()));
            type(view, R.id.title_input, "Titel");
            assertNull(((TextInputLayout) view.findViewById(R.id.title_layout)).getError());
            type(view, R.id.base_input, "feature");

            view.findViewById(R.id.submit).performClick();

            assertEquals(fragment.getString(R.string.forge_create_base_missing, "feature"),
                    String.valueOf(((TextInputLayout) view.findViewById(R.id.base_layout)).getError()));
            ShadowLooper.idleMainLooper();
            assertTrue(posts().isEmpty());
        });
    }

    @Test
    public void aRefusalIsExplainedAndTheButtonWorksAgain() throws Exception {
        serverHas(ForgeFixture.head(repo, "feature"));
        server.on(CREATE, FakeServer.Reply.status(422, "{\"message\":\"Validation Failed\",\"errors\":[{\"message\":"
                + "\"A pull request already exists for max:feature.\"}]}"));

        open().onFragment(fragment -> {
            final View view = fragment.requireView();
            awaitForm(view);

            view.findViewById(R.id.submit).performClick();

            Screens.await(() -> view.findViewById(R.id.error).getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.forge_refused_already_open), text(view, R.id.error));
            assertTrue(view.findViewById(R.id.submit).isEnabled());
        });
    }

    @Test
    public void theDefaultBranchCannotBeItsOwnSource() throws Exception {
        ForgeFixture.checkout(repo, "main");

        open().onFragment(fragment -> {
            final View view = fragment.requireView();
            Screens.await(() -> view.findViewById(R.id.blocked).getVisibility() == View.VISIBLE);

            assertEquals(fragment.getString(R.string.forge_create_on_default, "main"), text(view, R.id.blocked));
            assertEquals(View.GONE, view.findViewById(R.id.form).getVisibility());
            assertEquals(View.VISIBLE, view.findViewById(R.id.retry).getVisibility());
        });
    }

    @Test
    public void aRepoTheTokenCannotSeeSaysSo() {
        server.on("/repos/max/app", FakeServer.Reply.status(404, "{}"));

        open().onFragment(fragment -> {
            final View view = fragment.requireView();
            Screens.await(() -> view.findViewById(R.id.blocked).getVisibility() == View.VISIBLE);
            assertEquals(fragment.getString(R.string.forge_repo_not_found), text(view, R.id.blocked));
            server.on("/repos/max/app", FakeServer.Reply.ok("{\"default_branch\":\"main\"}"));

            view.findViewById(R.id.retry).performClick();

            awaitForm(view);
        });
    }

    @Test
    public void aDetachedHeadCannotBeTheSource() throws Exception {
        ForgeFixture.checkout(repo, ForgeFixture.head(repo, "feature"));

        open().onFragment(fragment -> {
            final View view = fragment.requireView();
            Screens.await(() -> view.findViewById(R.id.blocked).getVisibility() == View.VISIBLE);

            assertEquals(fragment.getString(R.string.forge_create_detached), text(view, R.id.blocked));
        });
    }

    @Test
    public void theRepoMenuOffersTheNewRequestAwayFromTheDefaultBranch() {
        Screens.launch(RepoDetailFragment.class, repoArguments(RepoDetailFragment.ARG_DIRECTORY)).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            Screens.await(() -> binding.toolbar.getMenu().findItem(R.id.action_new_request).isVisible());
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_new_request, 0);

            assertNotNull(navigation.getCurrentDestination());
            assertEquals(R.id.forgeCreateFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void onTheDefaultBranchTheRepoMenuDoesNotOfferIt() throws Exception {
        ForgeFixture.checkout(repo, "main");

        Screens.launch(RepoDetailFragment.class, repoArguments(RepoDetailFragment.ARG_DIRECTORY)).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            Screens.await(() -> binding.toolbar.getMenu().findItem(R.id.action_forge).isVisible()
                    && binding.progress.getVisibility() != View.VISIBLE);

            assertFalse(binding.toolbar.getMenu().findItem(R.id.action_new_request).isVisible());
        });
    }

    @Test
    public void theListOfRequestsOffersTheNewRequestAwayFromTheDefaultBranch() {
        Screens.launch(ForgeListFragment.class, repoArguments(ForgeListFragment.ARG_DIRECTORY)).onFragment(fragment -> {
            final FragmentForgeListBinding binding = FragmentForgeListBinding.bind(fragment.requireView());
            Screens.await(() -> binding.toolbar.getMenu().findItem(R.id.action_new_request).isVisible());
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.forgeListFragment);

            binding.tabs.getTabAt(1).select();
            Screens.await(() -> !binding.toolbar.getMenu().findItem(R.id.action_new_request).isVisible());
            binding.tabs.getTabAt(0).select();
            Screens.await(() -> binding.toolbar.getMenu().findItem(R.id.action_new_request).isVisible());

            binding.toolbar.getMenu().performIdentifierAction(R.id.action_new_request, 0);

            assertEquals(R.id.forgeCreateFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void onTheDefaultBranchTheListDoesNotOfferIt() throws Exception {
        ForgeFixture.checkout(repo, "main");

        Screens.launch(ForgeListFragment.class, repoArguments(ForgeListFragment.ARG_DIRECTORY)).onFragment(fragment -> {
            final FragmentForgeListBinding binding = FragmentForgeListBinding.bind(fragment.requireView());
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);

            assertFalse(binding.toolbar.getMenu().findItem(R.id.action_new_request).isVisible());
        });
    }

    private FragmentScenario<ForgeCreateFragment> open() {
        return Screens.launch(ForgeCreateFragment.class, repoArguments(ForgeCreateFragment.ARG_DIRECTORY));
    }

    private Bundle repoArguments(
            final String key
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(key, repo.getAbsolutePath());
        return arguments;
    }

    /** Wie {@link Screens#navigation}, aber mit dem Pflichtargument des Ziels. */
    private TestNavHostController navigation(
            final Fragment fragment
    ) {
        final TestNavHostController controller = new TestNavHostController(fragment.requireContext());
        controller.setGraph(R.navigation.nav_main);
        controller.setCurrentDestination(R.id.forgeCreateFragment, repoArguments(ForgeCreateFragment.ARG_DIRECTORY));
        Navigation.setViewNavController(fragment.requireView(), controller);
        return controller;
    }

    private void serverHas(
            final String head
    ) {
        server.on(BRANCH_HEAD, FakeServer.Reply.ok("{\"object\":{\"sha\":\"" + head + "\"}}"));
    }

    private static void awaitForm(
            final View view
    ) {
        Screens.await(() -> view.findViewById(R.id.form).getVisibility() == View.VISIBLE
                && view.findViewById(R.id.progress).getVisibility() != View.VISIBLE);
    }

    private static void type(
            final View view,
            final int id,
            final String value
    ) {
        ((EditText) view.findViewById(id)).setText(value);
    }

    private List<FakeServer.Recorded> posts() {
        return server.requests().stream().filter(request -> request.method().equals("POST")).toList();
    }

    private static String field(
            final String json,
            final String name
    ) {
        try {
            return String.valueOf(new JSONObject(json).get(name));
        } catch (final JSONException unreadable) {
            throw new AssertionError(unreadable);
        }
    }
}
