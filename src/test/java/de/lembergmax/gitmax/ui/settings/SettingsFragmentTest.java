package de.lembergmax.gitmax.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.app.NotificationManager;
import android.widget.ListView;

import androidx.appcompat.app.AlertDialog;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.testing.WorkManagerTestInitHelper;

import de.lembergmax.gitmax.BuildConfig;
import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentSettingsBinding;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.common.RelativeTime;

import static org.robolectric.Shadows.shadowOf;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.concurrent.atomic.AtomicReference;

/** Prüft die Einstellungen: Zeilen und ihre Ziele, Design, Sprache, Systemfarben, „Nur im WLAN“ und die Zusammenfassungen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class SettingsFragmentTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final AppSettings settings = ServiceLocator.from(app).settings();

    @Test
    public void choosingAnIntervalSchedulesTheBackgroundFetch() throws Exception {
        WorkManagerTestInitHelper.initializeTestWorkManager(app);

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());
            assertEquals(fragment.getString(R.string.settings_background_off), summary(binding));
            assertFalse(binding.switchBackgroundMobile.isEnabled());

            binding.rowBackgroundFetch.getRoot().performClick();
            final ListView choices = ((AlertDialog) ShadowDialog.getLatestDialog()).getListView();
            choices.performItemClick(null, 2, 2L);

            Screens.await(() -> settings.backgroundFetch() == AppSettings.FetchInterval.SIX_HOURS);
            Screens.await(() -> scheduledState() == WorkInfo.State.ENQUEUED);
            assertTrue(summary(binding).contains(fragment.getString(R.string.settings_background_six_hours)));
            assertTrue(binding.switchBackgroundMobile.isEnabled());
        });
    }

    @Test
    public void wifiOnlyAlsoHoldsTheBackgroundFetchBack() {
        settings.setBackgroundFetch(AppSettings.FetchInterval.DAILY);
        settings.setLastBackgroundFetchMillis(System.currentTimeMillis());
        WorkManagerTestInitHelper.initializeTestWorkManager(app);

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());
            assertTrue(binding.switchBackgroundMobile.isEnabled());
            assertEquals(fragment.getString(R.string.settings_background_mobile_hint),
                    binding.hintBackgroundMobile.getText().toString());
            assertTrue(summary(binding).startsWith(fragment.getString(R.string.settings_background_daily)));

            binding.switchWifiOnly.setChecked(true);

            assertFalse(binding.switchBackgroundMobile.isEnabled());
            assertEquals(fragment.getString(R.string.settings_background_mobile_overridden),
                    binding.hintBackgroundMobile.getText().toString());
            Screens.await(() -> settings.wifiOnly());
        });
    }

    @Test
    public void theSwitchesForMobileDataAndTheUpdateSearchAreSaved() {
        settings.setBackgroundFetch(AppSettings.FetchInterval.HOURLY);
        WorkManagerTestInitHelper.initializeTestWorkManager(app);

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());
            assertTrue(binding.switchUpdateCheck.isChecked());

            binding.switchBackgroundMobile.setChecked(true);
            binding.switchUpdateCheck.setChecked(false);

            Screens.await(() -> settings.backgroundFetchOnMobileData() && !settings.checkForUpdates());
        });
    }

    @Test
    public void theRowsSayWhenUpdatesWereLastSoughtAndThatNotificationsAreOff() {
        settings.setLastUpdateCheckMillis(System.currentTimeMillis());
        settings.setBackgroundFetch(AppSettings.FetchInterval.DAILY);
        shadowOf(app.getSystemService(NotificationManager.class)).setNotificationsEnabled(false);

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());

            assertEquals(fragment.getString(R.string.settings_update_summary_last, BuildConfig.VERSION_NAME,
                    RelativeTime.format(fragment.requireContext(), settings.lastUpdateCheckMillis(), System.currentTimeMillis())),
                    binding.rowUpdate.summary.getText().toString());
            assertEquals(fragment.getString(R.string.settings_background_no_notifications,
                    fragment.getString(R.string.settings_background_daily)), summary(binding));
        });
    }

    @Test
    public void everyRowLeadsToItsScreen() {
        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());

            assertEquals(R.id.workspaceFragment, open(fragment, binding.rowWorkspace.getRoot()));
            assertEquals(R.id.accountsFragment, open(fragment, binding.rowAccounts.getRoot()));
            assertEquals(R.id.sshKeysFragment, open(fragment, binding.rowSsh.getRoot()));
            assertEquals(R.id.aboutFragment, open(fragment, binding.rowAbout.getRoot()));
        });
    }

    @Test
    public void theAboutRowShowsTheVersion() {
        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());

            assertEquals(fragment.getString(R.string.settings_about_summary, BuildConfig.VERSION_NAME),
                    binding.rowAbout.summary.getText().toString());
        });
    }

    @Test
    public void choosingADesignSavesItAndUpdatesTheRow() {
        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());
            assertEquals(fragment.getString(R.string.settings_theme_system), binding.rowTheme.summary.getText().toString());

            binding.rowTheme.getRoot().performClick();
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(dialog);
            final ListView choices = dialog.getListView();
            assertEquals(AppSettings.ThemeMode.values().length, choices.getCount());
            choices.performItemClick(null, AppSettings.ThemeMode.DARK.ordinal(), 0L);

            assertFalse(dialog.isShowing());
            assertEquals(fragment.getString(R.string.settings_theme_dark), binding.rowTheme.summary.getText().toString());
            Screens.await(() -> settings.themeMode() == AppSettings.ThemeMode.DARK);
        });
    }

    @Test
    public void theLanguageDialogOffersEveryChoiceAndClosesOnSelection() {
        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());

            binding.rowLanguage.getRoot().performClick();
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertTrue(dialog.isShowing());
            assertEquals(de.lembergmax.gitmax.ui.common.Languages.Choice.values().length, dialog.getListView().getCount());
            dialog.getListView().performItemClick(null, de.lembergmax.gitmax.ui.common.Languages.Choice.GERMAN.ordinal(), 0L);

            assertFalse(dialog.isShowing());
        });
    }

    @Test
    public void theWifiOnlySwitchIsSaved() {
        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());
            assertFalse(binding.switchWifiOnly.isChecked());

            binding.switchWifiOnly.setChecked(true);

            Screens.await(settings::wifiOnly);
        });
    }

    @Test
    public void theWifiOnlySwitchShowsTheSavedState() {
        settings.setWifiOnly(true);

        Screens.launch(SettingsFragment.class).onFragment(fragment ->
                assertTrue(FragmentSettingsBinding.bind(fragment.requireView()).switchWifiOnly.isChecked()));
    }

    @Test
    public void theSystemColorsSwitchIsSaved() {
        final AtomicReference<Activity> before = new AtomicReference<>();
        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());
            assertTrue(binding.switchSystemColors.isEnabled());
            assertFalse(binding.switchSystemColors.isChecked());
            before.set(fragment.requireActivity());

            binding.switchSystemColors.setChecked(true);
        });

        // Auch den Neuaufbau abwarten: Er käme sonst erst im nächsten Test an die Reihe und ließe dessen Start scheitern.
        Screens.await(() -> before.get().isDestroyed());
        assertTrue(settings.systemColors());
    }

    @Test
    public void theSummariesCountAccountsFoldersAndKeysAfterResume() {
        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());

            Screens.await(() -> binding.rowAccounts.summary.getText().toString().equals(fragment.getString(R.string.settings_accounts_none)));
            assertEquals(fragment.getString(R.string.settings_ssh_none), binding.rowSsh.summary.getText().toString());
            assertEquals(fragment.getString(R.string.workspace_summary_none), binding.rowWorkspace.summary.getText().toString());
        });
    }

    private static String summary(
            final FragmentSettingsBinding binding
    ) {
        return binding.rowBackgroundFetch.summary.getText().toString();
    }

    private WorkInfo.State scheduledState() {
        try {
            final java.util.List<WorkInfo> all = WorkManager.getInstance(app).getWorkInfosForUniqueWork("background_fetch").get();
            return all.isEmpty() ? null : all.get(0).getState();
        } catch (final Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static int open(
            final SettingsFragment fragment,
            final android.view.View row
    ) {
        final TestNavHostController navigation = Screens.navigation(fragment, R.id.settingsFragment);
        row.performClick();
        return navigation.getCurrentDestination().getId();
    }
}
