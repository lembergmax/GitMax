package de.lembergmax.gitmax.ui.lock;

import androidx.lifecycle.ViewModel;

/**
 * Merkt über eine Drehung hinweg, ob der Sperrbildschirm seine Abfrage bei diesem Besuch schon von selbst gezeigt hat. Ein
 * abgebrochener Dialog kommt so nicht sofort wieder.
 */
public final class LockViewModel extends ViewModel {

    private boolean offered;

    /** @return {@code true} genau einmal je Besuch */
    boolean claimPrompt() {
        final boolean first = !offered;
        offered = true;
        return first;
    }

    /** Der Besuch ist vorbei: Beim nächsten erscheint die Abfrage wieder von selbst. */
    void endVisit() {
        offered = false;
    }
}
