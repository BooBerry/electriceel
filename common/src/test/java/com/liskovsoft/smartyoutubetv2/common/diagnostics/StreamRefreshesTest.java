package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class StreamRefreshesTest {
    private final AtomicLong mNow = new AtomicLong(1_000_000);
    private int mSavedEngine;

    @Before
    public void setUp() {
        // FIX (fork): PlayerFailure#create asks for the engine: Cronet can't start again for another test's application
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
        StreamRefreshes.resetForTesting();
        StreamRefreshes.sClock = mNow::get;
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).getPlayerDataSource();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
    }

    @After
    public void tearDown() {
        StreamRefreshes.resetForTesting();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(mSavedEngine);
    }

    /**
     * 3YX0TGGG #3: an enforcement-ID refusal about when the refresh before the streams' expiry was due, and nothing told whether it had
     * run. A failure of the video soon after one tells it, and how it went.
     */
    @Test
    public void aFailureSoonAfterARefreshTellsIt() throws Exception {
        StreamRefreshes.onStart("8v7-7g0LhAU", "WEB_EMBED", StreamRefreshes.TRIGGER_EXPIRY);
        mNow.addAndGet(900);
        StreamRefreshes.onEnd("8v7-7g0LhAU", StreamRefreshes.OUTCOME_PLAYED_ON);
        mNow.addAndGet(25_000);

        PlayerFailure failure = failure();
        StreamRefreshes.addDetails(failure, "8v7-7g0LhAU");
        JSONObject refresh = (JSONObject) failure.getDetail("streamsRefresh");

        assertEquals(25_900, refresh.getLong("agoMs"));
        assertEquals("WEB_EMBED", refresh.getString("client"));
        assertEquals("expiry", refresh.getString("trigger"));
        assertEquals(900, refresh.getLong("ms"));
        assertEquals("played on", refresh.getString("outcome"));
    }

    @Test
    public void oneGoingSaysSo() throws Exception {
        StreamRefreshes.onStart("v", "TV", StreamRefreshes.TRIGGER_RESUME);
        mNow.addAndGet(2_000);

        PlayerFailure failure = failure();
        StreamRefreshes.addDetails(failure, "v");
        JSONObject refresh = (JSONObject) failure.getDetail("streamsRefresh");

        assertTrue(refresh.isNull("ms"));
        assertTrue(refresh.isNull("outcome"));
    }

    @Test
    public void anotherVideosOrAnOldOneIsntTold() {
        StreamRefreshes.onStart("v", "TV", StreamRefreshes.TRIGGER_EXPIRY);
        StreamRefreshes.onEnd("v", StreamRefreshes.OUTCOME_NOT_FETCHED);

        PlayerFailure other = failure();
        StreamRefreshes.addDetails(other, "w");
        assertNull(other.getDetail("streamsRefresh"));

        mNow.addAndGet(StreamRefreshes.TOLD_MS + 1);
        PlayerFailure late = failure();
        StreamRefreshes.addDetails(late, "v");
        assertNull(late.getDetail("streamsRefresh"));
    }

    private static PlayerFailure failure() {
        return PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_ENGINE_ERROR);
    }
}
