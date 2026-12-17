package de.lembergmax.gitmax.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Prüft die Anbindung an den MediaStore gegen einen nachgestellten Anbieter. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class MediaStoreDownloadsTest {

    private final MemoryKeyValueStore journal = new MemoryKeyValueStore();
    private FakeMediaStore media;
    private MediaStoreDownloads downloads;

    @Before
    public void setUp() {
        media = Robolectric.buildContentProvider(FakeMediaStore.class).create("media").get();
        downloads = new MediaStoreDownloads(ApplicationProvider.getApplicationContext().getContentResolver(), journal);
    }

    @Test
    public void aFileStaysHiddenUntilItIsPublished() throws Exception {
        media.publishedName = "app (1).apk";
        // Den Inhalt nimmt Robolectric entgegen: Sein Ersatz für Datei-Deskriptoren läuft auf neueren JDKs nicht.
        final ByteArrayOutputStream written = new ByteArrayOutputStream();
        shadowOf(ApplicationProvider.getApplicationContext().getContentResolver()).registerOutputStream(
                Uri.parse("content://media/external_primary/downloads/1"), written);

        final DownloadSink.Pending pending = downloads.create("app.apk");
        final ContentValues created = media.only();
        try (OutputStream out = pending.open()) {
            out.write("hallo".getBytes(StandardCharsets.UTF_8));
        }

        assertEquals("app.apk", created.getAsString(MediaStore.MediaColumns.DISPLAY_NAME));
        assertEquals("Download", created.getAsString(MediaStore.MediaColumns.RELATIVE_PATH));
        assertEquals(Integer.valueOf(1), created.getAsInteger(MediaStore.MediaColumns.IS_PENDING));
        assertFalse(journal.raw().isEmpty());

        assertEquals("app (1).apk", pending.publish());

        assertEquals(Integer.valueOf(0), media.only().getAsInteger(MediaStore.MediaColumns.IS_PENDING));
        assertTrue(journal.raw().isEmpty());
        assertEquals("hallo", new String(written.toByteArray(), StandardCharsets.UTF_8));
    }

    @Test
    public void aDiscardedFileIsDeleted() throws Exception {
        final DownloadSink.Pending pending = downloads.create("ohne-endung");
        assertEquals("application/octet-stream", media.only().getAsString(MediaStore.MediaColumns.MIME_TYPE));

        pending.discard();

        assertTrue(media.rows.isEmpty());
        assertTrue(journal.raw().isEmpty());
    }

    @Test
    public void whatAnEndedProcessLeftBehindIsRemovedButNeverAFinishedFile() throws Exception {
        downloads.create("halb.zip");
        downloads.discardInterrupted();
        assertTrue(media.rows.isEmpty());

        downloads.create("fertig.zip").publish();
        downloads.discardInterrupted();

        assertEquals(1, media.rows.size());
    }

    @Test
    public void aRefusalOfTheStoreIsAnIoFailure() throws Exception {
        media.refuse = true;
        assertThrows(IOException.class, () -> downloads.create("app.apk"));

        media.refuse = false;
        final DownloadSink.Pending pending = downloads.create("app.apk");
        media.refuse = true;
        assertThrows(IOException.class, pending::open);
        assertThrows(IOException.class, pending::publish);
        pending.discard();

        media.refuse = false;
        media.returnNothing = true;
        assertThrows(IOException.class, () -> downloads.create("app.apk"));
        media.returnNothing = false;
        assertThrows(IOException.class, () -> {
            final DownloadSink.Pending gone = downloads.create("weg.apk");
            media.rows.clear();
            gone.publish();
        });
    }

    /** Ein MediaStore im Arbeitsspeicher, mit einer Datei für den Inhalt. */
    public static final class FakeMediaStore extends ContentProvider {

        private final Map<Uri, ContentValues> rows = new LinkedHashMap<>();
        private String publishedName;
        private boolean refuse;
        private boolean returnNothing;
        private int next;

        private ContentValues only() {
            assertEquals(1, rows.size());
            return rows.values().iterator().next();
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Uri insert(
                final Uri uri,
                final ContentValues values
        ) {
            failIfRefusing();
            if (returnNothing) {
                return null;
            }
            next += 1;
            final Uri file = uri.buildUpon().appendPath(String.valueOf(next)).build();
            rows.put(file, new ContentValues(values));
            return file;
        }

        @Override
        public int update(
                final Uri uri,
                final ContentValues values,
                final String selection,
                final String[] arguments
        ) {
            failIfRefusing();
            final ContentValues row = rows.get(uri);
            if (row == null) {
                return 0;
            }
            row.putAll(values);
            return 1;
        }

        @Override
        public int delete(
                final Uri uri,
                final String selection,
                final String[] arguments
        ) {
            failIfRefusing();
            return rows.remove(uri) == null ? 0 : 1;
        }

        @Override
        public Cursor query(
                final Uri uri,
                final String[] projection,
                final String selection,
                final String[] arguments,
                final String order
        ) {
            final MatrixCursor cursor = new MatrixCursor(projection);
            if (publishedName != null) {
                cursor.addRow(new Object[]{publishedName});
            }
            return cursor;
        }

        @Override
        public ParcelFileDescriptor openFile(
                final Uri uri,
                final String mode
        ) throws FileNotFoundException {
            failIfRefusing();
            throw new FileNotFoundException("No content behind " + uri);
        }

        @Override
        public String getType(
                final Uri uri
        ) {
            return null;
        }

        private void failIfRefusing() {
            if (refuse) {
                throw new IllegalStateException("refused");
            }
        }
    }
}
