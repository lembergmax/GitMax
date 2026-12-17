package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Ein Commit mit den Dateien, die er ändert.
 *
 * @param info      der Commit
 * @param files     geänderte Dateien
 * @param signature ob und womit der Commit signiert ist (ungeprüft)
 */
public record CommitDetail(
        @NonNull CommitInfo info,
        @NonNull List<FileChange> files,
        @NonNull SignatureKind signature
) {

    public CommitDetail {
        Objects.requireNonNull(info, "info");
        Objects.requireNonNull(signature, "signature");
        files = List.copyOf(Objects.requireNonNull(files, "files"));
    }
}
