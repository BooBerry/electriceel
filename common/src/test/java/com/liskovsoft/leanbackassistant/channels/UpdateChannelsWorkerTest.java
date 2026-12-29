package com.liskovsoft.leanbackassistant.channels;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.Application;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.content.res.Configuration;
import android.media.tv.TvContract;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;

import androidx.work.Data;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.WorkerParameters;
import androidx.work.impl.WorkManagerImpl;

import com.liskovsoft.leanbackassistant.channels.ChannelsProviderProgressTest.FakeTvProvider;
import com.liskovsoft.leanbackassistant.media.AccountChannels;
import com.liskovsoft.leanbackassistant.media.ClipService;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.reactivex.plugins.RxJavaPlugins;
import io.reactivex.schedulers.Schedulers;
import kotlin.coroutines.EmptyCoroutineContext;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * electriceel #271: when the home screen channels are updated, besides the periodic updates. The module has no tests of its own: here, in
 * its package.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UpdateChannelsWorkerTest {
    private static final String PERIODIC_WORK_NAME = "Update channels";
    /**
     * WorkManager's own: its database isn't used on the main thread. One thing after another: what was enqueued is there when it's asked.
     */
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private Application mContext;
    /**
     * The updates made: each reads the accounts once
     */
    private int mUpdates;
    private List<AccountChannels> mAccounts = Collections.singletonList(new AccountChannels(null, "first", null, Collections.emptyMap(),
            Collections.singleton(ClipService.SUBSCRIPTIONS_PROVIDER_ID)));

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        RxJavaPlugins.setIoSchedulerHandler(scheduler -> Schedulers.trampoline());

        // Its row fails before its videos are asked for: no request is made
        Robolectric.setupContentProvider(FakeTvProvider.class, TvContract.AUTHORITY).mIsFailing = true;

        // The system tells of it (see HomeScreenPlaylistsData#isSupported)
        ProviderInfo tvProvider = new ProviderInfo();
        tvProvider.packageName = "com.android.providers.tv";
        tvProvider.name = "com.android.providers.tv.TvProvider";
        tvProvider.authority = TvContract.AUTHORITY;
        Shadows.shadowOf(mContext.getPackageManager()).addOrUpdateProvider(tvProvider);

        ClipService.setChannelsSource(() -> {
            mUpdates++;
            return mAccounts;
        });

        resetWorkManager();
        WorkManager.initialize(mContext, new androidx.work.Configuration.Builder().setExecutor(mExecutor).setTaskExecutor(mExecutor).build());
        UpdateChannelsWorker.resetForTesting();
        ReflectionHelpers.setStaticField(UpdateChannelsTrigger.class, "sShownActivities", 0);
        setTvOn(true);
        setInBackground();
    }

    @After
    public void tearDown() {
        RxJavaPlugins.setIoSchedulerHandler(null);
        ClipService.setChannelsSource(null);
        GlobalPreferences.instance(mContext).setChannelsServiceEnabled(true);
        resetWorkManager();
        mExecutor.shutdownNow();
        UpdateChannelsWorker.resetForTesting();
    }

    @Test
    public void theyreUpdatedAsTheAppIsLeft() {
        UpdateChannelsTrigger.install(mContext);
        ActivityController<Activity> first = Robolectric.buildActivity(Activity.class).create().start().resume();
        assertNull("not while it's shown", getSoonDelayMs());

        // The next one starts before the one it covers is stopped
        ActivityController<Activity> second = Robolectric.buildActivity(Activity.class).create().start().resume();
        first.pause().stop();
        assertNull("still shown", getSoonDelayMs());

        second.pause().stop();
        assertEquals(UpdateChannelsTrigger.LEFT_DELAY_MS, (long) getSoonDelayMs());
    }

    @Test
    public void anActivityMadeAgainIsNotTheAppLeft() {
        UpdateChannelsTrigger.install(mContext);
        ActivityController<Activity> activity = Robolectric.buildActivity(Activity.class).create().start().resume();

        Configuration configuration = new Configuration(mContext.getResources().getConfiguration());
        configuration.fontScale = 2;
        activity.configurationChange(configuration);
        assertNull(getSoonDelayMs());

        activity.pause().stop();
        assertEquals(UpdateChannelsTrigger.LEFT_DELAY_MS, (long) getSoonDelayMs());
    }

    @Test
    public void theyreUpdatedAsTheTvIsTurnedOn() {
        UpdateChannelsTrigger.install(mContext);

        mContext.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals(UpdateChannelsTrigger.SCREEN_ON_DELAY_MS, (long) getSoonDelayMs());
    }

    /**
     * WorkManager's periodic work is every 15 minutes at most
     */
    @Test
    public void eachUpdateEnqueuesTheNextOne() {
        runSoon();

        assertEquals(1, mUpdates);
        assertEquals(UpdateChannelsWorker.POLL_INTERVAL_MS, (long) getSoonDelayMs());

        ShadowSystemClock.advanceBy(Duration.ofMillis(UpdateChannelsWorker.POLL_INTERVAL_MS));
        runSoon();

        assertEquals(2, mUpdates);
        assertEquals("one waits at a time", UpdateChannelsWorker.POLL_INTERVAL_MS, (long) getSoonDelayMs());
    }

    @Test
    public void theyreNotUpdatedEveryFewMinutesWithTheTvOff() {
        setTvOn(false);

        runSoon();
        assertEquals(0, mUpdates);
        assertNull(getSoonDelayMs());

        // The periodic one goes on, and starts them again once the TV is on
        runPeriodic();
        assertEquals(1, mUpdates);
        assertNull(getSoonDelayMs());

        setTvOn(true);
        ShadowSystemClock.advanceBy(Duration.ofMinutes(15));
        runPeriodic();
        assertEquals(2, mUpdates);
        assertEquals(UpdateChannelsWorker.POLL_INTERVAL_MS, (long) getSoonDelayMs());
    }

    @Test
    public void theyreNotUpdatedWhileTheAppIsShown() {
        UpdateChannelsTrigger.install(mContext);
        ActivityController<Activity> activity = Robolectric.buildActivity(Activity.class).create().start().resume();

        runSoon();
        assertEquals(0, mUpdates);
        assertNull(getSoonDelayMs());

        activity.pause().stop();
        runSoon();
        assertEquals(1, mUpdates);
    }

    /**
     * No row is chosen: the periodic update finds the first one
     */
    @Test
    public void withNoRowsThereIsNoNextOne() {
        mAccounts = Collections.emptyList();

        runSoon();

        assertEquals(1, mUpdates);
        assertNull(getSoonDelayMs());
    }

    @Test
    public void thePeriodicOneIsntMadeRightAfterAnother() {
        runSoon();
        ShadowSystemClock.advanceBy(Duration.ofMillis(UpdateChannelsWorker.POLL_INTERVAL_MS - 1));
        runPeriodic();
        assertEquals(1, mUpdates);

        ShadowSystemClock.advanceBy(Duration.ofMillis(1));
        runPeriodic();
        assertEquals(2, mUpdates);
    }

    /**
     * E.g. the app opened and left again and again
     */
    @Test
    public void theNextOneWaitsAfterAnUpdate() {
        runSoon();
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10));

        UpdateChannelsWorker.scheduleSoon(mContext, 3_000, true);
        assertEquals(UpdateChannelsWorker.MIN_PAUSE_MS - 10_000, (long) getSoonDelayMs());

        ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
        UpdateChannelsWorker.scheduleSoon(mContext, 3_000, true);
        assertEquals(3_000, (long) getSoonDelayMs());
    }

    @Test
    public void withTheChannelsDisabledNothingIsLeft() {
        UpdateChannelsWorker.scheduleSoon(mContext, 3_000, true);
        GlobalPreferences.instance(mContext).setChannelsServiceEnabled(false);

        runSoon();

        assertEquals(0, mUpdates);
        assertNull("cancelled", getSoonDelayMs());

        UpdateChannelsWorker.scheduleSoon(mContext, 3_000, true);
        assertNull(getSoonDelayMs());
    }

    /**
     * Each test has its own: it's initialized once, for the process
     */
    private static void resetWorkManager() {
        ReflectionHelpers.setStaticField(WorkManagerImpl.class, "sDefaultInstance", null);
        ReflectionHelpers.setStaticField(WorkManagerImpl.class, "sDelegatedInstance", null);
    }

    private void runSoon() {
        run(UpdateChannelsWorker.SOON_WORK_NAME);
    }

    private void runPeriodic() {
        run(PERIODIC_WORK_NAME);
    }

    private void run(String tag) {
        new UpdateChannelsWorker(mContext, new WorkerParameters(UUID.randomUUID(), Data.EMPTY, Collections.singletonList(tag),
                new WorkerParameters.RuntimeExtras(), 0, 0, Runnable::run, EmptyCoroutineContext.INSTANCE, null, null, null, null)).doWork();
    }

    /**
     * @return of the one that waits, null when none does
     */
    private Long getSoonDelayMs() {
        Long result = null;

        try {
            for (WorkInfo work : WorkManager.getInstance(mContext).getWorkInfosForUniqueWork(UpdateChannelsWorker.SOON_WORK_NAME).get()) {
                if (work.getState() == WorkInfo.State.ENQUEUED) {
                    assertNull("one waits at a time", result);
                    result = work.getInitialDelayMillis();
                }
            }
        } catch (Exception e) {
            throw new AssertionError(e);
        }

        return result;
    }

    /**
     * The process, as the periodic update asks (see Helpers#isAppInForeground)
     */
    private void setInBackground() {
        RunningAppProcessInfo process = new RunningAppProcessInfo(mContext.getPackageName(), Process.myPid(), null);
        process.importance = RunningAppProcessInfo.IMPORTANCE_CACHED;
        Shadows.shadowOf(mContext.getSystemService(ActivityManager.class)).setProcesses(Collections.singletonList(process));
    }

    private void setTvOn(boolean isOn) {
        Shadows.shadowOf(mContext.getSystemService(PowerManager.class)).turnScreenOn(isOn);
    }
}
