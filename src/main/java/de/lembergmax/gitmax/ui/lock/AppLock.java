package de.lembergmax.gitmax.ui.lock;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import de.lembergmax.gitmax.domain.LockSession;
import de.lembergmax.gitmax.domain.model.LockTimeout;
import de.lembergmax.gitmax.storage.AppSettings;

import java.util.Objects;
import java.util.OptionalLong;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Die App-Sperre des laufenden Prozesses: ob sie eingeschaltet ist und ob gerade entsperrt werden muss. Sie zählt die sichtbaren
 * Activities der App, um zu merken, wann die App verlassen und wann sie wieder geöffnet wird. Eine Drehung oder ein Neuaufbau
 * der Activity zählt nicht als Verlassen.
 * <p>
 * Ohne Bildschirmsperre am Gerät schaltet sich die Sperre selbst aus, damit niemand ausgesperrt bleibt.
 * <p>
 * Alle Aufrufe kommen vom Hauptthread.
 */
public final class AppLock implements Application.ActivityLifecycleCallbacks {

    private static final String STATE_LEFT_AT = "app_lock.left_at";

    private final AppSettings settings;
    private final BooleanSupplier screenLock;
    private final LongSupplier monotonicMillis;
    private LockSession session;
    private UnlockPrompts prompts;
    private int visible;

    /**
     * @param screenLock      ob das Gerät eine Bildschirmsperre hat
     * @param monotonicMillis eine Uhr, die im Schlaf weiterläuft und sich nicht verstellen lässt
     */
    public AppLock(
            @NonNull final AppSettings settings,
            @NonNull final BooleanSupplier screenLock,
            @NonNull final LongSupplier monotonicMillis,
            @NonNull final UnlockPrompts prompts
    ) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.screenLock = Objects.requireNonNull(screenLock, "screenLock");
        this.monotonicMillis = Objects.requireNonNull(monotonicMillis, "monotonicMillis");
        this.session = new LockSession(monotonicMillis);
        this.prompts = Objects.requireNonNull(prompts, "prompts");
    }

    /** Ob die Sperre eingeschaltet ist. Hat das Gerät keine Bildschirmsperre mehr, schaltet sie sich hier aus. */
    public boolean isEnabled() {
        if (!settings.appLock()) {
            return false;
        }
        if (screenLock.getAsBoolean()) {
            return true;
        }
        settings.setAppLock(false);
        settings.setAppLockLost(true);
        return false;
    }

    /** Ob die App jetzt nur den Sperrbildschirm zeigen darf. */
    public boolean isLocked() {
        return isEnabled() && session.isLocked(settings.lockTimeout());
    }

    public boolean deviceHasScreenLock() {
        return screenLock.getAsBoolean();
    }

    public void unlock() {
        session.unlock();
    }

    /** Schaltet die Sperre ein; wer das bestätigt hat, ist entsperrt. */
    public void turnOn() {
        settings.setAppLockLost(false);
        settings.setAppLock(true);
        session.unlock();
    }

    public void turnOff() {
        settings.setAppLock(false);
    }

    @NonNull
    public LockTimeout timeout() {
        return settings.lockTimeout();
    }

    public void setTimeout(
            @NonNull final LockTimeout timeout
    ) {
        settings.setLockTimeout(timeout);
    }

    /** @return {@code true} genau einmal, nachdem sich die Sperre ohne Bildschirmsperre selbst ausgeschaltet hat */
    public boolean claimLostNotice() {
        if (!settings.appLockLost()) {
            return false;
        }
        settings.setAppLockLost(false);
        return true;
    }

    /** Die Oberfläche startet neu (nicht nach einer Drehung oder einem Prozess-Ende): Es wird wieder gefragt. */
    public void startFresh() {
        session.restart();
    }

    /** Merkt im Zustand der Activity, wann die entsperrte App verlassen wurde. */
    public void save(
            @NonNull final Bundle state
    ) {
        final OptionalLong leftAt = session.mark();
        if (leftAt.isPresent()) {
            state.putLong(STATE_LEFT_AT, leftAt.getAsLong());
        }
    }

    /**
     * Übernimmt den gemerkten Stand, wenn Android die App nach einem Prozess-Ende wiederherstellt. Der Zustand einer Activity
     * übersteht weder einen Neustart des Geräts noch das Wegwischen der App.
     */
    public void restore(
            @NonNull final Bundle state
    ) {
        if (state.containsKey(STATE_LEFT_AT)) {
            session.restore(state.getLong(STATE_LEFT_AT));
        }
    }

    @NonNull
    UnlockPrompts prompts() {
        return prompts;
    }

    /** Ersetzt den Dialog des Systems in Tests. */
    @VisibleForTesting
    public void replacePrompts(
            @NonNull final UnlockPrompts replacement
    ) {
        prompts = Objects.requireNonNull(replacement, "replacement");
    }

    /** Stellt in Tests den Stand eines frisch gestarteten Prozesses her: gesperrt, ohne Erinnerung. */
    @VisibleForTesting
    void forgetProcess() {
        session = new LockSession(monotonicMillis);
    }

    @Override
    public void onActivityPreStarted(
            @NonNull final Activity activity
    ) {
        if (visible == 0) {
            session.enter(settings.lockTimeout());
        }
        visible += 1;
    }

    @Override
    public void onActivityStopped(
            @NonNull final Activity activity
    ) {
        visible -= 1;
        if (visible == 0 && !activity.isChangingConfigurations()) {
            session.leave();
        }
    }

    @Override
    public void onActivityCreated(
            @NonNull final Activity activity,
            @Nullable final Bundle savedInstanceState
    ) {
        // Für die Sperre zählt nur, ob etwas zu sehen ist.
    }

    @Override
    public void onActivityStarted(
            @NonNull final Activity activity
    ) {
        // Gezählt wird schon in onActivityPreStarted, bevor die Activity selbst nach der Sperre fragt.
    }

    @Override
    public void onActivityResumed(
            @NonNull final Activity activity
    ) {
        // Für die Sperre zählt nur, ob etwas zu sehen ist.
    }

    @Override
    public void onActivityPaused(
            @NonNull final Activity activity
    ) {
        // Eine pausierte Activity ist noch zu sehen, etwa hinter der Frage nach einer Berechtigung.
    }

    @Override
    public void onActivitySaveInstanceState(
            @NonNull final Activity activity,
            @NonNull final Bundle outState
    ) {
        // Den Stand merkt MainActivity selbst, siehe save().
    }

    @Override
    public void onActivityDestroyed(
            @NonNull final Activity activity
    ) {
        // Für die Sperre zählt nur, ob etwas zu sehen ist.
    }
}
