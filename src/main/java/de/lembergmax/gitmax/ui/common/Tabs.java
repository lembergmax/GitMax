package de.lembergmax.gitmax.ui.common;

import android.app.Activity;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;

import com.google.android.material.navigation.NavigationBarView;

import de.lembergmax.gitmax.R;

import java.util.Objects;

/**
 * Wechselt zwischen den Zielen der Navigationsleiste (Lokal, Entdecken, Aktivität, Einstellungen).
 *
 * <p>Ein Sprung aus dem Code muss denselben Weg nehmen wie ein Tipp auf die Leiste. Ein einfaches {@code navigate} legte das
 * Ziel über „Lokal“; beim nächsten Tab-Wechsel merkte sich die Leiste es als Inhalt von „Lokal“ und zeigte es danach bei jedem
 * Tipp auf „Lokal“ wieder, nur die Zurück-Taste kam heraus.</p>
 */
public final class Tabs {

    private Tabs() {
    }

    /** Öffnet das Ziel {@code destinationId} der Leiste so, als hätte der Nutzer es dort angetippt. */
    public static void open(
            @NonNull final Activity activity,
            @IdRes final int destinationId
    ) {
        final NavigationBarView navigation = Objects.requireNonNull(
                activity.findViewById(R.id.navigation), "navigation bar");
        navigation.setSelectedItemId(destinationId);
    }
}
