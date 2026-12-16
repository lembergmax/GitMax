package de.lembergmax.gitmax.ops;

import android.app.NotificationManager;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ProcessLifecycleOwner;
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
        final List<String> news = services.backgroundFetch().run(this::isStopped);
        services.settings().setLastBackgroundFetchMillis(System.currentTimeMillis());
        // Wer die App gerade vor sich hat, sieht die Zähler in „Lokal“; eine Meldung wäre doppelt.
        final boolean appVisible = ProcessLifecycleOwner.get().getLifecycle().getCurrentState()
                .isAtLeast(Lifecycle.State.STARTED);
        if (!news.isEmpty() && !appVisible) {
            notifyOf(news);
        }
        return Result.success();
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
