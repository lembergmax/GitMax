package de.lembergmax.gitmax.git.signing;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.SigningFailedException;
import de.lembergmax.gitmax.git.ssh.SshKeyException;
import de.lembergmax.gitmax.git.ssh.SshKeyStore;
import de.lembergmax.gitmax.storage.AppSettings;

import java.security.KeyPair;
import java.util.Objects;

/** Die Einstellung „Commits signieren“ zusammen mit den SSH-Schlüsseln der App. */
public final class StoredSigningKeys implements SigningKeys {

    private final AppSettings settings;
    private final SshKeyStore keys;

    public StoredSigningKeys(
            @NonNull final AppSettings settings,
            @NonNull final SshKeyStore keys
    ) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.keys = Objects.requireNonNull(keys, "keys");
    }

    @Override
    public boolean enabled() {
        return settings.signCommits();
    }

    @NonNull
    @Override
    public SigningKey load() throws SigningFailedException {
        final String id = settings.signingKeyId()
                .orElseThrow(() -> new SigningFailedException("No signing key is selected", null));
        final KeyPair pair;
        try {
            pair = keys.keyPair(id)
                    .orElseThrow(() -> new SigningFailedException("The signing key no longer exists", null));
        } catch (final SshKeyException unreadable) {
            throw new SigningFailedException("The signing key cannot be read", unreadable);
        }
        return payload -> SshSignature.sign(pair, payload);
    }
}
