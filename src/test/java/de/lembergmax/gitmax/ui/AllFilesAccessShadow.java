package de.lembergmax.gitmax.ui;

import android.os.Environment;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadows.ShadowEnvironment;

/**
 * Ersetzt {@code Environment.isExternalStorageManager()}: Die echte Methode sucht das Paket zur Prozesskennung und scheitert unter
 * Robolectric. Mit {@code @Config(shadows = AllFilesAccessShadow.class)} lässt sich die Freigabe „Zugriff auf alle Dateien“ je Test
 * mit {@link #grant(boolean)} setzen.
 */
@Implements(Environment.class)
public class AllFilesAccessShadow extends ShadowEnvironment {

    private static boolean granted = true;

    public static void grant(
            final boolean value
    ) {
        granted = value;
    }

    @Implementation
    protected static boolean isExternalStorageManager() {
        return granted;
    }

    @Resetter
    public static void resetAccess() {
        granted = true;
    }
}
