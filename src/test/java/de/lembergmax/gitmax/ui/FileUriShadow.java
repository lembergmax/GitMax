package de.lembergmax.gitmax.ui;

import android.content.Context;
import android.net.Uri;

import androidx.core.content.FileProvider;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.File;

/**
 * Ersetzt die Adressbildung des {@link FileProvider}. Er vergleicht Pfade mit „/“; unter Windows stehen dort „\“, sodass er in
 * Robolectric auf dem Entwicklerrechner jede Datei ablehnt. Auf dem Gerät und auf der CI greift das nicht.
 */
@Implements(FileProvider.class)
public final class FileUriShadow {

    @Implementation
    protected static Uri getUriForFile(
            final Context context,
            final String authority,
            final File file
    ) {
        return Uri.parse("content://" + authority + "/" + file.getName());
    }
}
