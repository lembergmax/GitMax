package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import org.eclipse.jgit.errors.TooLargeObjectInPackException;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.PackParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.Deflater;

/**
 * Prüft die Anpassung von JGit im Build ({@code patchedPackParser}): Ein Dateiinhalt über 2 GiB wird nicht mehr allein wegen
 * seiner Größe abgewiesen. Ohne die Anpassung scheiterte jeder Klon eines Repos mit einer 4-GiB-Datei mit
 * {@link TooLargeObjectInPackException}, bevor ein Byte davon geladen war.
 */
public final class JgitObjectSizeLimitTest {

    private static final long THREE_GIBIBYTES = 3L * 1024 * 1024 * 1024;
    private static final int OBJ_BLOB = 3;
    private static final int PACK_VERSION = 2;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void aBlobLargerThanTwoGibibytesIsNotRejectedForItsSize() throws Exception {
        try (Repository repo = new FileRepositoryBuilder().setGitDir(folder.newFolder("repo.git")).setBare().build()) {
            repo.create(true);
            try (ObjectInserter inserter = repo.newObjectInserter()) {
                final PackParser parser = inserter.newPackParser(new ByteArrayInputStream(packAnnouncingAHugeBlob()));

                // Das Paket kündigt 3 GiB an, enthält aber nur ein paar Bytes: Es muss scheitern, nur nicht an der Größe.
                final IOException failure = assertThrows(IOException.class, () -> parser.parse(NullProgressMonitor.INSTANCE));

                assertFalse(failure.toString(), causedByTooLarge(failure));
            }
        }
    }

    /** Kopf eines Pakets mit einem Objekt: ein Blob, der laut Kopf 3 GiB groß ist, gefolgt von wenigen Bytes Inhalt. */
    private static byte[] packAnnouncingAHugeBlob() throws IOException {
        final ByteArrayOutputStream pack = new ByteArrayOutputStream();
        pack.write("PACK".getBytes(StandardCharsets.US_ASCII));
        writeInt(pack, PACK_VERSION);
        writeInt(pack, 1);
        long size = THREE_GIBIBYTES;
        int header = (OBJ_BLOB << 4) | (int) (size & 0x0F);
        size >>>= 4;
        while (size != 0) {
            pack.write(header | 0x80);
            header = (int) (size & 0x7F);
            size >>>= 7;
        }
        pack.write(header);
        pack.write(deflate("nur ein Anfang".getBytes(StandardCharsets.UTF_8)));
        return pack.toByteArray();
    }

    private static void writeInt(
            final ByteArrayOutputStream out,
            final int value
    ) {
        out.write(value >>> 24);
        out.write(value >>> 16);
        out.write(value >>> 8);
        out.write(value);
    }

    private static byte[] deflate(
            final byte[] content
    ) {
        final Deflater deflater = new Deflater();
        deflater.setInput(content);
        deflater.finish();
        final byte[] buffer = new byte[256];
        final int length = deflater.deflate(buffer);
        deflater.end();
        final byte[] result = new byte[length];
        System.arraycopy(buffer, 0, result, 0, length);
        return result;
    }

    private static boolean causedByTooLarge(
            final Throwable failure
    ) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof TooLargeObjectInPackException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
