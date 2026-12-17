package de.lembergmax.gitmax.ui.backup;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.domain.model.SettingsSnapshot;

import java.util.Objects;

/** Zeigt, was eine gewählte Datei mitbringt, und spielt sie erst nach einer Bestätigung ein. */
public final class ImportDialog {

    private ImportDialog() {
    }

    public static void show(
            @NonNull final Fragment host,
            @NonNull final SettingsSnapshot snapshot,
            @NonNull final Runnable imported
    ) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(imported, "imported");
        if (!host.isAdded()) {
            return;
        }
        new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(R.string.backup_import_title)
                .setMessage(BackupText.preview(host.requireContext(), snapshot))
                .setPositiveButton(R.string.backup_import_confirm, (dialog, which) ->
                        Backups.restore(host.requireActivity(), snapshot, imported))
                .setNegativeButton(R.string.activity_cancel, null)
                .show();
    }
}
