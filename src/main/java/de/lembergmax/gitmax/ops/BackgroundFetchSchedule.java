package de.lembergmax.gitmax.ops;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import de.lembergmax.gitmax.storage.AppSettings;

import java.util.concurrent.TimeUnit;

/** Stellt den Abruf im Hintergrund so ein, wie die Einstellungen es verlangen. WorkManager merkt ihn sich über Neustarts. */
public final class BackgroundFetchSchedule {

    static final String WORK_NAME = "background_fetch";

    private BackgroundFetchSchedule() {
    }

    /**
     * Mobile Daten nur, wenn der Schalter dafür an ist <em>und</em> „Nur im WLAN“ aus ist: Die strengere Einstellung gewinnt.
     * Bei fast leerem Akku wartet der Abruf.
     */
    public static void apply(
            @NonNull final Context context,
            @NonNull final AppSettings settings
    ) {
        final WorkManager manager = WorkManager.getInstance(context);
        final AppSettings.FetchInterval interval = settings.backgroundFetch();
        if (interval == AppSettings.FetchInterval.OFF) {
            manager.cancelUniqueWork(WORK_NAME);
            return;
        }
        final boolean mobileData = settings.backgroundFetchOnMobileData() && !settings.wifiOnly();
        final Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(mobileData ? NetworkType.CONNECTED : NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .build();
        manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE,
                new PeriodicWorkRequest.Builder(BackgroundFetchWorker.class, interval.hours(), TimeUnit.HOURS)
                        .setConstraints(constraints)
                        .build());
    }
}
