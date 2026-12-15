package de.lembergmax.gitmax.ui;

import android.os.Bundle;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentFactory;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.navigation.Navigation;
import androidx.navigation.testing.TestNavHostController;

import de.lembergmax.gitmax.R;

import org.robolectric.shadows.ShadowLooper;

import java.util.function.BooleanSupplier;

/** Hilfen für Oberflächen-Tests: Bildschirm starten, Navigation prüfen, auf Hintergrundarbeit warten. */
public final class Screens {

    private static final long WAIT_MS = 10_000L;
    private static final long POLL_MS = 20L;

    private Screens() {
    }

    /** Startet das Fragment mit dem App-Theme in einem leeren Container. */
    public static <F extends Fragment> FragmentScenario<F> launch(
            final Class<F> type
    ) {
        return launch(type, null);
    }

    public static <F extends Fragment> FragmentScenario<F> launch(
            final Class<F> type,
            final Bundle arguments
    ) {
        return FragmentScenario.launchInContainer(type, arguments, R.style.Theme_GitMax, (FragmentFactory) null);
    }

    /**
     * Hängt dem Fragment einen Navigationsregler an, der den Graphen der App kennt und bei {@code current} steht; danach lässt sich
     * prüfen, wohin ein Tipp führt.
     */
    public static TestNavHostController navigation(
            final Fragment fragment,
            final int current
    ) {
        final TestNavHostController controller = new TestNavHostController(fragment.requireContext());
        controller.setGraph(R.navigation.nav_main);
        controller.setCurrentDestination(current);
        Navigation.setViewNavController(fragment.requireView(), controller);
        return controller;
    }

    /** Wartet, bis die Bedingung gilt; währenddessen läuft der Hauptthread leer, damit Rückmeldungen aus dem Hintergrund ankommen. */
    public static void await(
            final BooleanSupplier condition
    ) {
        final long deadline = System.currentTimeMillis() + WAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper();
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(POLL_MS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
        }
        throw new AssertionError("Die erwartete Änderung trat nicht ein");
    }
}
