package de.lembergmax.gitmax.ui.lock;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.app.KeyguardManager;

import androidx.biometric.BiometricPrompt;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.ui.FreshViewModels;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

/** Prüft, was von den Antworten des System-Dialogs beim Aufrufer ankommt, und dass seine Angaben gültig sind. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class BiometricUnlockPromptsTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final List<String> answers = new ArrayList<>();

    private final UnlockPrompts.Listener listener = new UnlockPrompts.Listener() {
        @Override
        public void onUnlocked() {
            answers.add("unlocked");
        }

        @Override
        public void onNotUnlocked(
                final CharSequence message
        ) {
            answers.add("not:" + message);
        }
    };

    @Test
    public void aSuccessUnlocksAndACancelSaysNothing() {
        final BiometricPrompt.AuthenticationCallback callback = BiometricUnlockPrompts.callback(listener);

        callback.onAuthenticationSucceeded(null);
        callback.onAuthenticationError(BiometricPrompt.ERROR_USER_CANCELED, "cancelled");
        callback.onAuthenticationError(BiometricPrompt.ERROR_NEGATIVE_BUTTON, "cancelled");
        callback.onAuthenticationError(BiometricPrompt.ERROR_CANCELED, "cancelled");
        callback.onAuthenticationFailed();

        assertEquals(List.of("unlocked", "not:", "not:", "not:"), answers);
    }

    @Test
    public void otherErrorsKeepTheHintOfTheSystem() {
        final BiometricPrompt.AuthenticationCallback callback = BiometricUnlockPrompts.callback(listener);

        callback.onAuthenticationError(BiometricPrompt.ERROR_LOCKOUT, "Too many attempts");

        assertEquals(List.of("not:Too many attempts"), answers);
    }

    /** Die Angaben des Dialogs prüft androidx beim Zeigen; eine ungültige Kombination würfe hier eine Ausnahme. */
    @Test
    public void theRequestToTheSystemIsValid() {
        final Application app = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(true);
        ServiceLocator.from(app).settings().setAppLock(true);
        ServiceLocator.from(app).appLock().replacePrompts(new FakeUnlockPrompts());
        try (ActivityController<LockActivity> host = Robolectric.buildActivity(LockActivity.class)) {
            host.setup();

            new BiometricUnlockPrompts().create(host.get(), listener).show(R.string.lock_prompt_unlock);
            ShadowLooper.idleMainLooper();
        }
    }
}
