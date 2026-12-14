package de.lembergmax.gitmax.git;

import org.eclipse.jgit.errors.NotSupportedException;
import org.eclipse.jgit.errors.TransportException;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.Transport;
import org.eclipse.jgit.transport.TransportProtocol;
import org.eclipse.jgit.transport.URIish;

import java.io.File;
import java.net.SocketException;
import java.net.URISyntaxException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Ein Übertragungsweg für Tests ({@code cut://}), der ab einer bestimmten Verbindung scheitert, wie ein Server, dessen Verbindung
 * mitten im Klon abreißt; alle anderen Verbindungen gehen an ein lokales Repo.
 */
final class CuttingProtocol extends TransportProtocol {

    static final String SCHEME = "cut";
    static final String URI = SCHEME + "://test/source.git";

    private final File target;
    private final AtomicInteger connections = new AtomicInteger();
    private volatile int failFrom = Integer.MAX_VALUE;
    private volatile boolean networkFailure;

    CuttingProtocol(
            final File target
    ) {
        this.target = target;
    }

    /** Ab der Verbindung {@code number} (gezählt ab jetzt) scheitert jede: als Verbindungsabriss oder als Serverfehler. */
    void failFromConnection(
            final int number,
            final boolean network
    ) {
        networkFailure = network;
        failFrom = connections.get() + number;
    }

    void heal() {
        failFrom = Integer.MAX_VALUE;
    }

    int connections() {
        return connections.get();
    }

    @Override
    public String getName() {
        return "cutting test transport";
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
        if (number >= failFrom) {
            if (networkFailure) {
                throw new TransportException(uri, "Connection reset", new SocketException("Connection reset"));
            }
            throw new TransportException(uri, "Internal Server Error");
        }
        try {
            return Transport.open(local, new URIish(target.getAbsolutePath()));
        } catch (final URISyntaxException invalid) {
            throw new TransportException(uri, "invalid target", invalid);
        }
    }
}
