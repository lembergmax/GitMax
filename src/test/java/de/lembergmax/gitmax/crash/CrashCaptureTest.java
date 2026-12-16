package de.lembergmax.gitmax.crash;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.GitMaxApplication;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.ui.Screens;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

/** Prüft die Anbindung in der App: Sie installiert den Handler, und ihre Hintergrund-Threads halten Fehler fest. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class CrashCaptureTest {

    private final Application app = ApplicationProvider.getApplicationContext();
    private Thread.UncaughtExceptionHandler original;

    @Before
    public void rememberTheHandler() {
        original = Thread.getDefaultUncaughtExceptionHandler();
    }

    @After
    public void restoreTheHandler() {
        Thread.setDefaultUncaughtExceptionHandler(original);
    }

    @Test
    public void theAppInstallsAHandlerThatKeepsTheCrashAndPassesItOn() {
        final List<Throwable> forwarded = new ArrayList<>();
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> forwarded.add(failure));
        ((GitMaxApplication) app).onCreate();
        final Throwable failure = new IllegalStateException("beim Antippen");

        Thread.getDefaultUncaughtExceptionHandler().uncaughtException(Thread.currentThread(), failure);

        assertEquals(List.of(failure), forwarded);
        final CrashReport report = ServiceLocator.from(app).crashReports().read().orElseThrow();
        assertTrue(report.fatal());
        assertTrue(report.text(), report.text().contains("java.lang.IllegalStateException: beim Antippen"));
    }

    @Test
    public void anErrorInABackgroundThreadIsKeptAndTheAppKeepsRunning() {
        final ServiceLocator services = ServiceLocator.from(app);

        services.io().execute(() -> {
            throw new IllegalStateException("im Hintergrund https://max:geheim@example.com");
        });

        Screens.await(() -> services.crashReports().read().isPresent());
        final CrashReport report = services.crashReports().read().orElseThrow();
        assertFalse(report.fatal());
        assertTrue(report.text(), report.text().contains("Thread: gitmax-io"));
        assertTrue(report.text(), report.text().contains("im Hintergrund https://***@example.com"));
    }
}
