package de.lembergmax.gitmax.git.signing;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.lembergmax.gitmax.domain.SigningFailedException;

import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.GpgConfig;
import org.eclipse.jgit.lib.GpgSignature;
import org.eclipse.jgit.lib.ObjectBuilder;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.Signer;
import org.eclipse.jgit.transport.CredentialsProvider;

import java.io.IOException;
import java.util.Optional;

/**
 * Der einzige Signierer, den JGit in der App kennt, gleich welches {@code gpg.format} eine Konfiguration nennt. Er fragt nur
 * die Einstellung der App: {@code user.signingKey}, {@code gpg.program} und {@code gpg.ssh.defaultKeyCommand} liest er nicht,
 * es wird also nie ein fremdes Programm gestartet und nie ein Schlüssel aus einer Datei genommen. Ist das Signieren aus,
 * bleibt der Commit unsigniert, auch wenn eine Konfiguration {@code commit.gpgsign=true} verlangt. Tags signiert die App nicht.
 */
final class AppCommitSigner implements Signer {

    @Override
    public void signObject(
            @NonNull final Repository repository,
            @NonNull final GpgConfig config,
            @NonNull final ObjectBuilder object,
            @NonNull final PersonIdent committer,
            @Nullable final String signingKey,
            @Nullable final CredentialsProvider credentialsProvider
    ) throws IOException {
        if (!(object instanceof CommitBuilder)) {
            return;
        }
        final Optional<SigningKey> key = CommitSigning.currentKey();
        if (key.isPresent()) {
            object.setGpgSignature(new GpgSignature(key.get().sign(object.build())));
        }
    }

    @NonNull
    @Override
    public GpgSignature sign(
            @NonNull final Repository repository,
            @NonNull final GpgConfig config,
            @NonNull final byte[] data,
            @NonNull final PersonIdent committer,
            @Nullable final String signingKey,
            @Nullable final CredentialsProvider credentialsProvider
    ) throws IOException {
        final SigningKey key = CommitSigning.currentKey()
                .orElseThrow(() -> new SigningFailedException("Commit signing is turned off", null));
        return new GpgSignature(key.sign(data));
    }

    @Override
    public boolean canLocateSigningKey(
            @NonNull final Repository repository,
            @NonNull final GpgConfig config,
            @NonNull final PersonIdent committer,
            @Nullable final String signingKey,
            @Nullable final CredentialsProvider credentialsProvider
    ) {
        return CommitSigning.enabled();
    }
}
