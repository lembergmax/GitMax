package de.lembergmax.gitmax.download;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;

/**
 * {@link DownloadSink} in einen Ordner: unfertige Dateien heißen {@code .pending-…}, Namensgleichheit bekommt wie im MediaStore
 * einen Zähler. Lässt sich für Fehlerfälle stören.
 */
public final class FolderSink implements DownloadSink {

    /** Wo das Speichern scheitern soll. */
    public enum Failure {
        NONE,
        CREATE,
        WRITE,
        PUBLISH
    }

    private final File directory;
    private volatile Failure failure = Failure.NONE;
    private volatile int interruptedDiscarded;

    public FolderSink(
            final File directory
    ) {
        this.directory = directory;
    }

    public void fail(
            final Failure where
    ) {
        failure = where;
    }

    public int interruptedDiscarded() {
        return interruptedDiscarded;
    }

    @Override
    public void discardInterrupted() {
        interruptedDiscarded += 1;
    }

    @Override
    public Pending create(
            final String fileName
    ) throws IOException {
        if (failure == Failure.CREATE) {
            throw new IOException("create failed");
        }
        final File pending = new File(directory, ".pending-" + fileName);
        return new Pending() {
            @Override
            public OutputStream open() throws IOException {
                final OutputStream file = Files.newOutputStream(pending.toPath());
                return new OutputStream() {
                    @Override
                    public void write(
                            final int value
                    ) throws IOException {
                        write(new byte[]{(byte) value}, 0, 1);
                    }

                    @Override
                    public void write(
                            final byte[] buffer,
                            final int offset,
                            final int length
                    ) throws IOException {
                        if (failure == Failure.WRITE) {
                            throw new IOException("disk full");
                        }
                        file.write(buffer, offset, length);
                    }

                    @Override
                    public void close() throws IOException {
                        file.close();
                    }
                };
            }

            @Override
            public String publish() throws IOException {
                if (failure == Failure.PUBLISH) {
                    throw new IOException("publish failed");
                }
                File target = new File(directory, fileName);
                for (int number = 1; target.exists(); number += 1) {
                    final int dot = fileName.lastIndexOf('.');
                    final String stem = dot < 0 ? fileName : fileName.substring(0, dot);
                    target = new File(directory, stem + " (" + number + ")" + (dot < 0 ? "" : fileName.substring(dot)));
                }
                Files.move(pending.toPath(), target.toPath());
                return target.getName();
            }

            @Override
            public void discard() {
                pending.delete();
            }
        };
    }
}
