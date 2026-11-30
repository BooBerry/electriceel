package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.Looper;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

/**
 * GBA6VF5G #1, 8NVP9A7A #1: a start's health sample ran 1.6 s late and frames dropped after, with nothing telling what held the main
 * thread. The longest message since the source's prepare is told with a health failure.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MainThreadHoldsTest {
    private final long[] mNow = {1_000_000};
    private int mSavedEngine;

    @Before
    public void setUp() {
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).getPlayerDataSource();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
    }

    @After
    public void tearDown() {
        MainThreadHolds.resetForTesting();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(mSavedEngine);
    }

    @Test
    public void theLongestMessageSinceThePrepareIsTold() {
        MainThreadHolds.onPrepare();
        MainThreadHolds.sClock = () -> mNow[0];

        dispatch("Handler (android.view.Choreographer$FrameHandler) {1a2b3c} android.view.Choreographer$FrameDisplayEventReceiver@4d5e6f: 0",
                16);
        dispatch("Handler (android.app.ActivityThread$H) {7a8b9c} null: 159", 1_628);
        dispatch("Handler (android.os.Handler) {aabbcc} com.example.Ticker@1: 0", 40);

        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);
        MainThreadHolds.addDetails(failure);

        assertEquals(1_628L, failure.getDetail("mainThreadHoldMs"));
        assertEquals("Handler (android.app.ActivityThread$H) {7a8b9c} null: 159", failure.getDetail("mainThreadHeldBy"));
    }

    /**
     * Short ones aren't told
     */
    @Test
    public void shortMessagesArentTold() {
        MainThreadHolds.onPrepare();
        MainThreadHolds.sClock = () -> mNow[0];

        dispatch("Handler (android.os.Handler) {aabbcc} com.example.Ticker@1: 0", 40);

        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);
        MainThreadHolds.addDetails(failure);

        assertEquals(null, failure.getDetail("mainThreadHoldMs"));
    }

    /**
     * Another source prepared: the hold of the one before is forgotten
     */
    @Test
    public void aPrepareForgetsTheHoldBefore() {
        MainThreadHolds.onPrepare();
        MainThreadHolds.sClock = () -> mNow[0];
        dispatch("Handler (android.app.ActivityThread$H) {7a8b9c} null: 159", 1_628);

        MainThreadHolds.onPrepare();

        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);
        MainThreadHolds.addDetails(failure);

        assertEquals(null, failure.getDetail("mainThreadHoldMs"));
    }

    /**
     * The looper's lines stop once the watch is over: no printer left for every message after
     */
    @Test
    public void theWatchEnds() {
        MainThreadHolds.onPrepare();

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MainThreadHolds.WATCH_MS + 1));

        // A dispatch the looper would no longer tell: nothing kept
        MainThreadHolds.sClock = () -> mNow[0];
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);
        MainThreadHolds.addDetails(failure);

        assertEquals(null, failure.getDetail("mainThreadHoldMs"));
    }

    private void dispatch(String message, long heldMs) {
        MainThreadHolds.onLine(">>>>> Dispatching to " + message);
        mNow[0] += heldMs;
        MainThreadHolds.onLine("<<<<< Finished to " + message);
    }
}
