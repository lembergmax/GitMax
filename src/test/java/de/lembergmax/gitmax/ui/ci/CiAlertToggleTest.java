package de.lembergmax.gitmax.ui.ci;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.NotificationManager;
import android.os.Bundle;
import android.view.Menu;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.testing.WorkManagerTestInitHelper;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentRepoDetailBinding;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.repo.RepoDetailFragment;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;

/** Prüft die CI-Einträge im Repo-Menü: die Läufe öffnen und die Meldung ein- und ausschalten. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class CiAlertToggleTest {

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
        server.on("/repos/max/app/actions/runs", FakeServer.Reply.ok("{\"workflow_runs\":[]}"));
        shadowOf(fixture.app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        WorkManagerTestInitHelper.initializeTestWorkManager(fixture.app);
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void theMenuOpensTheRuns() {
        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoDetailFragment);
            final Menu menu = FragmentRepoDetailBinding.bind(fragment.requireView()).toolbar.getMenu();
            Screens.await(() -> menu.findItem(R.id.action_ci).isVisible());
            assertEquals(fragment.getString(R.string.ci_title_github), menu.findItem(R.id.action_ci).getTitle().toString());

            menu.performIdentifierAction(R.id.action_ci, 0);

            assertEquals(R.id.ciRunsFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void switchingTheAlertOnOffersTheBackgroundFetchThatChecksIt() {
        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final Menu menu = binding.toolbar.getMenu();
            Screens.await(() -> menu.findItem(R.id.action_ci_alert).isVisible());
            assertFalse(menu.findItem(R.id.action_ci_alert).isChecked());

            menu.performIdentifierAction(R.id.action_ci_alert, 0);

            assertTrue(menu.findItem(R.id.action_ci_alert).isChecked());
            assertTrue(fixture.services.ciAlerts().isEnabled(fixture.repo));
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertEquals(fragment.getString(R.string.ci_alert_background_body),
                    ((TextView) dialog.findViewById(android.R.id.message)).getText().toString());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Screens.await(() -> fixture.services.settings().backgroundFetch() == AppSettings.FetchInterval.HOURLY);
            Screens.await(() -> shown(binding.getRoot(), R.string.ci_alert_on));

            menu.performIdentifierAction(R.id.action_ci_alert, 0);

            assertFalse(menu.findItem(R.id.action_ci_alert).isChecked());
            assertFalse(fixture.services.ciAlerts().isEnabled(fixture.repo));
        });
    }

    @Test
    public void decliningKeepsTheAlertAndSaysWhatIsMissing() {
        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final Menu menu = binding.toolbar.getMenu();
            Screens.await(() -> menu.findItem(R.id.action_ci_alert).isVisible());

            menu.performIdentifierAction(R.id.action_ci_alert, 0);
            ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();

            Screens.await(() -> shown(binding.getRoot(), R.string.ci_alert_waiting));
            assertTrue(fixture.services.ciAlerts().isEnabled(fixture.repo));
            assertEquals(AppSettings.FetchInterval.OFF, fixture.services.settings().backgroundFetch());
        });
    }

    @Test
    public void withTheBackgroundFetchOnNothingIsAskedButBlockedNotificationsAreNamed() {
        fixture.services.settings().setBackgroundFetch(AppSettings.FetchInterval.DAILY);
        shadowOf(fixture.app.getSystemService(NotificationManager.class)).setNotificationsEnabled(false);

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final Menu menu = binding.toolbar.getMenu();
            Screens.await(() -> menu.findItem(R.id.action_ci_alert).isVisible());

            menu.performIdentifierAction(R.id.action_ci_alert, 0);

            Screens.await(() -> shown(binding.getRoot(), R.string.ci_alert_no_notifications));
            assertEquals(null, ShadowDialog.getLatestDialog());
        });
    }

    /** Ob eine Meldung mit diesem Text zu sehen ist. */
    private static boolean shown(
            final View root,
            final int text
    ) {
        final ArrayList<View> found = new ArrayList<>();
        root.getRootView().findViewsWithText(found, root.getContext().getString(text), View.FIND_VIEWS_WITH_TEXT);
        return !found.isEmpty();
    }

    private Bundle arguments() {
        final Bundle arguments = new Bundle();
        arguments.putString(RepoDetailFragment.ARG_DIRECTORY, fixture.repo.getAbsolutePath());
        return arguments;
    }
}
