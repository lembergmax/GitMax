package de.lembergmax.gitmax.ui.files;

import android.os.Bundle;
import android.view.View;

import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.testing.FragmentScenario;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Taps;

import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.util.List;

/** Gemeinsames der Tests der Dateiansicht: öffnen, auf Zeilen warten, Menüs antippen. */
final class FilesScreens {

    private FilesScreens() {
    }

    static FragmentScenario<FilesFragment> open(
            final File repo,
            final String path
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(FilesFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(FilesFragment.ARG_PATH, path);
        return Screens.launch(FilesFragment.class, arguments);
    }

    /** Die Namen der Zeilen in ihrer Reihenfolge. */
    static List<String> names(
            final View root
    ) {
        return Taps.items(root, R.id.list).stream().map(row -> Taps.text(row, R.id.name)).toList();
    }

    /**
     * Wartet, bis nichts mehr lädt und die Liste genau diese Namen zeigt; der Vergleich der alten und neuen Liste läuft im
     * Hintergrund. Beim Öffnen wird zweimal geladen: Während des zweiten Ladens bliebe etwa der Leerzustand aus.
     */
    static void awaitNames(
            final View root,
            final String... expected
    ) {
        final List<String> wanted = List.of(expected);
        try {
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE && names(root).equals(wanted));
        } catch (final AssertionError timeout) {
            throw new AssertionError("Erwartet " + wanted + ", zu sehen " + names(root), timeout);
        }
    }

    static View row(
            final View root,
            final String name
    ) {
        Screens.await(() -> Taps.item(root, R.id.list, R.id.name, name) != null);
        return Taps.item(root, R.id.list, R.id.name, name);
    }

    static void menu(
            final View root,
            final int item
    ) {
        final Toolbar toolbar = root.findViewById(R.id.toolbar);
        toolbar.getMenu().performIdentifierAction(item, 0);
        ShadowLooper.idleMainLooper();
    }

    /** Öffnet das Menü einer Zeile und wählt den Eintrag mit dieser Beschriftung. */
    static void rowMenu(
            final View root,
            final String name,
            final String label
    ) {
        row(root, name).findViewById(R.id.more).performClick();
        Taps.choose(label);
    }
}
