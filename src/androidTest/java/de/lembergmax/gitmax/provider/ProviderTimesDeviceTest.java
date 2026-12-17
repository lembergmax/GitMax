package de.lembergmax.gitmax.provider;

import static org.junit.Assert.assertEquals;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * GitLab liefert Zeiten mit Zeitzone ({@code +01:00}), GitHub in UTC. Ob {@code java.time} auf dem Gerät beides liest,
 * zeigt kein JVM-Test: Dort liegt ein anderes JDK.
 */
@RunWith(AndroidJUnit4.class)
public final class ProviderTimesDeviceTest {

    @Test
    public void timesWithAnOffsetAreReadLikeUtc() {
        final long utc = BaseProviderClient.parseMillis("2026-12-16T09:00:00Z");

        assertEquals(1_797_411_600_000L, utc);
        assertEquals(utc, BaseProviderClient.parseMillis("2026-12-16T10:00:00+01:00"));
        assertEquals(utc + 500L, BaseProviderClient.parseMillis("2026-12-16T10:00:00.500+01:00"));
    }
}
