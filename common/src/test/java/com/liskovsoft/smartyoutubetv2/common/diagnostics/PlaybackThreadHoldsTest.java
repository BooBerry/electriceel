package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * 8GM3WZN2: a frame drop's record had the main thread's holds only. The playback thread's longest hold in the drops' window is told too.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlaybackThreadHoldsTest {
    private final long[] mNow = {100_000};
    private int mSavedEngine;

    @Before
    public void setUp() {
        PlaybackThreadHolds.sClock = () -> mNow[0];
        PlaybackThreadHolds.reset();
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).getPlayerDataSource();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
    }

    @After
    public void tearDown() {
        PlaybackThreadHolds.sClock = SystemClock::elapsedRealtime;
        PlaybackThreadHolds.reset();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(mSavedEngine);
    }

    @Test
    public void theLongestHoldInTheWindowIsTold() throws Exception {
        // 12 s ago, out of the 10 s window: a 900 ms hold
        PlaybackThreadHolds.onProbe(87_100, 88_000);
        // In it: 450 ms, then 20 ms
        PlaybackThreadHolds.onProbe(94_550, 95_000);
        PlaybackThreadHolds.onProbe(98_980, 99_000);

        assertEquals(450L, addDetails(10_000).getDetail("playbackThreadHoldMs"));
        assertEquals(450, PlaybackThreadHolds.getLongestHoldMs(10_000));
        assertEquals(20, PlaybackThreadHolds.getLongestHoldMs(2_000));
        assertEquals(900, PlaybackThreadHolds.getLongestHoldMs(13_000));
    }

    /**
     * A probe that hasn't run yet: the thread is held now, for as long as it's been waiting
     */
    @Test
    public void aHoldGoingOnIsTold() throws Exception {
        PlaybackThreadHolds.onProbe(99_000, 99_010);
        // Posted, not run: see PlaybackThreadHolds#tick
        setPostedAt(98_200);

        assertEquals(1_800L, addDetails(10_000).getDetail("playbackThreadHoldMs"));
        assertEquals(1_800, PlaybackThreadHolds.getLongestHoldMs(10_000));
    }

    /**
     * Not watched in the window (e.g. a card's preview played): nothing told, not a 0 ms hold
     */
    @Test
    public void nothingWatchedTellsNothing() throws Exception {
        PlaybackThreadHolds.onProbe(50_000, 50_100);

        assertNull(addDetails(10_000).getDetail("playbackThreadHoldMs"));
        assertEquals(-1, PlaybackThreadHolds.getLongestHoldMs(10_000));
    }

    private static PlayerFailure addDetails(long windowMs) {
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS)
                .detail("droppedFrames", 1);
        PlaybackThreadHolds.addDetails(failure, windowMs);

        return failure;
    }

    private static void setPostedAt(long postedAtMs) throws Exception {
        java.lang.reflect.Field field = PlaybackThreadHolds.class.getDeclaredField("sPostedAtMs");
        field.setAccessible(true);
        field.setLong(null, postedAtMs);
    }
}
