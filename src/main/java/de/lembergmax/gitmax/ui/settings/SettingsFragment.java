package de.lembergmax.gitmax.ui.settings;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.app.NotificationManagerCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.BuildConfig;
import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.crash.CrashReport;
import de.lembergmax.gitmax.databinding.FragmentSettingsBinding;
import de.lembergmax.gitmax.ops.BackgroundFetchSchedule;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.ui.common.Appearance;
import de.lembergmax.gitmax.ui.common.Languages;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.NotificationPermission;
import de.lembergmax.gitmax.ui.common.RelativeTime;
import de.lembergmax.gitmax.ui.lock.LockSettingsSection;
import de.lembergmax.gitmax.ui.update.UpdateDialogFragment;

import java.util.Optional;

/**
 * Einstieg in die Einstellungen. Wächst mit den Meilensteinen: Konten, Arbeitsordner, Commit-Identität,
 * Update-Strategie, SSH-Schlüssel und weitere.
 */
public final class SettingsFragment extends Fragment {

    private ActivityResultLauncher<String> notificationPermission;
    private FragmentSettingsBinding binding;
    private AppSettings settings;
    private LockSettingsSection appLock;
    private SigningSettingsSection signing;
    private BackupSettingsSection backup;

    public SettingsFragment() {
        super(R.layout.fragment_settings);
    }

    @Override
    public void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        super.onCreate(savedInstanceState);
        setEnterTransition(Motion.fadeThrough(requireContext()));
        setExitTransition(Motion.fadeThrough(requireContext()));
        setReenterTransition(Motion.fadeThrough(requireContext()));
        setReturnTransition(Motion.fadeThrough(requireContext()));
        notificationPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (binding != null) {
                renderBackgroundFetch(settings.backgroundFetch(), binding.switchWifiOnly.isChecked());
            }
        });
        appLock = new LockSettingsSection(this, ServiceLocator.from(requireContext()).appLock(), savedInstanceState);
        final ServiceLocator services = ServiceLocator.from(requireContext());
        signing = new SigningSettingsSection(this, services.settings(), services.sshKeys(), () -> openDeeper(R.id.sshKeysFragment));
        backup = new BackupSettingsSection(this, this::showImported);
    }

    @Override
    public void onViewCreated(
            @NonNull final View view,
            @Nullable final Bundle savedInstanceState
    ) {
        super.onViewCreated(view, savedInstanceState);
        binding = FragmentSettingsBinding.bind(view);

        binding.rowWorkspace.icon.setImageResource(R.drawable.ic_folder);
        binding.rowWorkspace.title.setText(R.string.workspace_title);
        binding.rowWorkspace.getRoot().setOnClickListener(row -> openDeeper(R.id.workspaceFragment));

        binding.rowAccounts.icon.setImageResource(R.drawable.ic_manage_accounts);
        binding.rowAccounts.title.setText(R.string.settings_accounts);
        binding.rowAccounts.getRoot().setOnClickListener(row -> openDeeper(R.id.accountsFragment));

        binding.rowSsh.icon.setImageResource(R.drawable.ic_key);
        binding.rowSsh.title.setText(R.string.ssh_keys_title);
        binding.rowSsh.getRoot().setOnClickListener(row -> openDeeper(R.id.sshKeysFragment));

        appLock.bind(binding);
        signing.bind(binding);
        backup.bind(binding);

        settings = ServiceLocator.from(requireContext()).settings();
        binding.rowTheme.icon.setImageResource(R.drawable.ic_dark_mode);
        binding.rowTheme.title.setText(R.string.settings_theme_title);
        binding.rowTheme.summary.setText(themeLabel(settings.themeMode()));
        binding.rowTheme.getRoot().setOnClickListener(row -> chooseTheme());

        binding.rowLanguage.icon.setImageResource(R.drawable.ic_translate);
        binding.rowLanguage.title.setText(R.string.settings_language_title);
        binding.rowLanguage.summary.setText(languageLabel(Languages.current()));
        binding.rowLanguage.getRoot().setOnClickListener(row -> chooseLanguage());

        final boolean colorsAvailable = Appearance.systemColorsAvailable();
        binding.switchSystemColors.setEnabled(colorsAvailable);
        binding.switchSystemColors.setChecked(colorsAvailable && settings.systemColors());
        binding.hintSystemColors.setText(colorsAvailable ? R.string.settings_system_colors_hint
                : R.string.settings_system_colors_unavailable);
        binding.switchSystemColors.setOnCheckedChangeListener((button, checked) -> {
            final Activity activity = requireActivity();
            // Erst nach dem Speichern neu aufbauen: Die neue Activity liest die Einstellung beim Erzeugen, und ein
            // gleichzeitiger Schreibvorgang im Hintergrund könnte noch nicht fertig sein.
            saveInBackground(() -> {
                settings.setSystemColors(checked);
                // Das Theme wird beim Erzeugen der Activity gesetzt; neu aufbauen, damit die Farben wirken.
                activity.runOnUiThread(activity::recreate);
            });
        });

        binding.switchWifiOnly.setChecked(settings.wifiOnly());
        binding.switchWifiOnly.setOnCheckedChangeListener((button, checked) -> {
            saveAndReschedule(() -> settings.setWifiOnly(checked));
            renderBackgroundFetch(settings.backgroundFetch(), checked);
        });

        binding.rowBackgroundFetch.icon.setImageResource(R.drawable.ic_history);
        binding.rowBackgroundFetch.title.setText(R.string.settings_background_fetch);
        binding.rowBackgroundFetch.getRoot().setOnClickListener(row -> chooseBackgroundFetch());
        binding.switchBackgroundMobile.setChecked(settings.backgroundFetchOnMobileData());
        binding.switchBackgroundMobile.setOnCheckedChangeListener((button, checked) ->
                saveAndReschedule(() -> settings.setBackgroundFetchOnMobileData(checked)));

        binding.rowUpdate.icon.setImageResource(R.drawable.ic_refresh);
        binding.rowUpdate.title.setText(R.string.settings_update_check);
        binding.rowUpdate.getRoot().setOnClickListener(row -> UpdateDialogFragment.show(getChildFragmentManager(), false));
        binding.switchUpdateCheck.setChecked(settings.checkForUpdates());
        binding.switchUpdateCheck.setOnCheckedChangeListener((button, checked) ->
                saveInBackground(() -> settings.setCheckForUpdates(checked)));

        binding.rowCrash.icon.setImageResource(R.drawable.ic_warning);
        binding.rowCrash.title.setText(R.string.crash_title);
        binding.rowCrash.getRoot().setOnClickListener(row -> openDeeper(R.id.crashReportFragment));

        binding.rowAbout.icon.setImageResource(R.drawable.ic_description);
        binding.rowAbout.title.setText(R.string.about_title);
        binding.rowAbout.summary.setText(getString(R.string.settings_about_summary, BuildConfig.VERSION_NAME));
        binding.rowAbout.getRoot().setOnClickListener(row -> openDeeper(R.id.aboutFragment));
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshRows();
    }

    /** Bringt die Zeilen, die sich außerhalb dieses Bildschirms ändern können, auf den gespeicherten Stand. */
    private void refreshRows() {
        renderBackgroundFetch(settings.backgroundFetch(), binding.switchWifiOnly.isChecked());
        renderUpdateRow();
        renderCrashRow();
        updateSummaries();
        appLock.render();
        signing.render();
        backup.render();
    }

    @Override
    public void onSaveInstanceState(
            @NonNull final Bundle outState
    ) {
        super.onSaveInstanceState(outState);
        appLock.save(outState);
    }

    @Override
    public void onDestroyView() {
        appLock.unbind();
        signing.unbind();
        backup.unbind();
        binding = null;
        super.onDestroyView();
    }

    /** Nach einem Import stehen die Schalter und Zeilen noch auf dem alten Stand. */
    private void showImported() {
        if (binding == null) {
            return;
        }
        binding.rowTheme.summary.setText(themeLabel(settings.themeMode()));
        binding.switchSystemColors.setChecked(Appearance.systemColorsAvailable() && settings.systemColors());
        binding.switchWifiOnly.setChecked(settings.wifiOnly());
        binding.switchBackgroundMobile.setChecked(settings.backgroundFetchOnMobileData());
        binding.switchUpdateCheck.setChecked(settings.checkForUpdates());
        refreshRows();
    }

    /**
     * Beim Wechsel in die Tiefe gleitet der Inhalt entlang der Achse statt zu überblenden; beim
     * Zurückkehren umgekehrt. Beim Wechsel zwischen den Hauptzielen bleibt es bei der Überblendung.
     */
    private void openDeeper(
            final int destinationId
    ) {
        setExitTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, true));
        setReenterTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, false));
        NavHostFragment.findNavController(this).navigate(destinationId);
    }

    private void chooseTheme() {
        final AppSettings.ThemeMode[] modes = AppSettings.ThemeMode.values();
        final String[] labels = new String[modes.length];
        int checked = 0;
        for (int index = 0; index < modes.length; index += 1) {
            labels[index] = themeLabel(modes[index]);
            if (modes[index] == settings.themeMode()) {
                checked = index;
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.settings_theme_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    final AppSettings.ThemeMode mode = modes[which];
                    saveInBackground(() -> settings.setThemeMode(mode));
                    binding.rowTheme.summary.setText(themeLabel(mode));
                    dialog.dismiss();
                    Appearance.applyNightMode(mode);
                })
                .setNegativeButton(R.string.activity_close, null)
                .show();
    }

    private void renderUpdateRow() {
        final long last = settings.lastUpdateCheckMillis();
        binding.rowUpdate.summary.setText(last > 0L
                ? getString(R.string.settings_update_summary_last, BuildConfig.VERSION_NAME,
                RelativeTime.format(requireContext(), last, System.currentTimeMillis()))
                : getString(R.string.settings_update_summary, BuildConfig.VERSION_NAME));
    }

    /** Die Zeile zum Absturzprotokoll gibt es nur, wenn etwas festgehalten ist. */
    private void renderCrashRow() {
        final Optional<CrashReport> report = ServiceLocator.from(requireContext()).crashReports().read();
        binding.rowCrash.getRoot().setVisibility(report.isPresent() ? View.VISIBLE : View.GONE);
        report.ifPresent(last -> {
            final String when = RelativeTime.format(requireContext(), last.timeMillis(), System.currentTimeMillis());
            binding.rowCrash.summary.setText(getString(last.fatal() ? R.string.crash_summary_fatal
                    : R.string.crash_summary_background, when));
        });
    }

    private void chooseBackgroundFetch() {
        final AppSettings.FetchInterval[] intervals = AppSettings.FetchInterval.values();
        final String[] labels = new String[intervals.length];
        int checked = 0;
        for (int index = 0; index < intervals.length; index += 1) {
            labels[index] = getString(intervalLabel(intervals[index]));
            if (intervals[index] == settings.backgroundFetch()) {
                checked = index;
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.settings_background_fetch)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    applyBackgroundFetch(intervals[which]);
                })
                .setNegativeButton(R.string.activity_close, null)
                .show();
    }

    private void applyBackgroundFetch(
            @NonNull final AppSettings.FetchInterval interval
    ) {
        final Context app = requireContext().getApplicationContext();
        saveInBackground(() -> {
            settings.setBackgroundFetch(interval);
            BackgroundFetchSchedule.apply(app, settings);
        });
        renderBackgroundFetch(interval, binding.switchWifiOnly.isChecked());
        // Ohne Erlaubnis läuft der Abruf, meldet aber nichts: deshalb beim Einschalten fragen.
        if (interval != AppSettings.FetchInterval.OFF && NotificationPermission.shouldAsk(app)) {
            NotificationPermission.markAsked(app);
            notificationPermission.launch(NotificationPermission.permission());
        }
    }

    /** Speichert und stellt den Abruf im Hintergrund auf den neuen Stand, falls er an ist. */
    private void saveAndReschedule(
            @NonNull final Runnable save
    ) {
        final Context app = requireContext().getApplicationContext();
        saveInBackground(() -> {
            save.run();
            if (settings.backgroundFetch() != AppSettings.FetchInterval.OFF) {
                BackgroundFetchSchedule.apply(app, settings);
            }
        });
    }

    /**
     * @param interval gerade gewählter Abstand; das Speichern läuft noch im Hintergrund
     * @param wifiOnly Stand des Schalters „Nur im WLAN“, der auch für den Abruf im Hintergrund gilt
     */
    private void renderBackgroundFetch(
            @NonNull final AppSettings.FetchInterval interval,
            final boolean wifiOnly
    ) {
        String summary = getString(intervalLabel(interval));
        if (interval != AppSettings.FetchInterval.OFF) {
            final long last = settings.lastBackgroundFetchMillis();
            if (last > 0L) {
                summary = getString(R.string.settings_background_last, summary,
                        RelativeTime.format(requireContext(), last, System.currentTimeMillis()));
            }
            if (!NotificationManagerCompat.from(requireContext()).areNotificationsEnabled()) {
                summary = getString(R.string.settings_background_no_notifications, summary);
            }
        }
        binding.rowBackgroundFetch.summary.setText(summary);
        binding.switchBackgroundMobile.setEnabled(interval != AppSettings.FetchInterval.OFF && !wifiOnly);
        binding.hintBackgroundMobile.setText(wifiOnly ? R.string.settings_background_mobile_overridden
                : R.string.settings_background_mobile_hint);
    }

    @StringRes
    private static int intervalLabel(
            @NonNull final AppSettings.FetchInterval interval
    ) {
        switch (interval) {
            case HOURLY:
                return R.string.settings_background_hourly;
            case SIX_HOURS:
                return R.string.settings_background_six_hours;
            case DAILY:
                return R.string.settings_background_daily;
            case OFF:
            default:
                return R.string.settings_background_off;
        }
    }

    private void chooseLanguage() {
        final Languages.Choice[] choices = Languages.Choice.values();
        final String[] labels = new String[choices.length];
        int checked = 0;
        for (int index = 0; index < choices.length; index += 1) {
            labels[index] = languageLabel(choices[index]);
            if (choices[index] == Languages.current()) {
                checked = index;
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.settings_language_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    // Android baut die offene Activity mit der neuen Sprache neu auf.
                    Languages.apply(choices[which]);
                })
                .setNegativeButton(R.string.activity_close, null)
                .show();
    }

    private String languageLabel(
            @NonNull final Languages.Choice choice
    ) {
        switch (choice) {
            case ENGLISH:
                return getString(R.string.settings_language_english);
            case GERMAN:
                return getString(R.string.settings_language_german);
            case SYSTEM:
            default:
                return getString(R.string.settings_language_system);
        }
    }

    private String themeLabel(
            @NonNull final AppSettings.ThemeMode mode
    ) {
        switch (mode) {
            case LIGHT:
                return getString(R.string.settings_theme_light);
            case DARK:
                return getString(R.string.settings_theme_dark);
            case SYSTEM:
            default:
                return getString(R.string.settings_theme_system);
        }
    }

    /** Schreibt eine Einstellung abseits des Hauptthreads; der Wert wirkt sofort, das Speichern folgt. */
    private void saveInBackground(
            @NonNull final Runnable save
    ) {
        ServiceLocator.from(requireContext()).io().execute(save);
    }

    private void updateSummaries() {
        final ServiceLocator services = ServiceLocator.from(requireContext());
        services.io().execute(() -> {
            final int accounts = services.accounts().all().size();
            final int roots = services.workspace().roots().size();
            final int sshKeys = services.sshKeys().list().size();
            final View root = getView();
            if (root != null) {
                root.post(() -> showSummaries(accounts, roots, sshKeys));
            }
        });
    }

    private void showSummaries(
            final int accounts,
            final int roots,
            final int sshKeys
    ) {
        if (binding == null) {
            return;
        }
        binding.rowAccounts.summary.setText(accounts == 0
                ? getString(R.string.settings_accounts_none)
                : getResources().getQuantityString(R.plurals.settings_accounts_count, accounts, accounts));
        binding.rowSsh.summary.setText(sshKeys == 0
                ? getString(R.string.settings_ssh_none)
                : getResources().getQuantityString(R.plurals.settings_ssh_count, sshKeys, sshKeys));
        binding.rowWorkspace.summary.setText(roots == 0
                ? getString(R.string.workspace_summary_none)
                : getResources().getQuantityString(R.plurals.workspace_summary_count, roots, roots));
    }
}
