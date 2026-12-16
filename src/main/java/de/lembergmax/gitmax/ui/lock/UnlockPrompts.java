package de.lembergmax.gitmax.ui.lock;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;

/**
 * Die Abfrage nach Fingerabdruck oder Bildschirmsperre. Eine Naht zum Dialog des Systems, den es nur auf einem Gerät gibt.
 * <p>
 * Ein Prompt muss beim Erzeugen seines Bildschirms angelegt werden: Nach einer Drehung meldet der offene Dialog sein Ergebnis
 * an den zuletzt angelegten Empfänger.
 */
public interface UnlockPrompts {

    /** Die Antwort auf eine Abfrage, auf dem Hauptthread. */
    interface Listener {

        void onUnlocked();

        /**
         * Abgebrochen oder nicht möglich. Ein falscher Finger allein meldet noch nichts: Der Dialog bleibt dafür offen.
         *
         * @param message Hinweis des Systems, leer, wenn der Nutzer selbst abgebrochen hat
         */
        void onNotUnlocked(
                @NonNull CharSequence message
        );
    }

    /** Eine vorbereitete Abfrage. */
    interface Prompt {

        /** Zeigt den Dialog; ist er schon offen, geschieht nichts. */
        void show(
                @StringRes int title
        );
    }

    @NonNull
    Prompt create(
            @NonNull FragmentActivity host,
            @NonNull Listener listener
    );

    @NonNull
    Prompt create(
            @NonNull Fragment host,
            @NonNull Listener listener
    );
}
