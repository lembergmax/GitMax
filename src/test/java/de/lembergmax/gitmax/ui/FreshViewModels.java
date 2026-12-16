package de.lembergmax.gitmax.ui;

import androidx.lifecycle.ViewModelProvider;

import org.junit.rules.ExternalResource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Setzt vor und nach jedem Test zurück, was Bibliotheken über Testgrenzen hinweg statisch festhalten.
 *
 * <ul>
 * <li>{@code ViewModelProvider.AndroidViewModelFactory} merkt sich die erste {@code Application}. Ohne Zurücksetzen bekäme der
 * zweite Test eines Robolectric-Laufs deren ViewModels: mit ihrer Warteschlange, ihren Einstellungen und ihrem alten Stand.</li>
 * <li>Die Snackbar-Verwaltung von Material merkt sich die zuletzt gezeigte Meldung. Stammt sie aus einem früheren Test, verschwindet
 * sie nie mehr, und die nächste wartet hinter ihr: Der Test, der auf sie wartet, scheiterte dann ab und zu.</li>
 * </ul>
 */
public final class FreshViewModels extends ExternalResource {

    private static final String SNACKBAR_MANAGER = "com.google.android.material.snackbar.SnackbarManager";

    @Override
    protected void before() {
        reset();
    }

    @Override
    protected void after() {
        reset();
    }

    private static void reset() {
        for (final Field field : ViewModelProvider.AndroidViewModelFactory.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == ViewModelProvider.AndroidViewModelFactory.class) {
                clear(field);
            }
        }
        try {
            clear(Class.forName(SNACKBAR_MANAGER).getDeclaredField("snackbarManager"));
        } catch (final ClassNotFoundException | NoSuchFieldException changedLibrary) {
            throw new IllegalStateException("The snackbar manager of Material has moved", changedLibrary);
        }
    }

    private static void clear(
            final Field field
    ) {
        field.setAccessible(true);
        try {
            field.set(null, null);
        } catch (final IllegalAccessException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
