package de.lembergmax.gitmax.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;

import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** Prüft die Freigabe „Zugriff auf alle Dateien“. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class StoragePermissionTest {

    @Test
    public void theGrantFollowsTheSystemSetting() {
        AllFilesAccessShadow.grant(false);
        assertFalse(StoragePermission.isGranted());

        AllFilesAccessShadow.grant(true);
        assertTrue(StoragePermission.isGranted());
    }

    @Test
    public void theSettingsIntentPointsAtThisApp() {
        final Context context = ApplicationProvider.getApplicationContext();

        final Intent intent = StoragePermission.settingsIntent(context);

        assertEquals(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, intent.getAction());
        assertEquals("package:" + context.getPackageName(), intent.getDataString());
    }

    @Test
    public void thePrimaryStorageRootIsTheExternalStorageDirectory() {
        assertEquals(android.os.Environment.getExternalStorageDirectory(), StoragePermission.primaryStorageRoot());
    }
}
