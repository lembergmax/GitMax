package de.lembergmax.gitmax.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.RunsOnRobolectric;

import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.Optional;

/** Prüft den Schlüssel-Wert-Speicher auf Basis der SharedPreferences. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class SharedPreferencesKeyValueStoreTest {

    private final Context context = ApplicationProvider.getApplicationContext();

    @Test
    public void aStoredValueIsReadBack() {
        final SharedPreferencesKeyValueStore store = new SharedPreferencesKeyValueStore(context, "test_a");

        store.put("schluessel", "wert");

        assertEquals(Optional.of("wert"), store.get("schluessel"));
    }

    @Test
    public void aMissingKeyIsEmpty() {
        final SharedPreferencesKeyValueStore store = new SharedPreferencesKeyValueStore(context, "test_b");

        assertFalse(store.get("gibt-es-nicht").isPresent());
    }

    @Test
    public void aRemovedValueIsGone() {
        final SharedPreferencesKeyValueStore store = new SharedPreferencesKeyValueStore(context, "test_c");
        store.put("schluessel", "wert");

        store.remove("schluessel");

        assertFalse(store.get("schluessel").isPresent());
    }

    @Test
    public void putOverwritesTheOldValue() {
        final SharedPreferencesKeyValueStore store = new SharedPreferencesKeyValueStore(context, "test_d");
        store.put("schluessel", "alt");

        store.put("schluessel", "neu");

        assertEquals(Optional.of("neu"), store.get("schluessel"));
    }

    @Test
    public void filesAreSeparateStores() {
        final SharedPreferencesKeyValueStore first = new SharedPreferencesKeyValueStore(context, "test_e1");
        final SharedPreferencesKeyValueStore second = new SharedPreferencesKeyValueStore(context, "test_e2");

        first.put("schluessel", "eins");

        assertTrue(first.get("schluessel").isPresent());
        assertFalse(second.get("schluessel").isPresent());
    }

    @Test
    public void anotherInstanceOfTheSameFileSeesTheValue() {
        new SharedPreferencesKeyValueStore(context, "test_f").put("schluessel", "wert");

        assertEquals(Optional.of("wert"), new SharedPreferencesKeyValueStore(context, "test_f").get("schluessel"));
    }
}
