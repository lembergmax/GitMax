package de.lembergmax.gitmax.ui;

import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.fragment.app.Fragment;

import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSystemClock;

import java.time.Duration;
import java.util.function.Predicate;

/**
 * Meldungen am unteren Rand, während im Hintergrund noch etwas läuft. Solange eine Fortschrittsanzeige animiert, stellt
 * {@code idle()} die Testuhr mit jedem Bild weiter; eine Meldung kann so erscheinen und wieder verschwinden, ehe {@code idle()}
 * zurückkehrt. Deshalb läuft der Hauptthread hier Aufgabe für Aufgabe, und nach jeder wird nachgesehen.
 */
public final class Snackbars {

    private static final long WAIT_MS = 10_000L;
    private static final long PAUSE_MS = 5L;
    private static final Duration TICK = Duration.ofMillis(10);

    private Snackbars() {
    }

    /**
     * Wartet auf die Meldung mit genau diesem Text.
     *
     * @return die Zeile der Meldung, mit ihrer Aktion, falls sie eine hat
     */
    public static View await(
            final Fragment fragment,
            final String text
    ) {
        return await(fragment, text::equals, text);
    }

    /** Wartet auf eine Meldung, die so beginnt. */
    public static View awaitStartingWith(
            final Fragment fragment,
            final String start
    ) {
        return await(fragment, shown -> shown.startsWith(start), start);
    }

    /** Wartet auf die Meldung mit diesem Text und tippt auf ihre Aktion. */
    public static void tapAction(
            final Fragment fragment,
            final String text
    ) {
        await(fragment, text).findViewById(com.google.android.material.R.id.snackbar_action).performClick();
        ShadowLooper.idleMainLooper();
    }

    private static View await(
            final Fragment fragment,
            final Predicate<String> matches,
            final String expected
    ) {
        final long deadline = System.currentTimeMillis() + WAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            final TextView message = fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text);
            if (message != null && matches.test(message.getText().toString())) {
                return (View) message.getParent();
            }
            if (shadowOf(Looper.getMainLooper()).isIdle()) {
                pause();
            } else {
                shadowOf(Looper.getMainLooper()).runOneTask();
            }
        }
        throw new AssertionError("Die Meldung „" + expected + "“ erschien nicht");
    }

    /** Lässt dem Hintergrund Zeit und der Testuhr auch, damit Übergänge zwischen zwei Meldungen weiterkommen. */
    private static void pause() {
        ShadowSystemClock.advanceBy(TICK);
        try {
            Thread.sleep(PAUSE_MS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }
}
