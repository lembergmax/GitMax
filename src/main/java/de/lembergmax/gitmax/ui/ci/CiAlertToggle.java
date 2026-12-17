package de.lembergmax.gitmax.ui.ci;

import android.app.NotificationManager;
import android.content.Context;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.ops.BackgroundFetchSchedule;
import de.lembergmax.gitmax.ops.CiAlerts;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.ui.common.NotificationGate;

import java.io.File;
import java.util.Objects;

/**
 * Der Schalter „Bei rotem CI-Lauf benachrichtigen“ im Repo-Menü. Beim Einschalten fragt er nach der Erlaubnis für
 * Benachrichtigungen und bietet den Abruf im Hintergrund an, ohne den nichts geprüft wird. Muss beim Erzeugen des Fragments
 * angelegt werden (siehe {@link NotificationGate}).
 */
public final class CiAlertToggle {

    private final Fragment fragment;
    private final NotificationGate notificationGate;

    public CiAlertToggle(
            @NonNull final Fragment fragment
    ) {
        this.fragment = Objects.requireNonNull(fragment, "fragment");
        this.notificationGate = new NotificationGate(fragment);
    }

    public boolean isOn(
            @NonNull final File repo
    ) {
        return ServiceLocator.from(fragment.requireContext()).ciAlerts().isEnabled(repo);
    }

    /**
     * @param item   der Menüeintrag, dessen Häkchen folgt
     * @param anchor woran Meldungen erscheinen
     */
    public void toggle(
            @NonNull final File repo,
            @NonNull final MenuItem item,
            @NonNull final View anchor
    ) {
        final CiAlerts alerts = ServiceLocator.from(fragment.requireContext()).ciAlerts();
        if (alerts.isEnabled(repo)) {
            alerts.disable(repo);
            item.setChecked(false);
            show(anchor, R.string.ci_alert_off);
            return;
        }
        notificationGate.run(() -> enable(repo, item, anchor));
    }

    private void enable(
            final File repo,
            final MenuItem item,
            final View anchor
    ) {
        final ServiceLocator services = ServiceLocator.from(fragment.requireContext());
        final CiAlerts alerts = services.ciAlerts();
        alerts.enable(repo);
        item.setChecked(true);
        services.io().execute(() -> alerts.recordPresent(repo));
        if (services.settings().backgroundFetch() == AppSettings.FetchInterval.OFF) {
            offerBackgroundFetch(anchor);
        } else {
            confirmEnabled(anchor);
        }
    }

    private void offerBackgroundFetch(
            final View anchor
    ) {
        new MaterialAlertDialogBuilder(fragment.requireContext())
                .setTitle(R.string.ci_alert_background_title)
                .setMessage(R.string.ci_alert_background_body)
                .setPositiveButton(R.string.settings_background_hourly,
                        (dialog, which) -> fetchInBackground(AppSettings.FetchInterval.HOURLY, anchor))
                .setNeutralButton(R.string.settings_background_six_hours,
                        (dialog, which) -> fetchInBackground(AppSettings.FetchInterval.SIX_HOURS, anchor))
                .setNegativeButton(R.string.ci_alert_background_later,
                        (dialog, which) -> show(anchor, R.string.ci_alert_waiting))
                .setOnCancelListener(dialog -> show(anchor, R.string.ci_alert_waiting))
                .show();
    }

    private void fetchInBackground(
            final AppSettings.FetchInterval interval,
            final View anchor
    ) {
        final Context app = fragment.requireContext().getApplicationContext();
        final ServiceLocator services = ServiceLocator.from(app);
        services.io().execute(() -> {
            services.settings().setBackgroundFetch(interval);
            BackgroundFetchSchedule.apply(app, services.settings());
        });
        confirmEnabled(anchor);
    }

    /** Ohne Erlaubnis für Benachrichtigungen kommt nichts an; das sagt die Bestätigung dann. */
    private void confirmEnabled(
            final View anchor
    ) {
        final boolean allowed = anchor.getContext().getSystemService(NotificationManager.class).areNotificationsEnabled();
        show(anchor, allowed ? R.string.ci_alert_on : R.string.ci_alert_no_notifications);
    }

    private static void show(
            final View anchor,
            @StringRes final int message
    ) {
        Snackbar.make(anchor, message, Snackbar.LENGTH_LONG).show();
    }
}
