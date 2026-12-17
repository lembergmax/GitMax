package de.lembergmax.gitmax.ui.backup;

import android.content.Context;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.SettingsSnapshot;
import de.lembergmax.gitmax.storage.StoragePermission;

import java.io.File;
import java.util.Objects;

/** Wie eine Sicherung dem Nutzer beschrieben wird, bevor er sie einspielt. */
public final class BackupText {

    private BackupText() {
    }

    /** Pfad so, wie ihn ein Dateimanager zeigt: ohne den Anfang des Telefonspeichers. */
    @NonNull
    public static String displayPath(
            @NonNull final String path
    ) {
        Objects.requireNonNull(path, "path");
        final String root = StoragePermission.primaryStorageRoot().getPath() + File.separator;
        return path.startsWith(root) ? path.substring(root.length()) : path;
    }

    /** Konten mit ihrem Server und die Arbeitsordner: Daran erkennt der Nutzer, ob es seine Sicherung ist. */
    @NonNull
    static String preview(
            @NonNull final Context context,
            @NonNull final SettingsSnapshot snapshot
    ) {
        final StringBuilder text = new StringBuilder();
        if (!snapshot.accounts().isEmpty()) {
            text.append(context.getString(R.string.backup_preview_accounts));
            for (final Account account : snapshot.accounts()) {
                final String line = account.login() + " · " + account.endpoint().host();
                text.append("\n• ").append(account.endpoint().isInsecure()
                        ? context.getString(R.string.backup_preview_insecure, line)
                        : line);
            }
            text.append("\n\n");
        }
        if (!snapshot.workspaceRoots().isEmpty()) {
            text.append(context.getString(R.string.backup_preview_folders));
            for (final String root : snapshot.workspaceRoots()) {
                text.append("\n• ").append(displayPath(root));
            }
            text.append("\n\n");
        }
        return text.append(context.getString(R.string.backup_preview_more)).toString();
    }
}
