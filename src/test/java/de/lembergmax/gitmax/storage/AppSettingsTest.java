package de.lembergmax.gitmax.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.LockTimeout;

import org.junit.Test;

/** Prüft Standardwerte, Speichern und das Verhalten bei unlesbaren Werten. */
public final class AppSettingsTest {

    @Test
    public void defaultsAreSystemThemeAndEverythingElseOff() {
        final AppSettings settings = new AppSettings(new MemoryKeyValueStore());

        assertEquals(AppSettings.ThemeMode.SYSTEM, settings.themeMode());
        assertFalse(settings.systemColors());
        assertFalse(settings.wifiOnly());
    }

    @Test
    public void valuesSurviveANewInstanceOnTheSameStore() {
        final MemoryKeyValueStore store = new MemoryKeyValueStore();
        final AppSettings first = new AppSettings(store);
        first.setThemeMode(AppSettings.ThemeMode.DARK);
        first.setSystemColors(true);
        first.setWifiOnly(true);

        final AppSettings second = new AppSettings(store);

        assertEquals(AppSettings.ThemeMode.DARK, second.themeMode());
        assertTrue(second.systemColors());
        assertTrue(second.wifiOnly());
    }

    @Test
    public void switchesCanBeTurnedOffAgain() {
        final AppSettings settings = new AppSettings(new MemoryKeyValueStore());
        settings.setWifiOnly(true);
        settings.setSystemColors(true);

        settings.setWifiOnly(false);
        settings.setSystemColors(false);

        assertFalse(settings.wifiOnly());
        assertFalse(settings.systemColors());
    }

    @Test
    public void theBackgroundFetchIsOffByDefaultAndKeepsItsValues() {
        final MemoryKeyValueStore store = new MemoryKeyValueStore();
        final AppSettings first = new AppSettings(store);
        assertEquals(AppSettings.FetchInterval.OFF, first.backgroundFetch());
        assertFalse(first.backgroundFetchOnMobileData());
        assertEquals(0L, first.lastBackgroundFetchMillis());

        first.setBackgroundFetch(AppSettings.FetchInterval.DAILY);
        first.setBackgroundFetchOnMobileData(true);
        first.setLastBackgroundFetchMillis(123_456L);

        final AppSettings second = new AppSettings(store);
        assertEquals(AppSettings.FetchInterval.DAILY, second.backgroundFetch());
        assertEquals(24, second.backgroundFetch().hours());
        assertTrue(second.backgroundFetchOnMobileData());
        assertEquals(123_456L, second.lastBackgroundFetchMillis());
        second.setBackgroundFetchOnMobileData(false);
        assertFalse(second.backgroundFetchOnMobileData());
    }

    @Test
    public void unreadableBackgroundValuesFallBackToOffAndNever() {
        final MemoryKeyValueStore store = new MemoryKeyValueStore();
        store.put("settings.background_fetch", "WEEKLY");
        store.put("settings.background_fetch_last", "gestern");

        assertEquals(AppSettings.FetchInterval.OFF, new AppSettings(store).backgroundFetch());
        assertEquals(0L, new AppSettings(store).lastBackgroundFetchMillis());
    }

    @Test
    public void unknownThemeFallsBackToSystem() {
        final MemoryKeyValueStore store = new MemoryKeyValueStore();
        store.put("settings.theme", "NEON");

        assertEquals(AppSettings.ThemeMode.SYSTEM, new AppSettings(store).themeMode());
    }

    @Test
    public void theAppLockIsOffByDefaultAndAsksAgainAfterFiveMinutes() {
        final MemoryKeyValueStore store = new MemoryKeyValueStore();
        final AppSettings first = new AppSettings(store);
        assertFalse(first.appLock());
        assertEquals(LockTimeout.FIVE_MINUTES, first.lockTimeout());
        assertFalse(first.appLockLost());

        first.setAppLock(true);
        first.setLockTimeout(LockTimeout.IMMEDIATELY);
        first.setAppLockLost(true);

        final AppSettings second = new AppSettings(store);
        assertTrue(second.appLock());
        assertEquals(LockTimeout.IMMEDIATELY, second.lockTimeout());
        assertTrue(second.appLockLost());
        second.setAppLock(false);
        second.setAppLockLost(false);
        assertFalse(second.appLock());
        assertFalse(second.appLockLost());
    }

    @Test
    public void commitSigningIsOffByDefaultAndKeepsTheChosenKey() {
        final MemoryKeyValueStore store = new MemoryKeyValueStore();
        final AppSettings first = new AppSettings(store);
        assertFalse(first.signCommits());
        assertFalse(first.signingKeyId().isPresent());

        first.setSigningKeyId("key-1");
        first.setSignCommits(true);

        final AppSettings second = new AppSettings(store);
        assertTrue(second.signCommits());
        assertEquals("key-1", second.signingKeyId().orElse(""));
        second.setSignCommits(false);
        assertFalse(second.signCommits());
    }

    @Test
    public void anUnknownLockTimeoutFallsBackToFiveMinutes() {
        final MemoryKeyValueStore store = new MemoryKeyValueStore();
        store.put("settings.app_lock_timeout", "NEVER");

        assertEquals(LockTimeout.FIVE_MINUTES, new AppSettings(store).lockTimeout());
    }
}
