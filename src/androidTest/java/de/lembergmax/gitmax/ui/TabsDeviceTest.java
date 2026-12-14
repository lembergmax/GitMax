package de.lembergmax.gitmax.ui;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.os.SystemClock;

import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ui.common.Tabs;

import org.junit.Test;

/**
 * Prüft den Wechsel zwischen den Zielen der Navigationsleiste, wenn er aus dem Code kommt (Snackbar „Aktivität“, Knopf
 * „Klonen“): Danach muss ein Tipp auf „Lokal“ wieder „Lokal“ zeigen. Früher legte ein einfaches {@code navigate} das Ziel
 * über „Lokal“, und jeder Tipp auf „Lokal“ holte es zurück. Nutzt nur App-Klassen und Views, damit der Test auch gegen den
 * R8-Build ({@code minified}) läuft.
 */
public final class TabsDeviceTest {

    /** Länger als die Übergänge zwischen den Tabs (Fade-Through, 300 ms). */
    private static final long TRANSITION_MS = 1_000L;

    @Test
    public void lokalShowsLokalAgainAfterActivityWasOpenedFromCode() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> Tabs.open(activity, R.id.activityFragment));
            settle();
            scenario.onActivity(activity -> activity.findViewById(R.id.localFragment).performClick());
            settle();

            scenario.onActivity(activity -> {
                assertNotNull("Lokal is shown", activity.findViewById(R.id.fab_clone));
                assertNull("Activity is gone", activity.findViewById(R.id.empty_action));
            });
        }
    }

    @Test
    public void lokalShowsLokalAgainAfterDiscoverWasOpenedFromCodeAndAnotherTabWasVisited() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> Tabs.open(activity, R.id.discoverFragment));
            settle();
            scenario.onActivity(activity -> activity.findViewById(R.id.settingsFragment).performClick());
            settle();
            scenario.onActivity(activity -> activity.findViewById(R.id.localFragment).performClick());
            settle();

            scenario.onActivity(activity -> {
                assertNotNull("Lokal is shown", activity.findViewById(R.id.fab_clone));
                assertNull("Discover is gone", activity.findViewById(R.id.empty_action));
            });
        }
    }

    private static void settle() {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        SystemClock.sleep(TRANSITION_MS);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }
}
