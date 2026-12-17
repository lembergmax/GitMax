package de.lembergmax.gitmax.download;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.DownloadName;
import de.lembergmax.gitmax.domain.model.DownloadPlan;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Lädt die Datei eines Releases, Stück für Stück, ohne sie im Speicher zu halten.
 *
 * <p>Weiterleitungen verfolgt GitMax selbst: Die Anmeldung geht nur an den Server des Kontos (Schema, Host und Port) und wird nach
 * dem ersten Schritt davon weg nie wieder angehängt, auch wenn eine spätere Weiterleitung zurückführt. Unverschlüsselt (HTTP) wird
 * nur der Server eines Kontos angesprochen, das so verknüpft ist.</p>
 */
public final class AssetDownload {

    /**
     * Eine fertig gespeicherte Datei.
     *
     * @param fileName Name, unter dem sie steht
     * @param sha256   berechnete Prüfsumme
     * @param verified ob sie mit der Prüfsumme des Anbieters verglichen wurde
     * @param bytes    Größe
     */
    public record Result(
            @NonNull String fileName,
            @NonNull String sha256,
            boolean verified,
            long bytes
    ) {
    }

    /** Fortschritt; {@code total} ist -1, wenn die Größe unbekannt ist. */
    public interface Progress {

        void update(
                long done,
                long total
        );
    }

    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 60_000;
    private static final int MAX_REDIRECTS = 5;
    private static final int BUFFER = 64 * 1024;
    private static final String SIGN_IN_PATH = "/users/sign_in";

    private final Predicate<URL> cleartextAllowed;

    public AssetDownload() {
        this(url -> false);
    }

    /** Für Tests: Sie sprechen mit Servern auf dem eigenen Rechner, die nur HTTP können. */
    AssetDownload(
            @NonNull final Predicate<URL> cleartextAllowed
    ) {
        this.cleartextAllowed = Objects.requireNonNull(cleartextAllowed, "cleartextAllowed");
    }

    /**
     * Lädt nach {@code sink}. Die Datei erscheint nur vollständig und geprüft; sonst bleibt nichts liegen. Blockiert.
     */
    @NonNull
    public Result fetch(
            @NonNull final DownloadPlan plan,
            @NonNull final DownloadSink sink,
            @NonNull final Progress progress,
            @NonNull final Cancellation cancellation
    ) throws DownloadException {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(progress, "progress");
        Objects.requireNonNull(cancellation, "cancellation");
        final String fileName = DownloadName.clean(plan.fileName());
        final HttpURLConnection connection = open(plan, cancellation);
        try {
            requireFile(connection, fileName);
            return save(connection, plan, fileName, sink, progress, cancellation);
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection open(
            final DownloadPlan plan,
            final Cancellation cancellation
    ) throws DownloadException {
        final URL account = plan.credentialOrigin().isEmpty() ? null : address(plan.credentialOrigin());
        URL url = address(plan.url());
        boolean trusted = account != null;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop += 1) {
            requireSecure(url, account);
            trusted = trusted && sameOrigin(url, account);
            throwIfCancelled(cancellation);
            final HttpURLConnection connection;
            final int status;
            try {
                connection = (HttpURLConnection) url.openConnection();
                configure(connection, plan.headers(), trusted ? plan.credentials() : Map.of());
                cancellation.attach(connection);
                status = connection.getResponseCode();
            } catch (final IOException failure) {
                throw network(cancellation, "Could not reach " + url.getHost(), failure);
            }
            if (status == HttpURLConnection.HTTP_OK) {
                return connection;
            }
            final String location = connection.getHeaderField("Location");
            final String remaining = connection.getHeaderField("X-RateLimit-Remaining");
            connection.disconnect();
            if (status < 300 || status >= 400 || location == null) {
                throw refused(status, remaining, url.getHost());
            }
            try {
                url = new URL(url, location);
            } catch (final MalformedURLException malformed) {
                throw new DownloadException(DownloadException.Kind.SERVER, "Unreadable redirect from " + url.getHost());
            }
            if (url.getPath().endsWith(SIGN_IN_PATH)) {
                throw new DownloadException(DownloadException.Kind.ACCESS, url.getHost() + " asks to sign in");
            }
        }
        throw new DownloadException(DownloadException.Kind.SERVER, "Too many redirects");
    }

    private void configure(
            final HttpURLConnection connection,
            final Map<String, String> headers,
            final Map<String, String> credentials
    ) {
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent", "GitMax");
        // Sonst entpackte Android eine als gzip ausgelieferte Datei still, und Größe und Prüfsumme passten nicht mehr.
        connection.setRequestProperty("Accept-Encoding", "identity");
        headers.forEach(connection::setRequestProperty);
        credentials.forEach(connection::setRequestProperty);
    }

    private static URL address(
            final String text
    ) throws DownloadException {
        try {
            return new URL(text);
        } catch (final MalformedURLException malformed) {
            throw new DownloadException(DownloadException.Kind.INSECURE, "Unusable download address");
        }
    }

    private void requireSecure(
            final URL url,
            final URL account
    ) throws DownloadException {
        final boolean secure = "https".equalsIgnoreCase(url.getProtocol())
                || "http".equalsIgnoreCase(url.getProtocol())
                && (account != null && sameOrigin(url, account) || cleartextAllowed.test(url));
        if (!secure) {
            throw new DownloadException(DownloadException.Kind.INSECURE,
                    "Refusing " + url.getProtocol() + " to " + url.getHost());
        }
    }

    private static boolean sameOrigin(
            final URL first,
            final URL second
    ) {
        return first.getProtocol().equalsIgnoreCase(second.getProtocol())
                && first.getHost().equalsIgnoreCase(second.getHost())
                && port(first) == port(second);
    }

    private static int port(
            final URL url
    ) {
        return url.getPort() < 0 ? url.getDefaultPort() : url.getPort();
    }

    private static DownloadException refused(
            final int status,
            final String remaining,
            final String host
    ) {
        final String message = host + " answered HTTP " + status;
        if (status == 429 || status == 403 && "0".equals(remaining)) {
            return new DownloadException(DownloadException.Kind.RATE_LIMITED, message);
        }
        if (status == 401 || status == 403) {
            return new DownloadException(DownloadException.Kind.ACCESS, message);
        }
        if (status == 404 || status == 410) {
            return new DownloadException(DownloadException.Kind.NOT_FOUND, message);
        }
        return new DownloadException(DownloadException.Kind.SERVER, message);
    }

    /** Ein Server, der eine Anmeldung will, antwortet oft mit seiner Anmeldeseite und Status 200. */
    private static void requireFile(
            final HttpURLConnection connection,
            final String fileName
    ) throws DownloadException {
        final String type = connection.getContentType();
        final String name = fileName.toLowerCase(Locale.ROOT);
        if (type != null && type.toLowerCase(Locale.ROOT).startsWith("text/html")
                && !name.endsWith(".html") && !name.endsWith(".htm")) {
            throw new DownloadException(DownloadException.Kind.NOT_A_FILE, "The server sent a web page");
        }
    }

    private static Result save(
            final HttpURLConnection connection,
            final DownloadPlan plan,
            final String fileName,
            final DownloadSink sink,
            final Progress progress,
            final Cancellation cancellation
    ) throws DownloadException {
        final long announced = connection.getContentLengthLong();
        final long total = plan.size() >= 0 ? plan.size() : announced;
        final MessageDigest digest = sha256();
        final DownloadSink.Pending pending = create(sink, fileName);
        boolean published = false;
        try {
            final long done = copy(connection, pending, digest, plan.size(), total, progress, cancellation);
            // Zuerst: Eine beim Abbrechen geschlossene Verbindung sieht sonst wie ein zu kurzer Download aus.
            throwIfCancelled(cancellation);
            if (plan.size() >= 0 && done != plan.size() || announced >= 0 && done != announced) {
                throw new DownloadException(DownloadException.Kind.DAMAGED, "Download ended early after " + done + " bytes");
            }
            final String sum = HexFormat.of().formatHex(digest.digest());
            final boolean known = !plan.sha256().isEmpty();
            if (known && !plan.sha256().equalsIgnoreCase(sum)) {
                throw new DownloadException(DownloadException.Kind.CHECKSUM, "Checksum mismatch");
            }
            final String savedName = publish(pending);
            published = true;
            return new Result(savedName, sum, known, done);
        } finally {
            if (!published) {
                pending.discard();
            }
        }
    }

    private static long copy(
            final HttpURLConnection connection,
            final DownloadSink.Pending pending,
            final MessageDigest digest,
            final long expected,
            final long total,
            final Progress progress,
            final Cancellation cancellation
    ) throws DownloadException {
        // Den Eingabestrom schließt das Trennen der Verbindung.
        final InputStream in;
        try {
            in = connection.getInputStream();
        } catch (final IOException failure) {
            throw network(cancellation, "Connection lost", failure);
        }
        final byte[] buffer = new byte[BUFFER];
        long done = 0L;
        try (OutputStream out = pending.open()) {
            for (int read = read(in, buffer, cancellation); read >= 0; read = read(in, buffer, cancellation)) {
                throwIfCancelled(cancellation);
                done += read;
                if (expected >= 0 && done > expected) {
                    throw new DownloadException(DownloadException.Kind.DAMAGED, "Download is larger than announced");
                }
                out.write(buffer, 0, read);
                digest.update(buffer, 0, read);
                progress.update(done, total);
            }
        } catch (final IOException failure) {
            // Lesefehler sind oben schon übersetzt: Was hier ankommt, kommt vom Speichern.
            throw new DownloadException(DownloadException.Kind.STORAGE, "Could not write the file", failure);
        }
        return done;
    }

    private static int read(
            final InputStream in,
            final byte[] buffer,
            final Cancellation cancellation
    ) throws DownloadException {
        try {
            return in.read(buffer);
        } catch (final IOException failure) {
            throw network(cancellation, "Connection lost", failure);
        }
    }

    private static DownloadSink.Pending create(
            final DownloadSink sink,
            final String fileName
    ) throws DownloadException {
        try {
            return sink.create(fileName);
        } catch (final IOException failure) {
            throw new DownloadException(DownloadException.Kind.STORAGE, "Could not create the file", failure);
        }
    }

    private static String publish(
            final DownloadSink.Pending pending
    ) throws DownloadException {
        try {
            return pending.publish();
        } catch (final IOException failure) {
            throw new DownloadException(DownloadException.Kind.STORAGE, "Could not finish the file", failure);
        }
    }

    /** Ein Lesefehler nach einem Abbruch ist der Abbruch. Die Ursache bleibt weg: Ihre Meldung kann die Adresse tragen. */
    private static DownloadException network(
            final Cancellation cancellation,
            final String message,
            final IOException cause
    ) {
        return cancellation.isCancelled()
                ? new DownloadException(DownloadException.Kind.CANCELLED, "Cancelled")
                : new DownloadException(DownloadException.Kind.NETWORK,
                        message + " (" + cause.getClass().getSimpleName() + ")");
    }

    private static void throwIfCancelled(
            final Cancellation cancellation
    ) throws DownloadException {
        if (cancellation.isCancelled()) {
            throw new DownloadException(DownloadException.Kind.CANCELLED, "Cancelled");
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is missing", impossible);
        }
    }
}
