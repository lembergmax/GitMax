package de.lembergmax.gitmax.ui.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.DialogInterface;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.testing.WorkManagerTestInitHelper;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.LockTimeout;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.SettingsBackupFile;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.local.LocalFragment;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Prüft das Angebot nach einer Neuinstallation: die Sicherung einspielen, ablehnen oder die Frage verschieben. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class RestoreOfferTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private ServiceLocator services;

    @Before
    public void setUp() throws IOException {
        WorkManagerTestInitHelper.initializeTestWorkManager(app);
        AllFilesAccessShadow.grant(true);
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        services = ServiceLocator.from(app);
        BackupFixture.writeFromEarlierInstallation();
    }

    @After
    public void tearDown() {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_UNSPECIFIED);
    }

    private static AlertDialog awaitOffer() {
        Screens.await(() -> ShadowDialog.getLatestDialog() != null && ShadowDialog.getLatestDialog().isShowing());
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private static String message(
            final AlertDialog dialog
    ) {
        return ((android.widget.TextView) dialog.findViewById(android.R.id.message)).getText().toString();
    }

    private static String file() throws IOException {
        return new String(Files.readAllBytes(BackupFixture.file().toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void restoringBringsBackAccountsFoldersAndSettings() throws Exception {
        shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(true);
        try (FragmentScenario<LocalFragment> scenario = Screens.launch(LocalFragment.class)) {
            final AlertDialog dialog = awaitOffer();
            final String message = message(dialog);
            assertTrue(message, message.contains(SettingsBackupFile.LOCATION));
            assertTrue(message, message.contains("octo · github.com"));
            assertTrue(message, message.contains(app.getString(R.string.backup_preview_insecure,
                    "tanuki · gitlab.example.invalid")));

            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            Screens.await(() -> ShadowToast.getTextOfLatestToast() != null
                    && !services.autoBackup().lastSavedMillis().isEmpty());

            assertEquals(app.getResources().getQuantityString(R.plurals.backup_imported_tokens, 2, 2),
                    ShadowToast.getTextOfLatestToast());
            assertEquals(AppSettings.ThemeMode.DARK, services.settings().themeMode());
            assertTrue(services.settings().wifiOnly());
            assertTrue(services.settings().appLock());
            assertEquals(LockTimeout.ONE_MINUTE, services.settings().lockTimeout());
            assertFalse(services.appLock().isLocked());
            assertEquals(1, services.workspace().roots().size());
            assertEquals(2, services.accounts().all().size());
            assertEquals(Account.Status.SECRET_LOST, services.accounts().all().get(0).status());
            assertTrue(BackupFixture.previous().isFile());
            assertFalse(file().contains("earlier-installation"));
        }
    }

    @Test
    public void withoutAScreenLockTheAppLockStaysOff() {
        try (FragmentScenario<LocalFragment> scenario = Screens.launch(LocalFragment.class)) {
            awaitOffer().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            Screens.await(() -> ShadowToast.getTextOfLatestToast() != null);

            assertFalse(services.settings().appLock());
        }
    }

    @Test
    public void decliningKeepsTheOldFileAsideAndTakesNothing() {
        try (FragmentScenario<LocalFragment> scenario = Screens.launch(LocalFragment.class)) {
            awaitOffer().getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
            Screens.await(() -> BackupFixture.previous().isFile());

            assertTrue(services.accounts().all().isEmpty());
            assertTrue(services.workspace().roots().isEmpty());
            assertFalse(BackupFixture.file().exists());
        }
    }

    @Test
    public void swipingTheQuestionAwayPostponesIt() {
        try (FragmentScenario<LocalFragment> scenario = Screens.launch(LocalFragment.class)) {
            awaitOffer().cancel();
            ShadowLooper.idleMainLooper();

            assertTrue(services.autoBackup().offer().isEmpty());
            assertTrue(services.autoBackup().pendingRestore().isPresent());
            assertTrue(BackupFixture.file().isFile());
        }
    }

    @Test
    public void theQuestionComesBackAfterARotationAndOnlyOnce() {
        try (FragmentScenario<LocalFragment> scenario = Screens.launch(LocalFragment.class)) {
            final AlertDialog first = awaitOffer();

            scenario.recreate();
            Screens.await(() -> ShadowDialog.getLatestDialog() != first && ShadowDialog.getLatestDialog().isShowing());

            assertFalse(first.isShowing());
        }
    }
}
