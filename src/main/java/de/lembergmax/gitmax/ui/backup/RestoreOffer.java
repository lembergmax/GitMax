package de.lembergmax.gitmax.ui.backup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.SettingsBackup;
import de.lembergmax.gitmax.repository.AutoBackup;
import de.lembergmax.gitmax.storage.SettingsBackupFile;
import de.lembergmax.gitmax.ui.common.Languages;
import de.lembergmax.gitmax.ui.common.RelativeTime;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;

/**
 * Bietet nach einer Neuinstallation an, die gesicherten Einstellungen wiederherzustellen. Wer den Dialog nur wegwischt, wird
 * beim nächsten Start der App wieder gefragt.
 */
public final class RestoreOffer {

    private final Fragment host;
    private final Runnable restored;
    @Nullable
    private AlertDialog dialog;

    /**
     * @param restored läuft, nachdem die Sicherung eingespielt ist
     */
    public RestoreOffer(
            @NonNull final Fragment host,
            @NonNull final Runnable restored
    ) {
        this.host = Objects.requireNonNull(host, "host");
        this.restored = Objects.requireNonNull(restored, "restored");
    }

    /** Fragt, falls eine noch nicht entschiedene Sicherung da ist. */
    public void check() {
        final ServiceLocator services = ServiceLocator.from(host.requireContext());
        services.io().execute(() -> {
            final Optional<SettingsBackup> found = services.autoBackup().offer();
            found.ifPresent(backup -> {
                if (host.getActivity() != null) {
                    host.getActivity().runOnUiThread(() -> show(services, backup));
                }
            });
        });
    }

    /** Schließt den Dialog mit der Ansicht; das zählt nicht als Antwort. */
    public void dismiss() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }

    private void show(
            final ServiceLocator services,
            final SettingsBackup backup
    ) {
        // Nicht über den Sperrbildschirm legen und nicht zweimal.
        if (!host.isResumed() || services.appLock().isLocked() || (dialog != null && dialog.isShowing())) {
            return;
        }
        final String when = RelativeTime.format(host.requireContext(), backup.savedAtMillis(), System.currentTimeMillis());
        final AutoBackup autoBackup = services.autoBackup();
        dialog = new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(R.string.backup_restore_title)
                .setMessage(host.getString(R.string.backup_restore_intro, SettingsBackupFile.LOCATION, when)
                        + "\n\n" + BackupText.preview(host.requireContext(), backup.content()))
                .setPositiveButton(R.string.backup_restore_confirm, (ignored, which) ->
                        Backups.restore(host.requireActivity(), backup.content(), restored))
                .setNegativeButton(R.string.backup_restore_decline, (ignored, which) -> decline(services))
                .setOnCancelListener(ignored -> autoBackup.postpone())
                .show();
    }

    private static void decline(
            final ServiceLocator services
    ) {
        final String language = Languages.current().tag();
        services.io().execute(() -> {
            try {
                services.autoBackup().takeOver(language);
            } catch (final IOException unwritable) {
                // Die alte Sicherung bleibt dann stehen, und die Frage kommt beim nächsten Start noch einmal.
            }
        });
    }
}
