package de.lembergmax.gitmax.ui.lock;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;

import java.util.Objects;

/**
 * Die Abfrage über den Dialog des Systems: starke Biometrie (Fingerabdruck), ersatzweise PIN, Muster oder Passwort des Geräts.
 * An keinen Schlüssel gebunden: Die Sperre schützt die Oberfläche, die Geheimnisse liegen unverändert im Android-Keystore.
 */
public final class BiometricUnlockPrompts implements UnlockPrompts {

    private static final int AUTHENTICATORS =
            BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

    @NonNull
    @Override
    public Prompt create(
            @NonNull final FragmentActivity host,
            @NonNull final Listener listener
    ) {
        Objects.requireNonNull(host, "host");
        final BiometricPrompt prompt = new BiometricPrompt(host, ContextCompat.getMainExecutor(host), callback(listener));
        return title -> prompt.authenticate(info(host, title));
    }

    @NonNull
    @Override
    public Prompt create(
            @NonNull final Fragment host,
            @NonNull final Listener listener
    ) {
        Objects.requireNonNull(host, "host");
        final BiometricPrompt prompt =
                new BiometricPrompt(host, ContextCompat.getMainExecutor(host.requireContext()), callback(listener));
        return title -> prompt.authenticate(info(host.requireContext(), title));
    }

    private static BiometricPrompt.PromptInfo info(
            final Context context,
            @StringRes final int title
    ) {
        // Mit der Bildschirmsperre als Ersatz darf kein eigener Abbrechen-Knopf gesetzt werden.
        return new BiometricPrompt.PromptInfo.Builder()
                .setTitle(context.getString(title))
                .setAllowedAuthenticators(AUTHENTICATORS)
                .build();
    }

    /** Übersetzt die Antworten des Dialogs; ein Abbruch durch Nutzer oder System ist kein Hinweis wert. */
    @NonNull
    static BiometricPrompt.AuthenticationCallback callback(
            @NonNull final Listener listener
    ) {
        Objects.requireNonNull(listener, "listener");
        return new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(
                    @NonNull final BiometricPrompt.AuthenticationResult result
            ) {
                listener.onUnlocked();
            }

            @Override
            public void onAuthenticationError(
                    final int errorCode,
                    @NonNull final CharSequence errorMessage
            ) {
                final boolean byUser = errorCode == BiometricPrompt.ERROR_USER_CANCELED
                        || errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                        || errorCode == BiometricPrompt.ERROR_CANCELED;
                listener.onNotUnlocked(byUser ? "" : errorMessage);
            }
        };
    }
}
