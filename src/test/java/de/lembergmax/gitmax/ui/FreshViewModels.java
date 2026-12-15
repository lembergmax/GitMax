package de.lembergmax.gitmax.ui;

import androidx.lifecycle.ViewModelProvider;

import org.junit.rules.ExternalResource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Setzt vor und nach jedem Test den Zwischenspeicher zurück, in dem {@code ViewModelProvider.AndroidViewModelFactory} die erste
 * {@code Application} festhält. Ohne das bekäme der zweite Test eines Robolectric-Laufs ViewModels der Application des ersten:
 * mit deren Warteschlange, deren Einstellungen und deren altem Stand.
 */
public final class FreshViewModels extends ExternalResource {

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
                field.setAccessible(true);
                try {
                    field.set(null, null);
                } catch (final IllegalAccessException impossible) {
                    throw new IllegalStateException(impossible);
                }
            }
        }
    }
}
