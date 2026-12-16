package de.lembergmax.gitmax.ui.lock;

import android.app.Activity;
import android.view.View;
import android.view.inspector.WindowInspector;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.lembergmax.gitmax.R;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Verbirgt alles, was eine Activity zeigt: ihren Inhalt und jedes weitere Fenster der App. Dialoge, Bottom-Sheets und
 * Aufklappmenüs sind eigene Fenster und lägen sonst über oder unter einem Sperrbildschirm sichtbar. Nichts wird geschlossen, so
 * bleiben Eingaben erhalten.
 */
final class WindowCurtain {

    /** Wie eine verborgene Ansicht vorher aussah. */
    private record Covered(
            int visibility,
            @Nullable View focused
    ) {
    }

    private final Activity activity;
    private final Map<View, Covered> covered = new LinkedHashMap<>();

    WindowCurtain(
            @NonNull final Activity activity
    ) {
        this.activity = Objects.requireNonNull(activity, "activity");
    }

    /** Verbirgt alles; ein weiterer Aufruf erfasst, was seitdem dazugekommen oder wieder aufgetaucht ist. */
    void draw() {
        final View content = activity.findViewById(android.R.id.content);
        // Der Inhalt behält seinen Platz. Das Fenster der Activity selbst macht Android beim Fortsetzen wieder sichtbar.
        cover(content, View.INVISIBLE);
        final View decor = activity.getWindow().getDecorView();
        for (final View window : WindowInspector.getGlobalWindowViews()) {
            if (window != decor && window.getTag(R.id.tag_lock_window) == null) {
                cover(window, View.GONE);
            }
        }
    }

    /** Zeigt wieder, was {@link #draw()} verborgen hat, samt dem Fokus. */
    void lift() {
        covered.forEach((view, before) -> {
            view.setVisibility(before.visibility());
            if (before.focused() != null) {
                before.focused().requestFocus();
            }
        });
        covered.clear();
    }

    private void cover(
            final View view,
            final int hidden
    ) {
        if (view.getVisibility() == View.VISIBLE) {
            covered.putIfAbsent(view, new Covered(View.VISIBLE, view.findFocus()));
            view.setVisibility(hidden);
        }
    }
}
