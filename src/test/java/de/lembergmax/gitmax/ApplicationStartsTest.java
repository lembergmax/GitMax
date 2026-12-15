package de.lembergmax.gitmax;

import static org.junit.Assert.assertNotNull;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** Prüft, dass die App unter Robolectric startet und ihre Bausteine bereitstellt. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class ApplicationStartsTest {

    @Test
    public void theServicesAreBuiltAtStart() {
        final Application application = ApplicationProvider.getApplicationContext();

        assertNotNull(ServiceLocator.from(application).accounts());
        assertNotNull(ServiceLocator.from(application).operations());
    }
}
