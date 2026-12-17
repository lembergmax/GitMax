package de.lembergmax.gitmax.ui.backup;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.LockTimeout;
import de.lembergmax.gitmax.domain.model.SettingsSnapshot;
import de.lembergmax.gitmax.ops.BackgroundFetchSchedule;
import de.lembergmax.gitmax.repository.SettingsTransfer;
import de.lembergmax.gitmax.ui.common.Appearance;
import de.lembergmax.gitmax.ui.common.Languages;
import de.lembergmax.gitmax.ui.lock.AppLock;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;

/** Die beiden Wege der Oberfläche zur Sicherung: nebenbei schreiben und eine Sicherung einspielen. */
public final class Backups {

    private Backups() {
    }

    /** Sichert die Einstellungen abseits des Hauptthreads, wenn sich seit dem letzten Mal etwas geändert hat. */
    public static void saveInBackground(
            @NonNull final Context context
    ) {
        saveInBackground(context, () -> {
        });
    }

    /**
     * Wie {@link #saveInBackground(Context)}.
     *
     * @param afterwards läuft danach auf dem Hauptthread
     */
    public static void saveInBackground(
            @NonNull final Context context,
            @NonNull final Runnable afterwards
    ) {
        Objects.requireNonNull(afterwards, "afterwards");
        final ServiceLocator services = ServiceLocator.from(context);
        final String language = Languages.current().tag();
        services.io().execute(() -> {
            try {
                services.autoBackup().save(language);
            } catch (final IOException unwritable) {
                // Beim nächsten Verlassen steht der Versuch wieder an; die Einstellungen zeigen, wann zuletzt gesichert wurde.
            }
            new Handler(Looper.getMainLooper()).post(afterwards);
        });
    }

    /**
     * Spielt eine Sicherung ein und wendet an, was sofort gelten soll. Design und Sprache bauen die Activity dabei neu auf,
     * deshalb meldet sich das Ergebnis als Toast.
     *
     * @param done läuft danach auf dem Hauptthread
     */
    static void restore(
            @NonNull final Activity activity,
            @NonNull final SettingsSnapshot snapshot,
            @NonNull final Runnable done
    ) {
        Objects.requireNonNull(activity, "activity");
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(done, "done");
        final Context app = activity.getApplicationContext();
        final ServiceLocator services = ServiceLocator.from(app);
        final String currentLanguage = Languages.current().tag();
        final boolean systemColors = services.settings().systemColors();
        services.io().execute(() -> {
            final SettingsTransfer.Result result = services.settingsTransfer().apply(snapshot);
            BackgroundFetchSchedule.apply(app, services.settings());
            try {
                services.autoBackup().takeOver(result.language().orElse(currentLanguage));
            } catch (final IOException unwritable) {
                // Eingespielt ist schon alles; nur die eigene Sicherung folgt später.
            }
            activity.runOnUiThread(() -> {
                show(activity, services, result, systemColors);
                done.run();
            });
        });
    }

    private static void show(
            final Activity activity,
            final ServiceLocator services,
            final SettingsTransfer.Result result,
            final boolean systemColorsBefore
    ) {
        Toast.makeText(activity, result.accountsAdded() == 0
                        ? activity.getString(R.string.backup_imported)
                        : activity.getResources().getQuantityString(R.plurals.backup_imported_tokens,
                        result.accountsAdded(), result.accountsAdded()),
                Toast.LENGTH_LONG).show();
        lock(services.appLock(), result.lock());
        Appearance.applyNightMode(services.settings().themeMode());
        final Optional<Languages.Choice> language = result.language().map(Languages::choiceFor);
        language.filter(choice -> choice != Languages.current()).ifPresent(Languages::apply);
        if (services.settings().systemColors() != systemColorsBefore && !activity.isDestroyed()) {
            activity.recreate();
        }
    }

    /** Die Sperre wird nur eingeschaltet, wenn das Gerät eine Bildschirmsperre hat; sonst käme niemand mehr hinein. */
    private static void lock(
            final AppLock appLock,
            final Optional<LockTimeout> timeout
    ) {
        if (timeout.isPresent() && appLock.deviceHasScreenLock()) {
            appLock.setTimeout(timeout.get());
            appLock.turnOn();
        }
    }
}
