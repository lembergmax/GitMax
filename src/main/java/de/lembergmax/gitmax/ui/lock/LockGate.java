package de.lembergmax.gitmax.ui.lock;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentActivity;

import java.util.Objects;

/**
 * Die Sperre aus Sicht der Activity mit dem Inhalt der App: Solange gesperrt ist, verbirgt sie alles und legt den
 * Sperrbildschirm darüber. Alles, was von außen kommt (Teilen, Kurzbefehle, Benachrichtigungen), darf die Activity erst
 * ausführen, wenn {@link #enter()} {@code true} liefert.
 * <p>
 * Die Activity reicht {@code onStart}, {@code onPostResume}, {@code onStop} und den Fensterfokus weiter.
 */
public final class LockGate {

    private final FragmentActivity activity;
    private final AppLock lock;
    private final WindowCurtain curtain;

    public LockGate(
            @NonNull final FragmentActivity activity,
            @NonNull final AppLock lock
    ) {
        this.activity = Objects.requireNonNull(activity, "activity");
        this.lock = Objects.requireNonNull(lock, "lock");
        this.curtain = new WindowCurtain(activity);
    }

    /** Verbirgt oder zeigt den Inhalt, je nachdem, ob gesperrt ist, und hält ihn aus der Übersicht der letzten Apps heraus. */
    public void cover() {
        activity.setRecentsScreenshotEnabled(!lock.isEnabled());
        if (lock.isLocked()) {
            curtain.draw();
        } else {
            curtain.lift();
        }
    }

    /**
     * Für {@code onPostResume}: Ist gesperrt, öffnet sich der Sperrbildschirm.
     *
     * @return {@code true}, wenn die App benutzt werden darf
     */
    public boolean enter() {
        cover();
        if (lock.isLocked()) {
            activity.startActivity(new Intent(activity, LockActivity.class));
            return false;
        }
        if (lock.claimLostNotice()) {
            LockLostDialogFragment.show(activity.getSupportFragmentManager());
        }
        return true;
    }

    /**
     * Beim Verlassen ist schon alles verborgen: Sonst wäre beim Zurückkommen kurz der Inhalt zu sehen, bevor der
     * Sperrbildschirm liegt. Ist noch nicht wieder gesperrt, hebt {@link #cover()} das vor dem ersten Bild auf.
     */
    public void leave() {
        if (lock.isEnabled() && !activity.isChangingConfigurations()) {
            curtain.draw();
        }
    }

    /** Ein neues Fenster nimmt der Activity den Fokus; taucht es auf, während gesperrt ist, verschwindet es sofort. */
    public void onWindowFocusChanged() {
        if (lock.isLocked()) {
            curtain.draw();
        }
    }
}
