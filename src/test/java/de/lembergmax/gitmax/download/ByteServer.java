package de.lembergmax.gitmax.download;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * HTTP-Server für die Tests des Ladens: beliebige Bytes, beliebige Kopfzeilen, auch eine größere Längenangabe als der Rumpf. Jede
 * Verbindung wird nach einer Antwort geschlossen.
 */
final class ByteServer implements AutoCloseable {

    /** Eine Antwort; {@code announced} ist die Längenangabe, -1 für keine. */
    record Reply(
            int status,
            byte[] body,
            Map<String, String> headers,
            long announced
    ) {

        static Reply file(
                final byte[] body
        ) {
            return new Reply(200, body, Map.of("Content-Type", "application/octet-stream"), body.length);
        }

        static Reply redirect(
                final String location
        ) {
            return new Reply(302, new byte[0], Map.of("Location", location), 0L);
        }

        static Reply status(
                final int status,
                final Map<String, String> headers
        ) {
            return new Reply(status, new byte[0], headers, 0L);
        }
    }

    private final ServerSocket socket;
    private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
        final Thread thread = new Thread(runnable, "byte-server");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<String, Reply> replies = new ConcurrentHashMap<>();
    private final List<Map<String, String>> requests = new ArrayList<>();
    private final List<String> paths = new ArrayList<>();

    ByteServer() throws IOException {
        socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        executor.execute(this::accept);
    }

    String url() {
        return "http://127.0.0.1:" + socket.getLocalPort();
    }

    ByteServer on(
            final String path,
            final Reply reply
    ) {
        replies.put(path, reply);
        return this;
    }

    /** Die Kopfzeilen der Anfragen, Namen klein geschrieben. */
    synchronized List<Map<String, String>> requests() {
        return new ArrayList<>(requests);
    }

    synchronized List<String> paths() {
        return new ArrayList<>(paths);
    }

    @Override
    public void close() throws IOException {
        socket.close();
        executor.shutdownNow();
    }

    private void accept() {
        while (!socket.isClosed()) {
            try {
                final Socket connection = socket.accept();
                executor.execute(() -> serve(connection));
            } catch (final IOException closed) {
                return;
            }
        }
    }

    private void serve(
            final Socket connection
    ) {
        try (connection) {
            final BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.ISO_8859_1));
            final String requestLine = reader.readLine();
            if (requestLine == null) {
                return;
            }
            final String path = requestLine.split(" ")[1];
            final Map<String, String> headers = new HashMap<>();
            for (String line = reader.readLine(); line != null && !line.isEmpty(); line = reader.readLine()) {
                final int colon = line.indexOf(':');
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
            synchronized (this) {
                requests.add(headers);
                paths.add(path);
            }
            write(connection.getOutputStream(), replies.getOrDefault(path, Reply.status(404, Map.of())));
        } catch (final IOException gone) {
            // Der Client hat abgebrochen; für den Test ohne Bedeutung.
        }
    }

    private static void write(
            final OutputStream out,
            final Reply reply
    ) throws IOException {
        final StringBuilder head = new StringBuilder("HTTP/1.1 ").append(reply.status()).append(" Status\r\n");
        reply.headers().forEach((name, value) -> head.append(name).append(": ").append(value).append("\r\n"));
        if (reply.announced() >= 0) {
            head.append("Content-Length: ").append(reply.announced()).append("\r\n");
        }
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.write(reply.body());
        out.flush();
    }
}
