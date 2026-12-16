package de.lembergmax.gitmax.git.lfs;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.GitLfs;
import de.lembergmax.gitmax.domain.model.GitFailureKind;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Die Batch-Schnittstelle von Git LFS und die Übertragung der Inhalte über HTTP(S).
 *
 * <p>Zugangsdaten: Die Anmeldung des Kontos geht nur an den Host des Servers, in dessen Schema. Kopfzeilen, die der Server für
 * eine Adresse nennt, gehen nur an deren Host. Weiterleitungen folgt der Client selbst und lässt dabei alles Geheime weg,
 * sobald der Host wechselt.</p>
 */
final class LfsClient {

    /** Eine vom Server genannte Übertragung. */
    record Action(
            @NonNull String href,
            @NonNull Map<String, String> headers
    ) {
    }

    /**
     * Antwort zu einem Inhalt.
     *
     * @param pointer  der angefragte Inhalt
     * @param download wie er zu holen ist, {@code null} beim Hochladen oder Fehler
     * @param upload   wie er zu schicken ist, {@code null} wenn der Server ihn schon hat
     * @param verify   Bestätigung nach dem Hochladen, meist {@code null}
     * @param error    Meldung des Servers, {@code null} ohne Fehler
     */
    record Reply(
            @NonNull GitLfs.Pointer pointer,
            @Nullable Action download,
            @Nullable Action upload,
            @Nullable Action verify,
            @Nullable String error
    ) {
    }

    private static final String LFS_JSON = "application/vnd.git-lfs+json";
    private static final String AUTHORIZATION = "Authorization";
    private static final int CONNECT_TIMEOUT_MS = 30_000;
    private static final int READ_TIMEOUT_MS = 120_000;
    /** Nach einem großen Upload prüft der Server erst, bevor er antwortet. */
    private static final int UPLOAD_READ_TIMEOUT_MS = 600_000;
    private static final int MAX_REDIRECTS = 5;
    private static final int BUFFER = 64 * 1024;
    private static final int MAX_REPLY_BYTES = 4 * 1024 * 1024;

    private final LfsEndpoint endpoint;

    LfsClient(
            @NonNull final LfsEndpoint endpoint
    ) {
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
    }

    @NonNull
    List<Reply> batch(
            @NonNull final String operation,
            @NonNull final List<GitLfs.Pointer> pointers
    ) throws GitFailureException {
        try {
            final JSONArray objects = new JSONArray();
            final Map<String, GitLfs.Pointer> asked = new LinkedHashMap<>();
            for (final GitLfs.Pointer pointer : pointers) {
                objects.put(new JSONObject().put("oid", pointer.oid()).put("size", pointer.size()));
                asked.put(pointer.oid(), pointer);
            }
            final byte[] body = new JSONObject()
                    .put("operation", operation)
                    .put("transfers", new JSONArray().put("basic"))
                    .put("objects", objects)
                    .toString()
                    .getBytes(StandardCharsets.UTF_8);
            return replies(new JSONObject(post(batchTarget(), body)), asked);
        } catch (final JSONException unreadable) {
            throw new GitFailureException(GitFailureKind.UNKNOWN, "The LFS server sent an unreadable answer", unreadable);
        }
    }

    /**
     * Holt einen Inhalt nach {@code partial}. Liegt dort schon ein Anfang, wird er fortgesetzt, sofern der Server das anbietet.
     * Nach der Rückkehr ist die Datei vollständig und geprüft.
     */
    void download(
            @NonNull final Action action,
            @NonNull final File partial,
            @NonNull final GitLfs.Pointer pointer,
            @NonNull final LfsTransfer transfer
    ) throws GitFailureException, IOException {
        long have = partial.isFile() ? partial.length() : 0;
        if (have >= pointer.size()) {
            // Ein voller Anfang, der nie übernommen wurde, ist verdächtig: von vorn.
            delete(partial);
            have = 0;
        }
        final HttpURLConnection connection = get(action, have);
        try {
            final int status = status(connection);
            if (status == HttpURLConnection.HTTP_PARTIAL && have > 0) {
                if (!continuesAt(connection.getHeaderField("Content-Range"), have)) {
                    delete(partial);
                    throw new GitFailureException(GitFailureKind.NETWORK, "The server answered with another range", null);
                }
            } else if (status == HttpURLConnection.HTTP_OK) {
                have = 0;
            } else {
                if (status == 416) {
                    delete(partial);
                    throw new GitFailureException(GitFailureKind.NETWORK, "The server cannot continue the download", null);
                }
                throw failureFor(status, GitFailureKind.LFS_MISSING);
            }
            final MessageDigest digest = Sha256.digest();
            if (have > 0) {
                digestExisting(digest, partial);
            }
            final long received = receive(connection, partial, have, digest, pointer.size(), transfer);
            if (received < pointer.size()) {
                throw new GitFailureException(GitFailureKind.NETWORK, "The download ended early", null);
            }
            if (received > pointer.size() || !Sha256.hex(digest).equals(pointer.oid())) {
                delete(partial);
                throw new GitFailureException(GitFailureKind.LFS_MISSING,
                        "The downloaded content of " + pointer.oid() + " does not match its checksum", null);
            }
        } finally {
            connection.disconnect();
        }
    }

    void upload(
            @NonNull final Action action,
            @NonNull final File content,
            @NonNull final LfsTransfer transfer
    ) throws GitFailureException, IOException {
        final Target target = target(action);
        final HttpURLConnection connection = open(target.url(), "PUT", target.headers());
        connection.setReadTimeout(UPLOAD_READ_TIMEOUT_MS);
        if (connection.getRequestProperty("Content-Type") == null) {
            connection.setRequestProperty("Content-Type", "application/octet-stream");
        }
        connection.setDoOutput(true);
        connection.setFixedLengthStreamingMode(content.length());
        try (InputStream source = new FileInputStream(content)) {
            try (OutputStream sink = connection.getOutputStream()) {
                final byte[] buffer = new byte[BUFFER];
                long sent = 0;
                int count;
                while ((count = source.read(buffer)) >= 0) {
                    sink.write(buffer, 0, count);
                    sent += count;
                    transfer.at(sent);
                }
            } catch (final IOException broken) {
                throw network("The upload broke off", broken);
            }
            final int status = status(connection);
            if (status / 100 != 2) {
                throw failureFor(status, GitFailureKind.REJECTED);
            }
        } finally {
            connection.disconnect();
        }
    }

    void verify(
            @NonNull final Action action,
            @NonNull final GitLfs.Pointer pointer
    ) throws GitFailureException {
        try {
            final byte[] body = new JSONObject().put("oid", pointer.oid()).put("size", pointer.size())
                    .toString().getBytes(StandardCharsets.UTF_8);
            post(target(action), body);
        } catch (final JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Adressen und Kopfzeilen                                                                    */
    /* ------------------------------------------------------------------------------------------ */

    private record Target(
            URL url,
            Map<String, String> headers
    ) {
    }

    private Target batchTarget() throws GitFailureException {
        final Map<String, String> headers = new LinkedHashMap<>();
        if (endpoint.authorization() != null) {
            headers.put(AUTHORIZATION, endpoint.authorization());
        }
        return new Target(url(endpoint.url() + "/objects/batch"), headers);
    }

    /**
     * Welche Adresse und welche Kopfzeilen für eine Aktion gelten. Nennt der Server für den eigenen Host das andere Schema
     * (üblich hinter einem TLS-Proxy), gilt das des Endpunkts; ein fremder Host darf nicht unverschlüsselt sein, wenn der
     * Endpunkt verschlüsselt ist.
     */
    private Target target(
            final Action action
    ) throws GitFailureException {
        URI href = uri(action.href());
        final boolean sameHost = endpoint.host().equalsIgnoreCase(href.getHost());
        final boolean encrypted = "https".equalsIgnoreCase(href.getScheme());
        if (sameHost && encrypted != endpoint.isEncrypted()) {
            href = withScheme(href, endpoint.isEncrypted());
        } else if (!sameHost && !encrypted && endpoint.isEncrypted()) {
            throw new GitFailureException(GitFailureKind.INSECURE_TRANSPORT,
                    "The LFS server named an unencrypted address on " + href.getHost(), null);
        }
        final Map<String, String> headers = new LinkedHashMap<>(action.headers());
        if (sameHost && endpoint.authorization() != null
                && headers.keySet().stream().noneMatch(AUTHORIZATION::equalsIgnoreCase)) {
            headers.put(AUTHORIZATION, endpoint.authorization());
        }
        return new Target(url(href.toString()), headers);
    }

    private static URI uri(
            final String address
    ) throws GitFailureException {
        try {
            final URI parsed = new URI(address);
            final String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.ROOT);
            if (parsed.getHost() == null || !(scheme.equals("https") || scheme.equals("http"))) {
                throw new GitFailureException(GitFailureKind.UNKNOWN, "The LFS server named no web address", null);
            }
            return parsed;
        } catch (final URISyntaxException unreadable) {
            throw new GitFailureException(GitFailureKind.UNKNOWN, "The LFS server named an unreadable address", null);
        }
    }

    private static URI withScheme(
            final URI href,
            final boolean encrypted
    ) throws GitFailureException {
        final String scheme = encrypted ? "https" : "http";
        final int oldDefault = encrypted ? 80 : 443;
        final String port = href.getPort() < 0 || href.getPort() == oldDefault ? "" : ":" + href.getPort();
        final String query = href.getRawQuery() == null ? "" : "?" + href.getRawQuery();
        return uri(scheme + "://" + href.getHost() + port + href.getRawPath() + query);
    }

    private static URL url(
            final String address
    ) throws GitFailureException {
        try {
            return new URL(address);
        } catch (final MalformedURLException unreadable) {
            throw new GitFailureException(GitFailureKind.UNKNOWN, "The LFS server address is unreadable", null);
        }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* HTTP                                                                                       */
    /* ------------------------------------------------------------------------------------------ */

    private static HttpURLConnection open(
            final URL url,
            final String method,
            final Map<String, String> headers
    ) throws GitFailureException {
        try {
            final HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod(method);
            for (final Map.Entry<String, String> header : headers.entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }
            return connection;
        } catch (final IOException failure) {
            throw network("The LFS server is not reachable", failure);
        }
    }

    /** Ein {@code GET}, das Weiterleitungen selbst folgt. */
    private HttpURLConnection get(
            final Action action,
            final long from
    ) throws GitFailureException {
        Target target = target(action);
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect += 1) {
            final HttpURLConnection connection = open(target.url(), "GET", target.headers());
            // Ohne das packt Android die Antwort, und ein Bereich bezöge sich auf die gepackten Bytes.
            connection.setRequestProperty("Accept-Encoding", "identity");
            if (from > 0) {
                connection.setRequestProperty("Range", "bytes=" + from + "-");
            }
            final int status = status(connection);
            if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) {
                return connection;
            }
            final String location = connection.getHeaderField("Location");
            connection.disconnect();
            target = redirected(target, location);
        }
        throw new GitFailureException(GitFailureKind.NETWORK, "Too many redirects", null);
    }

    private static Target redirected(
            final Target from,
            final String location
    ) throws GitFailureException {
        if (location == null) {
            throw new GitFailureException(GitFailureKind.NETWORK, "A redirect without a target", null);
        }
        final URI base = uri(from.url().toString());
        final URI next;
        try {
            next = uri(new URL(from.url(), location).toString());
        } catch (final MalformedURLException unreadable) {
            throw new GitFailureException(GitFailureKind.NETWORK, "A redirect to an unreadable address", null);
        }
        if ("https".equalsIgnoreCase(base.getScheme()) && !"https".equalsIgnoreCase(next.getScheme())) {
            throw new GitFailureException(GitFailureKind.INSECURE_TRANSPORT, "A redirect to an unencrypted address", null);
        }
        final boolean sameOrigin = base.getScheme().equalsIgnoreCase(next.getScheme())
                && base.getRawAuthority().equalsIgnoreCase(next.getRawAuthority());
        return new Target(url(next.toString()), sameOrigin ? from.headers() : Map.of());
    }

    private String post(
            final Target target,
            final byte[] body
    ) throws GitFailureException {
        final Map<String, String> headers = new LinkedHashMap<>(target.headers());
        headers.putIfAbsent("Accept", LFS_JSON);
        headers.putIfAbsent("Content-Type", LFS_JSON);
        final HttpURLConnection connection = open(target.url(), "POST", headers);
        try {
            connection.setDoOutput(true);
            try (OutputStream sink = connection.getOutputStream()) {
                sink.write(body);
            }
            final int status = status(connection);
            if (status / 100 != 2) {
                throw failureFor(status, GitFailureKind.NOT_FOUND);
            }
            try (InputStream source = connection.getInputStream()) {
                return new String(source.readNBytes(MAX_REPLY_BYTES), StandardCharsets.UTF_8);
            }
        } catch (final IOException failure) {
            throw network("The connection to the LFS server broke off", failure);
        } finally {
            connection.disconnect();
        }
    }

    private static int status(
            final HttpURLConnection connection
    ) throws GitFailureException {
        try {
            return connection.getResponseCode();
        } catch (final IOException failure) {
            throw network("The LFS server did not answer", failure);
        }
    }

    /** Schreibt die Antwort an die Datei an und liefert, wie viele Bytes sie danach hat. */
    private static long receive(
            final HttpURLConnection connection,
            final File partial,
            final long have,
            final MessageDigest digest,
            final long expected,
            final LfsTransfer transfer
    ) throws GitFailureException, IOException {
        long position = have;
        try (InputStream source = stream(connection); OutputStream sink = new FileOutputStream(partial, have > 0)) {
            final byte[] buffer = new byte[BUFFER];
            while (position <= expected) {
                final int count;
                try {
                    count = source.read(buffer);
                } catch (final IOException broken) {
                    throw network("The download broke off", broken);
                }
                if (count < 0) {
                    break;
                }
                sink.write(buffer, 0, count);
                digest.update(buffer, 0, count);
                position += count;
                transfer.at(position);
            }
        }
        return position;
    }

    private static InputStream stream(
            final HttpURLConnection connection
    ) throws GitFailureException {
        try {
            return connection.getInputStream();
        } catch (final IOException failure) {
            throw network("The LFS server did not send the content", failure);
        }
    }

    private static void digestExisting(
            final MessageDigest digest,
            final File file
    ) throws IOException {
        try (InputStream source = new FileInputStream(file)) {
            final byte[] buffer = new byte[BUFFER];
            int count;
            while ((count = source.read(buffer)) >= 0) {
                digest.update(buffer, 0, count);
            }
        }
    }

    private static boolean continuesAt(
            final String contentRange,
            final long from
    ) {
        return contentRange != null && contentRange.startsWith("bytes " + from + "-");
    }

    private static List<Reply> replies(
            final JSONObject answer,
            final Map<String, GitLfs.Pointer> asked
    ) throws JSONException, GitFailureException {
        final JSONArray objects = answer.getJSONArray("objects");
        final List<Reply> replies = new ArrayList<>();
        for (int index = 0; index < objects.length(); index += 1) {
            final JSONObject object = objects.getJSONObject(index);
            final GitLfs.Pointer pointer = asked.remove(object.getString("oid"));
            if (pointer == null) {
                continue;
            }
            final JSONObject error = object.optJSONObject("error");
            final JSONObject actions = object.optJSONObject("actions");
            replies.add(new Reply(pointer, action(actions, "download"), action(actions, "upload"), action(actions, "verify"),
                    error == null ? null : error.optInt("code") + " " + error.optString("message")));
        }
        if (!asked.isEmpty()) {
            throw new GitFailureException(GitFailureKind.LFS_MISSING,
                    "The LFS server did not answer for " + asked.keySet().iterator().next(), null);
        }
        return replies;
    }

    private static Action action(
            final JSONObject actions,
            final String name
    ) throws JSONException {
        final JSONObject action = actions == null ? null : actions.optJSONObject(name);
        if (action == null) {
            return null;
        }
        final Map<String, String> headers = new LinkedHashMap<>();
        final JSONObject named = action.optJSONObject("header");
        if (named != null) {
            for (final Iterator<String> keys = named.keys(); keys.hasNext(); ) {
                final String key = keys.next();
                headers.put(key, named.getString(key));
            }
        }
        return new Action(action.getString("href"), headers);
    }

    private static GitFailureException failureFor(
            final int status,
            final GitFailureKind whenMissing
    ) {
        final String message = "The LFS server answered " + status;
        if (status == HttpURLConnection.HTTP_UNAUTHORIZED || status == HttpURLConnection.HTTP_FORBIDDEN) {
            return new GitFailureException(GitFailureKind.AUTH, message, null);
        }
        if (status == HttpURLConnection.HTTP_NOT_FOUND || status == HttpURLConnection.HTTP_GONE) {
            return new GitFailureException(whenMissing, message, null);
        }
        if (status == 413 || status == 422 || status == 507) {
            return new GitFailureException(GitFailureKind.REJECTED, message, null);
        }
        return new GitFailureException(GitFailureKind.NETWORK, message, null);
    }

    private static GitFailureException network(
            final String message,
            final IOException cause
    ) {
        return new GitFailureException(GitFailureKind.NETWORK, message + " [" + cause.getClass().getSimpleName() + "]", cause);
    }

    private static void delete(
            final File file
    ) throws IOException {
        Files.deleteIfExists(file.toPath());
    }
}
