package de.lembergmax.gitmax.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.testing.WorkManagerTestInitHelper;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentSettingsBinding;
import de.lembergmax.gitmax.domain.model.SettingsBackup;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.SettingsBackupCodec;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.backup.BackupFixture;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;

/** Prüft den Abschnitt „Sicherung“ der Einstellungen: Schalter, Export und Import. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class BackupSettingsTest {

    private static final Uri FILE = Uri.parse("content://de.lembergmax.gitmax.test/settings.json");

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private ServiceLocator services;

    @Before
    public void setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app);
        AllFilesAccessShadow.grant(true);
        services = ServiceLocator.from(app);
    }

    @After
    public void tearDown() {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_UNSPECIFIED);
    }

    private void onScreen(
            final ScreenTest test
    ) {
        try (FragmentScenario<SettingsFragment> scenario = Screens.launch(SettingsFragment.class)) {
            scenario.onFragment(fragment -> test.run(fragment, FragmentSettingsBinding.bind(fragment.requireView())));
        }
    }

    private interface ScreenTest {
        void run(
                SettingsFragment fragment,
                FragmentSettingsBinding binding
        );
    }

    /** Antwortet auf die Dateiauswahl des Systems. */
    private static Intent answer(
            final SettingsFragment fragment,
            final Uri chosen
    ) {
        final ShadowActivity activity = shadowOf(fragment.requireActivity());
        final ShadowActivity.IntentForResult picker = activity.getNextStartedActivityForResult();
        assertNotNull(picker);
        activity.receiveResult(picker.intent, chosen == null ? Activity.RESULT_CANCELED : Activity.RESULT_OK,
                new Intent().setData(chosen));
        ShadowLooper.idleMainLooper();
        return picker.intent;
    }

    private void offer(
            final String content
    ) {
        shadowOf(app.getContentResolver())
                .registerInputStream(FILE, new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
    }

    private static void awaitToast(
            final String text
    ) {
        Screens.await(() -> text.equals(ShadowToast.getTextOfLatestToast()));
    }

    @Test
    public void theHintNamesTheFileAndTheSwitchIsOn() {
        onScreen((fragment, binding) -> {
            assertTrue(binding.switchAutoBackup.isChecked());
            assertTrue(binding.hintAutoBackup.getText().toString().contains("Documents/gitmax-settings.json"));
        });
    }

    @Test
    public void switchingItOnAgainWritesAtOnceAndSaysWhen() {
        final File workspace = BackupFixture.documents();
        assertTrue(workspace.mkdirs() || workspace.isDirectory());
        services.workspace().addRoot(workspace);
        onScreen((fragment, binding) -> {
            binding.switchAutoBackup.setChecked(false);
            assertFalse(services.settings().autoBackup());
            assertFalse(BackupFixture.file().exists());

            binding.switchAutoBackup.setChecked(true);
            final String saved = fragment.getString(R.string.settings_backup_auto_saved, "").replace(".", "").trim();
            Screens.await(() -> binding.hintAutoBackup.getText().toString().contains(saved));

            assertTrue(services.settings().autoBackup());
            assertTrue(BackupFixture.file().isFile());
        });
    }

    @Test
    public void exportingWritesTheSettingsToTheChosenFile() {
        services.settings().setThemeMode(AppSettings.ThemeMode.LIGHT);
        final ByteArrayOutputStream written = new ByteArrayOutputStream();
        shadowOf(app.getContentResolver()).registerOutputStream(FILE, written);
        onScreen((fragment, binding) -> {
            binding.rowBackupExport.getRoot().performClick();
            final Intent picker = answer(fragment, FILE);
            awaitToast(fragment.getString(R.string.backup_export_done));

            assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.getAction());
            assertTrue(picker.getStringExtra(Intent.EXTRA_TITLE).startsWith("gitmax-settings-"));
        });

        final String text = new String(written.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(text, text.contains("\"theme\": \"LIGHT\""));
    }

    @Test
    public void importingShowsWhatComesAndAppliesOnlyAfterConfirmation() {
        offer(SettingsBackupCodec.encode(BackupFixture.backupFrom("")));
        onScreen((fragment, binding) -> {
            binding.rowBackupImport.getRoot().performClick();
            answer(fragment, FILE);
            Screens.await(() -> ShadowDialog.getLatestDialog() != null && ShadowDialog.getLatestDialog().isShowing());
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertTrue(services.accounts().all().isEmpty());

            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            Screens.await(() -> fragment.getString(R.string.settings_theme_dark)
                    .contentEquals(binding.rowTheme.summary.getText()));

            assertEquals(2, services.accounts().all().size());
            assertTrue(binding.switchWifiOnly.isChecked());
        });
    }

    @Test
    public void anotherFileAndANewerFormatAreRefusedWithTheirReason() {
        onScreen((fragment, binding) -> {
            offer("just some text");
            binding.rowBackupImport.getRoot().performClick();
            answer(fragment, FILE);
            awaitToast(fragment.getString(R.string.backup_import_unreadable));

            offer("{\"format\":\"gitmax-settings\",\"version\":99,\"content\":{}}");
            binding.rowBackupImport.getRoot().performClick();
            answer(fragment, FILE);
            awaitToast(fragment.getString(R.string.backup_import_newer));
        });
    }

    /** Ein eingespielter Stand darf nicht vom gemerkten Zustand der Schalter zurückgedreht werden. */
    @Test
    public void switchesShowWhatIsStoredAfterTheScreenIsRebuilt() {
        try (FragmentScenario<SettingsFragment> scenario = Screens.launch(SettingsFragment.class)) {
            // Was eine Wiederherstellung auf einem anderen Bildschirm ändert.
            services.settings().setWifiOnly(true);
            services.settings().setBackgroundFetchOnMobileData(true);
            services.settings().setCheckForUpdates(false);
            services.settings().setAutoBackup(false);

            scenario.recreate();
            ShadowLooper.idleMainLooper();

            scenario.onFragment(fragment -> {
                final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());
                assertTrue(binding.switchWifiOnly.isChecked());
                assertTrue(binding.switchBackgroundMobile.isChecked());
                assertFalse(binding.switchUpdateCheck.isChecked());
                assertFalse(binding.switchAutoBackup.isChecked());
            });
            assertTrue(services.settings().wifiOnly());
            assertTrue(services.settings().backgroundFetchOnMobileData());
            assertFalse(services.settings().checkForUpdates());
            assertFalse(services.settings().autoBackup());
        }
    }

    @Test
    public void closingTheFilePickerDoesNothing() {
        onScreen((fragment, binding) -> {
            binding.rowBackupImport.getRoot().performClick();
            answer(fragment, null);
            binding.rowBackupExport.getRoot().performClick();
            answer(fragment, null);

            assertEquals(0, ShadowToast.shownToastCount());
        });
    }
}
