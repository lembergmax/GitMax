package de.lembergmax.gitmax.ui.lock;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * Steht für den Dialog des Systems: merkt sich, was gezeigt wurde, und lässt den Test antworten. Wie beim echten Dialog gilt der
 * zuletzt angelegte Empfänger.
 */
public final class FakeUnlockPrompts implements UnlockPrompts {

    private final List<Integer> shown = new ArrayList<>();
    private Listener listener;

    @NonNull
    @Override
    public Prompt create(
            @NonNull final FragmentActivity host,
            @NonNull final Listener newListener
    ) {
        return prompt(newListener);
    }

    @NonNull
    @Override
    public Prompt create(
            @NonNull final Fragment host,
            @NonNull final Listener newListener
    ) {
        return prompt(newListener);
    }

    /** Die Titel aller gezeigten Abfragen, älteste zuerst. */
    public List<Integer> shown() {
        return shown;
    }

    public void succeed() {
        listener.onUnlocked();
    }

    public void cancel() {
        listener.onNotUnlocked("");
    }

    public void fail(
            final String message
    ) {
        listener.onNotUnlocked(message);
    }

    private Prompt prompt(
            final Listener newListener
    ) {
        listener = newListener;
        return shown::add;
    }
}
