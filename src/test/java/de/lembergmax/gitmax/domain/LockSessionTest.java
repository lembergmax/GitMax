package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.LockTimeout;

import org.junit.Test;

import java.util.OptionalLong;

/** Prüft die Regel der App-Sperre: wann nach dem Start, nach dem Verlassen und nach einem Prozess-Ende erneut gefragt wird. */
public final class LockSessionTest {

    private static final long MINUTE = 60_000L;

    private long now = 10L * MINUTE;
    private final LockSession session = new LockSession(() -> now);

    @Test
    public void aNewProcessIsLockedWhateverTheTimeout() {
        for (final LockTimeout timeout : LockTimeout.values()) {
            assertTrue(timeout.name(), session.isLocked(timeout));
        }
    }

    @Test
    public void unlockingOpensTheSessionWhateverTheTimeout() {
        session.unlock();

        for (final LockTimeout timeout : LockTimeout.values()) {
            assertFalse(timeout.name(), session.isLocked(timeout));
        }
    }

    @Test
    public void aShortAbsenceStaysOpenAndALongOneLocks() {
        final long[] limits = {MINUTE, 5L * MINUTE, 15L * MINUTE};
        final LockTimeout[] timeouts = {LockTimeout.ONE_MINUTE, LockTimeout.FIVE_MINUTES, LockTimeout.FIFTEEN_MINUTES};
        for (int index = 0; index < timeouts.length; index += 1) {
            session.unlock();
            session.leave();
            now += limits[index] - 1L;
            assertFalse(timeouts[index].name(), session.isLocked(timeouts[index]));
            now += 1L;
            assertTrue(timeouts[index].name(), session.isLocked(timeouts[index]));
        }
    }

    @Test
    public void immediatelyLocksEvenWithoutAnyTimePassing() {
        session.unlock();
        session.leave();

        session.enter(LockTimeout.IMMEDIATELY);

        assertTrue(session.isLocked(LockTimeout.IMMEDIATELY));
    }

    @Test
    public void onlyAtAppStartNeverLocksBecauseOfTime() {
        session.unlock();
        session.leave();
        now += 365L * 24L * 60L * MINUTE;

        session.enter(LockTimeout.APP_START);

        assertFalse(session.isLocked(LockTimeout.APP_START));
    }

    @Test
    public void onceLockedItStaysLockedAfterAShortSecondTrip() {
        session.unlock();
        session.leave();
        now += 6L * MINUTE;
        session.enter(LockTimeout.FIVE_MINUTES);

        session.leave();
        session.enter(LockTimeout.FIVE_MINUTES);

        assertTrue(session.isLocked(LockTimeout.FIVE_MINUTES));
    }

    @Test
    public void returningInTimeForgetsTheEarlierTrip() {
        session.unlock();
        session.leave();
        now += 4L * MINUTE;
        session.enter(LockTimeout.FIVE_MINUTES);
        now += 4L * MINUTE;

        assertFalse(session.isLocked(LockTimeout.FIVE_MINUTES));
    }

    @Test
    public void leavingTwiceDoesNotRestartTheClock() {
        session.unlock();
        session.leave();
        now += 3L * MINUTE;
        session.leave();
        now += 3L * MINUTE;

        assertTrue(session.isLocked(LockTimeout.FIVE_MINUTES));
    }

    /** Verlangt die Abfrage selbst ein Verlassen (PIN-Eingabe in einem eigenen Fenster), darf ihr Erfolg nicht wieder sperren. */
    @Test
    public void unlockingClearsTheTimeOfLeaving() {
        session.leave();

        session.unlock();
        session.enter(LockTimeout.IMMEDIATELY);

        assertFalse(session.isLocked(LockTimeout.IMMEDIATELY));
    }

    @Test
    public void aRestartOfTheUserInterfaceLocksAgain() {
        session.unlock();

        session.restart();

        assertTrue(session.isLocked(LockTimeout.APP_START));
    }

    @Test
    public void theMarkExistsOnlyWhileAnOpenSessionIsAway() {
        assertEquals(OptionalLong.empty(), session.mark());
        session.unlock();
        assertEquals(OptionalLong.empty(), session.mark());
        session.leave();
        assertEquals(OptionalLong.of(now), session.mark());

        final long left = now;
        now += MINUTE;
        assertEquals(OptionalLong.of(left), session.mark());
        session.restart();
        assertEquals(OptionalLong.empty(), session.mark());
    }

    @Test
    public void aLockedSessionThatIsLeftHasNoMark() {
        session.leave();

        assertEquals(OptionalLong.empty(), session.mark());
    }

    @Test
    public void afterAProcessDeathAShortTripDoesNotAskAgain() {
        final long left = now;
        now += 2L * MINUTE;

        session.restore(left);
        session.enter(LockTimeout.FIVE_MINUTES);

        assertFalse(session.isLocked(LockTimeout.FIVE_MINUTES));
    }

    @Test
    public void afterAProcessDeathALongTripAsksAgain() {
        final long left = now;
        now += 6L * MINUTE;

        session.restore(left);
        session.enter(LockTimeout.FIVE_MINUTES);

        assertTrue(session.isLocked(LockTimeout.FIVE_MINUTES));
    }

    @Test
    public void afterAProcessDeathImmediatelyAsksAgain() {
        session.restore(now);
        session.enter(LockTimeout.IMMEDIATELY);

        assertTrue(session.isLocked(LockTimeout.IMMEDIATELY));
    }

    @Test
    public void aRememberedStateNeverOpensASessionThatAlreadyLived() {
        session.enter(LockTimeout.FIVE_MINUTES);
        session.restore(now);
        assertTrue(session.isLocked(LockTimeout.APP_START));

        final LockSession restarted = new LockSession(() -> now);
        restarted.restart();
        restarted.restore(now);
        assertTrue(restarted.isLocked(LockTimeout.APP_START));

        final LockSession left = new LockSession(() -> now);
        left.leave();
        left.restore(now);
        assertTrue(left.isLocked(LockTimeout.APP_START));
    }

    @Test
    public void aTimeFromTheFutureIsIgnored() {
        session.restore(now + 1L);

        assertTrue(session.isLocked(LockTimeout.APP_START));
    }
}
