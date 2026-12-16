package de.lembergmax.gitmax.download;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.storage.KeyValueStore;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Speichert in den öffentlichen Ordner „Downloads“ über den MediaStore. Eine Datei ist bis zum Schluss als unfertig markiert und
 * für andere Apps unsichtbar. Heißt schon eine Datei so, hängt Android einen Zähler an; überschrieben wird nie.
 *
 * <p>Die unfertige Datei steht so lange im Journal, bis sie fertig oder gelöscht ist: Endet der Prozess mittendrin, löscht sie der
 * nächste Start.</p>
 */
public final class MediaStoreDownloads implements DownloadSink {

    private static final String KEY_PENDING = "release.download.pending";
    private static final String OCTET_STREAM = "application/octet-stream";

    private final ContentResolver resolver;
    private final KeyValueStore journal;

    public MediaStoreDownloads(
            @NonNull final ContentResolver resolver,
            @NonNull final KeyValueStore journal
    ) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.journal = Objects.requireNonNull(journal, "journal");
    }

    @NonNull
    @Override
    public Pending create(
            @NonNull final String fileName
    ) throws IOException {
        final ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType(fileName));
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        final Uri file;
        try {
            file = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        } catch (final RuntimeException refused) {
            throw new IOException("The media store refused the file", refused);
        }
        if (file == null) {
            throw new IOException("The media store created no file");
        }
        journal.put(KEY_PENDING, file.toString());
        return new MediaFile(file, fileName);
    }

    @Override
    public void discardInterrupted() {
        journal.get(KEY_PENDING).ifPresent(file -> delete(Uri.parse(file)));
    }

    private void delete(
            final Uri file
    ) {
        try {
            resolver.delete(file, null, null);
        } catch (final RuntimeException gone) {
            // Schon weg oder nicht mehr unsere: Unfertige Dateien räumt Android nach einigen Tagen selbst ab.
        }
        journal.remove(KEY_PENDING);
    }

    /**
     * Passend zur Endung: Bei einem Typ, der nicht zu ihr passt, hängte Android eine zweite Endung an.
     */
    private static String mimeType(
            final String fileName
    ) {
        final String extension = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        final String known = fileName.indexOf('.') < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return known == null ? OCTET_STREAM : known;
    }

    private final class MediaFile implements Pending {

        private final Uri file;
        private final String requestedName;

        private MediaFile(
                final Uri file,
                final String requestedName
        ) {
            this.file = file;
            this.requestedName = requestedName;
        }

        @NonNull
        @Override
        public OutputStream open() throws IOException {
            final OutputStream out;
            try {
                out = resolver.openOutputStream(file);
            } catch (final RuntimeException refused) {
                throw new IOException("The media store refused to open the file", refused);
            }
            if (out == null) {
                throw new IOException("The media store opened no file");
            }
            return out;
        }

        @NonNull
        @Override
        public String publish() throws IOException {
            // Zuerst aus dem Journal: Endete der Prozess dazwischen, löschte der nächste Start sonst eine fertige Datei.
            journal.remove(KEY_PENDING);
            final ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            final int updated;
            try {
                updated = resolver.update(file, values, null, null);
            } catch (final RuntimeException refused) {
                throw new IOException("The media store could not publish the file", refused);
            }
            if (updated != 1) {
                throw new IOException("The media store did not publish the file");
            }
            return savedName().orElse(requestedName);
        }

        @Override
        public void discard() {
            delete(file);
        }

        /** Der Name, unter dem die Datei nach dem Fertigstellen steht. */
        private Optional<String> savedName() {
            try (Cursor cursor = resolver.query(file, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
                return cursor != null && cursor.moveToFirst() ? Optional.ofNullable(cursor.getString(0)) : Optional.empty();
            } catch (final RuntimeException unreadable) {
                return Optional.empty();
            }
        }
    }
}
