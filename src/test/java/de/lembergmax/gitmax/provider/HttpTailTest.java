package de.lembergmax.gitmax.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Prüft das Laden vom Ende großer Antworten und dass die Anmeldung dabei nie zu einem anderen Ursprung geht. */
public final class HttpTailTest {

    private static final Map<String, String> AUTH = Map.of("Authorization", "Bearer geheim", "PRIVATE-TOKEN", "geheim");

    @Test
    public void aRedirectToAnotherOriginIsFollowedWithoutAnyOfTheHeaders() throws Exception {
        try (FakeServer api = new FakeServer(); FakeServer storage = new FakeServer()) {
            api.on("/log", FakeServer.Reply.status(302, "", Map.of("Location", storage.url() + "/blob?sig=abc")));
            storage.on("/blob", FakeServer.Reply.ok("der Inhalt"));

            final Http.Tail tail = get(api.url() + "/log", 1024);

            assertEquals("der Inhalt", text(tail));
            assertTrue(tail.foreign());
            assertFalse(tail.cut());
            assertEquals("Bearer geheim", api.requests().get(0).header("Authorization"));
            assertEquals("/blob?sig=abc", storage.requests().get(0).pathAndQuery());
            assertNull(storage.requests().get(0).header("Authorization"));
            assertNull(storage.requests().get(0).header("PRIVATE-TOKEN"));
            assertEquals("GitMax", storage.requests().get(0).header("User-Agent"));
        }
    }

    @Test
    public void onceLeftTheHeadersDoNotComeBackEvenOnTheWayHome() throws Exception {
        try (FakeServer api = new FakeServer(); FakeServer storage = new FakeServer()) {
            api.on("/log", FakeServer.Reply.status(302, "", Map.of("Location", storage.url() + "/weiter")));
            storage.on("/weiter", FakeServer.Reply.status(307, "", Map.of("Location", api.url() + "/ziel")));
            api.on("/ziel", FakeServer.Reply.ok("zurück"));

            assertEquals("zurück", text(get(api.url() + "/log", 1024)));

            assertNull(storage.requests().get(0).header("Authorization"));
            assertNull(api.requests().get(1).header("Authorization"));
            assertNull(api.requests().get(1).header("PRIVATE-TOKEN"));
        }
    }

    @Test
    public void aRedirectOnTheSameOriginKeepsTheHeaders() throws Exception {
        try (FakeServer api = new FakeServer()) {
            api.on("/log", FakeServer.Reply.status(301, "", Map.of("Location", "/neu")));
            api.on("/neu", FakeServer.Reply.ok("hier"));

            final Http.Tail tail = get(api.url() + "/log", 1024);

            assertEquals("hier", text(tail));
            assertFalse(tail.foreign());
            assertEquals("Bearer geheim", api.requests().get(1).header("Authorization"));
        }
    }

    @Test
    public void onlyTheEndOfALargeAnswerIsKept() throws Exception {
        final StringBuilder large = new StringBuilder();
        for (int line = 0; line < 5_000; line += 1) {
            large.append(line).append(';');
        }
        final String body = large.toString();
        try (FakeServer api = new FakeServer()) {
            api.on("/log", FakeServer.Reply.ok(body));

            for (final int limit : new int[]{1, 100, 8192, 10_000, body.length() - 1}) {
                final Http.Tail tail = get(api.url() + "/log", limit);
                assertEquals(body.substring(body.length() - limit), text(tail));
                assertTrue(tail.cut());
            }
            final Http.Tail whole = get(api.url() + "/log", body.length());
            assertEquals(body, text(whole));
            assertFalse(whole.cut());
        }
    }

    @Test
    public void anAnswerOverTheTotalLimitIsNotKept() throws Exception {
        try (FakeServer api = new FakeServer()) {
            api.on("/log", FakeServer.Reply.ok("x".repeat(100)));

            final Http.Tail tail = Http.getTail(api.url() + "/log", AUTH, 10, 99L, () -> false, 5_000);

            assertTrue(tail.tooLarge());
            assertEquals(0, tail.bytes().length);
        }
    }

    @Test
    public void theCallerCanStopTheDownload() throws Exception {
        try (FakeServer api = new FakeServer()) {
            api.on("/log", FakeServer.Reply.ok("x".repeat(100)));

            assertThrows(InterruptedIOException.class,
                    () -> Http.getTail(api.url() + "/log", AUTH, 10, 1_000L, () -> true, 5_000));
        }
    }

    @Test
    public void anErrorKeepsOnlyTheStartOfItsBody() throws Exception {
        try (FakeServer api = new FakeServer()) {
            api.on("/log", FakeServer.Reply.status(403, "y".repeat(100_000)));
            api.on("/leer", FakeServer.Reply.status(302, ""));

            final Http.Tail refused = get(api.url() + "/log", 10);

            assertEquals(403, refused.status());
            assertFalse(refused.isSuccess());
            assertEquals(16 * 1024, refused.bytes().length);
            // Eine Weiterleitung ohne Ziel bleibt, was sie ist.
            assertEquals(302, get(api.url() + "/leer", 10).status());
        }
    }

    @Test
    public void redirectsAreNotFollowedForever() throws Exception {
        try (FakeServer api = new FakeServer()) {
            api.on("/schleife", FakeServer.Reply.status(302, "", Map.of("Location", "/schleife")));

            assertEquals(302, get(api.url() + "/schleife", 10).status());
            assertEquals(4, api.requests().size());
        }
    }

    @Test
    public void aRedirectToSomethingOtherThanTheWebIsIgnored() throws Exception {
        try (FakeServer api = new FakeServer()) {
            api.on("/datei", FakeServer.Reply.status(302, "", Map.of("Location", "file:///etc/hosts")));

            assertEquals(302, get(api.url() + "/datei", 10).status());
        }
    }

    @Test
    public void aFailingStorageNeverShowsItsSignedAddress() throws Exception {
        final int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        try (FakeServer api = new FakeServer()) {
            api.on("/log", FakeServer.Reply.status(302, "",
                    Map.of("Location", "http://127.0.0.1:" + closedPort + "/blob?sig=sehr-geheim")));

            final IOException failure = assertThrows(IOException.class, () -> get(api.url() + "/log", 10));

            assertFalse(failure.getMessage(), failure.getMessage().contains("sehr-geheim"));
            assertFalse(failure.getMessage(), failure.getMessage().contains("sig="));
            assertNull(failure.getCause());
        }
    }

    private static Http.Tail get(
            final String url,
            final int limit
    ) throws IOException {
        return Http.getTail(url, AUTH, limit, 1_000_000L, () -> false, 5_000);
    }

    private static String text(
            final Http.Tail tail
    ) {
        return new String(tail.bytes(), StandardCharsets.UTF_8);
    }
}
