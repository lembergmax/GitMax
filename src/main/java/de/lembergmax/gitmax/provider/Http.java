package de.lembergmax.gitmax.provider;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

/**
 * Sehr schmaler HTTP-Helfer auf Basis von {@link HttpURLConnection}, bewusst ohne Fremdbibliothek
 * (wie in den Schwesterprojekten). Alle Methoden blockieren und gehören auf einen Hintergrund-Thread.
 *
 * <p>Geloggt werden nur Methode, Host, Pfad und Status, nie Query, Header oder Rumpf, damit weder
 * Token noch Inhalte im Logcat landen.</p>
 */
final class Http {

    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final String LOG_TAG = "GitMaxHttp";
    private static final String USER_AGENT = "GitMax";
    private static final int MAX_REDIRECTS = 3;
    private static final int MAX_ERROR_BYTES = 16 * 1024;

    private Http() {
    }

    /**
     * Antwort einer Anfrage, auch bei Fehlerstatus.
     *
     * @param status  HTTP-Status
     * @param body    Antwortrumpf (bei Fehlern der Fehlerrumpf), nie {@code null}
     * @param headers Antwort-Header, Namen ohne Beachtung der Groß-/Kleinschreibung
     */
    record Response(
            int status,
            @NonNull String body,
            @NonNull Map<String, List<String>> headers
    ) {

        boolean isSuccess() {
            return status >= 200 && status < 300;
        }

        /** Erster Wert eines Headers, ohne Beachtung der Groß-/Kleinschreibung des Namens. */
        @NonNull
        Optional<String> header(
                @NonNull final String name
        ) {
            final List<String> values = headers.get(name);
            return values == null || values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
        }
    }

    @NonNull
    static Response get(
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            final int readTimeoutMs
    ) throws IOException {
        return send("GET", url, headers, null, readTimeoutMs);
    }

    /** Schickt {@code jsonBody} als {@code application/json}. */
    @NonNull
    static Response postJson(
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            @NonNull final String jsonBody,
            final int readTimeoutMs
    ) throws IOException {
        return send("POST", url, headers, jsonBody, readTimeoutMs);
    }

    /** Wie {@link #postJson}, als {@code PUT}. */
    @NonNull
    static Response putJson(
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            @NonNull final String jsonBody,
            final int readTimeoutMs
    ) throws IOException {
        return send("PUT", url, headers, jsonBody, readTimeoutMs);
    }

    @NonNull
    static Response delete(
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            final int readTimeoutMs
    ) throws IOException {
        return send("DELETE", url, headers, null, readTimeoutMs);
    }

    /**
     * Schickt die Anfrage. Weiterleitungen verfolgt GitMax selbst und nur für {@code GET} innerhalb desselben Hosts: Die
     * Anmeldung steht im Header, und ob eine Plattform sie bei einem Hostwechsel selbst entfernt, ist ihre Sache. Alles
     * andere kommt als 3xx-Antwort zurück und gilt dem Aufrufer als unerwartet.
     */
    @NonNull
    private static Response send(
            @NonNull final String method,
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            @Nullable final String jsonBody,
            final int readTimeoutMs
    ) throws IOException {
        String current = url;
        for (int hop = 0; ; hop += 1) {
            final Response response = sendOnce(method, current, headers, jsonBody, readTimeoutMs);
            final String next = hop < MAX_REDIRECTS ? sameHostRedirect(method, current, response) : null;
            if (next == null) {
                return response;
            }
            current = next;
        }
    }

    /** Das Ziel einer Weiterleitung, wenn sie ein {@code GET} betrifft und auf demselben Host (und Schema) bleibt. */
    @Nullable
    static String sameHostRedirect(
            @NonNull final String method,
            @NonNull final String url,
            @NonNull final Response response
    ) throws IOException {
        final int status = response.status();
        final boolean redirect = status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
        if (!"GET".equals(method) || !redirect) {
            return null;
        }
        final Optional<String> location = response.header("Location");
        if (location.isEmpty()) {
            return null;
        }
        final URL from = new URL(url);
        final URL to;
        try {
            to = new URL(from, location.get());
        } catch (final IOException malformed) {
            return null;
        }
        final boolean same = from.getProtocol().equals(to.getProtocol())
                && from.getHost().equalsIgnoreCase(to.getHost())
                && from.getPort() == to.getPort();
        return same ? to.toString() : null;
    }

    @NonNull
    private static Response sendOnce(
            @NonNull final String method,
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            @Nullable final String jsonBody,
            final int readTimeoutMs
    ) throws IOException {
        final HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(readTimeoutMs);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            for (final Map.Entry<String, String> header : headers.entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }
            if (jsonBody != null) {
                final byte[] payload = jsonBody.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(payload.length);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(payload);
                }
            }

            final int status = connection.getResponseCode();
            final InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            final String body = readAll(stream);
            if (status >= 400) {
                Log.w(LOG_TAG, method + " " + hostAndPath(url) + " -> HTTP " + status);
            }
            return new Response(status, body, copyHeaders(connection.getHeaderFields()));
        } finally {
            connection.disconnect();
        }
    }

    /**
     * Das Ende einer möglicherweise sehr großen Antwort.
     *
     * @param status   Status der letzten Antwort
     * @param bytes    bei Erfolg die letzten Bytes, sonst der Anfang des Fehlerrumpfs
     * @param cut      vor {@code bytes} fehlt etwas
     * @param tooLarge die Antwort ist größer als erlaubt, {@code bytes} ist dann leer
     * @param foreign  die Antwort kam nach einer Weiterleitung von einem anderen Ursprung
     * @param headers  Header der letzten Antwort
     */
    record Tail(
            int status,
            @NonNull byte[] bytes,
            boolean cut,
            boolean tooLarge,
            boolean foreign,
            @NonNull Map<String, List<String>> headers
    ) {

        boolean isSuccess() {
            return status >= 200 && status < 300;
        }
    }

    /**
     * Ein {@code GET}, der nur das Ende der Antwort behält. Anders als {@link #get} folgt er auch Weiterleitungen zu anderen
     * Hosts, denn Protokolle liegen oft in einem Dateispeicher. Die mitgegebenen Header (mit der Anmeldung) gehen dabei nur an
     * den Ursprung von {@code url}: Sobald eine Weiterleitung ihn verlässt, fallen sie für alle weiteren Schritte weg.
     *
     * @param maxBytes      so viel vom Ende bleibt höchstens
     * @param maxTotalBytes größere Antworten werden nicht zu Ende geladen
     * @param cancelled     bricht das Laden ab
     */
    @NonNull
    static Tail getTail(
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            final int maxBytes,
            final long maxTotalBytes,
            @NonNull final BooleanSupplier cancelled,
            final int readTimeoutMs
    ) throws IOException {
        final URL first = new URL(url);
        URL current = first;
        Map<String, String> sent = headers;
        boolean foreign = false;
        for (int hop = 0; ; hop += 1) {
            final HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            try {
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(readTimeoutMs);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", USER_AGENT);
                for (final Map.Entry<String, String> header : sent.entrySet()) {
                    connection.setRequestProperty(header.getKey(), header.getValue());
                }
                final int status = connection.getResponseCode();
                final URL next = hop < MAX_REDIRECTS
                        ? redirectTarget(first, current, status, connection.getHeaderField("Location")) : null;
                if (next != null) {
                    if (!sameOrigin(current, next)) {
                        sent = Map.of();
                        foreign = true;
                    }
                    current = next;
                    continue;
                }
                final Map<String, List<String>> received = copyHeaders(connection.getHeaderFields());
                if (status < 200 || status >= 300) {
                    Log.w(LOG_TAG, "GET " + hostAndPath(current.toString()) + " -> HTTP " + status);
                    final byte[] error = status >= 400 ? readStart(connection.getErrorStream()) : new byte[0];
                    return new Tail(status, error, false, false, foreign, received);
                }
                return readEnd(connection.getInputStream(), status, maxBytes, maxTotalBytes, cancelled, foreign, received);
            } catch (final IOException failure) {
                if (!foreign) {
                    throw failure;
                }
                // Die Adresse des Speichers trägt eine Signatur; sie darf in keiner Meldung und keinem Protokoll stehen.
                throw new IOException("Download from " + current.getHost() + " failed (" + failure.getClass().getSimpleName() + ")");
            } finally {
                connection.disconnect();
            }
        }
    }

    /** Das Ziel einer Weiterleitung; nach {@code http} nur, wenn schon die erste Anfrage unverschlüsselt war. */
    @Nullable
    private static URL redirectTarget(
            @NonNull final URL first,
            @NonNull final URL current,
            final int status,
            @Nullable final String location
    ) {
        final boolean redirect = status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
        if (!redirect || location == null) {
            return null;
        }
        final URL next;
        try {
            next = new URL(current, location);
        } catch (final IOException malformed) {
            return null;
        }
        final boolean allowed = "https".equals(next.getProtocol())
                || "http".equals(next.getProtocol()) && "http".equals(first.getProtocol());
        return allowed ? next : null;
    }

    private static boolean sameOrigin(
            @NonNull final URL one,
            @NonNull final URL other
    ) {
        return one.getProtocol().equals(other.getProtocol())
                && one.getHost().equalsIgnoreCase(other.getHost())
                && one.getPort() == other.getPort();
    }

    @NonNull
    private static Tail readEnd(
            @NonNull final InputStream source,
            final int status,
            final int maxBytes,
            final long maxTotalBytes,
            @NonNull final BooleanSupplier cancelled,
            final boolean foreign,
            @NonNull final Map<String, List<String>> headers
    ) throws IOException {
        // Ein Ringpuffer: Es zählt nur, was zuletzt kam, und das Protokoll kann größer als der Speicher sein.
        final byte[] ring = new byte[maxBytes];
        final byte[] chunk = new byte[8192];
        long total = 0L;
        int position = 0;
        try (InputStream stream = source) {
            int read;
            while ((read = stream.read(chunk)) != -1) {
                if (cancelled.getAsBoolean()) {
                    throw new InterruptedIOException("Download cancelled");
                }
                total += read;
                if (total > maxTotalBytes) {
                    return new Tail(status, new byte[0], true, true, foreign, headers);
                }
                int offset = 0;
                while (offset < read) {
                    final int count = Math.min(read - offset, maxBytes - position);
                    System.arraycopy(chunk, offset, ring, position, count);
                    position = (position + count) % maxBytes;
                    offset += count;
                }
            }
        }
        if (total <= maxBytes) {
            return new Tail(status, Arrays.copyOf(ring, (int) total), false, false, foreign, headers);
        }
        final byte[] tail = new byte[maxBytes];
        System.arraycopy(ring, position, tail, 0, maxBytes - position);
        System.arraycopy(ring, 0, tail, maxBytes - position, position);
        return new Tail(status, tail, true, false, foreign, headers);
    }

    /** Höchstens der Anfang eines Fehlerrumpfs: Mehr braucht keine Meldung. */
    @NonNull
    private static byte[] readStart(
            @Nullable final InputStream source
    ) throws IOException {
        if (source == null) {
            return new byte[0];
        }
        final byte[] start = new byte[MAX_ERROR_BYTES];
        int filled = 0;
        try (InputStream stream = source) {
            int read;
            while (filled < start.length && (read = stream.read(start, filled, start.length - filled)) != -1) {
                filled += read;
            }
        }
        return Arrays.copyOf(start, filled);
    }

    @NonNull
    private static Map<String, List<String>> copyHeaders(
            @Nullable final Map<String, List<String>> source
    ) {
        final Map<String, List<String>> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (source != null) {
            for (final Map.Entry<String, List<String>> entry : source.entrySet()) {
                // Die Statuszeile steht unter dem Schlüssel null.
                if (entry.getKey() != null) {
                    copy.put(entry.getKey(), Collections.unmodifiableList(entry.getValue()));
                }
            }
        }
        return Collections.unmodifiableMap(copy);
    }

    @NonNull
    private static String hostAndPath(
            @NonNull final String url
    ) {
        try {
            final URL parsed = new URL(url);
            return parsed.getHost() + parsed.getPath();
        } catch (final IOException malformed) {
            return "?";
        }
    }

    @NonNull
    private static String readAll(
            @Nullable final InputStream stream
    ) throws IOException {
        if (stream == null) {
            return "";
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            final char[] chunk = new char[4096];
            final StringBuilder text = new StringBuilder();
            int read;
            while ((read = reader.read(chunk)) != -1) {
                text.append(chunk, 0, read);
            }
            return text.toString();
        }
    }
}
