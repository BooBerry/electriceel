package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import com.google.android.exoplayer2.C;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LoadHoldsTest {
    private final AtomicLong mNow = new AtomicLong(10_000);
    private int mSavedEngine;

    @Before
    public void setUp() {
        LoadHolds.resetForTesting(mNow::get);
        // Cronet can't load under Robolectric: a failure is made with the engine in use
        mSavedEngine = PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).getPlayerDataSource();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
    }

    @After
    public void tearDown() {
        LoadHolds.resetForTesting(null);
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(mSavedEngine);
    }

    @Test
    public void aHoldLastsTillThePlayerLoadsAgain() {
        LoadHolds.onDecision(true, 0, 0);
        mNow.set(11_000);
        LoadHolds.onDecision(false, 30_000_000, 37_000_000);
        mNow.set(11_500);
        LoadHolds.onDecision(false, 29_500_000, 37_000_000); // the same hold
        mNow.set(12_000);
        LoadHolds.onDecision(true, 1_000_000, 2_000_000);

        List<VideoStart.Stage> holds = LoadHolds.take(10_000, 20_000);

        assertEquals(1, holds.size());
        assertEquals("loading held", holds.get(0).name);
        assertEquals("buffered 30.0 s, 37 MB", holds.get(0).detail);
        assertEquals(11_000, holds.get(0).startMs);
        assertEquals(12_000, holds.get(0).endMs);
    }

    @Test
    public void holdsAreCutToTheStart() {
        mNow.set(11_000);
        LoadHolds.onDecision(false, 0, 0);
        mNow.set(13_000);
        LoadHolds.onDecision(true, 0, 0);
        mNow.set(14_000);
        LoadHolds.onDecision(false, 0, 0); // still going on

        List<VideoStart.Stage> holds = LoadHolds.take(12_000, 15_000);

        assertEquals(2, holds.size());
        assertEquals(12_000, holds.get(0).startMs);
        assertEquals(13_000, holds.get(0).endMs);
        assertEquals(14_000, holds.get(1).startMs);
        assertEquals(15_000, holds.get(1).endMs);
        // Before the start, or too short to see
        assertTrue(LoadHolds.take(9_000, 11_000).isEmpty());
    }

    /**
     * The video before's full buffer held its loading back: prepared with the next one's source, that hold isn't the next start's
     */
    @Test
    public void aPrepareEndsTheHoldsOfTheSourceBefore() {
        mNow.set(11_000);
        LoadHolds.onDecision(false, 37_000_000, 41_000_000);
        mNow.set(12_000);
        LoadHolds.onPrepared();
        mNow.set(12_039);
        LoadHolds.onDecision(true, 0, 0); // the new source's first decision
        mNow.set(12_500);
        LoadHolds.onDecision(false, 0, 1_000_000);
        mNow.set(12_600);
        LoadHolds.onDecision(true, 0, 1_000_000);

        List<VideoStart.Stage> holds = LoadHolds.take(11_990, 13_000);

        assertEquals(1, holds.size());
        assertEquals(12_500, holds.get(0).startMs);
        assertEquals(12_600, holds.get(0).endMs);
        assertEquals("buffered 0.0 s, 1 MB", holds.get(0).detail);
    }

    /**
     * Told the period ended, the player's buffered duration isn't a time
     */
    @Test
    public void aBufferToTheEndIsNotATime() {
        mNow.set(11_000);
        LoadHolds.onDecision(false, Long.MAX_VALUE - 1_000, 13_000_000);
        mNow.set(11_500);
        LoadHolds.onDecision(true, 0, 0);

        assertEquals("buffered to the end, 13 MB", LoadHolds.take(10_000, 12_000).get(0).detail);
    }

    /**
     * KWBGDHPX's 47 held stalls: "loading held" with 5.0-9.8 s buffered, and the 5 s limit under it had to be found in the failure's
     * settings. A stall while it holds says the load control's limits, and how often the hold was let through for a renderer that
     * starved (see TimedLoadControl#isStarvedLoad).
     */
    @Test
    public void aHeldStallSaysTheLimitsAndTheLoadsLetThrough() {
        LoadHolds.onLimits(5_000, 10_000);
        mNow.set(11_000);
        LoadHolds.onDecision(false, 13_381_000, 6_000_000);
        mNow.set(19_000);
        LoadHolds.onDecision(false, 7_692_000, 6_000_000);
        LoadHolds.onStarvedLoad();
        LoadHolds.onStarvedLoad();
        mNow.set(19_713);
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_STALL);

        LoadHolds.addDetails(failure);

        assertEquals(8_713L, failure.getDetail("loadHeldMs"));
        assertEquals(13_381L, failure.getDetail("loadHeldBufferedMs"));
        assertEquals(5_000L, failure.getDetail("loadMinMs"));
        assertEquals(10_000L, failure.getDetail("loadMaxMs"));
        assertEquals(2, failure.getDetail("loadStarvedLoads"));
        // The hold goes on, let through or not: the rules that go by it see it (see ErrorFixerController#checkHeldLoad)
        assertEquals(8_713, LoadHolds.getHeldMs());
        assertEquals("buffered 13.4 s, 6 MB, let through 2 times", LoadHolds.take(10_000, 20_000).get(0).detail);
    }

    /**
     * While it loads, a stall isn't the load control's: its limits aren't told
     */
    @Test
    public void aStallWhileItLoadsHasNoLimits() {
        LoadHolds.onLimits(5_000, 10_000);
        LoadHolds.onDecision(true, 1_000_000, 2_000_000);
        // Nothing holds: nothing to let through
        LoadHolds.onStarvedLoad();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_STALL);

        LoadHolds.addDetails(failure);

        assertEquals(JSONObject.NULL, failure.getDetail("loadHeldMs"));
        assertEquals(JSONObject.NULL, failure.getDetail("loadMinMs"));
        assertEquals(JSONObject.NULL, failure.getDetail("loadMaxMs"));
        assertEquals(JSONObject.NULL, failure.getDetail("loadStarvedLoads"));
    }

    /**
     * With a held stall of a SABR video: whether each track's source told the player its end (see TrackEnds)
     */
    @Test
    public void aHeldStallSaysWhetherEachTrackWasToldItsEnd() {
        TrackEnds.resetForTesting(mNow::get);

        try {
            mNow.set(11_000);
            LoadHolds.onDecision(false, 13_381_000, 6_000_000);
            TrackEnds.onTrackEnd(C.TRACK_TYPE_AUDIO, "duration", 256_300, 256_300);
            mNow.set(19_713);
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_STALL);

            LoadHolds.addDetails(failure);

            assertEquals(false, failure.getDetail("videoEndTold"));
            assertEquals(true, failure.getDetail("audioEndTold"));
            assertEquals("duration", failure.getDetail("audioEndReason"));
            assertEquals(8_713L, failure.getDetail("audioEndToldAgoMs"));
        } finally {
            TrackEnds.resetForTesting(null);
        }
    }

    @Test
    public void keepsTheLastOnes() {
        for (int i = 0; i < LoadHolds.MAX_HOLDS + 3; i++) {
            mNow.set(20_000 + i * 100);
            LoadHolds.onDecision(false, 0, 0);
            mNow.set(20_000 + i * 100 + 50);
            LoadHolds.onDecision(true, 0, 0);
        }

        List<VideoStart.Stage> holds = LoadHolds.take(0, 30_000);

        assertEquals(LoadHolds.MAX_HOLDS, holds.size());
        assertEquals(20_300, holds.get(0).startMs);
    }
}
