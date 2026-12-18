package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;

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

/**
 * How long the video decoder has stood, as its health was sampled: taking no sample, or giving nothing out with its media loaded
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VideoDecoderStateTest {
    private final AtomicLong mNow = new AtomicLong(10_000);
    private int mSavedEngine;

    @Before
    public void setUp() {
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(getContext()).getPlayerDataSource();
        PlayerTweaksData.instance(getContext()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
        VideoDecoderState.resetForTesting(mNow::get);
    }

    @After
    public void tearDown() {
        VideoDecoderState.resetForTesting(null);
        PlayerTweaksData.instance(getContext()).setPlayerDataSource(mSavedEngine);
    }

    /**
     * YB67TAES #3: a reload's kept AV1 decoder took 16 buffers and showed nothing, with 30 s buffered. Nothing out of it since it had
     * its input and the video loaded past the position: counted from the first sample that saw it so.
     */
    @Test
    public void aDecoderWithItsMediaLoadedThatGivesNothingOutStands() {
        VideoDecoderState.onPrepare();
        sample(0, 0, 0, 0);
        mNow.addAndGet(500);
        // Its input taken, the video not loaded past the position yet
        sample(16, 0, 0, 800);
        assertEquals(-1, VideoDecoderState.getNoOutputMs());

        mNow.addAndGet(500);
        sample(16, 0, 0, 30_000);
        assertEquals(0, VideoDecoderState.getNoOutputMs());

        mNow.addAndGet(500);
        sample(16, 0, 0, 30_000);
        mNow.addAndGet(2_500);
        sample(16, 0, 0, 30_000);

        assertEquals(3_000, VideoDecoderState.getNoOutputMs());
    }

    /**
     * D5K48RVN #2: an Allwinner VP9 decoder took 875 buffers and showed no frame. It stands all the same: nothing came out.
     */
    @Test
    public void aDecoderThatGoesOnTakingInputWithNothingOutStandsToo() {
        sample(100, 0, 0, 35_000);
        mNow.addAndGet(2_000);
        sample(500, 0, 0, 35_000);
        mNow.addAndGet(2_000);
        sample(875, 0, 0, 35_000);

        assertEquals(2_000, VideoDecoderState.getNoOutputMs());
        // Its input moved at the last sample
        assertEquals(0, VideoDecoderState.getInputStillMs());
    }

    /**
     * A resume's decoder on its way to the position: the frames it decodes to get there come out, however slowly (MR5Y9GWG: 19-21 ms
     * a 1080p frame). Not one that stands.
     */
    @Test
    public void aDecoderOnItsWayToAPositionDoesntStand() {
        sample(20, 0, 5, 30_000);
        mNow.addAndGet(2_000);
        sample(120, 0, 100, 30_000);
        mNow.addAndGet(2_000);
        sample(220, 0, 200, 30_000);

        assertEquals(-1, VideoDecoderState.getNoOutputMs());
    }

    /**
     * With little of the video loaded past the position, or that not known (e.g. HLS), it may have nothing to take: its media's wait
     */
    @Test
    public void aDecoderWhoseMediaIsntLoadedDoesntStand() {
        sample(16, 0, 0, VideoDecoderState.LOADED_AHEAD_MS - 1);
        mNow.addAndGet(4_000);
        sample(16, 0, 0, VideoDecoderState.LOADED_AHEAD_MS - 1);
        assertEquals(-1, VideoDecoderState.getNoOutputMs());

        mNow.addAndGet(4_000);
        sample(16, 0, 0, -1);
        assertEquals(-1, VideoDecoderState.getNoOutputMs());
    }

    /**
     * A tunneled decoder shows the frames itself: what comes out of it isn't seen, and a resume's catches up unseen
     */
    @Test
    public void aTunneledDecoderIsntToldToStand() {
        VideoDecoderState.onSample(52, 19, 19, 30_000, true, null);
        mNow.addAndGet(4_000);
        VideoDecoderState.onSample(167, 19, 19, 30_000, true, null);

        assertEquals(-1, VideoDecoderState.getNoOutputMs());
    }

    /**
     * A frame out ends it, and what's out of it not being known (the samples of a caller that doesn't tell) never begins it
     */
    @Test
    public void aFrameOutEndsItsStand() {
        sample(16, 0, 0, 30_000);
        mNow.addAndGet(2_000);
        sample(16, 0, 0, 30_000);
        mNow.addAndGet(2_000);
        sample(40, 1, 1, 30_000);
        assertEquals(-1, VideoDecoderState.getNoOutputMs());

        mNow.addAndGet(2_000);
        VideoDecoderState.onSample(40, 1, false, null);
        mNow.addAndGet(2_000);
        VideoDecoderState.onSample(40, 1, false, null);
        assertEquals(-1, VideoDecoderState.getNoOutputMs());
    }

    /**
     * KWBGDHPX #39: OMX.realtek.video.decoder's input stood at 54 buffers from 0.5 s to 8.5 s of the play, 9 frames shown
     */
    @Test
    public void howLongTheDecoderTookNoSampleIsTold() {
        sample(52, 3, 3, 6_000);
        assertEquals(0, VideoDecoderState.getInputStillMs());

        mNow.addAndGet(500);
        sample(54, 9, 9, 6_000);
        mNow.addAndGet(4_000);
        sample(54, 9, 9, 6_000);
        mNow.addAndGet(4_000);
        sample(54, 9, 9, 6_000);

        assertEquals(8_000, VideoDecoderState.getInputStillMs());
    }

    /**
     * Another source (e.g. a reload): the renderer's counts start over, and the time the decoder stood before isn't its
     */
    @Test
    public void aSourcePreparedStartsTheTimesOver() {
        sample(16, 0, 0, 30_000);
        mNow.addAndGet(2_000);
        sample(16, 0, 0, 30_000);
        mNow.addAndGet(5_000);
        sample(16, 0, 0, 30_000);
        assertEquals(7_000, VideoDecoderState.getInputStillMs());
        assertEquals(5_000, VideoDecoderState.getNoOutputMs());

        mNow.addAndGet(1_000);
        VideoDecoderState.onPrepare();
        mNow.addAndGet(500);
        // The same counts, by chance
        sample(16, 0, 0, 30_000);

        assertEquals(500, VideoDecoderState.getInputStillMs());
        assertEquals(-1, VideoDecoderState.getNoOutputMs());
    }

    /**
     * Not sampled, or no count (no video decoder): unknown, not none
     */
    @Test
    public void nothingSampledIsUnknown() {
        assertEquals(-1, VideoDecoderState.getInputStillMs());
        assertEquals(-1, VideoDecoderState.getNoOutputMs());

        sample(-1, -1, -1, -1);
        mNow.addAndGet(2_000);
        sample(-1, -1, -1, -1);

        assertEquals(-1, VideoDecoderState.getInputStillMs());
        assertEquals(-1, VideoDecoderState.getNoOutputMs());
    }

    /**
     * With a stall's details, null when it doesn't stand
     */
    @Test
    public void theTimesAreDetailsOfAStall() {
        sample(16, 0, 0, 30_000);
        mNow.addAndGet(2_000);
        sample(16, 0, 0, 30_000);
        mNow.addAndGet(1_500);
        sample(16, 0, 0, 30_000);
        PlayerFailure stuck = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);

        VideoDecoderState.addDetails(stuck);

        assertEquals(16L, stuck.getDetail("videoInputBuffers"));
        assertEquals(3_500L, stuck.getDetail("videoInputStillMs"));
        // From the first sample that found nothing new out of it
        assertEquals(1_500L, stuck.getDetail("videoNoOutputMs"));

        mNow.addAndGet(500);
        sample(30, 4, 4, 30_000);
        PlayerFailure playing = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);

        VideoDecoderState.addDetails(playing);

        assertEquals(0L, playing.getDetail("videoInputStillMs"));
        assertEquals(JSONObject.NULL, playing.getDetail("videoNoOutputMs"));
    }

    private static void sample(long inputBuffers, long renderedFrames, long outputBuffers, long loadedAheadMs) {
        VideoDecoderState.onSample(inputBuffers, renderedFrames, outputBuffers, loadedAheadMs, false, null);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
