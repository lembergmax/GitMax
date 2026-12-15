package de.lembergmax.gitmax.ops;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.ServiceInfo;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.git.GitEngine;
import de.lembergmax.gitmax.git.GitProgress;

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

import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Prüft den Vordergrunddienst der Vorgänge: Start, Abbrechen, Fortsetzen, Zeitlimit und die Meldungen am Ende einer Sitzung. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class GitOperationServiceTest {

    private static final long WAIT_MS = 10_000L;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Application app = ApplicationProvider.getApplicationContext();
    private OperationQueue queue;

    @Before
    public void setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        queue = ServiceLocator.from(app).operations().queue();
    }

    @Test
    public void startingTheServicePutsItInTheForegroundWithTheRunningNotification() {
        final Intent start = new Intent(app, GitOperationService.class);
        final GitOperationService service = controller(start).create().get();

        // Direkt aufgerufen: Der Controller leerte danach den Hauptthread, die Sitzung endete sofort und nähme die Meldung wieder weg.
        service.onStartCommand(start, 0, 1);

        final Notification notification = shadowOf(service).getLastForegroundNotification();
        assertNotNull(notification);
        assertEquals(NotificationFactory.ID_RUNNING, shadowOf(service).getLastForegroundNotificationId());
        assertNotNull(app.getSystemService(NotificationManager.class).getNotificationChannel("git_running"));
    }

    @Test
    public void whenNothingIsLeftToDoTheServiceStopsItself() {
        final ServiceController<GitOperationService> controller = controller(new Intent(app, GitOperationService.class));
        final GitOperationService service = controller.create().startCommand(0, 1).get();

        ShadowLooper.idleMainLooper();

        assertTrue(shadowOf(service).isStoppedBySelf());
    }

    @Test
    public void theCancelActionCancelsEveryRunningOperation() throws Exception {
        final CountDownLatch running = new CountDownLatch(1);
        queue.enqueue(operation(OperationKind.UPDATE, folder.newFolder("alpha"), (engine, progress) -> {
            running.countDown();
            while (!progress.isCancelled()) {
                pause();
            }
            throw new GitFailureException(GitFailureKind.CANCELLED, "Cancelled", null);
        }));
        assertTrue(running.await(WAIT_MS, TimeUnit.MILLISECONDS));

        final Intent cancel = new Intent(app, GitOperationService.class).setAction(GitOperationService.ACTION_CANCEL_ALL);
        controller(cancel).create().startCommand(0, 1);

        awaitIdle();
        assertEquals(OperationState.CANCELLED, queue.snapshot().get(0).state());
    }

    @Test
    public void theResumeActionClearsThePausedNotificationAndIgnoresAFolderWithoutAPartialClone() throws Exception {
        final NotificationManager manager = app.getSystemService(NotificationManager.class);
        manager.notify(NotificationFactory.ID_CLONE_PAUSED, new NotificationFactory(app).timeout());
        assertNotNull(shadowOf(manager).getNotification(NotificationFactory.ID_CLONE_PAUSED));
        final Intent resume = new Intent(app, GitOperationService.class)
                .setAction(GitOperationService.ACTION_RESUME_CLONE)
                .putExtra(GitOperationService.EXTRA_TARGET, folder.newFolder("kein-klon").getAbsolutePath());

        controller(resume).create().startCommand(0, 1);

        assertNull(shadowOf(manager).getNotification(NotificationFactory.ID_CLONE_PAUSED));
        assertTrue(queue.snapshot().isEmpty());
    }

    @Test
    public void theResumeActionWithoutATargetOnlyClearsTheNotification() {
        final Intent resume = new Intent(app, GitOperationService.class).setAction(GitOperationService.ACTION_RESUME_CLONE);
        final GitOperationService service = controller(resume).create().get();

        service.onStartCommand(resume, 0, 1);

        assertNotNull(shadowOf(service).getLastForegroundNotification());
        assertTrue(queue.snapshot().isEmpty());
    }

    @Test
    public void aTimeoutCancelsEverythingTellsTheUserAndStopsTheService() {
        final ServiceController<GitOperationService> controller = controller(new Intent(app, GitOperationService.class));
        final GitOperationService service = controller.create().startCommand(0, 1).get();

        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);

        final Notification notification = shadowOf(app.getSystemService(NotificationManager.class)).getNotification(NotificationFactory.ID_RESULT);
        assertNotNull(notification);
        assertEquals(app.getString(R.string.notification_timeout_title), notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertTrue(shadowOf(service).isStoppedBySelf());
    }

    @Test
    public void withoutThePermissionToNotifyTheTimeoutStillStopsTheService() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        final GitOperationService service = controller(new Intent(app, GitOperationService.class)).create().startCommand(0, 1).get();

        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);

        assertNull(shadowOf(app.getSystemService(NotificationManager.class)).getNotification(NotificationFactory.ID_RESULT));
        assertTrue(shadowOf(service).isStoppedBySelf());
    }

    @Test
    public void aFinishedSessionInTheBackgroundReportsWhatHappened() throws Exception {
        final Intent start = new Intent(app, GitOperationService.class);
        final GitOperationService service = controller(start).create().get();
        service.onStartCommand(start, 0, 1);
        queue.enqueue(operation(OperationKind.FETCH, folder.newFolder("gut"), (engine, progress) -> { }));
        queue.enqueue(operation(OperationKind.FETCH, folder.newFolder("schlecht"), (engine, progress) -> {
            throw new GitFailureException(GitFailureKind.AUTH, "Denied", null);
        }));
        awaitIdle();

        ShadowLooper.idleMainLooper();

        final Notification result = shadowOf(app.getSystemService(NotificationManager.class)).getNotification(NotificationFactory.ID_RESULT);
        assertNotNull(result);
        assertEquals(app.getString(R.string.notification_done_mixed, 1, 1), result.extras.getCharSequence(Notification.EXTRA_TEXT).toString());
        assertTrue(shadowOf(service).isStoppedBySelf());
    }

    @Test
    public void whenEverythingWasCancelledNoResultIsShown() throws Exception {
        final Intent start = new Intent(app, GitOperationService.class);
        final GitOperationService service = controller(start).create().get();
        service.onStartCommand(start, 0, 1);
        final CountDownLatch running = new CountDownLatch(1);
        queue.enqueue(operation(OperationKind.FETCH, folder.newFolder("alpha"), (engine, progress) -> {
            running.countDown();
            while (!progress.isCancelled()) {
                pause();
            }
            throw new GitFailureException(GitFailureKind.CANCELLED, "Cancelled", null);
        }));
        assertTrue(running.await(WAIT_MS, TimeUnit.MILLISECONDS));
        queue.cancelAll();
        awaitIdle();

        ShadowLooper.idleMainLooper();

        assertTrue(shadowOf(service).isStoppedBySelf());

        assertNull(shadowOf(app.getSystemService(NotificationManager.class)).getNotification(NotificationFactory.ID_RESULT));
    }

    @Test
    public void aPausedCloneOffersToResumeInTheBackground() throws Exception {
        final Intent start = new Intent(app, GitOperationService.class);
        final GitOperationService service = controller(start).create().get();
        service.onStartCommand(start, 0, 1);
        final File target = folder.newFolder("halber-klon");
        Files.createDirectories(new File(target, ".git/objects/pack").toPath());
        Files.write(new File(target, ".git/GITMAX_PARTIAL_CLONE").toPath(), new byte[0]);
        Files.write(new File(target, ".git/objects/pack/pack-1.pack").toPath(), new byte[] {1});
        Files.write(new File(target, ".git/objects/pack/pack-1.idx").toPath(), new byte[] {1});
        queue.enqueue(operation(OperationKind.CLONE, target, (engine, progress) -> {
            throw new GitFailureException(GitFailureKind.NETWORK, "Connection lost", null);
        }));
        awaitIdle();

        ShadowLooper.idleMainLooper();

        final Notification paused = shadowOf(app.getSystemService(NotificationManager.class)).getNotification(NotificationFactory.ID_CLONE_PAUSED);
        assertNotNull(paused);
        assertEquals(app.getString(R.string.notification_clone_paused_title, "halber-klon"),
                paused.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        // Nur ein angehaltener Klon: die allgemeine Ergebnis-Meldung entfällt.
        assertNull(shadowOf(app.getSystemService(NotificationManager.class)).getNotification(NotificationFactory.ID_RESULT));
    }

    @Test
    public void startingFromTheOutsideAsksAndroidForAForegroundService() {
        GitOperationService.start(app);

        final Intent started = shadowOf(app).getNextStartedService();
        assertNotNull(started);
        assertEquals(GitOperationService.class.getName(), started.getComponent().getClassName());
    }

    @Test
    public void theServiceCannotBeBound() {
        final GitOperationService service = controller(new Intent(app, GitOperationService.class)).create().get();

        assertNull(service.onBind(new Intent()));
    }

    @Test
    public void destroyingTheServiceReleasesItsWakeLock() {
        final ServiceController<GitOperationService> controller = controller(new Intent(app, GitOperationService.class));
        controller.create().startCommand(0, 1);

        controller.destroy();

        assertFalse(shadowOf(app.getSystemService(android.os.PowerManager.class)).getLatestWakeLock().isHeld());
    }

    private static void pause() {
        try {
            Thread.sleep(10L);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private ServiceController<GitOperationService> controller(
            final Intent intent
    ) {
        return Robolectric.buildService(GitOperationService.class, intent);
    }

    private void awaitIdle() throws InterruptedException {
        final long deadline = System.currentTimeMillis() + WAIT_MS;
        while (queue.hasActive() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L);
        }
        assertFalse("Die Warteschlange wurde nicht fertig", queue.hasActive());
    }

    private static Operation operation(
            final OperationKind kind,
            final File directory,
            final Operations.Step step
    ) {
        return new Operation() {
            @Override
            public OperationKind kind() {
                return kind;
            }

            @Override
            public String title() {
                return directory.getName();
            }

            @Override
            public File directory() {
                return directory;
            }

            @Override
            public OperationOutcome execute(
                    final GitEngine engine,
                    final GitProgress progress
            ) throws GitFailureException {
                step.run(engine, progress);
                return OperationOutcome.FETCHED;
            }
        };
    }
}
