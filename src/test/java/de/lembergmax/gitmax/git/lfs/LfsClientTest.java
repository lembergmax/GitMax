package de.lembergmax.gitmax.git.lfs;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.GitLfs;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.git.LfsTestServer;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/** Prüft, wem der LFS-Client was schickt und wie er Antworten des Servers deutet. */
public final class LfsClientTest {

    private static final byte[] CONTENT = "Inhalt\n".repeat(2_000).getBytes(StandardCharsets.UTF_8);
    private static final String BASIC = "Basic " + Base64.getEncoder()
            .encodeToString((LfsTestServer.USER + ":" + LfsTestServer.TOKEN).getBytes(StandardCharsets.UTF_8));

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private LfsTestServer server;
    private LfsClient client;
    private GitLfs.Pointer pointer;

    @Before
    public void setUp() throws IOException {
        server = new LfsTestServer();
        pointer = new GitLfs.Pointer(server.put(CONTENT), CONTENT.length);
        client = new LfsClient(new LfsEndpoint(server.lfsUrl(), BASIC));
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void aRedirectToAnotherHostTakesNoSecretAlong() throws Exception {
        server.redirectHost = "localhost";

        assertArrayEquals(CONTENT, download());

        final List<LfsTestServer.Request> gets = server.requests("GET", "/storage/");
        assertEquals(2, gets.size());
        assertNotNull(gets.get(0).header("Authorization"));
        assertNull(gets.get(1).header("Authorization"));
    }

    @Test
    public void theSameHostKeepsTheSchemeOfTheEndpoint() throws Exception {
        server.objectScheme = "https";

        assertArrayEquals(CONTENT, download());
    }

    @Test
    public void anUnencryptedForeignAddressIsRefused() {
        final LfsClient secure = new LfsClient(new LfsEndpoint("https://git.invalid/max/alpha.git/info/lfs", BASIC));
        final LfsClient.Action action = new LfsClient.Action("http://lager.invalid/objekt", Map.of());

        assertEquals(GitFailureKind.INSECURE_TRANSPORT, assertThrows(GitFailureException.class,
                () -> secure.download(action, folder.newFile("teil"), pointer, position -> {
                })).kind());
    }

    @Test
    public void anAddressThatIsNotAWebAddressIsRefused() {
        assertEquals(GitFailureKind.UNKNOWN, assertThrows(GitFailureException.class,
                () -> client.verify(new LfsClient.Action("file:///etc/passwd", Map.of()), pointer)).kind());
    }

    @Test
    public void statusCodesSayWhatWentWrong() throws Exception {
        final LfsClient.Action action = action();
        for (final Map.Entry<Integer, GitFailureKind> expected : Map.of(
                401, GitFailureKind.AUTH,
                403, GitFailureKind.AUTH,
                404, GitFailureKind.LFS_MISSING,
                413, GitFailureKind.REJECTED,
                416, GitFailureKind.NETWORK,
                500, GitFailureKind.NETWORK).entrySet()) {
            server.objectStatus = expected.getKey();

            assertEquals(expected.getKey().toString(), expected.getValue(), assertThrows(GitFailureException.class,
                    () -> client.download(action, folder.newFile(), pointer, position -> {
                    })).kind());
        }
    }

    @Test
    public void anAnswerThatIsNoJsonIsReported() {
        server.garbled = true;

        assertEquals(GitFailureKind.UNKNOWN, assertThrows(GitFailureException.class,
                () -> client.batch("download", List.of(pointer))).kind());
    }

    @Test
    public void aServerThatIsGoneIsANetworkProblem() {
        server.close();

        assertEquals(GitFailureKind.NETWORK, assertThrows(GitFailureException.class,
                () -> client.batch("download", List.of(pointer))).kind());
    }

    @Test
    public void theSignInNeverShowsUpAsText() {
        assertTrue(new LfsEndpoint(server.lfsUrl(), BASIC).toString().endsWith("signed in]"));
        assertTrue(new LfsEndpoint(server.lfsUrl(), null).toString().endsWith("anonymous]"));
    }

    private LfsClient.Action action() throws GitFailureException {
        return client.batch("download", List.of(pointer)).get(0).download();
    }

    private byte[] download() throws Exception {
        final File partial = folder.newFile("teil");
        client.download(action(), partial, pointer, position -> {
        });
        return Files.readAllBytes(partial.toPath());
    }
}
