package de.lembergmax.gitmax.ui.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.testing.WorkManagerTestInitHelper;

import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.storage.SettingsBackupFile;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.MainActivity;
import de.lembergmax.gitmax.ui.Screens;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.File;

/** Prüft, dass die App beim Verlassen sichert. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class BackupOnLeaveTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();

    @Before
    public void setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app);
        AllFilesAccessShadow.grant(true);
    }

    @Test
    public void leavingTheAppWritesTheBackup() throws Exception {
        final File documents = BackupFixture.documents();
        assertTrue(documents.mkdirs() || documents.isDirectory());
        ServiceLocator.from(app).workspace().addRoot(documents);
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            assertFalse(BackupFixture.file().exists());

            controller.pause().stop();
            Screens.await(() -> BackupFixture.file().isFile());

            assertEquals(1, new SettingsBackupFile(documents).read().content().workspaceRoots().size());
        }
    }
}
