package de.lembergmax.gitmax.git;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.SigningFailedException;
import de.lembergmax.gitmax.domain.model.SshKeyInfo;
import de.lembergmax.gitmax.domain.model.SshKeyType;
import de.lembergmax.gitmax.git.signing.CommitSigning;
import de.lembergmax.gitmax.git.signing.SigningKey;
import de.lembergmax.gitmax.git.signing.SigningKeys;
import de.lembergmax.gitmax.git.signing.StoredSigningKeys;
import de.lembergmax.gitmax.git.ssh.SshKeyException;
import de.lembergmax.gitmax.git.ssh.SshKeyStore;
import de.lembergmax.gitmax.storage.AesTestCipher;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.SecretVault;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Das Signieren wie in der App (Einstellungen, Schlüsselspeicher, Tresor), mit Speichern im Arbeitsspeicher. Auf Wunsch
 * scheitert eine Commit-Signatur, als wäre mitten in einem Vorgang etwas schiefgegangen. Wer es anlegt, ruft {@link #close()}
 * auf: Das Signieren gilt für den ganzen Testprozess.
 */
final class SigningSetup implements AutoCloseable {

    final AppSettings settings = new AppSettings(new MemoryKeyValueStore());
    final SshKeyStore keys;
    /** So viele Commit-Signaturen gelingen noch; danach scheitert jede. */
    private int remaining = Integer.MAX_VALUE;
    private int commitSignatures;

    SigningSetup() {
        final AtomicInteger ids = new AtomicInteger();
        this.keys = new SshKeyStore(new MemoryKeyValueStore(), new SecretVault(new MemoryKeyValueStore(), new AesTestCipher()),
                () -> 1L, () -> "key-" + ids.incrementAndGet());
        final StoredSigningKeys stored = new StoredSigningKeys(settings, keys);
        CommitSigning.install(new SigningKeys() {
            @Override
            public boolean enabled() {
                return stored.enabled();
            }

            @NonNull
            @Override
            public SigningKey load() throws SigningFailedException {
                return counting(stored.load());
            }
        });
    }

    /** Erzeugt einen Schlüssel, wählt ihn und schaltet das Signieren ein. */
    SshKeyInfo turnOn(
            final SshKeyType type
    ) throws SshKeyException {
        final SshKeyInfo key = keys.generate("Schlüssel " + keys.list().size(), type);
        settings.setSigningKeyId(key.id());
        settings.setSignCommits(true);
        return key;
    }

    void removeChosenKey() {
        keys.remove(settings.signingKeyId().orElseThrow(IllegalStateException::new));
    }

    /** Nach {@code successful} weiteren Commit-Signaturen scheitert jede folgende. */
    void failAfter(
            final int successful
    ) {
        remaining = successful;
    }

    void stopFailing() {
        remaining = Integer.MAX_VALUE;
    }

    /** So viele Commits wurden bisher signiert. */
    int commitSignatures() {
        return commitSignatures;
    }

    @Override
    public void close() {
        CommitSigning.uninstall();
    }

    private SigningKey counting(
            final SigningKey key
    ) {
        return payload -> {
            // Die Probe vor einem Vorgang ist kein Commit und zählt nicht.
            if (new String(payload, StandardCharsets.UTF_8).startsWith("tree ")) {
                if (remaining <= 0) {
                    throw new SigningFailedException("Injected signing failure", null);
                }
                remaining -= 1;
                commitSignatures += 1;
            }
            return key.sign(payload);
        };
    }
}
