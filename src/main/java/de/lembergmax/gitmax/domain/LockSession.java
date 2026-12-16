package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.LockTimeout;

import java.util.Objects;
import java.util.OptionalLong;
import java.util.function.LongSupplier;

/**
 * Die Regel der App-Sperre, ohne Android: ob seit der letzten Entsperrung erneut gefragt werden muss. Ein neuer Prozess beginnt
 * gesperrt. Gemessen wird mit einer monotonen Uhr, damit ein Verstellen der Uhrzeit nichts ändert.
 * <p>
 * Nicht threadsicher: Alle Aufrufe kommen vom Hauptthread.
 */
public final class LockSession {

    private final LongSupplier monotonicMillis;
    private boolean unlocked;
    /** Ob seit dem Prozessstart schon etwas geschehen ist; danach zählt kein gemerkter Stand mehr. */
    private boolean used;
    private OptionalLong leftAt = OptionalLong.empty();

    public LockSession(
            @NonNull final LongSupplier monotonicMillis
    ) {
        this.monotonicMillis = Objects.requireNonNull(monotonicMillis, "monotonicMillis");
    }

    /** Ob jetzt nach Fingerabdruck oder Bildschirmsperre gefragt werden muss. */
    public boolean isLocked(
            @NonNull final LockTimeout timeout
    ) {
        Objects.requireNonNull(timeout, "timeout");
        if (!unlocked) {
            return true;
        }
        return leftAt.isPresent() && timeout.isExceededBy(monotonicMillis.getAsLong() - leftAt.getAsLong());
    }

    /** Die App ist nicht mehr zu sehen. */
    public void leave() {
        used = true;
        if (leftAt.isEmpty()) {
            leftAt = OptionalLong.of(monotonicMillis.getAsLong());
        }
    }

    /** Die App ist wieder zu sehen. War sie zu lange fort, bleibt sie bis zur nächsten Entsperrung gesperrt. */
    public void enter(
            @NonNull final LockTimeout timeout
    ) {
        if (isLocked(timeout)) {
            unlocked = false;
        }
        used = true;
        leftAt = OptionalLong.empty();
    }

    /** Fingerabdruck oder Bildschirmsperre waren erfolgreich. */
    public void unlock() {
        used = true;
        unlocked = true;
        leftAt = OptionalLong.empty();
    }

    /** Die Oberfläche wird neu gestartet: Es wird wieder gefragt, auch wenn der Prozess noch lief. */
    public void restart() {
        used = true;
        unlocked = false;
        leftAt = OptionalLong.empty();
    }

    /** @return wann die entsperrte App verlassen wurde; leer, wenn sie gesperrt oder zu sehen ist */
    @NonNull
    public OptionalLong mark() {
        return unlocked ? leftAt : OptionalLong.empty();
    }

    /**
     * Übernimmt nach einem Prozess-Ende den Stand, den {@link #mark()} davor geliefert hat, damit ein kurzer Weg in ein
     * Systemfenster nicht erneut fragt. Wirkt nur, solange in diesem Prozess noch nichts geschehen ist.
     */
    public void restore(
            final long leftAtMillis
    ) {
        if (used || leftAtMillis > monotonicMillis.getAsLong()) {
            return;
        }
        used = true;
        unlocked = true;
        leftAt = OptionalLong.of(leftAtMillis);
    }
}
