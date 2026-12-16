package de.lembergmax.gitmax.ui.update;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;

import java.io.File;

/** Übergibt eine geprüfte APK an Androids Installation; installiert wird erst nach der Bestätigung dort. */
final class ApkInstaller {

    private static final String APK_TYPE = "application/vnd.android.package-archive";

    private ApkInstaller() {
    }

    static boolean allowed(
            @NonNull final Context context
    ) {
        return context.getPackageManager().canRequestPackageInstalls();
    }

    /** Die Einstellung „Unbekannte Apps installieren“ für GitMax. */
    static boolean openPermissionSettings(
            @NonNull final Context context
    ) {
        return start(context, new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.getPackageName())));
    }

    static boolean install(
            @NonNull final Context context,
            @NonNull final File apk
    ) {
        final Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".files", apk);
        return start(context, new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_TYPE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    private static boolean start(
            final Context context,
            final Intent intent
    ) {
        try {
            context.startActivity(intent);
            return true;
        } catch (final ActivityNotFoundException noApp) {
            return false;
        }
    }
}
