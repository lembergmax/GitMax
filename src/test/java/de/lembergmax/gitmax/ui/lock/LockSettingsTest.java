package de.lembergmax.gitmax.ui.lock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.KeyguardManager;
import android.view.View;
import android.widget.ListView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentSettingsBinding;
import de.lembergmax.gitmax.domain.model.LockTimeout;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.settings.SettingsFragment;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.List;

/** Prüft die App-Sperre in den Einstellungen: standardmäßig aus, Ein- und Ausschalten nur mit Abfrage, Zeit wählbar. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class LockSettingsTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);
    private final AppSettings settings = services.settings();
    private final FakeUnlockPrompts prompts = new FakeUnlockPrompts();

    @Before
    public void prepareTheDevice() {
        setScreenLock(true);
        services.appLock().replacePrompts(prompts);
    }

    @Test
    public void theLockIsOffByDefault() {
        open().onFragment(fragment -> {
            final FragmentSettingsBinding binding = bind(fragment);

            assertTrue(binding.switchAppLock.isEnabled());
            assertFalse(binding.switchAppLock.isChecked());
            assertEquals(View.GONE, binding.rowLockTimeout.getRoot().getVisibility());
            assertEquals(fragment.getString(R.string.lock_setting_hint), binding.hintAppLock.getText().toString());
        });
    }

    @Test
    public void turningItOnNeedsASuccessfulPrompt() {
        open().onFragment(fragment -> {
            final FragmentSettingsBinding binding = bind(fragment);

            binding.switchAppLock.performClick();

            assertEquals(List.of(R.string.lock_prompt_enable), prompts.shown());
            assertFalse(binding.switchAppLock.isChecked());
            assertFalse(settings.appLock());
            prompts.succeed();
            assertTrue(binding.switchAppLock.isChecked());
            assertTrue(settings.appLock());
            assertFalse(services.appLock().isLocked());
            assertEquals(View.VISIBLE, binding.rowLockTimeout.getRoot().getVisibility());
            assertEquals(fragment.getString(R.string.lock_timeout_five_minutes),
                    binding.rowLockTimeout.summary.getText().toString());
        });
    }

    @Test
    public void cancellingLeavesItOff() {
        open().onFragment(fragment -> {
            final FragmentSettingsBinding binding = bind(fragment);
            binding.switchAppLock.performClick();

            prompts.cancel();
            prompts.succeed();

            assertFalse(binding.switchAppLock.isChecked());
            assertFalse(settings.appLock());
        });
    }

    @Test
    public void turningItOffNeedsASuccessfulPromptToo() {
        turnOnAndUnlock();

        open().onFragment(fragment -> {
            final FragmentSettingsBinding binding = bind(fragment);
            assertTrue(binding.switchAppLock.isChecked());

            binding.switchAppLock.performClick();
            assertEquals(List.of(R.string.lock_prompt_disable), prompts.shown());
            assertTrue(binding.switchAppLock.isChecked());
            prompts.fail("Too many attempts");
            assertTrue(settings.appLock());

            binding.switchAppLock.performClick();
            prompts.succeed();
            assertFalse(settings.appLock());
            assertFalse(binding.switchAppLock.isChecked());
            assertEquals(View.GONE, binding.rowLockTimeout.getRoot().getVisibility());
        });
    }

    @Test
    public void withoutAScreenLockTheSwitchStaysOffAndSaysWhy() {
        setScreenLock(false);

        open().onFragment(fragment -> {
            final FragmentSettingsBinding binding = bind(fragment);
            assertFalse(binding.switchAppLock.isEnabled());
            assertEquals(fragment.getString(R.string.lock_setting_unavailable), binding.hintAppLock.getText().toString());

            binding.switchAppLock.setChecked(true);

            assertTrue(prompts.shown().isEmpty());
            assertFalse(binding.switchAppLock.isChecked());
            assertFalse(settings.appLock());
        });
    }

    @Test
    public void aRemovedScreenLockTurnsItOffHereToo() {
        turnOnAndUnlock();
        setScreenLock(false);

        open().onFragment(fragment -> {
            final FragmentSettingsBinding binding = bind(fragment);

            assertFalse(binding.switchAppLock.isChecked());
            assertFalse(settings.appLock());
            assertTrue(prompts.shown().isEmpty());
        });
    }

    @Test
    public void theTimeAfterWhichItAsksAgainCanBeChosen() {
        turnOnAndUnlock();

        open().onFragment(fragment -> {
            final FragmentSettingsBinding binding = bind(fragment);

            binding.rowLockTimeout.getRoot().performClick();
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            final ListView choices = dialog.getListView();
            assertEquals(LockTimeout.values().length, choices.getCount());
            assertEquals(LockTimeout.FIVE_MINUTES.ordinal(), choices.getCheckedItemPosition());
            choices.performItemClick(null, LockTimeout.IMMEDIATELY.ordinal(), 0L);

            assertFalse(dialog.isShowing());
            assertTrue(prompts.shown().isEmpty());
            assertEquals(LockTimeout.IMMEDIATELY, settings.lockTimeout());
            assertEquals(fragment.getString(R.string.lock_timeout_immediately),
                    binding.rowLockTimeout.summary.getText().toString());
        });
    }

    @Test
    public void askingLessOftenNeedsASuccessfulPrompt() {
        turnOnAndUnlock();

        open().onFragment(fragment -> {
            final FragmentSettingsBinding binding = bind(fragment);
            chooseTimeout(binding, LockTimeout.APP_START);

            assertEquals(List.of(R.string.lock_prompt_loosen), prompts.shown());
            assertEquals(LockTimeout.FIVE_MINUTES, settings.lockTimeout());
            prompts.cancel();
            prompts.succeed();
            assertEquals(LockTimeout.FIVE_MINUTES, settings.lockTimeout());

            chooseTimeout(binding, LockTimeout.APP_START);
            prompts.succeed();
            assertEquals(LockTimeout.APP_START, settings.lockTimeout());
            assertEquals(fragment.getString(R.string.lock_timeout_app_start),
                    binding.rowLockTimeout.summary.getText().toString());
        });
    }

    private static void chooseTimeout(
            final FragmentSettingsBinding binding,
            final LockTimeout timeout
    ) {
        binding.rowLockTimeout.getRoot().performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, timeout.ordinal(), 0L);
    }

    @Test
    public void everyChoiceHasItsOwnText() {
        turnOnAndUnlock();
        final int[] labels = {R.string.lock_timeout_immediately, R.string.lock_timeout_one_minute,
                R.string.lock_timeout_five_minutes, R.string.lock_timeout_fifteen_minutes, R.string.lock_timeout_app_start};

        for (final LockTimeout timeout : LockTimeout.values()) {
            settings.setLockTimeout(timeout);
            open().onFragment(fragment -> assertEquals(fragment.getString(labels[timeout.ordinal()]),
                    bind(fragment).rowLockTimeout.summary.getText().toString()));
        }
    }

    @Test
    public void theAnswerStillArrivesAfterTurningTheDevice() {
        final FragmentScenario<SettingsFragment> scenario = open();
        scenario.onFragment(fragment -> bind(fragment).switchAppLock.performClick());

        scenario.recreate();
        scenario.onFragment(fragment -> {
            prompts.succeed();

            assertTrue(settings.appLock());
            assertTrue(bind(fragment).switchAppLock.isChecked());
        });
    }

    private void turnOnAndUnlock() {
        services.appLock().turnOn();
    }

    private static FragmentScenario<SettingsFragment> open() {
        return Screens.launch(SettingsFragment.class);
    }

    private static FragmentSettingsBinding bind(
            final SettingsFragment fragment
    ) {
        return FragmentSettingsBinding.bind(fragment.requireView());
    }

    private void setScreenLock(
            final boolean present
    ) {
        shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(present);
    }
}
