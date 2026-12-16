package de.lembergmax.gitmax.git.lfs;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.GitLfs;

import org.eclipse.jgit.attributes.FilterCommand;
import org.eclipse.jgit.attributes.FilterCommandRegistry;
import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.Repository;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.Objects;
import java.util.Optional;

/**
 * Die beiden Filter, die JGit auf Dateien mit {@code filter=lfs} anwendet. Beim Vormerken wird aus dem Inhalt ein Zeiger (der
 * Inhalt wandert in den {@link LfsStore}), beim Auschecken aus dem Zeiger wieder der Inhalt, sofern er schon geladen ist.
 *
 * <p>Ein eigener Ersatz für JGits LFS-Modul, weil dessen Clean-Filter einen noch nicht geladenen Zeiger ein zweites Mal
 * verpackt: Die Datei gälte als geändert, und ein Commit ersetzte den echten Zeiger.</p>
 */
public final class LfsFilters {

    private static final String SECTION = "filter";
    private static final String DRIVER = "lfs";
    private static final String CLEAN = Constants.BUILTIN_FILTER_PREFIX + "lfs/clean";
    private static final String SMUDGE = Constants.BUILTIN_FILTER_PREFIX + "lfs/smudge";

    private LfsFilters() {
    }

    /** Macht die Filter in diesem Prozess bekannt. */
    public static void register() {
        FilterCommandRegistry.register(CLEAN, Clean::new);
        FilterCommandRegistry.register(SMUDGE, Smudge::new);
    }

    /** Trägt die Filter in eine Konfiguration ein; {@code useJGitBuiltin} sticht auch ein {@code git-lfs} im Repo aus. */
    public static void configure(
            @NonNull final Config config
    ) {
        config.setBoolean(SECTION, DRIVER, "useJGitBuiltin", true);
        config.setBoolean(SECTION, DRIVER, "required", true);
        config.setString(SECTION, DRIVER, "clean", CLEAN);
        config.setString(SECTION, DRIVER, "smudge", SMUDGE);
    }

    /** Der Anfang eines Stroms, lang genug, um zu erkennen, ob der ganze Strom ein Zeiger ist. */
    private static Optional<GitLfs.Pointer> pointerIn(
            final byte[] head
    ) {
        return head.length > GitLfs.MAX_POINTER_BYTES
                ? Optional.empty()
                : GitLfs.parsePointer(new String(head, StandardCharsets.UTF_8));
    }

    private static final class Clean extends FilterCommand {

        private final LfsStore store;

        private Clean(
                final Repository repository,
                final InputStream in,
                final OutputStream out
        ) {
            super(in, out);
            this.store = new LfsStore(repository);
        }

        @Override
        public int run() throws IOException {
            try (InputStream source = in; OutputStream target = out) {
                final byte[] head = source.readNBytes(GitLfs.MAX_POINTER_BYTES + 1);
                // Eine leere Datei ist bei Git LFS ihr eigener Zeiger.
                if (head.length == 0) {
                    return -1;
                }
                if (pointerIn(head).isPresent()) {
                    target.write(head);
                } else {
                    target.write(keep(head, source).encode().getBytes(StandardCharsets.UTF_8));
                }
                return -1;
            }
        }

        private GitLfs.Pointer keep(
                final byte[] head,
                final InputStream rest
        ) throws IOException {
            final File temporary = store.temporary();
            try {
                final MessageDigest digest = Sha256.digest();
                final long size;
                try (OutputStream content = new DigestOutputStream(new FileOutputStream(temporary), digest)) {
                    content.write(head);
                    size = head.length + rest.transferTo(content);
                }
                final GitLfs.Pointer pointer = new GitLfs.Pointer(Sha256.hex(digest), size);
                store.adopt(temporary, pointer.oid());
                return pointer;
            } finally {
                Files.deleteIfExists(temporary.toPath());
            }
        }
    }

    private static final class Smudge extends FilterCommand {

        private final LfsStore store;

        private Smudge(
                final Repository repository,
                final InputStream in,
                final OutputStream out
        ) {
            super(in, out);
            this.store = new LfsStore(Objects.requireNonNull(repository, "repository"));
        }

        @Override
        public int run() throws IOException {
            try (InputStream source = in; OutputStream target = out) {
                final byte[] head = source.readNBytes(GitLfs.MAX_POINTER_BYTES + 1);
                final Optional<GitLfs.Pointer> pointer = pointerIn(head).filter(store::has);
                if (pointer.isPresent()) {
                    Files.copy(store.object(pointer.get().oid()).toPath(), target);
                } else {
                    target.write(head);
                    source.transferTo(target);
                }
                return -1;
            }
        }
    }
}
