package de.lembergmax.gitmax.git;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Winziger Git-LFS-Server: Batch-Schnittstelle, Objektspeicher mit Bereichsanfragen und Bestätigung nach dem Hochladen. Nur auf
 * {@link ServerSocket} gebaut, wie {@code FakeServer}. Jede Anfrage wird mitgeschrieben.
 */
public final class LfsTestServer implements AutoCloseable {

    /** Eine eingegangene Anfrage. */
    public record Request(
            String method,
            String path,
            Map<String, String> headers,
            byte[] body
    ) {

        public String header(
                final String name
        ) {
            for (final Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(name)) {
                    return entry.getValue();
                }
            }
            return null;
        }
    }

    public static final String USER = "max";
    public static final String TOKEN = "test-token-max";

    private final ServerSocket socket;
    private final Map<String, byte[]> objects = Collections.synchronizedMap(new HashMap<>());
    private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());
    /** Unter welchem Namen die Objektadressen genannt werden: {@code localhost} wirkt wie ein fremder Host. */
    public volatile String objectHost = "127.0.0.1";
    public volatile String objectScheme = "http";
    public volatile boolean honorRange = true;
    public volatile boolean corrupt;
    public volatile boolean garbled;
    /** Antwortet auf jedes Holen mit diesem Status, {@code 0} für normal. */
    public volatile int objectStatus;
    /** Leitet das Holen einmal auf diesen Host um, {@code null} für keine Weiterleitung. */
    public volatile String redirectHost;

    public LfsTestServer() throws IOException {
        socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        final Thread accept = new Thread(this::acceptLoop, "lfs-test-server");
        accept.setDaemon(true);
        accept.start();
    }

    public String repoUrl() {
        return "http://127.0.0.1:" + socket.getLocalPort() + "/max/alpha.git";
    }

    public String lfsUrl() {
        return repoUrl() + "/info/lfs";
    }

    public String put(
            final byte[] content
    ) {
        final String oid = sha256(content);
        objects.put(oid, content);
        return oid;
    }

    public boolean has(
            final String oid
    ) {
        return objects.containsKey(oid);
    }

    public List<Request> requests() {
        synchronized (requests) {
            return new ArrayList<>(requests);
        }
    }

    public List<Request> requests(
            final String method,
            final String pathPart
    ) {
        return requests().stream()
                .filter(request -> request.method().equals(method) && request.path().contains(pathPart))
                .toList();
    }

    public static String sha256(
            final byte[] content
    ) {
        try {
            final StringBuilder hex = new StringBuilder();
            for (final byte value : MessageDigest.getInstance("SHA-256").digest(content)) {
                hex.append(String.format(Locale.ROOT, "%02x", value));
            }
            return hex.toString();
        } catch (final java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (final IOException alreadyClosed) {
            // beim Aufräumen eines Tests nicht relevant
        }
    }

    private void acceptLoop() {
        while (!socket.isClosed()) {
            try {
                final Socket connection = socket.accept();
                final Thread worker = new Thread(() -> serve(connection), "lfs-test-connection");
                worker.setDaemon(true);
                worker.start();
            } catch (final IOException closed) {
                return;
            }
        }
    }

    private void serve(
            final Socket connection
    ) {
        try (connection) {
            final InputStream in = connection.getInputStream();
            final String requestLine = readLine(in);
            if (requestLine == null) {
                return;
            }
            final String[] parts = requestLine.split(" ");
            final Map<String, String> headers = new HashMap<>();
            String line;
            int length = 0;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                final int colon = line.indexOf(':');
                if (colon > 0) {
                    final String name = line.substring(0, colon).trim();
                    final String value = line.substring(colon + 1).trim();
                    headers.put(name, value);
                    if (name.equalsIgnoreCase("Content-Length")) {
                        length = Integer.parseInt(value);
                    }
                }
            }
            final Request request = new Request(parts[0], parts[1], headers, in.readNBytes(length));
            requests.add(request);
            respond(connection.getOutputStream(), request);
        } catch (final IOException | JSONException failure) {
            // Der Client hat die Verbindung vorzeitig geschlossen; für den Test ohne Bedeutung.
        }
    }

    private void respond(
            final OutputStream out,
            final Request request
    ) throws IOException, JSONException {
        final String path = request.path();
        if (path.endsWith("/info/lfs/objects/batch")) {
            final String expected = "Basic " + Base64.getEncoder()
                    .encodeToString((USER + ":" + TOKEN).getBytes(StandardCharsets.UTF_8));
            if (!expected.equals(request.header("Authorization"))) {
                write(out, 401, Map.of(), new byte[0]);
                return;
            }
            write(out, 200, Map.of("Content-Type", "application/vnd.git-lfs+json"),
                    garbled ? "<html>Anmelden</html>".getBytes(StandardCharsets.UTF_8) : batch(request));
            return;
        }
        if (path.endsWith("/verify")) {
            write(out, 200, Map.of(), new byte[0]);
            return;
        }
        final int marker = path.indexOf("/storage/");
        if (marker < 0) {
            write(out, 404, Map.of(), new byte[0]);
            return;
        }
        final String oid = path.substring(marker + "/storage/".length());
        if ("PUT".equals(request.method())) {
            objects.put(oid, request.body());
            write(out, 200, Map.of(), new byte[0]);
            return;
        }
        if (objectStatus != 0) {
            write(out, objectStatus, Map.of(), new byte[0]);
            return;
        }
        if (redirectHost != null && !path.contains("/moved/")) {
            write(out, 302, Map.of("Location",
                    lfsUrl().replace("127.0.0.1", redirectHost) + "/moved/storage/" + oid), new byte[0]);
            return;
        }
        final byte[] stored = objects.get(oid);
        if (stored == null) {
            write(out, 404, Map.of(), new byte[0]);
            return;
        }
        final byte[] content = stored.clone();
        if (corrupt) {
            content[content.length - 1] ^= 1;
        }
        final String range = request.header("Range");
        if (range != null && honorRange) {
            final int from = Integer.parseInt(range.substring("bytes=".length(), range.length() - 1));
            write(out, 206, Map.of("Content-Range", "bytes " + from + "-" + (content.length - 1) + "/" + content.length),
                    Arrays.copyOfRange(content, from, content.length));
            return;
        }
        write(out, 200, Map.of(), content);
    }

    private byte[] batch(
            final Request request
    ) throws JSONException {
        final JSONObject asked = new JSONObject(new String(request.body(), StandardCharsets.UTF_8));
        final boolean upload = "upload".equals(asked.getString("operation"));
        final JSONArray answers = new JSONArray();
        final JSONArray wanted = asked.getJSONArray("objects");
        for (int index = 0; index < wanted.length(); index += 1) {
            final JSONObject object = wanted.getJSONObject(index);
            final String oid = object.getString("oid");
            final JSONObject answer = new JSONObject().put("oid", oid).put("size", object.getLong("size"));
            final String href = lfsUrl().replace("127.0.0.1", objectHost).replaceFirst("^http", objectScheme)
                    + "/storage/" + oid;
            if (upload) {
                if (!objects.containsKey(oid)) {
                    answer.put("actions", new JSONObject()
                            .put("upload", new JSONObject().put("href", href))
                            .put("verify", new JSONObject().put("href", lfsUrl() + "/verify")));
                }
            } else if (objects.containsKey(oid)) {
                answer.put("actions", new JSONObject().put("download", new JSONObject().put("href", href)));
            } else {
                answer.put("error", new JSONObject().put("code", 404).put("message", "Object does not exist"));
            }
            answers.put(answer);
        }
        return new JSONObject().put("transfer", "basic").put("objects", answers).toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void write(
            final OutputStream out,
            final int status,
            final Map<String, String> headers,
            final byte[] body
    ) throws IOException {
        final StringBuilder head = new StringBuilder("HTTP/1.1 ").append(status).append(" X\r\n");
        final Map<String, String> all = new LinkedHashMap<>(headers);
        all.put("Content-Length", Integer.toString(body.length));
        all.put("Connection", "close");
        all.forEach((name, value) -> head.append(name).append(": ").append(value).append("\r\n"));
        out.write(head.append("\r\n").toString().getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    private static String readLine(
            final InputStream in
    ) throws IOException {
        final ByteArrayOutputStream line = new ByteArrayOutputStream();
        int value;
        while ((value = in.read()) >= 0) {
            if (value == '\n') {
                final String text = line.toString("ISO-8859-1");
                return text.endsWith("\r") ? text.substring(0, text.length() - 1) : text;
            }
            line.write(value);
        }
        return line.size() == 0 ? null : line.toString("ISO-8859-1");
    }
}
