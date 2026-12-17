package de.lembergmax.gitmax.ops;

import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Process;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.storage.AppSettings;

import java.util.List;

/** Führt einen Durchgang {@link BackgroundFetch} aus, wenn Android die Zeit dafür gibt, und meldet Neues. */
public final class BackgroundFetchWorker extends Worker {

    public BackgroundFetchWorker(
            @NonNull final Context context,
            @NonNull final WorkerParameters parameters
    ) {
        super(context, parameters);
    }

    @NonNull
    @Override
    public Result doWork() {
        final ServiceLocator services = ServiceLocator.from(getApplicationContext());
        if (services.settings().backgroundFetch() == AppSettings.FetchInterval.OFF) {
            return Result.success();
        }
        // Zuerst die CI: eine kurze Anfrage je Repo, die nicht hinter langen Abrufen verhungern darf.
        reportFailedRuns(services);
        final List<String> news = services.backgroundFetch().run(this::isStopped);
        services.settings().setLastBackgroundFetchMillis(System.currentTimeMillis());
        // Hier auf dem Worker-Thread, damit Android den Prozess nicht vorher beendet.
        services.widgets().refreshNow();
        // Wer die App gerade vor sich hat, sieht die Zähler in „Lokal“; eine Meldung wäre doppelt.
        if (!news.isEmpty() && !appVisible()) {
            notifyOf(news);
        }
        return Result.success();
    }

    /**
     * Meldet neu gescheiterte CI-Läufe, auch wenn die App gerade zu sehen ist: Anders als neue Commits zeigt „Lokal“ sie nirgends.
     * Ohne Erlaubnis für Benachrichtigungen wird gar nicht erst geprüft, damit kein Lauf als gemeldet gilt, den niemand sah.
     */
    private void reportFailedRuns(
            final ServiceLocator services
    ) {
        final NotificationManager manager = getApplicationContext().getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) {
            return;
        }
        final NotificationFactory factory = new NotificationFactory(getApplicationContext());
        for (final CiAlert alert : services.ciAlerts().check(this::isStopped)) {
            factory.ensureChannels();
            manager.notify(NotificationFactory.ciTag(alert), NotificationFactory.ID_CI, factory.ciFailure(alert));
            services.ciAlerts().markReported(alert);
        }
    }

    /** Ob gerade ein Bildschirm der App zu sehen ist; anders als der Lebenszyklus lässt sich das von jedem Thread fragen. */
    private boolean appVisible() {
        final List<ActivityManager.RunningAppProcessInfo> processes =
                getApplicationContext().getSystemService(ActivityManager.class).getRunningAppProcesses();
        return processes != null && processes.stream().anyMatch(process -> process.pid == Process.myPid()
                && process.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
    }

    /** Ohne die Erlaubnis für Benachrichtigungen verwirft Android die Meldung still. */
    private void notifyOf(
            final List<String> news
    ) {
        final NotificationFactory factory = new NotificationFactory(getApplicationContext());
        factory.ensureChannels();
        getApplicationContext().getSystemService(NotificationManager.class).notify(NotificationFactory.ID_NEWS, factory.news(news));
    }
}
