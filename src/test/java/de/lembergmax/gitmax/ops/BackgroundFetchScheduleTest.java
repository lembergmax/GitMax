package de.lembergmax.gitmax.ops;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.NetworkType;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.testing.WorkManagerTestInitHelper;

import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.storage.AppSettings;

import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** Prüft, was bei WorkManager ankommt: Abstand, Netz und Abbestellen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class BackgroundFetchScheduleTest {

    private final Application app = ApplicationProvider.getApplicationContext();
    private final AppSettings settings = ServiceLocator.from(app).settings();

    @Before
    public void setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app);
    }

    @Test
    public void theChosenIntervalIsScheduledForUnmeteredNetworksOnly() throws Exception {
        settings.setBackgroundFetch(AppSettings.FetchInterval.SIX_HOURS);

        BackgroundFetchSchedule.apply(app, settings);

        final WorkInfo work = scheduled();
        assertEquals(TimeUnit.HOURS.toMillis(6), work.getPeriodicityInfo().getRepeatIntervalMillis());
        assertEquals(NetworkType.UNMETERED, work.getConstraints().getRequiredNetworkType());
        assertTrue(work.getConstraints().requiresBatteryNotLow());
    }

    @Test
    public void mobileDataIsAllowedOnlyWhenItsSwitchIsOnAndWifiOnlyIsOff() throws Exception {
        settings.setBackgroundFetch(AppSettings.FetchInterval.HOURLY);
        settings.setBackgroundFetchOnMobileData(true);

        BackgroundFetchSchedule.apply(app, settings);
        assertEquals(NetworkType.CONNECTED, scheduled().getConstraints().getRequiredNetworkType());

        settings.setWifiOnly(true);
        BackgroundFetchSchedule.apply(app, settings);
        assertEquals(NetworkType.UNMETERED, scheduled().getConstraints().getRequiredNetworkType());
    }

    @Test
    public void turningItOffCancelsTheWork() throws Exception {
        settings.setBackgroundFetch(AppSettings.FetchInterval.DAILY);
        BackgroundFetchSchedule.apply(app, settings);
        settings.setBackgroundFetch(AppSettings.FetchInterval.OFF);

        BackgroundFetchSchedule.apply(app, settings);

        assertEquals(WorkInfo.State.CANCELLED, scheduled().getState());
    }

    private WorkInfo scheduled() throws Exception {
        final List<WorkInfo> all = WorkManager.getInstance(app)
                .getWorkInfosForUniqueWork(BackgroundFetchSchedule.WORK_NAME).get();
        assertEquals(1, all.size());
        return all.get(0);
    }
}
