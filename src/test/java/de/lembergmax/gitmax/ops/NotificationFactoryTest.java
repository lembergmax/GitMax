package de.lembergmax.gitmax.ops;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.git.GitProgress;

import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.List;

/** Prüft die Benachrichtigungen der Vorgänge: Kanäle, laufender Fortschritt, Ergebnis, Zeitüberschreitung und angehaltener Klon. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class NotificationFactoryTest {

    private final Context context = ApplicationProvider.getApplicationContext();
    private final NotificationFactory factory = new NotificationFactory(context);

    @Test
    public void bothChannelsAreCreatedWithTheirImportance() {
        factory.ensureChannels();

        final NotificationManager manager = context.getSystemService(NotificationManager.class);
        final NotificationChannel running = manager.getNotificationChannel("git_running");
        final NotificationChannel results = manager.getNotificationChannel("git_results");
        assertNotNull(running);
        assertNotNull(results);
        assertEquals(NotificationManager.IMPORTANCE_LOW, running.getImportance());
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, results.getImportance());
        assertEquals(context.getString(R.string.notification_channel_running), running.getName().toString());
        assertEquals(context.getString(R.string.notification_channel_results_description), results.getDescription());
    }

    @Test
    public void withoutAnyOperationTheRunningNotificationShowsTheAppNameAndSpins() {
        final Notification notification = factory.running(List.of());

        assertEquals(context.getString(R.string.app_name), text(notification, Notification.EXTRA_TITLE));
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE));
        assertTrue((notification.flags & Notification.FLAG_ONGOING_EVENT) != 0);
    }

    @Test
    public void aRunningOperationShowsItsTitleStatusAndPercent() {
        final OperationEntry running = entry(OperationState.RUNNING, new OperationEntry.Progress(GitProgress.Phase.RECEIVING, 0.5f));

        final Notification notification = factory.running(List.of(running));

        assertEquals(context.getString(R.string.notification_running_title, OperationTexts.kind(context, OperationKind.CLONE), "alpha"),
                text(notification, Notification.EXTRA_TITLE));
        assertEquals(OperationTexts.status(context, running), text(notification, Notification.EXTRA_TEXT));
        assertEquals(50, notification.extras.getInt(Notification.EXTRA_PROGRESS));
        assertEquals(100, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX));
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE));
        assertNull(notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT));
    }

    @Test
    public void anUnknownFractionOrNoProgressSpins() {
        final Notification unknown = factory.running(List.of(
                entry(OperationState.RUNNING, new OperationEntry.Progress(GitProgress.Phase.CONNECTING, GitProgress.UNKNOWN))));
        final Notification none = factory.running(List.of(entry(OperationState.RUNNING, null)));

        assertTrue(unknown.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE));
        assertTrue(none.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE));
    }

    @Test
    public void severalOperationsShowHowFarTheSessionIs() {
        final OperationEntry done = entry(OperationState.SUCCEEDED, null);
        final OperationEntry running = entry(OperationState.RUNNING, new OperationEntry.Progress(GitProgress.Phase.FETCHING, 0.1f));

        final Notification notification = factory.running(List.of(done, running));

        assertEquals(context.getString(R.string.notification_running_count, 2, 2), text(notification, Notification.EXTRA_SUB_TEXT));
    }

    @Test
    public void whenNothingRunsYetTheFirstQueuedOperationIsShown() {
        final OperationEntry first = entry(OperationState.QUEUED, null);
        final OperationEntry second = entry(OperationState.QUEUED, null);

        final Notification notification = factory.running(List.of(first, second));

        assertEquals(OperationTexts.status(context, first), text(notification, Notification.EXTRA_TEXT));
        assertEquals(context.getString(R.string.notification_running_count, 1, 2), text(notification, Notification.EXTRA_SUB_TEXT));
    }

    @Test
    public void onlyFinishedOperationsFallBackToTheAppName() {
        final Notification notification = factory.running(List.of(entry(OperationState.SUCCEEDED, null)));

        assertEquals(context.getString(R.string.app_name), text(notification, Notification.EXTRA_TITLE));
    }

    @Test
    public void theRunningNotificationCanCancelEverything() {
        final Notification notification = factory.running(List.of());

        assertEquals(1, notification.actions.length);
        assertEquals(context.getString(R.string.notification_cancel), notification.actions[0].title.toString());
        assertNotNull(notification.contentIntent);
    }

    @Test
    public void theResultNamesWhatSucceededAndWhatFailed() {
        assertEquals(context.getString(R.string.notification_done_mixed, 2, 1), text(factory.result(2, 1, 0), Notification.EXTRA_TEXT));
        assertEquals(context.getString(R.string.notification_done_all_ok, 3), text(factory.result(3, 0, 1), Notification.EXTRA_TEXT));
        assertEquals(context.getString(R.string.notification_done_cancelled, 2), text(factory.result(0, 0, 2), Notification.EXTRA_TEXT));
        assertEquals(context.getString(R.string.notification_done_title), text(factory.result(1, 0, 0), Notification.EXTRA_TITLE));
        assertTrue((factory.result(1, 0, 0).flags & Notification.FLAG_AUTO_CANCEL) != 0);
    }

    @Test
    public void theTimeoutNotificationExplainsWhatHappened() {
        final Notification notification = factory.timeout();

        assertEquals(context.getString(R.string.notification_timeout_title), text(notification, Notification.EXTRA_TITLE));
        assertEquals(context.getString(R.string.notification_timeout_body), text(notification, Notification.EXTRA_TEXT));
        assertEquals(context.getString(R.string.notification_timeout_body), text(notification, Notification.EXTRA_BIG_TEXT));
    }

    @Test
    public void aPausedCloneOffersToResume() {
        final OperationEntry entry = entry(OperationState.FAILED, null);

        final Notification notification = factory.clonePaused(entry);

        assertEquals(context.getString(R.string.notification_clone_paused_title, "alpha"), text(notification, Notification.EXTRA_TITLE));
        assertEquals(context.getString(R.string.notification_clone_paused_body), text(notification, Notification.EXTRA_TEXT));
        assertEquals(1, notification.actions.length);
        assertEquals(context.getString(R.string.activity_resume), notification.actions[0].title.toString());
        assertNotNull(notification.actions[0].actionIntent);
    }

    private static String text(
            final Notification notification,
            final String key
    ) {
        final CharSequence value = notification.extras.getCharSequence(key);
        return value == null ? null : value.toString();
    }

    private static OperationEntry entry(
            final OperationState state,
            final OperationEntry.Progress progress
    ) {
        return new OperationEntry(1L, OperationKind.CLONE, "alpha", "/pfad/alpha", state, progress, null, null, 1L, 2L, 0L);
    }
}
