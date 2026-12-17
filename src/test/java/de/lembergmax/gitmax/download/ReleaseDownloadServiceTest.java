package de.lembergmax.gitmax.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.DownloadPlan;
import de.lembergmax.gitmax.domain.model.ReleaseAsset;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Queue;

/** Prüft den Vordergrunddienst: Fortschritts-Meldung, Abbrechen, Ergebnis und wann er sich beendet. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class ReleaseDownloadServiceTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final Queue<Runnable> work = new ArrayDeque<>();
    private ByteServer server;
    private ReleaseDownloads downloads;
    private ServiceController<ReleaseDownloadService> controller;

    @Before
    public void setUp() throws IOException {
        server = new ByteServer();
        server.on("/app.apk", ByteServer.Reply.file(new byte[100_000]));
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        downloads = new ReleaseDownloads(new AssetDownload(url -> true), new FolderSink(folder.newFolder("Download")),
                () -> true, work::add, Runnable::run, () -> ReleaseDownloadService.start(app));
        ServiceLocator.from(app).replaceReleaseDownloads(downloads);
    }

    @After
    public void tearDown() throws IOException {
        if (controller != null) {
            controller.destroy();
        }
        server.close();
    }

    @Test
    public void enqueuingStartsTheService() {
        downloads.enqueue(job("a", "/app.apk"), false);

        assertEquals(ReleaseDownloadService.class.getName(),
                shadowOf(app).getNextStartedService().getComponent().getClassName());
    }

    @Test
    public void theNotificationNamesTheFileAndCancels() {
        downloads.enqueue(job("a", "/app.apk"), false);
        final ReleaseDownloadService service = start(new Intent(), 1);

        final Notification running = shadowOf(service).getLastForegroundNotification();
        assertEquals(app.getString(R.string.release_notification_running, "app.apk"), title(running));
        assertEquals(1, running.actions.length);

        service.onStartCommand(new Intent(app, ReleaseDownloadService.class).setAction(ReleaseDownloadService.ACTION_CANCEL),
                0, 2);
        ShadowLooper.idleMainLooper();

        assertEquals(ReleaseDownloads.Phase.CANCELLED, downloads.status("a").orElseThrow().phase());
        assertTrue(shadowOf(service).isStoppedBySelf());
        assertNull("Abgebrochenes braucht keine Meldung", result());
    }

    @Test
    public void theResultIsAnnouncedWhenTheAppIsNotVisible() {
        downloads.enqueue(job("a", "/app.apk"), false);
        final ReleaseDownloadService service = start(new Intent(), 1);

        runAll();

        assertEquals(app.getString(R.string.release_notification_done), title(result()));
        assertEquals("app.apk", result().extras.getCharSequence(Notification.EXTRA_TEXT).toString());
        assertTrue(shadowOf(service).isStoppedBySelf());
    }

    @Test
    public void aFailureIsAnnouncedAsSuch() {
        downloads.enqueue(job("a", "/missing"), false);
        start(new Intent(), 1);

        runAll();

        assertEquals(app.getString(R.string.release_notification_failed), title(result()));
    }

    @Test
    public void progressIsShownWithAndWithoutAKnownSize() {
        final String[] texts = new String[2];
        downloads.enqueue(job("known", "/app.apk"), false);
        downloads.enqueue(new ReleaseDownloads.Job("unknown", "app.apk", () -> new DownloadPlan(server.url() + "/chunked",
                Map.of(), Map.of(), "", "app.apk", ReleaseAsset.UNKNOWN_SIZE, "")), false);
        server.on("/chunked", new ByteServer.Reply(200, new byte[100_000], Map.of(), -1L));
        start(new Intent(), 1);
        downloads.addListener(() -> {
            ShadowLooper.idleMainLooper();
            final Notification shown = shadowOf(app.getSystemService(NotificationManager.class))
                    .getNotification(ReleaseDownloadService.ID_RUNNING);
            downloads.active().stream()
                    .filter(status -> status.phase() == ReleaseDownloads.Phase.RUNNING && status.done() > 0 && shown != null)
                    .findFirst()
                    .ifPresent(status -> texts[status.key().equals("known") ? 0 : 1] =
                            String.valueOf(shown.extras.getCharSequence(Notification.EXTRA_TEXT)));
        });

        runAll();

        assertTrue(texts[0], texts[0].contains(" of "));
        assertTrue(texts[1], texts[1].endsWith(" loaded"));
    }

    @Test
    public void aTimeoutCancelsAndStops() {
        downloads.enqueue(job("a", "/app.apk"), false);
        final ReleaseDownloadService service = start(new Intent(), 1);

        service.onTimeout(1, 1);

        assertEquals(ReleaseDownloads.Phase.CANCELLED, downloads.status("a").orElseThrow().phase());
        assertTrue(shadowOf(service).isStoppedBySelf());
        assertNull(service.onBind(new Intent()));
    }

    /** Wie im echten Ablauf, aber ohne den Hauptthread danach leerlaufen zu lassen. */
    private ReleaseDownloadService start(
            final Intent intent,
            final int startId
    ) {
        controller = Robolectric.buildService(ReleaseDownloadService.class).create();
        controller.get().onStartCommand(intent, 0, startId);
        ShadowLooper.idleMainLooper();
        return controller.get();
    }

    private ReleaseDownloads.Job job(
            final String key,
            final String path
    ) {
        return new ReleaseDownloads.Job(key, "app.apk",
                () -> new DownloadPlan(server.url() + path, Map.of(), Map.of(), "", "app.apk", ReleaseAsset.UNKNOWN_SIZE, ""));
    }

    private void runAll() {
        for (Runnable next = work.poll(); next != null; next = work.poll()) {
            next.run();
        }
        ShadowLooper.idleMainLooper();
    }

    private Notification result() {
        return shadowOf(app.getSystemService(NotificationManager.class)).getNotification(ReleaseDownloadService.ID_RESULT);
    }

    private static String title(
            final Notification notification
    ) {
        return notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString();
    }
}
