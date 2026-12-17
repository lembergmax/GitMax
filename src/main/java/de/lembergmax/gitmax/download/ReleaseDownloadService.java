package de.lembergmax.gitmax.download;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.text.format.Formatter;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ProcessLifecycleOwner;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.ui.MainActivity;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Hält den Prozess am Leben, solange Dateien aus Releases geladen werden: Ohne Vordergrunddienst fröre Android die App ein,
 * sobald man sie verlässt. Zeigt den Fortschritt samt Abbrechen und meldet das Ergebnis, wenn die App nicht zu sehen ist.
 */
public final class ReleaseDownloadService extends Service {

    static final String ACTION_CANCEL = "de.lembergmax.gitmax.download.CANCEL";
    static final int ID_RUNNING = 5;
    static final int ID_RESULT = 6;

    private static final String CHANNEL_RUNNING = "downloads_running";
    private static final String CHANNEL_RESULTS = "downloads_results";
    private static final String WAKE_LOCK_TAG = "GitMax:download";
    private static final long WAKE_LOCK_LIMIT_MS = 60L * 60L * 1000L;
    private static final int PERCENT = 100;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::refresh;
    private final Runnable listener = () -> {
        main.removeCallbacks(refresh);
        main.post(refresh);
    };

    private ReleaseDownloads downloads;
    private PowerManager.WakeLock wakeLock;
    private int lastStartId;

    /** Startet den Dienst. Aus dem Hintergrund verbietet Android das; dann lädt die App ohne ihn weiter. */
    public static void start(
            @NonNull final Context context
    ) {
        try {
            ContextCompat.startForegroundService(context, new Intent(context, ReleaseDownloadService.class));
        } catch (final IllegalStateException notAllowedInBackground) {
            // Der Download läuft trotzdem, solange der Prozess lebt.
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        downloads = ServiceLocator.from(this).releaseDownloads();
        createChannels();
        final PowerManager power = getSystemService(PowerManager.class);
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG);
        wakeLock.acquire(WAKE_LOCK_LIMIT_MS);
        downloads.addListener(listener);
    }

    @Override
    public int onStartCommand(
            @Nullable final Intent intent,
            final int flags,
            final int startId
    ) {
        lastStartId = startId;
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            downloads.cancelAll();
        }
        try {
            ServiceCompat.startForeground(this, ID_RUNNING, running(downloads.active()),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } catch (final IllegalStateException | SecurityException notAllowed) {
            // Android 15 verweigert den Dienst, wenn die sechs Stunden für dataSync aufgebraucht sind.
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        listener.run();
        return START_NOT_STICKY;
    }

    @Override
    public void onTimeout(
            final int startId,
            final int fgsType
    ) {
        downloads.cancelAll();
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        downloads.removeListener(listener);
        main.removeCallbacksAndMessages(null);
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(
            final Intent intent
    ) {
        return null;
    }

    private void refresh() {
        final List<ReleaseDownloads.Status> active = downloads.active();
        if (!active.isEmpty()) {
            post(ID_RUNNING, running(active));
            return;
        }
        final List<ReleaseDownloads.Status> finished = downloads.takeFinished().stream()
                .filter(status -> status.phase() != ReleaseDownloads.Phase.CANCELLED)
                .collect(Collectors.toList());
        final boolean appVisible = ProcessLifecycleOwner.get().getLifecycle().getCurrentState()
                .isAtLeast(Lifecycle.State.STARTED);
        if (!finished.isEmpty() && !appVisible) {
            post(ID_RESULT, result(finished));
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf(lastStartId);
    }

    private Notification running(
            final List<ReleaseDownloads.Status> active
    ) {
        final PendingIntent cancel = PendingIntent.getService(this, ID_RUNNING,
                new Intent(this, ReleaseDownloadService.class).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        final NotificationCompat.Builder builder = base(CHANNEL_RUNNING)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(0, getString(R.string.release_notification_cancel), cancel);
        if (active.isEmpty()) {
            return builder.setContentTitle(getString(R.string.app_name)).setProgress(0, 0, true).build();
        }
        final ReleaseDownloads.Status current = active.get(0);
        builder.setContentTitle(getString(R.string.release_notification_running, current.name()));
        if (current.total() > 0) {
            builder.setContentText(getString(R.string.release_progress_of, Formatter.formatShortFileSize(this, current.done()),
                    Formatter.formatShortFileSize(this, current.total())));
            builder.setProgress(PERCENT, (int) Math.min(PERCENT, current.done() * PERCENT / current.total()), false);
        } else {
            builder.setContentText(getString(R.string.release_progress_loaded,
                    Formatter.formatShortFileSize(this, current.done())));
            builder.setProgress(0, 0, true);
        }
        return builder.build();
    }

    private Notification result(
            final List<ReleaseDownloads.Status> finished
    ) {
        final boolean failed = finished.stream().anyMatch(status -> status.phase() == ReleaseDownloads.Phase.FAILED);
        final String names = finished.stream().map(ReleaseDownloads.Status::name).collect(Collectors.joining(", "));
        return base(CHANNEL_RESULTS)
                .setContentTitle(getString(failed ? R.string.release_notification_failed : R.string.release_notification_done))
                .setContentText(names)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(names))
                .setAutoCancel(true)
                .setCategory(failed ? NotificationCompat.CATEGORY_ERROR : NotificationCompat.CATEGORY_STATUS)
                .build();
    }

    private NotificationCompat.Builder base(
            final String channel
    ) {
        return new NotificationCompat.Builder(this, channel)
                // Ohne Theme-Farbe: Die Systemleiste kann Attribute der App nicht auflösen.
                .setSmallIcon(R.drawable.ic_stat_download)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    private void createChannels() {
        final NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL_RUNNING,
                getString(R.string.release_channel_running), NotificationManager.IMPORTANCE_LOW));
        manager.createNotificationChannel(new NotificationChannel(CHANNEL_RESULTS,
                getString(R.string.release_channel_results), NotificationManager.IMPORTANCE_DEFAULT));
    }

    /** Ohne Erlaubnis für Benachrichtigungen läuft der Dienst weiter, nur die Meldung entfällt. */
    private void post(
            final int id,
            final Notification notification
    ) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            NotificationManagerCompat.from(this).notify(id, notification);
        }
    }
}
