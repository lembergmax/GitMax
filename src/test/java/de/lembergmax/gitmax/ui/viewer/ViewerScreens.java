package de.lembergmax.gitmax.ui.viewer;

import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.testing.FragmentScenario;

import de.lembergmax.gitmax.databinding.FragmentFileViewerBinding;
import de.lembergmax.gitmax.ui.Screens;

import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Gemeinsames der Viewer-Tests: Dateien anlegen und nachlesen, den Bildschirm öffnen und sein Menü bedienen. */
final class ViewerScreens {

    private ViewerScreens() {
    }

    static Bundle arguments(
            final File repo,
            final String path
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(FileViewerFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(FileViewerFragment.ARG_PATH, path);
        return arguments;
    }

    static FragmentScenario<FileViewerFragment> open(
            final File repo,
            final String path
    ) {
        return Screens.launch(FileViewerFragment.class, arguments(repo, path));
    }

    static void write(
            final File repo,
            final String path,
            final byte[] content
    ) throws IOException {
        final File file = new File(repo, path);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), content);
    }

    static void write(
            final File repo,
            final String path,
            final String content
    ) throws IOException {
        write(repo, path, content.getBytes(StandardCharsets.UTF_8));
    }

    static byte[] bytes(
            final File repo,
            final String path
    ) {
        try {
            return Files.readAllBytes(new File(repo, path).toPath());
        } catch (final IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    static String disk(
            final File repo,
            final String path
    ) {
        return new String(bytes(repo, path), StandardCharsets.UTF_8);
    }

    static FragmentFileViewerBinding bind(
            final Fragment fragment
    ) {
        return FragmentFileViewerBinding.bind(fragment.requireView());
    }

    /** Wartet, bis der Text der Datei steht; die Untertitelzeile nennt dann ihre Zeilen. */
    static FragmentFileViewerBinding awaitText(
            final Fragment fragment
    ) {
        final FragmentFileViewerBinding binding = bind(fragment);
        Screens.await(() -> binding.toolbar.getSubtitle() != null);
        return binding;
    }

    /** Wartet, bis der Text steht, und schaltet in den Bearbeitungsmodus. */
    static FragmentFileViewerBinding awaitEditor(
            final Fragment fragment
    ) {
        final FragmentFileViewerBinding binding = awaitText(fragment);
        menu(binding, de.lembergmax.gitmax.R.id.action_edit);
        return binding;
    }

    /** Wartet, bis statt eines Textes ein Hinweis (Binärdatei, zu groß, nicht gefunden …) erscheint. */
    static FragmentFileViewerBinding awaitInfo(
            final Fragment fragment
    ) {
        final FragmentFileViewerBinding binding = bind(fragment);
        Screens.await(() -> binding.info.getVisibility() == View.VISIBLE);
        return binding;
    }

    static boolean shows(
            final FragmentFileViewerBinding binding,
            final int item
    ) {
        return binding.toolbar.getMenu().findItem(item).isVisible();
    }

    static boolean enabled(
            final FragmentFileViewerBinding binding,
            final int item
    ) {
        return binding.toolbar.getMenu().findItem(item).isEnabled();
    }

    /** Tippt auf einen sichtbaren Menüeintrag und lässt die Oberfläche nachziehen. */
    static void menu(
            final FragmentFileViewerBinding binding,
            final int item
    ) {
        tap(binding, item);
        ShadowLooper.idleMainLooper();
    }

    /**
     * Tippt auf einen Menüeintrag, ohne den Hauptthread weiterlaufen zu lassen: Rückmeldungen aus dem Hintergrund (etwa das
     * Ergebnis des Speicherns) stehen dann noch aus.
     */
    static void tap(
            final FragmentFileViewerBinding binding,
            final int item
    ) {
        assertTrue("Der Eintrag ist nicht zu sehen", shows(binding, item));
        assertTrue("Der Eintrag lässt sich nicht antippen", binding.toolbar.getMenu().performIdentifierAction(item, 0));
    }

    /** Ersetzt den ganzen Text des Editors, wie eine Eingabe des Nutzers. */
    static void type(
            final FragmentFileViewerBinding binding,
            final String text
    ) {
        binding.code.getText().replace(0, binding.code.length(), text);
    }

    static String editorText(
            final FragmentFileViewerBinding binding
    ) {
        return String.valueOf(binding.code.getText());
    }
}
