package de.lembergmax.gitmax.ui.settings;

import android.content.Context;
import android.net.Uri;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentSettingsBinding;
import de.lembergmax.gitmax.domain.model.SettingsBackup;
import de.lembergmax.gitmax.storage.BackupFormatException;
import de.lembergmax.gitmax.storage.SettingsBackupCodec;
import de.lembergmax.gitmax.storage.SettingsBackupFile;
import de.lembergmax.gitmax.ui.backup.Backups;
import de.lembergmax.gitmax.ui.backup.ImportDialog;
import de.lembergmax.gitmax.ui.common.Languages;
import de.lembergmax.gitmax.ui.common.RelativeTime;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Objects;
import java.util.OptionalLong;

/**
 * Der Abschnitt „Sicherung“ der Einstellungen: Export und Import über die Dateiauswahl des Systems und der Schalter für die
 * automatische Sicherung.
 */
final class BackupSettingsSection {

    private static final String MIME_TYPE = "application/json";

    private final Fragment host;
    private final Runnable imported;
    private final ActivityResultLauncher<String> exportTarget;
    private final ActivityResultLauncher<String[]> importSource;
    @Nullable
    private FragmentSettingsBinding binding;

    /**
     * Muss in {@code onCreate} entstehen, weil die Dateiauswahl dort angemeldet wird.
     *
     * @param imported läuft, nachdem eine Datei eingespielt ist
     */
    BackupSettingsSection(
            @NonNull final Fragment host,
            @NonNull final Runnable imported
    ) {
        this.host = Objects.requireNonNull(host, "host");
        this.imported = Objects.requireNonNull(imported, "imported");
        this.exportTarget = host.registerForActivityResult(
                new ActivityResultContracts.CreateDocument(MIME_TYPE), this::exportTo);
        this.importSource = host.registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), this::importFrom);
    }

    void bind(
            @NonNull final FragmentSettingsBinding views
    ) {
        binding = Objects.requireNonNull(views, "views");
        views.rowBackupExport.icon.setImageResource(R.drawable.ic_cloud_upload);
        views.rowBackupExport.title.setText(R.string.settings_backup_export);
        views.rowBackupExport.summary.setText(R.string.settings_backup_export_summary);
        views.rowBackupExport.getRoot().setOnClickListener(row ->
                exportTarget.launch("gitmax-settings-" + LocalDate.now() + ".json"));

        views.rowBackupImport.icon.setImageResource(R.drawable.ic_download);
        views.rowBackupImport.title.setText(R.string.settings_backup_import);
        views.rowBackupImport.summary.setText(R.string.settings_backup_import_summary);
        // Jeder Typ: Manche Dateimanager kennen für eine .json keinen; ob es eine Sicherung ist, zeigt der Inhalt.
        views.rowBackupImport.getRoot().setOnClickListener(row -> importSource.launch(new String[]{"*/*"}));

        views.switchAutoBackup.setOnCheckedChangeListener((button, checked) -> turnAutoBackup(checked));
    }

    /** Stellt Schalter und Hinweis auf den gespeicherten Stand. */
    void render() {
        if (binding == null) {
            return;
        }
        final ServiceLocator services = ServiceLocator.from(host.requireContext());
        binding.switchAutoBackup.setChecked(services.settings().autoBackup());
        renderHint(OptionalLong.empty());
        services.io().execute(() -> {
            final OptionalLong saved = services.autoBackup().lastSavedMillis();
            final View root = host.getView();
            if (root != null) {
                root.post(() -> renderHint(saved));
            }
        });
    }

    void unbind() {
        binding = null;
    }

    private void renderHint(
            @NonNull final OptionalLong savedMillis
    ) {
        if (binding == null) {
            return;
        }
        final Context context = host.requireContext();
        String hint = context.getString(R.string.settings_backup_auto_hint, SettingsBackupFile.LOCATION);
        if (savedMillis.isPresent()) {
            hint += "\n" + context.getString(R.string.settings_backup_auto_saved,
                    RelativeTime.format(context, savedMillis.getAsLong(), System.currentTimeMillis()));
        }
        binding.hintAutoBackup.setText(hint);
    }

    private void turnAutoBackup(
            final boolean enabled
    ) {
        final ServiceLocator services = ServiceLocator.from(host.requireContext());
        if (services.settings().autoBackup() == enabled) {
            return;
        }
        services.settings().setAutoBackup(enabled);
        if (enabled) {
            Backups.saveInBackground(host.requireContext(), this::render);
        }
    }

    private void exportTo(
            @Nullable final Uri target
    ) {
        if (target == null) {
            return;
        }
        final Context app = host.requireContext().getApplicationContext();
        final ServiceLocator services = ServiceLocator.from(app);
        final String language = Languages.current().tag();
        services.io().execute(() -> {
            // Ohne Kennung einer Installation: Eine exportierte Datei gehört niemandem.
            final String text = SettingsBackupCodec.encode(new SettingsBackup(
                    "", System.currentTimeMillis(), services.settingsTransfer().collect(language)));
            try (OutputStream output = app.getContentResolver().openOutputStream(target, "wt")) {
                if (output == null) {
                    throw new IOException("No output for " + target);
                }
                output.write(text.getBytes(StandardCharsets.UTF_8));
                tell(app, R.string.backup_export_done);
            } catch (final IOException | SecurityException unwritable) {
                tell(app, R.string.backup_export_failed);
            }
        });
    }

    private void importFrom(
            @Nullable final Uri source
    ) {
        if (source == null) {
            return;
        }
        final Context app = host.requireContext().getApplicationContext();
        ServiceLocator.from(app).io().execute(() -> {
            try (InputStream input = app.getContentResolver().openInputStream(source)) {
                if (input == null) {
                    throw new IOException("No input for " + source);
                }
                final SettingsBackup backup = SettingsBackupCodec.decode(SettingsBackupFile.readText(input));
                onMain(() -> ImportDialog.show(host, backup.content(), imported));
            } catch (final BackupFormatException unusable) {
                tell(app, unusable.reason() == BackupFormatException.Reason.NEWER_VERSION
                        ? R.string.backup_import_newer
                        : R.string.backup_import_unreadable);
            } catch (final IOException | SecurityException unreadable) {
                tell(app, R.string.backup_import_unreadable);
            }
        });
    }

    private void tell(
            final Context app,
            @StringRes final int message
    ) {
        onMain(() -> Toast.makeText(app, message, Toast.LENGTH_LONG).show());
    }

    private void onMain(
            final Runnable action
    ) {
        if (host.getActivity() != null) {
            host.getActivity().runOnUiThread(action);
        }
    }
}
