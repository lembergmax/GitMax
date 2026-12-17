package de.lembergmax.gitmax.ui.ci;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;

import androidx.navigation.NavBackStackEntry;
import androidx.navigation.Navigation;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.MainActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;

/** Prüft den Weg von der Meldung in die App, auch mit nachgestellten Intents. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class CiEntryTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final CiFixture fixture = new CiFixture();
    private FakeServer server;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        fixture.connect(server, ProviderType.GITHUB, folder);
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void theNotificationOfOneRunOpensThatRun() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(CiLink.intent(fixture.app, fixture.repo, 900L))) {
            scenario.onActivity(activity -> {
                ShadowLooper.idleMainLooper();
                final NavBackStackEntry entry = Navigation.findNavController(activity, R.id.nav_host).getCurrentBackStackEntry();
                assertEquals(R.id.ciRunFragment, entry.getDestination().getId());
                assertEquals(900L, CiArguments.runId(entry.getArguments()));
                // Gelesen ist gelesen: Eine Drehung öffnet den Lauf nicht noch einmal.
                assertEquals(Intent.ACTION_MAIN, activity.getIntent().getAction());
                // Nur Bildschirme: Geschrieben wird nichts.
                assertTrue(server.requests().stream().noneMatch(request -> request.method().equals("POST")
                        || request.method().equals("PUT") || request.method().equals("DELETE")));
            });
        }
    }

    @Test
    public void severalFailuresOpenTheList() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(CiLink.intent(fixture.app, fixture.repo, 0L))) {
            scenario.onActivity(activity -> {
                ShadowLooper.idleMainLooper();
                assertEquals(R.id.ciRunsFragment, destination(activity));
            });
        }
    }

    @Test
    public void unusableDetailsOpenNothing() {
        final Intent relative = new Intent(fixture.app, MainActivity.class).setAction(CiLink.ACTION_SHOW)
                .putExtra("de.lembergmax.gitmax.extra.CI_DIRECTORY", "arbeit/app")
                .putExtra("de.lembergmax.gitmax.extra.CI_RUN", 5L);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(relative)) {
            scenario.onActivity(activity -> {
                ShadowLooper.idleMainLooper();
                assertEquals(R.id.localFragment, destination(activity));
            });
        }
        assertFalse(CiLink.read(CiLink.intent(fixture.app, fixture.repo, -1L)).isPresent());
        assertFalse(CiLink.read(new Intent(CiLink.ACTION_SHOW)).isPresent());
        assertFalse(CiLink.read(CiLink.intent(fixture.app, new File(fixture.repo, "x".repeat(5_000)), 1L)).isPresent());
        assertFalse(CiLink.read(CiLink.intent(fixture.app, fixture.repo, 1L).setAction(Intent.ACTION_VIEW)).isPresent());
        assertFalse(CiLink.read(null).isPresent());
    }

    @Test
    public void theRememberedIntentKeepsWhatItNeedsUnderTheAppLock() {
        final Intent original = CiLink.intent(fixture.app, fixture.repo, 900L);
        final Intent compact = new Intent(original.getAction());

        CiLink.copy(original, compact);

        assertEquals(R.id.ciRunFragment, CiLink.read(compact).orElseThrow().destination());

        final Intent other = new Intent(Intent.ACTION_SEND);
        CiLink.copy(new Intent(Intent.ACTION_SEND).putExtra("x", "y"), other);
        assertEquals(null, other.getExtras());
    }

    private static int destination(
            final MainActivity activity
    ) {
        return Navigation.findNavController(activity, R.id.nav_host).getCurrentDestination().getId();
    }
}
