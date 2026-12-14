package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.PushRequest;
import de.lembergmax.gitmax.domain.model.UpdateOutcome;
import de.lembergmax.gitmax.domain.model.UpdateRequest;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.errors.NoRemoteRepositoryException;
import org.eclipse.jgit.errors.NotSupportedException;
import org.eclipse.jgit.errors.TransportException;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.transport.Transport;
import org.eclipse.jgit.transport.TransportProtocol;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.SocketException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Abrufen, Aktualisieren und Pushen überstehen einen Verbindungsabbruch: Ein Test-Protokoll ({@code flaky://}) lässt
 * ausgewählte Verbindungen mit „Connection reset“ scheitern und reicht die übrigen an ein lokales Bare-Repo weiter.
 * Jeder Wiederholungsversuch wartet in der Engine 5 s; die Tests mit Wiederholung dauern entsprechend.
 */
public final class JgitNetworkRetryTest {

    private static final PersonIdent ANNA = new PersonIdent("Anna", "anna@example.invalid");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private SystemReader originalReader;
    private File remote;
    private File work;
    private FlakyProtocol protocol;
    private JgitEngine engine;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        remote = new File(folder.getRoot(), "remote.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call().close();
        final File seed = folder.newFolder("seed");
        Git.init().setInitialBranch("main").setDirectory(seed).call().close();
        try (Git git = Git.open(seed)) {
            Files.write(new File(seed, "a.txt").toPath(), "eins\n".getBytes(StandardCharsets.UTF_8));
            git.add().addFilepattern("a.txt").call();
            git.commit().setMessage("Add a.txt").setAuthor(ANNA).setCommitter(ANNA).call();
            git.push().setRemote(remote.getAbsolutePath()).add("main").call();
        }
        work = new File(folder.getRoot(), "work");
        Git.cloneRepository().setURI(remote.getAbsolutePath()).setDirectory(work).call().close();
        try (Git git = Git.open(work)) {
            final StoredConfig config = git.getRepository().getConfig();
            config.setString("remote", "origin", "url", FlakyProtocol.SCHEME + "://test/remote.git");
            config.save();
        }
        protocol = new FlakyProtocol(remote);
        Transport.register(protocol);
        engine = new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, IdentitySource.NONE);
    }

    @After
    public void tearDown() {
        Transport.unregister(protocol);
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void updateFetchesAgainAfterTheConnectionBrokeOff() throws Exception {
        commitAndPush(folder.newFolder("other"), "b.txt", "neu\n");
        protocol.failOnConnection(1);

        final UpdateOutcome outcome = engine.update(
                new UpdateRequest(work, UpdateRequest.Strategy.MERGE, UpdateRequest.ConflictPolicy.LEAVE, false),
                GitProgress.NONE);

        assertEquals(UpdateOutcome.FAST_FORWARDED, outcome);
        assertTrue(new File(work, "b.txt").isFile());
        assertEquals(2, protocol.connections());
    }

    @Test
    public void pushSendsAgainAfterTheConnectionBrokeOffDuringTheTransfer() throws Exception {
        final ObjectId local = commitLocally("c.txt", "lokal\n");
        // Verbindung 1 ist das Abrufen vor dem Push, Verbindung 2 der Push selbst.
        protocol.failOnConnection(2);

        engine.push(new PushRequest(work, false, false), GitProgress.NONE);

        assertEquals(local, remoteHead());
        assertEquals(4, protocol.connections());
    }

    @Test
    public void otherFailuresAreNotRepeated() {
        protocol.answerNotFound();

        final GitFailureException failure = assertThrows(GitFailureException.class,
                () -> engine.fetch(work, GitProgress.NONE));

        assertEquals(GitFailureKind.NOT_FOUND, failure.kind());
        assertEquals(1, protocol.connections());
    }

    @Test
    public void aCancellationAfterABrokenConnectionEndsWithoutAnotherAttempt() {
        protocol.failOnConnection(1);
        final GitProgress cancelledAfterFirstFailure = new GitProgress() {
            @Override
            public void onProgress(
                    final Phase phase,
                    final float fraction
            ) {
                // Fortschritt spielt hier keine Rolle.
            }

            @Override
            public boolean isCancelled() {
                return protocol.connections() >= 1;
            }
        };

        final GitFailureException failure = assertThrows(GitFailureException.class,
                () -> engine.fetch(work, cancelledAfterFirstFailure));

        assertEquals(GitFailureKind.CANCELLED, failure.kind());
        assertEquals(1, protocol.connections());
    }

    private void commitAndPush(
            final File directory,
            final String path,
            final String content
    ) throws Exception {
        try (Git git = Git.cloneRepository().setURI(remote.getAbsolutePath()).setDirectory(directory).call()) {
            Files.write(new File(directory, path).toPath(), content.getBytes(StandardCharsets.UTF_8));
            git.add().addFilepattern(path).call();
            git.commit().setMessage("Add " + path).setAuthor(ANNA).setCommitter(ANNA).call();
            git.push().setRemote("origin").add("main").call();
        }
    }

    private ObjectId commitLocally(
            final String path,
            final String content
    ) throws Exception {
        try (Git git = Git.open(work)) {
            Files.write(new File(work, path).toPath(), content.getBytes(StandardCharsets.UTF_8));
            git.add().addFilepattern(path).call();
            return git.commit().setMessage("Add " + path).setAuthor(ANNA).setCommitter(ANNA).call().getId();
        }
    }

    private ObjectId remoteHead() throws Exception {
        try (Git git = Git.open(remote)) {
            return git.getRepository().resolve("refs/heads/main");
        }
    }

    /** Ein Übertragungsweg, der ausgewählte Verbindungen scheitern lässt und die übrigen an ein lokales Repo weiterreicht. */
    private static final class FlakyProtocol extends TransportProtocol {

        static final String SCHEME = "flaky";

        private final File target;
        private final AtomicInteger connections = new AtomicInteger();
        private volatile int failingConnection;
        private volatile boolean notFound;

        private FlakyProtocol(
                final File target
        ) {
            this.target = target;
        }

        void failOnConnection(
                final int number
        ) {
            failingConnection = number;
        }

        void answerNotFound() {
            notFound = true;
        }

        int connections() {
            return connections.get();
        }

        @Override
        public String getName() {
            return "flaky test transport";
        }

        @Override
        public Set<String> getSchemes() {
            return Set.of(SCHEME);
        }

        @Override
        public boolean canHandle(
                final URIish uri,
                final Repository local,
                final String remoteName
        ) {
            return SCHEME.equals(uri.getScheme());
        }

        @Override
        public Transport open(
                final URIish uri,
                final Repository local,
                final String remoteName
        ) throws NotSupportedException, TransportException {
            final int number = connections.incrementAndGet();
            if (notFound) {
                throw new NoRemoteRepositoryException(uri, "not found");
            }
            if (number == failingConnection) {
                throw new TransportException(uri, "Connection reset", new SocketException("Connection reset"));
            }
            try {
                return Transport.open(local, new URIish(target.getAbsolutePath()));
            } catch (final URISyntaxException invalid) {
                throw new TransportException(uri, "invalid target", invalid);
            }
        }
    }
}
