package de.lembergmax.gitmax.git.lfs;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.GitLfs;

import org.eclipse.jgit.lib.Repository;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

/**
 * Ablage der LFS-Inhalte im Git-Ordner, an derselben Stelle wie bei Git LFS am PC ({@code .git/lfs/objects}). Eine Datei dort
 * ist vollständig und geprüft; Angefangenes liegt daneben.
 */
final class LfsStore {

    private final File root;

    LfsStore(
            @NonNull final Repository repository
    ) {
        this.root = new File(Objects.requireNonNull(repository, "repository").getDirectory(), "lfs");
    }

    /** Ort des Inhalts zu einer Kennung, ob es ihn gibt oder nicht. */
    @NonNull
    File object(
            @NonNull final String oid
    ) {
        return new File(root, "objects/" + oid.substring(0, 2) + "/" + oid.substring(2, 4) + "/" + oid);
    }

    boolean has(
            @NonNull final GitLfs.Pointer pointer
    ) {
        final File file = object(pointer.oid());
        return file.isFile() && file.length() == pointer.size();
    }

    /** Die angefangene Datei eines Downloads; sie bleibt liegen, damit er fortgesetzt werden kann. */
    @NonNull
    File partial(
            @NonNull final String oid
    ) throws IOException {
        return new File(directory("incomplete"), oid + ".part");
    }

    @NonNull
    File temporary() throws IOException {
        return File.createTempFile("object", ".tmp", directory("tmp"));
    }

    /** Übernimmt eine geprüfte Datei als Inhalt zu {@code oid}; die Datei ist danach weg. */
    void adopt(
            @NonNull final File content,
            @NonNull final String oid
    ) throws IOException {
        final File target = object(oid);
        if (target.isFile() && target.length() == content.length()) {
            Files.delete(content.toPath());
            return;
        }
        Files.createDirectories(Objects.requireNonNull(target.getParentFile()).toPath());
        Files.move(content.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private File directory(
            final String name
    ) throws IOException {
        final File directory = new File(root, name);
        Files.createDirectories(directory.toPath());
        return directory;
    }
}
