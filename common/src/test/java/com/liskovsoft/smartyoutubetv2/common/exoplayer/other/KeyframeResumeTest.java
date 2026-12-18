package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A resume goes back to the keyframe before its position only when the decoder would take longer to get there than going back costs
 */
public class KeyframeResumeTest {
    @Before
    public void setUp() {
        KeyframeResume.resetForTesting();
    }

    /**
     * MR5Y9GWG: the TV's AVC decoder took 56 frames 1067 ms to get to a resume's position. Told "319 ms to go" by the usual pace, the
     * next resume of the run is told by the device's own, and goes back to its keyframe.
     */
    @Test
    public void theDevicesPaceToldByAResumeIsTheNextOnesUsual() {
        assertEquals(319, KeyframeResume.getRemainingMs(2_340, 24, 1080, 3, 0));
        assertFalse(KeyframeResume.isWorthIt(2_340, 24, 1080, 3, 0));

        KeyframeResume.onReached(1080, 56, 1_067);

        assertEquals(1_013, KeyframeResume.getRemainingMs(2_340, 24, 1080, 3, 0));
        assertTrue(KeyframeResume.isWorthIt(2_340, 24, 1080, 3, 0));
        // Of its size: a larger video's is its own
        assertEquals(505, KeyframeResume.getRemainingMs(2_340, 24, 2160, 0, 0));
    }

    /**
     * KX3NEPNX: 29 frames took 1588 ms with the first chunk still loading. The least told is the decoder's, and too few frames tell none.
     */
    @Test
    public void aResumeThatWaitedForItsMediaIsntTheDecodersPace() {
        KeyframeResume.onReached(1080, 29, 1_588);
        KeyframeResume.onReached(1080, 60, 300);
        KeyframeResume.onReached(1080, 10, 5_000);

        // 5 ms a frame: the 60 frames of a second
        assertEquals(300, KeyframeResume.getRemainingMs(1_000, 60, 1080, 0, 0));
    }

    /**
     * 6EZTNXBF: a 1080p60 resume 967 ms past its keyframe. Its 58 frames took 320 ms to decode, and going back to the keyframe made it
     * play 282 ms later.
     */
    @Test
    public void aKeyframeTheDecoderGetsFromSoonIsntGoneBackTo() {
        assertEquals(342, KeyframeResume.getRemainingMs(967, 60, 1080, 1, 0));
        assertFalse(KeyframeResume.isWorthIt(967, 60, 1080, 1, 0));
    }

    /**
     * AWHPECZK: a 4K60 resume whose 210 frames took 1661 ms to decode unseen
     */
    @Test
    public void aKeyframeFarBeforeThePositionIsGoneBackTo() {
        assertTrue(KeyframeResume.isWorthIt(3_500, 60, 2160, 1, 0));
        assertTrue(KeyframeResume.isWorthIt(2_000, 60, 1080, 1, 0));
    }

    /**
     * Larger frames take longer each: the same gap is worth it sooner
     */
    @Test
    public void aLargerVideosFramesTakeLonger() {
        assertFalse(KeyframeResume.isWorthIt(1_200, 60, 1080, 0, 0));
        assertTrue(KeyframeResume.isWorthIt(1_200, 60, 2160, 0, 0));
    }

    /**
     * Once the decoder has shown its pace, and decoded long enough for it not to be its opening burst, that's what the rest is told by
     */
    @Test
    public void theDecodersOwnPaceIsGoneBy() {
        // 2 ms a frame over 300 ms: the 150 left take 300 ms
        assertEquals(300, KeyframeResume.getRemainingMs(5_000, 60, 1080, 150, KeyframeResume.MIN_SETTLED_MS));
        assertFalse(KeyframeResume.isWorthIt(5_000, 60, 1080, 150, KeyframeResume.MIN_SETTLED_MS));
        // 20 ms a frame: 1.8 s
        assertTrue(KeyframeResume.isWorthIt(2_000, 60, 1080, 30, 600));
        // Too few frames to tell a pace by: the usual one
        assertEquals(696, KeyframeResume.getRemainingMs(2_000, 60, 1080, 4, 400));
    }

    /**
     * PQY6RA3A JjqlD2ilHPY 11:25:20: an Amlogic box's AVC decoder, 143 frames from the keyframe to a 1080p30 resume's position. Its first
     * frames came out together at 2-3 ms each, the rest took 7-8.6 ms each: told "328 ms to go" (e.g. at 31 frames in 91 ms), it took
     * 989 ms. That soon, a pace faster than the usual one isn't gone by, and the resume goes back to its keyframe at its first decision.
     */
    @Test
    public void aDecodersOpeningBurstIsntItsPace() {
        // By the burst alone the 112 frames left were 2.9 ms each, 329 ms. The usual 6 ms each:
        assertEquals(672, KeyframeResume.getRemainingMs(4_767, 30, 1080, 31, 91));
        assertTrue(KeyframeResume.isWorthIt(4_767, 30, 1080, 31, 91));
        // Just short of settled, still: 60 frames in 299 ms is 5 ms a frame, the usual one is slower
        assertEquals(6f, KeyframeResume.getFrameMs(1080, 60, KeyframeResume.MIN_SETTLED_MS - 1), 0.001f);
        assertEquals(5f, KeyframeResume.getFrameMs(1080, 60, KeyframeResume.MIN_SETTLED_MS), 0.001f);
    }

    /**
     * The pace the device taught is the one the burst is held against: 71 frames in 608 ms there (8.6 ms each, PQY6RA3A 11:19:14), and
     * the next resumes of the run are told by it while the decoder's own may be its burst
     */
    @Test
    public void aBurstIsHeldAgainstThePaceTheDeviceTaught() {
        KeyframeResume.onReached(1080, 71, 608);

        assertEquals(959, KeyframeResume.getRemainingMs(4_767, 30, 1080, 31, 91));
    }

    /**
     * A pace slower than the usual one isn't a burst: it counts as soon as it's shown
     */
    @Test
    public void aPaceSlowerThanTheUsualOneCountsAtOnce() {
        // 8 ms a frame: the 90 left take 720 ms
        assertEquals(720, KeyframeResume.getRemainingMs(2_000, 60, 1080, 30, 240));
        assertTrue(KeyframeResume.isWorthIt(2_000, 60, 1080, 30, 240));
    }

    /**
     * 3ZDV41CQ #1: a tunneled resume at 0:32 with its keyframe 4474 ms before, the picture still for 2.5 s. Tunneled, no frame on the
     * way to the position is seen: the distance alone decides.
     */
    @Test
    public void tunneledAKeyframeASecondOrMoreBeforeIsGoneBackTo() {
        assertTrue(KeyframeResume.isTunneledWorthIt(4_474));
        assertTrue(KeyframeResume.isTunneledWorthIt(KeyframeResume.TUNNELED_MIN_GAP_MS));
        assertFalse(KeyframeResume.isTunneledWorthIt(KeyframeResume.TUNNELED_MIN_GAP_MS - 1));
    }

    /**
     * The decoder went on while the decision waited for the main thread: with nearly all of it decoded, nothing is saved
     */
    @Test
    public void aDecoderNearlyThereIsntGoneBackFrom() {
        assertFalse(KeyframeResume.isWorthIt(2_000, 60, 1080, 115, 600));
        assertEquals(0, KeyframeResume.getRemainingMs(2_000, 60, 1080, 130, 600));
    }

    /**
     * NBFFQG45 G1hi8wvhDjk: an Amlogic box's AV1 decoder gave a 1080p25 resume's first 14 frames at 4.5 ms each, then 13 ms each. Paced
     * by them, 408 ms was told left where 1.3 s was. Too few frames to tell a pace by, the usual one says it's worth going back.
     */
    @Test
    public void aDecodersFirstFramesDontTellItsPace() {
        assertEquals(546, KeyframeResume.getRemainingMs(4_200, 25, 1080, 14, 63));
        assertTrue(KeyframeResume.isWorthIt(4_200, 25, 1080, 14, 63));
    }

    /**
     * A resume not gone back to is asked again once the time told left is up, and a margin
     */
    @Test
    public void aResumeIsAskedAgainOnceTheTimeToldLeftIsUp() {
        assertEquals(408 + KeyframeResume.RECHECK_MARGIN_MS, KeyframeResume.getRecheckDelayMs(408));
        assertEquals(KeyframeResume.RECHECK_MARGIN_MS, KeyframeResume.getRecheckDelayMs(-5));
    }

    /**
     * A video that doesn't tell its frame rate is taken for 30 a second
     */
    @Test
    public void aVideoWithNoFrameRateIsTakenForThirty() {
        assertEquals(360, KeyframeResume.getRemainingMs(2_000, -1, 1080, 0, 0));
        assertTrue(KeyframeResume.isWorthIt(4_000, -1, -1, 0, 0));
    }
}
