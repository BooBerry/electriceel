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

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Whether each track of a SABR video was told its end. KWBGDHPX's end stalls (#137: at 4:16.0 of 4:16.3, the video renderer not ready,
 * the audio's ready) didn't say that the video's source had never told its end.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TrackEndsTest {
    private final AtomicLong mNow = new AtomicLong(1_000);
    private int mSavedEngine;

    @Before
    public void setUp() {
        TrackEnds.resetForTesting(mNow::get);
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).getPlayerDataSource();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
    }

    @After
    public void tearDown() {
        TrackEnds.resetForTesting(null);
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(mSavedEngine);
    }

    @Test
    public void aTrackToldItsEndSaysWhyAndHowFarShortOfTheDuration() {
        TrackEnds.onTrackEnd(C.TRACK_TYPE_AUDIO, "duration", 256_300, 256_300);
        mNow.set(1_400);
        TrackEnds.onTrackEnd(C.TRACK_TYPE_VIDEO, "no_media", 255_250, 256_300);
        mNow.set(4_000);
        PlayerFailure failure = failure();

        TrackEnds.addDetails(failure);

        assertEquals(true, failure.getDetail("videoEndTold"));
        assertEquals("no_media", failure.getDetail("videoEndReason"));
        assertEquals(2_600L, failure.getDetail("videoEndToldAgoMs"));
        assertEquals(1_050L, failure.getDetail("videoEndShortMs"));
        assertEquals(true, failure.getDetail("audioEndTold"));
        assertEquals("duration", failure.getDetail("audioEndReason"));
        assertEquals(3_000L, failure.getDetail("audioEndToldAgoMs"));
        assertEquals(0L, failure.getDetail("audioEndShortMs"));
    }

    /**
     * The one the player waits for: the other track told its end, this one never did
     */
    @Test
    public void aTrackNeverToldItsEndSaysSoOnceTheOtherWas() {
        TrackEnds.onTrackEnd(C.TRACK_TYPE_AUDIO, "duration", -1, 256_300);
        PlayerFailure failure = failure();

        TrackEnds.addDetails(failure);

        assertEquals(false, failure.getDetail("videoEndTold"));
        assertEquals(JSONObject.NULL, failure.getDetail("videoEndReason"));
        assertEquals(JSONObject.NULL, failure.getDetail("videoEndToldAgoMs"));
        assertEquals(true, failure.getDetail("audioEndTold"));
        // Where its last segment ends wasn't known
        assertEquals(JSONObject.NULL, failure.getDetail("audioEndShortMs"));
    }

    /**
     * Sent back from its end, a track loads again: its end isn't told anymore
     */
    @Test
    public void aTrackThatLoadsAgainIsNotToldItsEnd() {
        TrackEnds.onTrackEnd(C.TRACK_TYPE_VIDEO, "duration", 256_300, 256_300);
        TrackEnds.onTrackEnd(C.TRACK_TYPE_VIDEO, null, -1, -1);
        PlayerFailure failure = failure();

        TrackEnds.addDetails(failure);

        assertEquals(false, failure.getDetail("videoEndTold"));
        assertEquals(JSONObject.NULL, failure.getDetail("videoEndShortMs"));
    }

    /**
     * A DASH source tells nothing, and a source prepared anew starts over: no details. The subtitles' end holds nothing up.
     */
    @Test
    public void nothingIsSaidTillATrackToldAnEnd() {
        TrackEnds.onTrackEnd(C.TRACK_TYPE_TEXT, "duration", 256_300, 256_300);
        PlayerFailure failure = failure();
        TrackEnds.addDetails(failure);
        assertNull(failure.getDetail("videoEndTold"));

        TrackEnds.onTrackEnd(C.TRACK_TYPE_VIDEO, "duration", 256_300, 256_300);
        TrackEnds.onPrepared();
        PlayerFailure next = failure();
        TrackEnds.addDetails(next);

        assertNull(next.getDetail("videoEndTold"));
    }

    private static PlayerFailure failure() {
        return PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_STALL);
    }
}
