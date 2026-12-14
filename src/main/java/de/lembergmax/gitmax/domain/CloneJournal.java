package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.CloneRequest;

import java.io.File;

/**
 * Führt Buch über Klone, die laufen oder pausieren. Stirbt die App mitten im Klon, bleibt ein halber Ordner
 * zurück; beim nächsten Start wird er entweder als pausierter Klon behalten (wenn er sich fortsetzen lässt) oder
 * gelöscht.
 */
public interface CloneJournal {

    /** Führt kein Buch: für Tests. */
    CloneJournal NONE = new CloneJournal() {
        @Override
        public void begin(
                @NonNull final CloneRequest request
        ) {
            // bewusst leer
        }

        @Override
        public void end(
                @NonNull final File target
        ) {
            // bewusst leer
        }

        @Override
        public void pause(
                @NonNull final File target
        ) {
            // bewusst leer
        }
    };

    /** Ein Klon in {@code request.target()} beginnt oder wird fortgesetzt. */
    void begin(
            @NonNull CloneRequest request
    );

    /** Der Klon ist beendet (erfolgreich, oder gescheitert und aufgeräumt). */
    void end(
            @NonNull File target
    );

    /** Der Klon ist angehalten; der Ordner bleibt liegen und der Klon lässt sich fortsetzen. */
    void pause(
            @NonNull File target
    );
}
