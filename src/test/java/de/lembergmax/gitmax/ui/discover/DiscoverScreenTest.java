package de.lembergmax.gitmax.ui.discover;

import static de.lembergmax.gitmax.ui.discover.DiscoverFixture.repo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.lifecycle.Lifecycle;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.repository.AccountRepository;
import de.lembergmax.gitmax.repository.RemoteRepoRepository;
import de.lembergmax.gitmax.storage.JsonFileStore;
import de.lembergmax.gitmax.storage.KeyValueStore;
import de.lembergmax.gitmax.storage.SecretCipher;
import de.lembergmax.gitmax.storage.SecretVault;
import de.lembergmax.gitmax.storage.SharedPreferencesKeyValueStore;
import de.lembergmax.gitmax.storage.VaultException;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Taps;
import de.lembergmax.gitmax.ui.releases.ReleaseArguments;

import org.eclipse.jgit.api.Git;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/** „Entdecken“: Liste, Sortierung, Filter, Suche, Konten, Auswahl, Meldungen bei Fehlern und die Wege zum Klonen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class DiscoverScreenTest {

    private static final String ALPHA = repo(1, "max", "alpha", "Erstes Werkzeug", 3);
    private static final String BRAVO = repo(2, "max", "bravo", "", 9, "private");
    private static final String CHARLIE = repo(3, "org", "Charlie", "Abspaltung", 1, "fork");
    private static final String DELTA = repo(4, "max", "delta", "Altes", 5, "archived");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private DiscoverFixture fixture;

    @Before
    public void setUp() throws Exception {
        AllFilesAccessShadow.grant(true);
        fixture = new DiscoverFixture(folder);
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    @Test
    public void withoutAnAccountTheScreenOffersToConnectOne() {
        open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.discoverFragment);
            assertEquals(View.VISIBLE, root.findViewById(R.id.empty).getVisibility());
            assertEquals(text(R.string.discover_no_accounts_title), Taps.text(root, R.id.empty_title));

            root.findViewById(R.id.empty_action).performClick();

            assertEquals(R.id.connectAccountFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void theReposAreListedByActivityAndCanBeSortedByName() throws Exception {
        fixture.connect("max", ALPHA, BRAVO, CHARLIE, DELTA);

        open((fragment, root) -> {
            awaitNames(root, "bravo", "delta", "alpha", "Charlie");
            assertTrue(menu(root).findItem(R.id.sort_recent).isChecked());
            assertEquals("max · Erstes Werkzeug", Taps.text(row(root, "alpha"), R.id.subtitle));
            assertEquals("max", Taps.text(row(root, "bravo"), R.id.subtitle));
            assertTrue(Taps.text(row(root, "bravo"), R.id.facts).startsWith(text(R.string.discover_fact_private)));
            assertTrue(Taps.text(row(root, "Charlie"), R.id.facts).contains(text(R.string.discover_fact_fork)));
            assertTrue(Taps.text(row(root, "delta"), R.id.facts).contains(text(R.string.discover_fact_archived)));
            assertEquals("GH", Taps.text(row(root, "alpha"), R.id.tile));

            menu(root).performIdentifierAction(R.id.sort_name, 0);
            awaitNames(root, "alpha", "bravo", "Charlie", "delta");
            assertTrue(menu(root).findItem(R.id.sort_name).isChecked());

            menu(root).performIdentifierAction(R.id.sort_recent, 0);
            awaitNames(root, "bravo", "delta", "alpha", "Charlie");
        });
    }

    @Test
    public void theFilterChipsNarrowTheList() throws Exception {
        fixture.connect("max", ALPHA, BRAVO, CHARLIE, DELTA);
        cloneIntoWorkspace("alpha", "https://example.invalid/max/alpha.git");

        open((fragment, root) -> {
            awaitNames(root, "bravo", "delta", "alpha", "Charlie");
            Screens.await(() -> row(root, "alpha") != null
                    && Taps.text(row(root, "alpha"), R.id.facts).contains(text(R.string.discover_fact_cloned)));

            root.findViewById(R.id.filter_private).performClick();
            awaitNames(root, "bravo");
            root.findViewById(R.id.filter_public).performClick();
            awaitNames(root, "delta", "alpha", "Charlie");
            root.findViewById(R.id.filter_forks).performClick();
            awaitNames(root, "Charlie");
            root.findViewById(R.id.filter_archived).performClick();
            awaitNames(root, "delta");
            root.findViewById(R.id.filter_not_cloned).performClick();
            awaitNames(root, "bravo", "delta", "Charlie");
            root.findViewById(R.id.filter_all).performClick();
            awaitNames(root, "bravo", "delta", "alpha", "Charlie");
        });
    }

    @Test
    public void theSearchLooksInPathAndDescription() throws Exception {
        fixture.connect("max", ALPHA, BRAVO, CHARLIE);

        open((fragment, root) -> {
            awaitNames(root, "bravo", "alpha", "Charlie");
            final MenuItem search = menu(root).findItem(R.id.action_search);
            assertTrue(search.expandActionView());
            final SearchView view = (SearchView) search.getActionView();

            view.setQuery("  WERKZEUG ", false);
            awaitNames(root, "alpha");
            view.setQuery("org/", false);
            awaitNames(root, "Charlie");
            view.setQuery("abspaltung", true);
            awaitNames(root, "Charlie");

            assertTrue(search.collapseActionView());
            awaitNames(root, "bravo", "alpha", "Charlie");
        });
    }

    @Test
    public void nothingFoundOffersToTakeTheFiltersBack() throws Exception {
        fixture.connect("max", ALPHA, BRAVO);

        open((fragment, root) -> {
            awaitNames(root, "bravo", "alpha");
            root.findViewById(R.id.filter_forks).performClick();
            final MenuItem search = menu(root).findItem(R.id.action_search);
            search.expandActionView();
            ((SearchView) search.getActionView()).setQuery("gibtsnicht", false);
            Screens.await(() -> root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);
            assertEquals(text(R.string.discover_empty_filtered_body), Taps.text(root, R.id.empty_body));

            root.findViewById(R.id.empty_action).performClick();

            awaitNames(root, "bravo", "alpha");
            assertFalse(search.isActionViewExpanded());
            assertTrue(((Chip) root.findViewById(R.id.filter_all)).isChecked());
            assertEquals(View.GONE, root.findViewById(R.id.empty).getVisibility());
        });
    }

    @Test
    public void aProviderWithoutReposIsNamedAsEmpty() throws Exception {
        fixture.connect("max");

        open((fragment, root) -> {
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE
                    && root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);
            assertEquals(text(R.string.discover_empty_none_body), Taps.text(root, R.id.empty_body));
        });
    }

    @Test
    public void aFailedLoadShowsTheErrorAndTheRetryLoadsAgain() throws Exception {
        final FakeServer server = fixture.connect("max", ALPHA);
        server.on("/user/repos", FakeServer.Reply.status(500, "{}"));
        final String label = fixture.account("max").label();

        open((fragment, root) -> {
            Screens.await(() -> Taps.text(root, R.id.empty_title).equals(text(R.string.discover_error_title)));
            assertEquals(label + ": " + text(R.string.error_server), Taps.text(root, R.id.empty_body));

            server.on("/user/repos", DiscoverFixture.reply(ALPHA));
            root.findViewById(R.id.empty_action).performClick();

            awaitNames(root, "alpha");
            assertEquals(View.GONE, root.findViewById(R.id.banner).getVisibility());
        });
    }

    @Test
    public void everyFailingAccountIsNamedOnItsOwnLine() throws Exception {
        fixture.connect("max", ALPHA).on("/user/repos", FakeServer.Reply.status(500, "{}"));
        fixture.connect("ada").on("/user/repos", FakeServer.Reply.status(403, "{}"));
        final String expected = fixture.account("max").label() + ": " + text(R.string.error_server) + "\n"
                + fixture.account("ada").label() + ": " + text(R.string.error_forbidden);

        open((fragment, root) -> {
            Screens.await(() -> Taps.text(root, R.id.empty_title).equals(text(R.string.discover_error_title)));
            assertEquals(expected, Taps.text(root, R.id.empty_body));
        });
    }

    @Test
    public void anOlderListStaysVisibleWithABannerWhenRefreshingFails() throws Exception {
        final FakeServer server = fixture.connect("max", ALPHA);
        open((fragment, root) -> awaitNames(root, "alpha"));
        server.on("/user/repos", FakeServer.Reply.status(401, "{}"));
        final String label = fixture.account("max").label();

        open((fragment, root) -> {
            Screens.await(() -> root.findViewById(R.id.banner).getVisibility() == View.VISIBLE);
            awaitNames(root, "alpha");
            final String banner = Taps.text(root, R.id.banner_text);
            assertTrue(banner, banner.contains(label + ": " + text(R.string.error_unauthorized)));
            assertEquals(Account.Status.TOKEN_REJECTED, fixture.account("max").status());

            server.on("/user/repos", DiscoverFixture.reply(ALPHA, BRAVO));
            root.findViewById(R.id.banner_retry).performClick();

            awaitNames(root, "bravo", "alpha");
            Screens.await(() -> root.findViewById(R.id.banner).getVisibility() == View.GONE);
        });
    }

    @Test
    public void aListThatCannotBeKeptOnTheDeviceIsReported() throws Exception {
        fixture.connect("max", ALPHA);
        final File notAFolder = folder.newFile("belegt");
        fixture.services.replaceRemoteRepos(new RemoteRepoRepository(new JsonFileStore(notAFolder), fixture.accounts,
                ProviderClients::forProvider, System::currentTimeMillis));

        open((fragment, root) -> {
            Screens.await(() -> Taps.text(root, R.id.empty_title).equals(text(R.string.discover_error_title)));
            assertTrue(Taps.text(root, R.id.empty_body).endsWith(text(R.string.error_network)));
        });
    }

    @Test
    public void aLostKeystoreIsReportedPerAccount() throws Exception {
        fixture.connect("max", ALPHA);
        final AccountRepository unreadable = new AccountRepository(
                new SharedPreferencesKeyValueStore(fixture.app, "gitmax_state"),
                new SecretVault(new UnreadableStore(), new BrokenCipher()), ProviderClients::forProvider, () -> "konto9");
        fixture.services.replaceRemoteRepos(new RemoteRepoRepository(new JsonFileStore(folder.newFolder("leer")), unreadable,
                ProviderClients::forProvider, System::currentTimeMillis));

        open((fragment, root) -> {
            Screens.await(() -> Taps.text(root, R.id.empty_title).equals(text(R.string.discover_error_title)));
            assertTrue(Taps.text(root, R.id.empty_body).endsWith(text(R.string.error_vault)));
        });
    }

    @Test
    public void severalAccountsCanBeViewedTogetherOrOneByOne() throws Exception {
        fixture.connect("max", ALPHA);
        fixture.connect("ada", repo(7, "ada", "engine", "Rechenmaschine", 4));

        open((fragment, root) -> {
            awaitNames(root, "engine", "alpha");
            final ChipGroup chips = root.findViewById(R.id.account_chips);
            assertEquals(View.VISIBLE, root.findViewById(R.id.account_scroll).getVisibility());
            assertEquals(List.of(text(R.string.discover_all_accounts), fixture.account("max").label(),
                    fixture.account("ada").label()), labels(chips));

            chips.getChildAt(2).performClick();
            awaitNames(root, "engine");
            assertTrue(((Chip) chips.getChildAt(2)).isChecked());
            chips.getChildAt(1).performClick();
            awaitNames(root, "alpha");
            chips.getChildAt(0).performClick();
            awaitNames(root, "engine", "alpha");
        });
    }

    @Test
    public void oneAccountNeedsNoAccountChips() throws Exception {
        fixture.connect("max", ALPHA);

        open((fragment, root) -> {
            awaitNames(root, "alpha");
            assertEquals(View.GONE, root.findViewById(R.id.account_scroll).getVisibility());
        });
    }

    @Test
    public void aRemovedAccountTakesItsSelectionAndItsFilterWithIt() throws Exception {
        fixture.connect("max", ALPHA);
        fixture.connect("ada", repo(7, "ada", "engine", "", 4));

        final FragmentScenario<DiscoverFragment> screen = Screens.launch(DiscoverFragment.class);
        screen.onFragment(fragment -> {
            final View root = fragment.requireView();
            awaitNames(root, "engine", "alpha");
            row(root, "alpha").performLongClick();
            Screens.await(() -> title(root).equals(app().getString(R.string.discover_selected_count, 1)));
            row(root, "engine").performClick();
            Screens.await(() -> title(root).equals(app().getString(R.string.discover_selected_count, 2)));
            ((ChipGroup) root.findViewById(R.id.account_chips)).getChildAt(2).performClick();
            awaitNames(root, "engine");
        });
        screen.moveToState(Lifecycle.State.STARTED);
        fixture.accounts.remove(fixture.account("ada").id());
        screen.moveToState(Lifecycle.State.RESUMED);

        screen.onFragment(fragment -> {
            final View root = fragment.requireView();
            awaitNames(root, "alpha");
            assertEquals(app().getString(R.string.discover_selected_count, 1), title(root));
            assertEquals(View.GONE, root.findViewById(R.id.account_scroll).getVisibility());
        });
    }

    @Test
    public void aLongPressStartsASelectionThatCanBeExtendedAndTakenBack() throws Exception {
        fixture.connect("max", ALPHA, BRAVO, CHARLIE);

        open((fragment, root) -> {
            awaitNames(root, "bravo", "alpha", "Charlie");
            assertFalse(menu(root).findItem(R.id.action_clone_selected).isVisible());

            row(root, "alpha").performLongClick();
            awaitSelected(root, 1);
            assertTrue(menu(root).findItem(R.id.action_clone_selected).isVisible());
            assertTrue(menu(root).findItem(R.id.action_select_all).isVisible());
            assertFalse(menu(root).findItem(R.id.action_search).isVisible());
            assertFalse(menu(root).findItem(R.id.action_clone_url).isVisible());

            row(root, "bravo").performClick();
            awaitSelected(root, 2);
            row(root, "alpha").performClick();
            awaitSelected(root, 1);

            menu(root).performIdentifierAction(R.id.action_select_all, 0);
            awaitSelected(root, 3);

            back(fragment);
            Screens.await(() -> title(root).equals(text(R.string.discover_title)));
            assertTrue(menu(root).findItem(R.id.action_search).isVisible());

            row(root, "alpha").performLongClick();
            awaitSelected(root, 1);
            closeButton(root).performClick();
            Screens.await(() -> title(root).equals(text(R.string.discover_title)));
        });
    }

    @Test
    public void theSelectionIsClonedInTheOrderItWasMade() throws Exception {
        fixture.connect("max", ALPHA, BRAVO);
        fixture.services.workspace().addRoot(folder.newFolder("arbeit"));

        open((fragment, root) -> {
            awaitNames(root, "bravo", "alpha");
            row(root, "alpha").performLongClick();
            awaitSelected(root, 1);
            row(root, "bravo").performClick();
            awaitSelected(root, 2);

            menu(root).performIdentifierAction(R.id.action_clone_selected, 0);

            final View sheet = CloneSheetTest.awaitSheet(fragment, 2);
            assertEquals(app().getString(R.string.clone_title_many, 2), Taps.text(sheet, R.id.title));
            assertEquals(List.of("max/alpha", "max/bravo"), CloneSheetTest.names(sheet));
        });
    }

    @Test
    public void aTapClonesExactlyThatRepo() throws Exception {
        fixture.connect("max", ALPHA, BRAVO);
        fixture.services.workspace().addRoot(folder.newFolder("arbeit"));

        open((fragment, root) -> {
            awaitNames(root, "bravo", "alpha");

            row(root, "alpha").performClick();

            final View sheet = CloneSheetTest.awaitSheet(fragment, 1);
            assertEquals(List.of("max/alpha"), CloneSheetTest.names(sheet));
        });
    }

    @Test
    public void theRowMenuOpensTheReleases() throws Exception {
        fixture.connect("max", ALPHA);

        open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.discoverFragment);
            awaitNames(root, "alpha");

            row(root, "alpha").findViewById(R.id.more).performClick();
            Taps.choose(Taps.menuLabels().get(0));

            assertEquals(R.id.releasesFragment, navigation.getCurrentDestination().getId());
            final Bundle arguments = navigation.getCurrentBackStackEntry().getArguments();
            final Bundle expected = ReleaseArguments.forAccountRepo(fixture.account("max").id(), ProviderType.GITHUB,
                    "max/alpha", "1");
            assertEquals(expected.keySet(), arguments.keySet());
            expected.keySet().forEach(key -> assertEquals(expected.getString(key), arguments.getString(key)));
        });
    }

    @Test
    public void theToolbarLeadsToRequestsAndToReleasesByAddress() throws Exception {
        fixture.connect("max", ALPHA);

        open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.discoverFragment);
            awaitNames(root, "alpha");

            menu(root).performIdentifierAction(R.id.action_releases_url, 0);
            assertEquals(text(R.string.releases_by_address), Taps.title(Taps.dialog()));
            Taps.cancel(Taps.dialog());

            menu(root).performIdentifierAction(R.id.action_my_requests, 0);
            assertEquals(R.id.forgeListFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void anAddressIsCheckedBeforeTheSheetOpens() {
        open((fragment, root) -> {
            menu(root).performIdentifierAction(R.id.action_clone_url, 0);
            final AlertDialog dialog = Taps.dialog();
            final EditText input = dialog.findViewById(R.id.url_input);
            final TextInputLayout layout = dialog.findViewById(R.id.url_layout);

            input.setText("kein repo");
            Taps.confirm(dialog);
            assertTrue(dialog.isShowing());
            assertEquals(text(R.string.clone_url_invalid), String.valueOf(layout.getError()));

            input.setText("http://example.invalid/max/alpha.git");
            Taps.confirm(dialog);
            assertTrue(dialog.isShowing());
            assertEquals(text(R.string.clone_url_insecure), String.valueOf(layout.getError()));
            assertNull(fragment.getChildFragmentManager().findFragmentByTag("CloneSheet"));

            input.setText("  git@example.invalid:max/alpha.git ");
            Taps.confirm(dialog);

            assertFalse(dialog.isShowing());
            Screens.await(() -> fragment.getChildFragmentManager().findFragmentByTag("CloneSheet") != null);
        });
    }

    @Test
    public void aServerThatIsLinkedWithoutHttpsAllowsItsHttpAddresses() throws Exception {
        final FakeServer server = fixture.connect("max", ALPHA);

        open((fragment, root) -> {
            menu(root).performIdentifierAction(R.id.action_clone_url, 0);
            final AlertDialog dialog = Taps.dialog();
            ((EditText) dialog.findViewById(R.id.url_input)).setText(server.url() + "/max/alpha.git");
            Taps.confirm(dialog);

            assertFalse(dialog.isShowing());
        });
    }

    @Test
    public void aSharedAddressOpensTheSheetOnce() throws Exception {
        fixture.services.workspace().addRoot(folder.newFolder("arbeit"));
        final Bundle arguments = new Bundle();
        arguments.putString(DiscoverFragment.ARG_CLONE_URL, "https://example.invalid/max/alpha.git");

        final FragmentScenario<DiscoverFragment> screen = Screens.launch(DiscoverFragment.class, arguments);
        screen.onFragment(fragment -> {
            final View sheet = CloneSheetTest.awaitSheet(fragment, 1);
            assertEquals(List.of("max/alpha"), CloneSheetTest.names(sheet));
            ((CloneSheetFragment) fragment.getChildFragmentManager().findFragmentByTag("CloneSheet")).dismissNow();
        });

        screen.recreate();

        screen.onFragment(fragment -> {
            ShadowLooper.idleMainLooper();
            assertNull(fragment.getChildFragmentManager().findFragmentByTag("CloneSheet"));
            assertNull(fragment.requireArguments().getString(DiscoverFragment.ARG_CLONE_URL));
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    private void open(
            final Taps.Screen test
    ) {
        try (FragmentScenario<DiscoverFragment> screen = Screens.launch(DiscoverFragment.class)) {
            screen.onFragment(fragment -> Taps.run(test, fragment, fragment.requireView()));
        }
    }

    private Application app() {
        return fixture.app;
    }

    private String text(
            final int id
    ) {
        return fixture.app.getString(id);
    }

    private void cloneIntoWorkspace(
            final String name,
            final String origin
    ) throws Exception {
        final File workspace = folder.newFolder("arbeit");
        fixture.services.workspace().addRoot(workspace);
        final File repo = new File(workspace, name);
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            git.getRepository().getConfig().setString("remote", "origin", "url", origin);
            git.getRepository().getConfig().save();
        }
    }

    private static Toolbar toolbar(
            final View root
    ) {
        return root.findViewById(R.id.toolbar);
    }

    private static Menu menu(
            final View root
    ) {
        return toolbar(root).getMenu();
    }

    private static String title(
            final View root
    ) {
        return String.valueOf(toolbar(root).getTitle());
    }

    private void awaitSelected(
            final View root,
            final int count
    ) {
        Screens.await(() -> title(root).equals(fixture.app.getString(R.string.discover_selected_count, count)));
    }

    private static List<String> names(
            final View root
    ) {
        return Taps.items(root, R.id.list).stream().map(item -> Taps.text(item, R.id.name)).collect(Collectors.toList());
    }

    private static void awaitNames(
            final View root,
            final String... expected
    ) {
        Screens.await(() -> names(root).equals(List.of(expected)));
    }

    private static View row(
            final View root,
            final String name
    ) {
        return Taps.item(root, R.id.list, R.id.name, name);
    }

    private static List<String> labels(
            final ChipGroup group
    ) {
        final List<String> labels = new ArrayList<>();
        for (int index = 0; index < group.getChildCount(); index += 1) {
            labels.add(((Chip) group.getChildAt(index)).getText().toString());
        }
        return labels;
    }

    private static void back(
            final Fragment fragment
    ) {
        fragment.requireActivity().getOnBackPressedDispatcher().onBackPressed();
        ShadowLooper.idleMainLooper();
    }

    /** Der Knopf der Kopfleiste mit dem Kreuz. */
    private View closeButton(
            final View root
    ) {
        final ViewGroup bar = toolbar(root);
        final String wanted = text(R.string.discover_clear_selection);
        for (int index = 0; index < bar.getChildCount(); index += 1) {
            final CharSequence description = bar.getChildAt(index).getContentDescription();
            if (description != null && description.toString().equals(wanted)) {
                return bar.getChildAt(index);
            }
        }
        throw new AssertionError("Kein Knopf zum Aufheben der Auswahl");
    }

    /** Speicher, der für jedes Geheimnis etwas Unlesbares liefert. */
    private static final class UnreadableStore implements KeyValueStore {

        @Override
        public Optional<String> get(
                final String key
        ) {
            return Optional.of("eA==");
        }

        @Override
        public void put(
                final String key,
                final String value
        ) {
            throw new UnsupportedOperationException("Nothing is stored here");
        }

        @Override
        public void remove(
                final String key
        ) {
            throw new UnsupportedOperationException("Nothing is stored here");
        }
    }

    /** Ein Schlüssel, den es nicht mehr gibt. */
    private static final class BrokenCipher implements SecretCipher {

        @Override
        public byte[] encrypt(
                final byte[] plain,
                final byte[] aad
        ) throws VaultException {
            throw new VaultException(VaultException.Kind.UNAVAILABLE, "The key is gone", null);
        }

        @Override
        public byte[] decrypt(
                final byte[] sealed,
                final byte[] aad
        ) throws VaultException {
            throw new VaultException(VaultException.Kind.UNAVAILABLE, "The key is gone", null);
        }
    }
}
