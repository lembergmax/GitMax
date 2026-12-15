package de.lembergmax.gitmax.ops;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.KeyValueStore;
import de.lembergmax.gitmax.storage.SharedPreferencesKeyValueStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowConnectivityManager;
import org.robolectric.shadows.ShadowNetworkCapabilities;

/** Prüft „Nur im WLAN“: Gesperrt ist nur, wenn die Einstellung an ist und das aktive Netz gemessen wird. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class AndroidNetworkPolicyTest {

    private final Context context = ApplicationProvider.getApplicationContext();
    private AppSettings settings;
    private ShadowConnectivityManager connectivity;

    @Before
    public void setUp() {
        final KeyValueStore store = new SharedPreferencesKeyValueStore(context, "netz");
        settings = new AppSettings(store);
        connectivity = shadowOf(context.getSystemService(ConnectivityManager.class));
    }

    @Test
    public void everythingIsAllowedWhileTheSwitchIsOff() {
        activeNetwork(false);

        assertTrue(new AndroidNetworkPolicy(context, settings).allowsNow());
    }

    @Test
    public void aMeteredNetworkIsRefusedWhileTheSwitchIsOn() {
        settings.setWifiOnly(true);
        activeNetwork(false);

        assertFalse(new AndroidNetworkPolicy(context, settings).allowsNow());
    }

    @Test
    public void anUnmeteredNetworkIsAllowedWhileTheSwitchIsOn() {
        settings.setWifiOnly(true);
        activeNetwork(true);

        assertTrue(new AndroidNetworkPolicy(context, settings).allowsNow());
    }

    @Test
    public void withoutAnyNetworkTheOperationIsNotRefusedForBeingMetered() {
        settings.setWifiOnly(true);
        connectivity.setActiveNetworkInfo(null);

        assertTrue(new AndroidNetworkPolicy(context, settings).allowsNow());
    }

    private void activeNetwork(
            final boolean unmetered
    ) {
        final ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        final Network network = manager.getActiveNetwork();
        final NetworkCapabilities capabilities = ShadowNetworkCapabilities.newInstance();
        if (unmetered) {
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        } else {
            shadowOf(capabilities).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        }
        connectivity.setNetworkCapabilities(network, capabilities);
    }
}
