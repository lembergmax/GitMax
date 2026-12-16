package de.lembergmax.gitmax.git.signing;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.SigningFailedException;

/** Was der Nutzer zum Signieren eingestellt hat. */
public interface SigningKeys {

    /** {@code true}, wenn neue Commits signiert werden sollen. */
    boolean enabled();

    /** Der gewählte Schlüssel. */
    @NonNull
    SigningKey load() throws SigningFailedException;
}
