package de.lembergmax.gitmax.ui.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.KeyguardManager;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.testing.WorkManagerTestInitHelper;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.SettingsSnapshot;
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

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Prüft die Ränder von Sichern und Einspielen: nichts Neues, nicht schreibbar, gesperrte App. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class BackupsTest {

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

    @Test
    public void theDescriptionOfAFileWithoutAccountsAndFoldersNamesOnlyTheRest() {
        final SettingsSnapshot empty = new SettingsSnapshot(Map.of(), List.of(), "", List.of(), List.of());

        assertEquals(app.getString(R.string.backup_preview_more), BackupText.preview(app, empty));
        assertEquals("/elsewhere/folder", BackupText.displayPath("/elsewhere/folder"));
    }

    @Test
    public void aRestoreWithoutNewAccountsJustSaysSoAndRebuildsForOtherColors() {
        final SettingsSnapshot colors =
                new SettingsSnapshot(Map.of("systemColors", "true"), List.of(), "", List.of(), List.of());
        final AtomicBoolean done = new AtomicBoolean();
        final AtomicReference<Object> before = new AtomicReference<>();
        try (FragmentScenario<LocalFragment> scenario = Screens.launch(LocalFragment.class)) {
            scenario.onFragment(fragment -> {
                before.set(fragment.requireActivity());
                Backups.restore(fragment.requireActivity(), colors, () -> done.set(true));
            });
            Screens.await(done::get);
            ShadowLooper.idleMainLooper();

            assertEquals(app.getString(R.string.backup_imported), ShadowToast.getTextOfLatestToast());
            assertTrue(services.settings().systemColors());
            scenario.onFragment(fragment -> assertNotSame(before.get(), fragment.requireActivity()));
        }
    }

    @Test
    public void aBackupThatCannotBeWrittenDoesNotDisturbAnyone() throws Exception {
        final File workspace = new File(app.getCacheDir(), "arbeit");
        assertTrue(workspace.mkdirs());
        services.workspace().addRoot(workspace);
        // Wo der Ordner „Documents“ liegen müsste, liegt eine Datei.
        Files.write(BackupFixture.documents().toPath(), "x".getBytes(StandardCharsets.UTF_8));
        final AtomicBoolean done = new AtomicBoolean();

        Backups.saveInBackground(app, () -> done.set(true));
        Screens.await(done::get);

        assertFalse(BackupFixture.file().exists());
        assertEquals(0, ShadowToast.shownToastCount());
    }

    @Test
    public void nothingIsAskedOverTheLockScreen() throws Exception {
        BackupFixture.writeFromEarlierInstallation();
        shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(true);
        services.settings().setAppLock(true);
        try (FragmentScenario<LocalFragment> scenario = Screens.launch(LocalFragment.class)) {
            // Die Suche nach der Sicherung läuft im Hintergrund; danach darf trotzdem nichts erscheinen.
            Screens.await(() -> services.autoBackup().offer().isPresent());
            for (int turn = 0; turn < 20; turn += 1) {
                ShadowLooper.idleMainLooper();
                Thread.sleep(20L);
            }

            assertTrue(ShadowDialog.getLatestDialog() == null || !ShadowDialog.getLatestDialog().isShowing());
        }
    }
}
