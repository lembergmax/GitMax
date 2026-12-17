package de.lembergmax.gitmax.ui.discover;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.color.MaterialColors;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.UpdateRequest;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationState;
import de.lembergmax.gitmax.storage.SharedPreferencesKeyValueStore;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.json.JSONArray;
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
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;

/**
 * Das Klon-Sheet: wohin jedes Repo kommt, was die Schalter bewirken und was danach in der Warteschlange und im Journal steht.
 * Was nicht über ein lokales Bare-Repo läuft, wird am Ende abgebrochen; {@code example.invalid} lässt sich nie auflösen.
 */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class CloneSheetTest {

    private static final String ALPHA = "https://example.invalid/max/alpha.git";
    private static final String BRAVO = "https://example.invalid/max/bravo.git";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);

    @Before
    public void setUp() {
        AllFilesAccessShadow.grant(true);
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
    }

    /** Beendet alles, was noch läuft, bevor der Ordner des Tests verschwindet. */
    @After
    public void stopOperations() {
        services.operations().cancelAll();
        Screens.await(() -> entries().stream().allMatch(entry -> entry.state().isFinished()));
    }

    @Test
    public void withoutAWorkspaceNothingCanBeStarted() {
        open((fragment, root) -> {
            final View sheet = show(fragment, 0, ALPHA);

            assertEquals(text(R.string.clone_target_missing), Taps.text(sheet, R.id.target_path));
            assertFalse(sheet.findViewById(R.id.confirm).isEnabled());
        });
    }

    @Test
    public void aNewRepoIsClonedWithTheChosenOptions() throws Exception {
        final File workspace = workspace("arbeit");
        final File target = new File(workspace, "alpha");

        // Ein Server, der die Verbindung annimmt und schweigt: Der Klon läuft, bis er abgebrochen wird.
        try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            final String address = "https://127.0.0.1:" + silent.getLocalPort() + "/max/alpha.git";
            open((fragment, root) -> {
                final BottomNavigationView tabs = navigationBar(fragment);
                final View sheet = show(fragment, 1, address);
                assertEquals(text(R.string.clone_title_one), Taps.text(sheet, R.id.title));
                assertEquals(workspace.getAbsolutePath(), Taps.text(sheet, R.id.target_path));
                assertEquals(app.getString(R.string.clone_row_new, "alpha"), folderTexts(sheet).get(0));
                assertEquals(View.GONE, sheet.findViewById(R.id.option_update_existing).getVisibility());
                assertEquals(View.GONE, sheet.findViewById(R.id.target_change).getVisibility());
                assertEquals(text(R.string.clone_confirm), Taps.text(sheet, R.id.confirm));

                toggle(sheet, R.id.option_shallow);
                toggle(sheet, R.id.option_submodules);
                sheet.findViewById(R.id.confirm).performClick();

                Screens.await(() -> journal(target) != null);
                assertEquals(address, journal(target).optString("url"));
                assertTrue(journal(target).optBoolean("shallow"));
                assertTrue(journal(target).optBoolean("submodules"));
                Screens.await(() -> entries().size() == 1);
                assertEquals(OperationKind.CLONE, entries().get(0).kind());
                assertEquals(target.getAbsolutePath(), entries().get(0).directory());
                Screens.await(() -> fragment.getChildFragmentManager().findFragmentByTag("CloneSheet") == null);

                Taps.snackbarAction(fragment, app.getString(R.string.clone_started, 1));
                assertEquals(R.id.activityFragment, tabs.getSelectedItemId());
            });
            services.operations().cancelAll();
        }
    }

    @Test
    public void sshNeedsAKeyAndThenClonesTheSshAddress() throws Exception {
        final File target = new File(workspace("arbeit"), "alpha");

        open((fragment, root) -> {
            final View sheet = show(fragment, 1, ALPHA);
            final TextView hint = sheet.findViewById(R.id.option_ssh_hint);
            toggle(sheet, R.id.option_ssh);

            assertEquals(text(R.string.clone_option_ssh_missing), hint.getText().toString());
            assertEquals(MaterialColors.getColor(hint, androidx.appcompat.R.attr.colorError), hint.getCurrentTextColor());
            assertFalse(sheet.findViewById(R.id.confirm).isEnabled());

            toggle(sheet, R.id.option_ssh);
            assertTrue(sheet.findViewById(R.id.confirm).isEnabled());
            registerSshKey();
            toggle(sheet, R.id.option_ssh);
            assertEquals(text(R.string.clone_option_ssh_hint), hint.getText().toString());
            assertTrue(sheet.findViewById(R.id.confirm).isEnabled());

            sheet.findViewById(R.id.confirm).performClick();

            Screens.await(() -> journal(target) != null);
            assertEquals("git@example.invalid:max/alpha.git", journal(target).optString("url"));
        });
    }

    @Test
    public void aRepoThatIsAlreadyThereIsUpdatedWithItsOwnStrategy() throws Exception {
        final File workspace = workspace("arbeit");
        final File repo = divergedClone(workspace, "alpha", ALPHA);
        services.repoSettings().setUpdateStrategy(repo, UpdateRequest.Strategy.REBASE);

        open((fragment, root) -> {
            final View sheet = show(fragment, 1, ALPHA);
            assertEquals(app.getString(R.string.clone_row_exists, "alpha"), folderTexts(sheet).get(0));
            assertEquals(View.VISIBLE, sheet.findViewById(R.id.option_update_existing).getVisibility());
            assertTrue(((CompoundButton) sheet.findViewById(R.id.option_update_existing)).isChecked());
            assertEquals(text(R.string.clone_confirm_update), Taps.text(sheet, R.id.confirm));

            sheet.findViewById(R.id.confirm).performClick();

            Screens.await(() -> entries().size() == 1 && entries().get(0).state().isFinished());
            assertEquals(OperationKind.UPDATE, entries().get(0).kind());
            assertEquals(OperationState.SUCCEEDED, entries().get(0).state());
            assertTrue(new File(repo, "fern.txt").exists());
            // Aufgesetzt, nicht zusammengeführt: Der eigene Commit hat nur einen Vorgänger.
            assertEquals(1, headCommit(repo).getParentCount());
            assertEquals("Hier", headCommit(repo).getShortMessage());
        });
    }

    @Test
    public void leavingOutTheExistingRepoStartsNothing() throws Exception {
        divergedClone(workspace("arbeit"), "alpha", ALPHA);

        open((fragment, root) -> {
            final View sheet = show(fragment, 1, ALPHA);
            toggle(sheet, R.id.option_update_existing);

            sheet.findViewById(R.id.confirm).performClick();

            Taps.awaitSnackbar(fragment, text(R.string.clone_nothing_to_do));
            assertTrue(entries().isEmpty());
        });
    }

    @Test
    public void aForeignFolderKeepsItsContentAndTheCloneGetsAnotherName() throws Exception {
        final File workspace = workspace("arbeit");
        assertTrue(new File(workspace, "alpha").mkdirs());
        SyncRepos.write(new File(workspace, "alpha"), "meins.txt", "bleibt\n");
        assertTrue(new File(workspace, "bravo").mkdirs());
        repoWithOrigin(new File(workspace, "bravo-max"), "https://example.invalid/other/bravo.git");

        open((fragment, root) -> {
            final View sheet = show(fragment, 2, ALPHA, BRAVO);

            assertEquals(List.of(app.getString(R.string.clone_row_new, "alpha-max"),
                    app.getString(R.string.clone_row_new, "bravo-2")), folderTexts(sheet));
            assertEquals(app.getString(R.string.clone_title_many, 2), Taps.text(sheet, R.id.title));
        });
    }

    @Test
    public void anUnfinishedCloneIsContinuedInItsFolder() throws Exception {
        final File workspace = workspace("arbeit");
        final File unfinished = new File(workspace, "alpha");
        repoWithOrigin(unfinished, ALPHA);
        SyncRepos.write(new File(unfinished, ".git"), "GITMAX_PARTIAL_CLONE", "not finished\n");

        open((fragment, root) -> {
            final View sheet = show(fragment, 1, ALPHA);

            assertEquals(app.getString(R.string.clone_row_new, "alpha"), folderTexts(sheet).get(0));
            assertEquals(View.GONE, sheet.findViewById(R.id.option_update_existing).getVisibility());
        });
    }

    @Test
    public void theSameRepoTwiceCountsOnce() throws Exception {
        workspace("arbeit");

        open((fragment, root) -> {
            final View sheet = show(fragment, 2, ALPHA, "git@example.invalid:Max/Alpha.git", "keine adresse", BRAVO);

            assertEquals(List.of("max/alpha", "max/bravo"), names(sheet));
        });
    }

    @Test
    public void theTargetFolderCanBeChosenAmongSeveral() throws Exception {
        final File first = workspace("erste");
        final File second = workspace("zweite");
        repoWithOrigin(new File(first, "alpha"), ALPHA);

        open((fragment, root) -> {
            final View sheet = show(fragment, 1, ALPHA);
            assertEquals(View.VISIBLE, sheet.findViewById(R.id.target_change).getVisibility());
            assertEquals(app.getString(R.string.clone_row_exists, "alpha"), folderTexts(sheet).get(0));

            sheet.findViewById(R.id.target_change).performClick();
            AlertDialog dialog = Taps.dialog();
            assertEquals(2, dialog.getListView().getAdapter().getCount());
            assertEquals(0, dialog.getListView().getCheckedItemPosition());
            Taps.cancel(dialog);
            assertEquals(first.getAbsolutePath(), Taps.text(sheet, R.id.target_path));

            sheet.findViewById(R.id.target_change).performClick();
            Taps.pick(Taps.dialog(), 1);

            Screens.await(() -> Taps.text(sheet, R.id.target_path).equals(second.getAbsolutePath())
                    && folderTexts(sheet).equals(List.of(app.getString(R.string.clone_row_new, "alpha"))));
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    /** Wartet auf das Sheet über {@code host} mit so vielen Zeilen und liefert seine Ansicht. */
    static View awaitSheet(
            final Fragment host,
            final int rows
    ) {
        Screens.await(() -> {
            final Fragment sheet = host.getChildFragmentManager().findFragmentByTag("CloneSheet");
            return sheet != null && sheet.getView() != null
                    && ((ViewGroup) sheet.getView().findViewById(R.id.plan_container)).getChildCount() == rows;
        });
        return host.getChildFragmentManager().findFragmentByTag("CloneSheet").requireView();
    }

    static List<String> names(
            final View sheet
    ) {
        return texts(sheet, R.id.name);
    }

    private static List<String> folderTexts(
            final View sheet
    ) {
        return texts(sheet, R.id.folder);
    }

    private static List<String> texts(
            final View sheet,
            final int id
    ) {
        final ViewGroup container = sheet.findViewById(R.id.plan_container);
        final List<String> texts = new ArrayList<>();
        for (int index = 0; index < container.getChildCount(); index += 1) {
            texts.add(Taps.text(container.getChildAt(index), id));
        }
        return texts;
    }

    private View show(
            final Fragment host,
            final int rows,
            final String... urls
    ) {
        CloneSheetFragment.show(host.getChildFragmentManager(), List.of(urls));
        ShadowLooper.idleMainLooper();
        final View sheet = awaitSheet(host, rows);
        assertNotNull(sheet);
        return sheet;
    }

    private void open(
            final Taps.Screen test
    ) {
        try (FragmentScenario<DiscoverFragment> screen = Screens.launch(DiscoverFragment.class)) {
            screen.onFragment(fragment -> Taps.run(test, fragment, fragment.requireView()));
        }
    }

    /** Die App schaltet nach dem Start auf „Aktivität“ um; in einer Test-Activity braucht es dafür eine Leiste. */
    private static BottomNavigationView navigationBar(
            final Fragment fragment
    ) {
        final BottomNavigationView bar = new BottomNavigationView(fragment.requireContext());
        bar.setId(R.id.navigation);
        bar.inflateMenu(R.menu.menu_main_nav);
        ((ViewGroup) fragment.requireActivity().findViewById(android.R.id.content)).addView(bar);
        return bar;
    }

    private static void toggle(
            final View sheet,
            final int id
    ) {
        ((CompoundButton) sheet.findViewById(id)).toggle();
        ShadowLooper.idleMainLooper();
    }

    private List<OperationEntry> entries() {
        ShadowLooper.idleMainLooper();
        return services.operations().entries().getValue();
    }

    /** Der Auftrag im Klon-Journal für dieses Ziel oder {@code null}. */
    private JSONObject journal(
            final File target
    ) {
        final String raw = new SharedPreferencesKeyValueStore(app, "gitmax_state").get("clone.journal.v2").orElse("[]");
        try {
            final JSONArray array = new JSONArray(raw);
            for (int index = 0; index < array.length(); index += 1) {
                final JSONObject entry = array.getJSONObject(index);
                if (entry.getString("target").equals(target.getAbsolutePath())) {
                    return entry;
                }
            }
            return null;
        } catch (final JSONException malformed) {
            throw new IllegalStateException(malformed);
        }
    }

    /** Ein Schlüssel in der Liste; die Oberfläche braucht vor dem Klonen nur zu wissen, dass es einen gibt. */
    private void registerSshKey() {
        new SharedPreferencesKeyValueStore(app, "gitmax_state").put("ssh.keys", "[{\"id\":\"k\",\"label\":\"Test\","
                + "\"type\":\"ED25519\",\"public\":\"ssh-ed25519 AAAA\",\"fingerprint\":\"SHA256:x\",\"created\":0}]");
    }

    private File workspace(
            final String name
    ) throws IOException {
        final File workspace = folder.newFolder(name);
        services.workspace().addRoot(workspace);
        return workspace;
    }

    private static void repoWithOrigin(
            final File directory,
            final String origin
    ) throws Exception {
        try (Git git = Git.init().setInitialBranch("main").setDirectory(directory).call()) {
            final StoredConfig config = git.getRepository().getConfig();
            config.setString("remote", "origin", "url", origin);
            config.save();
        }
    }

    /**
     * Ein Klon, der mit {@code address} eingetragen ist, aber über {@code insteadOf} mit einem lokalen Bare-Repo spricht; dort
     * und hier gibt es je einen neuen Commit.
     */
    private File divergedClone(
            final File workspace,
            final String name,
            final String address
    ) throws Exception {
        final File repo = SyncRepos.clone(folder.getRoot(), workspace, name);
        final File server = SyncRepos.server(folder.getRoot(), name);
        final File other = new File(folder.getRoot(), name + "-anderswo");
        Git.cloneRepository().setURI(server.getAbsolutePath()).setDirectory(other).call().close();
        SyncRepos.write(other, "fern.txt", "f\n");
        SyncRepos.commitAll(other, "Dort");
        try (Git git = Git.open(other)) {
            git.push().call();
        }
        SyncRepos.write(repo, "hier.txt", "h\n");
        SyncRepos.commitAll(repo, "Hier");
        try (Git git = Git.open(repo)) {
            final StoredConfig config = git.getRepository().getConfig();
            config.setString("remote", "origin", "url", address);
            config.setString("url", server.toURI().toString(), "insteadOf", address);
            config.setString("user", null, "name", "Max");
            config.setString("user", null, "email", "max@example.invalid");
            config.save();
        }
        return repo;
    }

    private static RevCommit headCommit(
            final File repo
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            return git.log().setMaxCount(1).call().iterator().next();
        }
    }

    private String text(
            final int id
    ) {
        return app.getString(id);
    }
}
