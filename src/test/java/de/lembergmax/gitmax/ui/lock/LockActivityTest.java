package de.lembergmax.gitmax.ui.lock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.KeyguardManager;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.ui.FreshViewModels;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

/** Prüft den Sperrbildschirm: wann er fragt, was Abbrechen, Zurück und Drehen bewirken und wann er endet. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class LockActivityTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);
    private final FakeUnlockPrompts prompts = new FakeUnlockPrompts();
    private final List<ActivityController<LockActivity>> screens = new ArrayList<>();

    @Before
    public void turnTheLockOn() {
        setScreenLock(true);
        services.settings().setAppLock(true);
        services.appLock().replacePrompts(prompts);
    }

    /** Schließt jede Activity: Sonst baut ein späterer Test sie neu auf, etwa beim Wechsel auf ein dunkles Design. */
    @After
    public void closeTheScreens() {
        screens.forEach(ActivityController::close);
    }

    @Test
    public void itAsksByItselfAndEndsAfterASuccess() {
        final ActivityController<LockActivity> screen = open();
        assertEquals(List.of(R.string.lock_prompt_unlock), prompts.shown());
        assertFalse(screen.get().isFinishing());

        prompts.succeed();

        assertTrue(screen.get().isFinishing());
        assertFalse(services.appLock().isLocked());
    }

    @Test
    public void cancellingStaysLockedAndOnlyTheButtonAsksAgain() {
        final ActivityController<LockActivity> screen = open();

        prompts.cancel();
        screen.pause().resume();

        assertFalse(screen.get().isFinishing());
        assertTrue(services.appLock().isLocked());
        assertEquals(1, prompts.shown().size());
        screen.get().findViewById(R.id.unlock).performClick();
        assertEquals(2, prompts.shown().size());
    }

    @Test
    public void aHintOfTheSystemIsShown() {
        final ActivityController<LockActivity> screen = open();

        prompts.fail("Too many attempts");

        assertEquals("Too many attempts", ((TextView) screen.get().findViewById(R.id.message)).getText().toString());
        assertTrue(services.appLock().isLocked());
    }

    @Test
    public void backDoesNotCloseTheLockScreen() {
        final ActivityController<LockActivity> screen = open();
        prompts.cancel();

        screen.get().getOnBackPressedDispatcher().onBackPressed();

        assertFalse(screen.get().isFinishing());
        assertTrue(services.appLock().isLocked());
    }

    @Test
    public void turningTheDeviceDoesNotAskAgainAndTheAnswerStillArrives() {
        final ActivityController<LockActivity> screen = open();

        screen.recreate();

        assertEquals(1, prompts.shown().size());
        prompts.succeed();
        assertTrue(screen.get().isFinishing());
    }

    @Test
    public void comingBackAsksAgainByItself() {
        final ActivityController<LockActivity> screen = open();
        prompts.cancel();

        screen.pause().stop();
        screen.restart().resume();

        assertEquals(2, prompts.shown().size());
    }

    @Test
    public void withoutBeingLockedItEndsAtOnce() {
        services.appLock().unlock();

        final ActivityController<LockActivity> screen = open();

        assertTrue(screen.get().isFinishing());
        assertTrue(prompts.shown().isEmpty());
    }

    @Test
    public void withoutAScreenLockNobodyIsLockedOut() {
        setScreenLock(false);

        final ActivityController<LockActivity> screen = open();

        assertTrue(screen.get().isFinishing());
        assertFalse(services.settings().appLock());
        assertTrue(services.settings().appLockLost());
    }

    @Test
    public void aScreenLockRemovedWhileAskingEndsTheLockScreen() {
        final ActivityController<LockActivity> screen = open();
        setScreenLock(false);

        prompts.fail("No screen lock");

        assertTrue(screen.get().isFinishing());
        assertFalse(services.settings().appLock());
    }

    private ActivityController<LockActivity> open() {
        final ActivityController<LockActivity> screen = Robolectric.buildActivity(LockActivity.class);
        screens.add(screen);
        return screen.setup();
    }

    private void setScreenLock(
            final boolean present
    ) {
        shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(present);
    }
}
