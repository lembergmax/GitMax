package de.lembergmax.gitmax.git.signing;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.SigningFailedException;

/** Ein geladener Schlüssel, der Commits signiert. Er lebt nur im Arbeitsspeicher. */
@FunctionalInterface
public interface SigningKey {

    /**
     * @param payload der Commit ohne Signatur, so wie Git ihn speichert
     * @return die Signatur als Textblock für den Kopf {@code gpgsig}
     */
    @NonNull
    byte[] sign(
            @NonNull byte[] payload
    ) throws SigningFailedException;
}
