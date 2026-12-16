package de.lembergmax.gitmax.widget;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein Repo, wie es das Widget zeigt. Bewusst nur Name und Zähler: Auf dem Startbildschirm steht nichts Vertrauliches.
 *
 * @param path       Ordner des Repos, nur für den Tipp
 * @param name       Ordnername
 * @param changed    geänderte, neue, gelöschte oder in Konflikt stehende Dateien
 * @param ahead      Commits, die noch nicht gepusht sind
 * @param behind     Commits, die noch fehlen
 * @param conflicted ungelöste Konflikte
 */
record WidgetRepo(
        @NonNull String path,
        @NonNull String name,
        int changed,
        int ahead,
        int behind,
        boolean conflicted
) {

    WidgetRepo {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(name, "name");
    }

    /** Ob das Repo ins Widget gehört. */
    boolean hasWork() {
        return conflicted || changed > 0 || ahead > 0 || behind > 0;
    }
}
