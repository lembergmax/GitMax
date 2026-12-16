package de.lembergmax.gitmax.crash;

import androidx.annotation.Nullable;

/**
 * Auf welcher App und welchem Gerät ein Fehler auftrat. Die Werte stehen nur als Text im Protokoll; einzelne dürfen fehlen.
 *
 * @param appVersion     Versionsname der App
 * @param versionCode    Versionsnummer der App
 * @param androidRelease Android-Version
 * @param apiLevel       API-Stufe
 * @param manufacturer   Hersteller des Geräts
 * @param model          Gerätemodell
 */
public record CrashEnvironment(
        @Nullable String appVersion,
        int versionCode,
        @Nullable String androidRelease,
        int apiLevel,
        @Nullable String manufacturer,
        @Nullable String model
) {
}
