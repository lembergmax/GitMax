package de.lembergmax.gitmax.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.ServiceLocator;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Das Widget „Repos mit Arbeit“. Android ruft es beim Hinzufügen (und nach Neustart oder App-Update); einen eigenen Takt hat es
 * nicht ({@code updatePeriodMillis="0"}).
 */
public final class RepoWidgetProvider extends AppWidgetProvider {

    /** Länger hält der Broadcast nicht offen; bei vielen großen Repos läuft die Prüfung dann ohne ihn weiter. */
    private static final long BROADCAST_LIMIT_MS = 8_000L;

    @Override
    public void onUpdate(
            @NonNull final Context context,
            @NonNull final AppWidgetManager manager,
            @NonNull final int[] widgets
    ) {
        // Außerhalb eines Broadcasts gibt es nichts offenzuhalten.
        final PendingResult broadcast = goAsync();
        final AtomicBoolean finished = new AtomicBoolean();
        final Runnable finish = () -> {
            if (finished.compareAndSet(false, true) && broadcast != null) {
                broadcast.finish();
            }
        };
        new Handler(Looper.getMainLooper()).postDelayed(finish, BROADCAST_LIMIT_MS);
        ServiceLocator.from(context).widgets().requestRefresh(finish);
    }
}
