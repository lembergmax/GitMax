package de.lembergmax.gitmax.update;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

/**
 * Lädt eine APK in eine Datei. GitHub leitet dafür auf einen anderen Host um: Jeder Schritt wird geprüft, und eine Anmeldung
 * geht nie mit.
 */
public final class ApkDownload {

    /** Nur HTTPS zu GitHub und seinen Download-Hosts. */
    public static final Predicate<URL> GITHUB_ONLY = url -> {
        final String host = url.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(url.getProtocol()) && (host.equals("github.com") || host.endsWith(".githubusercontent.com"));
    };

    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 60_000;
    private static final int MAX_REDIRECTS = 5;
    private static final int BUFFER = 64 * 1024;
    private static final int PERCENT = 100;

    private final Predicate<URL> allowed;

    public ApkDownload(
            @NonNull final Predicate<URL> allowed
    ) {
        this.allowed = Objects.requireNonNull(allowed, "allowed");
    }

    /**
     * @param size   erwartete Größe; mehr wird gar nicht erst gelesen
     * @param sha256 erwartete Prüfsumme in Hexziffern, leer wenn keine bekannt ist
     */
    void fetch(
            @NonNull final String address,
            @NonNull final File target,
            final long size,
            @NonNull final String sha256,
            @NonNull final IntConsumer percent,
            @NonNull final BooleanSupplier cancelled
    ) throws UpdateException {
        final File part = new File(target.getPath() + ".part");
        try {
            final HttpURLConnection connection = open(address);
            try (InputStream in = connection.getInputStream(); OutputStream out = Files.newOutputStream(part.toPath())) {
                final MessageDigest digest = MessageDigest.getInstance("SHA-256");
                copy(in, out, digest, size, percent, cancelled);
                if (!sha256.isEmpty() && !sha256.equalsIgnoreCase(HexFormat.of().formatHex(digest.digest()))) {
                    throw new UpdateException(UpdateException.Kind.DAMAGED, "Checksum mismatch", null);
                }
            } finally {
                connection.disconnect();
            }
            Files.move(part.toPath(), target.toPath());
        } catch (final IOException failure) {
            throw new UpdateException(UpdateException.Kind.NETWORK, "Download failed", failure);
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is missing", impossible);
        } finally {
            // Nach dem Umbenennen gibt es die Teil-Datei nicht mehr; sonst bleibt nichts Halbes liegen.
            part.delete();
        }
    }

    private static void copy(
            final InputStream in,
            final OutputStream out,
            final MessageDigest digest,
            final long size,
            final IntConsumer percent,
            final BooleanSupplier cancelled
    ) throws IOException, UpdateException {
        final byte[] buffer = new byte[BUFFER];
        long done = 0L;
        int reported = -1;
        for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
            if (cancelled.getAsBoolean()) {
                throw new UpdateException(UpdateException.Kind.CANCELLED, "Cancelled", null);
            }
            done += read;
            if (done > size) {
                throw new UpdateException(UpdateException.Kind.DAMAGED, "Download is larger than announced", null);
            }
            out.write(buffer, 0, read);
            digest.update(buffer, 0, read);
            final int now = (int) (done * PERCENT / Math.max(1L, size));
            if (now != reported) {
                reported = now;
                percent.accept(now);
            }
        }
        if (done != size) {
            throw new UpdateException(UpdateException.Kind.DAMAGED, "Download ended early", null);
        }
    }

    private HttpURLConnection open(
            final String address
    ) throws IOException, UpdateException {
        URL url = new URL(address);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop += 1) {
            if (!allowed.test(url)) {
                throw new UpdateException(UpdateException.Kind.UNSUITABLE, "Download from " + url.getHost() + " is not allowed", null);
            }
            final HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "GitMax");
            final int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_OK) {
                return connection;
            }
            final String location = connection.getHeaderField("Location");
            connection.disconnect();
            if (status < 300 || status >= 400 || location == null) {
                throw new IOException("Download answered HTTP " + status);
            }
            url = new URL(url, location);
        }
        throw new IOException("Too many redirects");
    }
}
