package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PlaybackHealthTest {
    /**
     * Where a start is sent to (YHN2G3G9 #1's 20:20)
     */
    private static final long RESUME_MS = 1_220_000;
    private PlaybackHealth mHealth;
    private PlaybackHealth.Sample mSample;
    private final List<String> mFound = new ArrayList<>();

    @Before
    public void setUp() {
        mHealth = new PlaybackHealth();
        mSample = new PlaybackHealth.Sample();
        mSample.attempt = 1;
        mSample.isPlaying = true;
        mSample.hasVideo = true;
        mSample.hasAudio = true;
        mSample.renderedFrames = 0;
        mSample.droppedFrames = 0;
        mFound.clear();
    }

    @Test
    public void noFrameAfterPlayingAWhileIsNoVideo() {
        for (int i = 0; i < 3; i++) {
            tick(2_000, 2_000, 0, 0);
        }

        assertTrue(mFound.isEmpty());

        tick(2_000, 2_000, 0, 0);

        assertEquals(1, mFound.size());
        assertEquals(PlaybackHealth.KIND_NO_VIDEO, mFound.get(0));

        // Once
        tick(2_000, 2_000, 0, 0);
        assertEquals(1, mFound.size());
    }

    /**
     * KWBGDHPX #89: 146 frames shown and none dropped 7 s into a play, reported as no video: the format tried hadn't been told its
     * first frame (none was tracked), while the decoder's count of frames shown went up. A count that rises is a picture. One that
     * stands at what it was is none, and still reported.
     */
    @Test
    public void framesShownMeanwhileAreNotNoVideo() {
        for (int i = 1; i <= 5; i++) {
            tick(2_000, 2_000, i * 30, 0);
        }

        assertTrue(mFound.toString(), mFound.isEmpty());

        // It stops showing any: no video from there
        for (int i = 0; i < 2; i++) {
            tick(2_000, 2_000, 150, 0);
        }

        assertTrue(mFound.toString(), mFound.isEmpty());

        tick(2_000, 2_000, 150, 0);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_NO_VIDEO), mFound);
    }

    /**
     * 7ZBXTZ05: a video format played 2m28s with no surface, the player's screen in front: no picture, and nothing reported it
     */
    @Test
    public void aVideoPlayedWithNoSurfaceInFrontIsNoVideo() {
        mSample.hasVideo = false;
        mSample.hasVideoFormat = true;
        mSample.hasSurface = false;
        mSample.isViewInFront = true;

        for (int i = 0; i < 4; i++) {
            tick(2_000, 2_000, 0, 0);
        }

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_NO_VIDEO), mFound);
    }

    /**
     * Behind another screen, or in the background: nothing to show it on, as wanted
     */
    @Test
    public void aVideoPlayedInTheBackgroundIsnt() {
        mSample.hasVideo = false;
        mSample.hasVideoFormat = true;
        mSample.hasSurface = false;
        mSample.isViewInFront = false;

        for (int i = 0; i < 4; i++) {
            tick(2_000, 2_000, 0, 0);
        }

        assertTrue(mFound.isEmpty());
    }

    @Test
    public void pausedTimeDoesntCount() {
        tick(2_000, 2_000, 0, 0);
        mSample.isPlaying = false;

        for (int i = 0; i < 10; i++) {
            tick(2_000, 0, 0, 0);
        }

        assertTrue(mFound.isEmpty());
    }

    @Test
    public void framesThatStopWhileThePositionMovesAreFrozen() {
        mSample.isVideoRendered = true;
        playPastTheStart();
        // Stuck at 360 frames
        tick(2_000, 2_000, 360, 0);
        tick(2_000, 2_000, 360, 0);
        assertTrue(mFound.isEmpty());
        tick(2_000, 2_000, 360, 0);

        assertEquals(PlaybackHealth.KIND_VIDEO_FROZEN, mFound.get(0));
    }

    /**
     * Its decoder flushed for the freeze (see ErrorFixerController#applyDecoderFlush): the flush's seek keeps the format, and a freeze
     * after it is reported again all the same, counted from the flush, once
     */
    @Test
    public void aFreezeAfterItsDecodersFlushIsReportedAgainOnce() {
        mSample.isVideoRendered = true;
        playPastTheStart();

        for (int i = 0; i < 3; i++) {
            tick(2_000, 2_000, 360, 0);
        }

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_VIDEO_FROZEN), mFound);

        mHealth.onDecoderFlushed();
        // Not the freeze before it, counted on
        tick(2_000, 2_000, 360, 0);
        tick(2_000, 2_000, 360, 0);
        assertEquals(1, mFound.size());
        tick(2_000, 2_000, 360, 0);

        assertEquals(Arrays.asList(PlaybackHealth.KIND_VIDEO_FROZEN, PlaybackHealth.KIND_VIDEO_FROZEN), mFound);

        for (int i = 0; i < 5; i++) {
            tick(2_000, 2_000, 360, 0);
        }

        assertEquals(2, mFound.size());
    }

    @Test
    public void manyDroppedFramesAreReported() {
        mSample.isVideoRendered = true;
        tick(2_000, 2_000, 60, 0);
        tick(2_000, 2_000, 100, 20);
        assertTrue(mFound.isEmpty());
        tick(2_000, 2_000, 140, 45);

        assertEquals(PlaybackHealth.KIND_FRAME_DROPS, mFound.get(0));
    }

    /**
     * FBHSKBXY #1: reported at 2.05x, then 26,998 frames dropped over 41 min at 2.15x with no report
     */
    @Test
    public void dropsAfterASpeedChangeAreReportedAgain() {
        mSample.isVideoRendered = true;
        // The position moves at the speed: one that moves slower crawls (see KIND_CLOCK_CRAWL)
        mHealth.onSpeedChanged(2.05f);
        tick(2_000, 4_100, 60, 0);
        tick(2_000, 4_100, 100, 20);
        tick(2_000, 4_100, 140, 45);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);

        // Once at a speed
        tick(2_000, 4_100, 180, 70);
        mHealth.onSpeedChanged(2.05f);
        tick(2_000, 4_100, 220, 95);
        assertEquals(1, mFound.size());

        mHealth.onSpeedChanged(2.15f);
        // Counted from the end of its catch-up: the drops before aren't in its window
        tick(2_000, 4_300, 260, 100);
        tick(2_000, 4_300, 300, 125);
        tick(2_000, 4_300, 340, 150);
        tick(2_000, 4_300, 380, 175);
        assertEquals(1, mFound.size());
        tick(2_000, 4_300, 420, 200);
        tick(2_000, 4_300, 460, 225);

        assertEquals(Arrays.asList(PlaybackHealth.KIND_FRAME_DROPS, PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * A Fire TV Stick 4K (AFTKRT), VP9 1080p60 from 1x to 2x: 94 of 300 frames dropped in one sample as the decoder caught up to the new
     * pace, 0-9 in each after it. Not frames the codec drops at 2x, neither reported nor told as fewer than that.
     */
    @Test
    public void aCatchUpAfterASpeedChangeIsntFrameDrops() {
        mSample.isVideoRendered = true;
        tick(2_000, 2_000, 2_190, 112);
        tick(2_000, 2_000, 2_310, 112);
        tick(2_000, 2_000, 2_430, 112);

        mHealth.onSpeedChanged(2f);
        tick(2_000, 4_000, 2_672, 132);
        tick(2_000, 4_000, 2_878, 226);
        tick(2_000, 4_000, 3_100, 235);
        tick(2_000, 4_000, 3_340, 235);
        tick(2_000, 4_000, 3_570, 240);
        tick(2_000, 4_000, 3_800, 249);

        assertTrue(mFound.toString(), mFound.isEmpty());
        assertFalse(mHealth.isDropping(20, 0.05));
    }

    /**
     * 6XHEW4RN #1: drops let go for a hold in their window are counted again from there, and reported again if they go on
     */
    @Test
    public void dropsLetGoForAHoldAreReportedAgainIfTheyGoOn() {
        mSample.isVideoRendered = true;
        tick(2_000, 2_000, 60, 0);
        tick(2_000, 2_000, 100, 20);
        tick(2_000, 2_000, 140, 45);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);

        mHealth.onDropsAtHold(mSample.nowMs);
        // Counted from the hold's let-go: the drops before aren't in its window
        tick(2_000, 2_000, 180, 50);
        assertEquals(1, mFound.size());
        tick(2_000, 2_000, 220, 75);
        tick(2_000, 2_000, 260, 100);
        assertEquals(Arrays.asList(PlaybackHealth.KIND_FRAME_DROPS, PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * QERERR7C #1-#2: let go twice 1.1 s apart at the start's catch-up, the only let-go a format was spent, and 45,214 frames dropped at
     * 2x after it with nothing reported. Another let-go within the window is put off till its end, not dropped.
     */
    @Test
    public void aSecondLetGoForAHoldSoonAfterIsPutOffNotDropped() {
        mSample.isVideoRendered = true;
        tick(500, 500, 10, 0);
        tick(500, 500, 15, 40);
        assertEquals(1, mFound.size());

        long firstMs = mSample.nowMs;
        mHealth.onDropsAtHold(firstMs);
        tick(500, 500, 20, 80);
        tick(500, 500, 25, 120);
        assertEquals(2, mFound.size());
        // 1 s after the first: put off
        mHealth.onDropsAtHold(mSample.nowMs);

        // Still reported till the window's end: no third report
        while (mSample.nowMs + 500 < firstMs + PlaybackHealth.DROPS_WINDOW_MS) {
            tick(500, 500, mSample.renderedFrames + 5, mSample.droppedFrames + 40);
        }

        assertEquals(2, mFound.size());

        // Counted again from the window's end, and reported as they go on
        tick(500, 500, mSample.renderedFrames + 5, mSample.droppedFrames + 40);
        tick(500, 500, mSample.renderedFrames + 5, mSample.droppedFrames + 40);
        tick(500, 500, mSample.renderedFrames + 5, mSample.droppedFrames + 40);
        assertEquals(3, mFound.size());
    }

    /**
     * 0PH4WF62 #3: AV1 1080p60 at 2x dropped 572 of 763 frames over 5.3 s at a steady rate, then one sample ran 1079 ms late, and the
     * window was let go as the hold's. Drops that went on before the hold aren't its catch-up.
     */
    @Test
    public void dropsThatWentOnBeforeALateSampleArentTheHolds() {
        mSample.isVideoRendered = true;
        tick(500, 500, 5, 82);
        tick(500, 500, 26, 253);
        tick(500, 500, 47, 313);
        tick(500, 500, 79, 351);
        tick(500, 500, 103, 389);
        mSample.tickLateMs = PlaybackHealth.HOLD_LATE_MS + 79;
        tick(500 + mSample.tickLateMs, 500, 120, 444);
        mSample.tickLateMs = 0;

        assertTrue(mFound.contains(PlaybackHealth.KIND_FRAME_DROPS));
        assertTrue(mHealth.isDropsBefore(mSample.nowMs));
        assertFalse(mHealth.isDropsAtStillOrLate(mSample.nowMs));
    }

    /**
     * MRPMC1GV #3: 54 of 80 frames dropped in the 1.1 s after a switch to 720p60 in the player: its decoder catching up, not drops
     */
    @Test
    public void aFormatSwitchInThePlayerHasItsCatchUp() {
        mSample.isVideoRendered = true;
        tick(2_000, 2_000, 60, 0);
        tick(2_000, 2_000, 120, 0);

        mHealth.onFormatSwitched(true);
        tick(500, 500, 130, 54);
        tick(500, 500, 140, 60);
        tick(500, 500, 170, 60);

        assertTrue(mFound.isEmpty());
    }

    /**
     * CQ4YADYT #1: the position and the picture stood still (0.5 s, then 0.9 s), then 31 frames dropped catching up: the device held
     */
    @Test
    public void dropsAfterTheClockStoodStillSaySo() {
        mSample.isVideoRendered = true;
        tick(500, 500, 15, 0);
        assertFalse(mHealth.isDropsAfterStillClock(mSample.nowMs));
        tick(500, 0, 15, 0);
        tick(500, 500, 30, 0);

        assertTrue(mHealth.isDropsAfterStillClock(mSample.nowMs));
        assertFalse(mHealth.isDropsAfterStillClock(mSample.nowMs + PlaybackHealth.DROPS_WINDOW_MS + 1));
    }

    /**
     * A82ZMX0Z #9-#12: each start's drops came with the main thread held 0.5-1.1 s, and went to FrameDropCodecs as the codec's. A sample
     * HOLD_LATE_MS late in the drops' window says the device held, while the clock went on; one less late doesn't.
     */
    @Test
    public void dropsAfterASampleThatRanLateAreTheDevicesHold() {
        dropAfterALateSample(PlaybackHealth.HOLD_LATE_MS);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertTrue(mHealth.isDropsAtStillOrLate(mSample.nowMs));
        assertFalse(mHealth.isDropsAfterStillClock(mSample.nowMs));

        // Past the drops' window, it's out of it
        for (int i = 1; i <= 6; i++) {
            tick(2_000, 2_000, 36 + i * 60, 40);
        }

        assertFalse(mHealth.isDropsAtStillOrLate(mSample.nowMs));

        setUp();
        dropAfterALateSample(PlaybackHealth.HOLD_LATE_MS - 1);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertFalse(mHealth.isDropsAtStillOrLate(mSample.nowMs));
    }

    /**
     * MGVXCBXR #2, #3: the picture stood still while the clock went on, then the frames it was late for were dropped. A still of
     * STILL_PICTURE_MS in the drops' window says the device held; a shorter one doesn't.
     */
    @Test
    public void dropsAfterAStillPictureAreTheDevicesHold() {
        mSample.isVideoRendered = true;
        tick(500, 500, 15, 0);
        // Still 0.5 s
        tick(500, 500, 15, 0);
        tick(500, 500, 30, 0);
        assertFalse(mHealth.isDropsAtStillOrLate(mSample.nowMs));

        // Still 1 s, then dropped catching up
        tick(500, 500, 30, 0);
        tick(500, 500, 30, 0);
        tick(500, 500, 36, 40);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertTrue(mHealth.isDropsAtStillOrLate(mSample.nowMs));
        // Not the clock's: it went on
        assertFalse(mHealth.isDropsAfterStillClock(mSample.nowMs));
    }

    /**
     * A decoder too slow for the format falls behind, skips to a keyframe, and shows nothing till the next one, again and again: its
     * still pictures aren't a hold, its drops are the codec's. A hold is caught up with one skip.
     */
    @Test
    public void aStillPictureWithSkipsToKeyframesAgainAndAgainIsntAHold() {
        mSample.isVideoRendered = true;
        mSample.droppedToKeyframes = 0;
        tick(500, 500, 15, 0);
        tick(500, 500, 15, 0);
        tick(500, 500, 15, 0);
        // Still 1 s, then one skip to a keyframe
        mSample.droppedToKeyframes = 1;
        tick(500, 500, 20, 20);
        assertTrue(mFound.isEmpty());
        assertTrue(mHealth.isDropsAtStillOrLate(mSample.nowMs));

        // Still 1 s again, and another skip
        tick(500, 500, 20, 20);
        tick(500, 500, 20, 20);
        mSample.droppedToKeyframes = 2;
        tick(500, 500, 25, 50);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertFalse(mHealth.isDropsAtStillOrLate(mSample.nowMs));
        assertFalse(mHealth.isDropsOneSkip());
    }

    /**
     * VW3JXSR4 #1: drops that got no fix went on to the video's end, a kind being reported once a format. Counted again once: reported
     * again if they go on, and no more after that.
     */
    @Test
    public void dropsThatGotNoFixAreCountedAgainOnce() {
        tick(500, 500, 10, 0);
        tick(500, 500, 20, 40);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertFalse(mHealth.isDropsReportedAgain());

        mHealth.onDropsUnfixed();
        tick(500, 500, 30, 80);
        tick(500, 500, 40, 120);
        assertEquals(Arrays.asList(PlaybackHealth.KIND_FRAME_DROPS, PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertTrue(mHealth.isDropsReportedAgain());

        mHealth.onDropsUnfixed();
        tick(500, 500, 50, 160);
        tick(500, 500, 60, 200);
        assertEquals(2, mFound.size());
    }

    /**
     * Fewer of its frames are decoded for the drops (see FrameThinning): counted anew once the decoder caught up, reported again if they
     * go on
     */
    @Test
    public void dropsAfterFramesAreThinnedAreCountedAnew() {
        tick(500, 500, 10, 0);
        tick(500, 500, 20, 40);
        mHealth.onDropsUnfixed();
        assertEquals(1, mFound.size());

        mHealth.onFramesThinned(mSample.nowMs);
        assertFalse(mHealth.isDropsReportedAgain());
        assertFalse(mHealth.isDropping(1, 0));
        // Its catch-up, the frames decoded before
        tick(500, 500, 30, 80);
        assertEquals(1, mFound.size());
        assertFalse(mHealth.isDropping(1, 0));
        // Caught up, then dropping still
        tick(500, 500, 60, 80);
        tick(500, 500, 70, 120);
        assertEquals(Arrays.asList(PlaybackHealth.KIND_FRAME_DROPS, PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * Of the time played, not of a pause in the window
     */
    @Test
    public void theNewPicturesOfTheScreenAreTold() {
        mSample.newPictures = 1_000;
        tick(2_000, 4_000, 100, 0);
        assertEquals(-1, mHealth.getNewPicturesPerSecond(), 0);

        // Under 3 s tells nothing yet
        showNewPictures(90);
        assertEquals(-1, mHealth.getNewPicturesPerSecond(), 0);
        showNewPictures(94);
        assertEquals(47, mHealth.getNewPicturesPerSecond(), 0.01f);

        // Paused for 3 s
        mSample.isPlaying = false;
        tick(3_000, 0, mSample.renderedFrames, mSample.droppedFrames);
        mSample.isPlaying = true;
        tick(10, 0, mSample.renderedFrames, mSample.droppedFrames);
        showNewPictures(92);
        assertEquals(46, mHealth.getNewPicturesPerSecond(), 0.01f);

        // Not known from now on (e.g. a screen whose rate isn't told)
        mSample.newPictures = -1;
        tick(2_000, 4_000, mSample.renderedFrames, mSample.droppedFrames);
        assertEquals(-1, mHealth.getNewPicturesPerSecond(), 0);
    }

    /**
     * A Fire TV Stick 4K held for 0.45 s now and then (by a debugger, as by any hiccup): its screen gets 60 a second but then
     */
    @Test
    public void oneHoldIsntAScreenShortOfNewPictures() {
        mSample.newPictures = 0;
        tick(2_000, 4_000, 100, 0);
        showNewPictures(93);
        showNewPictures(120);
        assertEquals(60, mHealth.getNewPicturesPerSecond(), 0.01f);

        // Over two samples
        showNewPictures(106);
        showNewPictures(107);
        assertEquals(53.5f, mHealth.getNewPicturesPerSecond(), 0.01f);
    }

    /**
     * Faster than 1x, drops are reported once it's known what the screen shows of them, 3 s, not on the first two samples. At 1x, or with
     * nothing told of the screen, as before.
     */
    @Test
    public void dropsAtASpeedWaitForWhatTheScreenShows() {
        mHealth.onSpeedChanged(2f);
        mSample.isVideoRendered = true;
        mSample.newPictures = 0;
        tick(2_000, 4_000, 20, 0);
        mSample.newPictures += 18;
        tick(2_000, 4_000, 40, 200);
        assertTrue(mFound.toString(), mFound.isEmpty());

        mSample.newPictures += 18;
        tick(2_000, 4_000, 60, 400);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertEquals(9, mHealth.getNewPicturesPerSecond(), 0.01f);
    }

    /**
     * 2 s played at 2x with this many
     */
    private void showNewPictures(int newPictures) {
        mSample.newPictures += newPictures;
        tick(2_000, 4_000, mSample.renderedFrames + newPictures, mSample.droppedFrames);
    }

    /**
     * The Sansui's AVC 1080p50 at 1.5x: 81 of 802 frames in 10 s, under what's reported
     */
    @Test
    public void fewerDropsThanReportedAreTold() {
        tick(500, 500, 35, 0);
        tick(500, 500, 68, 4);
        assertFalse(mHealth.isDropping(20, 0.05));

        for (int i = 2; i <= 6; i++) {
            tick(500, 500, 35 + i * 33, i * 4);
        }

        assertTrue(mFound.toString(), mFound.isEmpty());
        assertTrue(mHealth.isDropping(20, 0.05));
        assertFalse(mHealth.isDropping(20, 0.25));
        assertFalse(mHealth.isDropping(25, 0.05));
    }

    /**
     * PQTQ5DCK: the renderer fell behind once and skipped to a keyframe, with next to nothing dropped around it
     */
    @Test
    public void oneSkipWithNothingDroppedAroundItIsOneSkip() {
        mSample.droppedToKeyframes = 0;
        tick(500, 500, 30, 0);
        tick(500, 500, 60, 1);
        mSample.droppedToKeyframes = 1;
        tick(500, 500, 62, 41);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertTrue(mHealth.isDropsOneSkip());
    }

    /**
     * 0PH4WF62 #1: a window of two samples, the second with the skip, after a speed change: nothing tells of the samples around it, not
     * one skip (28,007 frames dropped in the next 6 min, with no fix)
     */
    @Test
    public void aWindowOfTheSkipsSampleAloneIsntOneSkip() {
        mSample.droppedToKeyframes = 0;
        tick(2_000, 2_000, 1_000, 0);
        mHealth.onSpeedChanged(2f);
        tick(2_000, 4_000, 1_891, 279);
        mSample.droppedToKeyframes = 1;
        tick(2_000, 4_000, 1_909, 507);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertFalse(mHealth.isDropsOneSkip());
    }

    /**
     * 6QD5CYSK #1: AVC 1080p60 on a 720p TV dropped frames in every half second from its first, and the last sample of the window had a
     * skip to a keyframe: drops that went on, the skip one more of them
     */
    @Test
    public void aSkipAfterDropsThatWentOnIsntOneSkip() {
        mSample.droppedToKeyframes = 0;
        tick(500, 500, 8, 0);
        tick(500, 500, 14, 32);
        tick(500, 500, 22, 51);
        tick(500, 500, 30, 78);
        mSample.droppedToKeyframes = 1;
        tick(500, 500, 34, 136);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertFalse(mHealth.isDropsOneSkip());
    }

    /**
     * MGVXCBXR #2: no sample for 6.6 s, the main thread held, while its clock ran and its picture stood: taken for a stop, and so for no
     * freeze. A sample that ran late is a gap of the sampling, not of the playing.
     */
    @Test
    public void aSampleThatRanLateIsntAGapInThePlaying() {
        mSample.isVideoRendered = true;
        playPastTheStart();
        mSample.tickLateMs = 4_600;
        tick(6_600, 6_600, 360, 0);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_VIDEO_FROZEN), mFound);

        // The same gap with a sample on time: the player stopped meanwhile (e.g. released, then the video opened again) and asked for
        // its first sample anew (CX17FXZW #12)
        setUp();
        mSample.isVideoRendered = true;
        playPastTheStart();
        mSample.tickLateMs = 0;
        tick(6_600, 6_600, 360, 0);

        assertTrue(mFound.toString(), mFound.isEmpty());
    }

    /**
     * Played at 30 frames a second, then the sample due 0.5 s later ran the given time late, and 40 frames were dropped catching up
     */
    private void dropAfterALateSample(long lateMs) {
        mSample.isVideoRendered = true;
        mSample.tickLateMs = 0;
        tick(500, 500, 15, 0);
        tick(500, 500, 30, 0);
        mSample.tickLateMs = lateMs;
        tick(500 + lateMs, 500 + lateMs, 36, 40);
        mSample.tickLateMs = 0;
    }

    /**
     * MGVXCBXR: 6 plays crawled at 0-30 % of the time played (T0GTIFP6fEs 2.8 s in 10.3 s, rycNQ5MAkxY 3.6 s in 16.7 s) and the user
     * left each with nothing recorded: the freeze rules need the picture standing still. Told once it crawled CRAWL_MS, with how long,
     * how far the position moved and the frames shown. Not of a live stream: its position moves with its window.
     */
    @Test
    public void aClockThatCrawlsIsReported() {
        crawl(false);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_CLOCK_CRAWL), mFound);
        assertEquals(6_000, mHealth.getCrawlMs());
        assertEquals(1_500, mHealth.getCrawlMovedMs());
        assertEquals(36, mHealth.getCrawlFrames());
        assertTrue(mHealth.isCrawlShown());

        // Once
        tick(2_000, 400, 408, 0);
        assertEquals(1, mFound.size());

        setUp();
        crawl(true);
        assertTrue(mFound.toString(), mFound.isEmpty());
    }

    /**
     * MGVXCBXR's 6XaouLDdijk sat 31.7 s at 0:00.0 with no surface: no picture to stand still, and the freeze rules saw nothing. Its
     * crawl is told, the frames of it unknown.
     */
    @Test
    public void aClockThatCrawlsWithNoPictureIsReported() {
        for (int i = 0; i < 10; i++) {
            tick(500, 0, 0, 0);
        }

        assertTrue(mFound.toString(), mFound.isEmpty());

        tick(500, 0, 0, 0);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_CLOCK_CRAWL), mFound);
        assertEquals(PlaybackHealth.CRAWL_MS, mHealth.getCrawlMs());
        assertEquals(0, mHealth.getCrawlMovedMs());
        assertEquals(-1, mHealth.getCrawlFrames());
        assertFalse(mHealth.isCrawlShown());
    }

    /**
     * Past the start, the picture going on and the position moving 0.4-0.6 s a 2 s sample: 6 s of it
     */
    /**
     * F4C1JC2P #1: the TV was in standby, the sample came 650 s late and the position had moved 2.3 s: the process didn't run, nothing
     * crawled, and the time isn't played
     */
    @Test
    public void aSampleMinutesLateIsntAClockThatCrawls() {
        mSample.isVideoRendered = true;
        playPastTheStart();
        mSample.tickLateMs = 650_000;
        tick(652_000, 2_300, 372, 0);
        mSample.tickLateMs = 0;
        tick(2_000, 2_000, 432, 0);

        assertTrue(mFound.toString(), mFound.isEmpty());
        assertEquals(0, mHealth.getCrawlMs());
    }

    private void crawl(boolean isLive) {
        mSample.isVideoRendered = true;
        mSample.isLive = isLive;
        playPastTheStart();
        tick(2_000, 400, 372, 0);
        tick(2_000, 600, 384, 0);
        assertTrue(mFound.toString(), mFound.isEmpty());
        tick(2_000, 500, 396, 0);
    }

    @Test
    public void stallsAgainAndAgainAreReported() {
        mSample.stalls = PlaybackHealth.STALLS;
        mSample.stallMs = PlaybackHealth.STALLS_MIN_MS;
        mSample.recentStalls = PlaybackHealth.STALLS;
        mSample.recentStallMs = PlaybackHealth.STALLS_MIN_MS;
        tick(2_000, 2_000, 0, 0);

        assertTrue(mFound.contains(PlaybackHealth.KIND_STALLS));
    }

    /**
     * 2B79Y46J #2: 3 stalls of 3.1 s in all over 16m29s played, one of them in the last minutes, lowered the video a size. The ones
     * counted are the ones of the last minutes played (see PlaybackHealth#STALLS_WINDOW_MS), not all the format had.
     */
    @Test
    public void stallsFarApartAreNotReported() {
        mSample.playedMs = 989_330;
        mSample.stalls = 3;
        mSample.stallMs = 3_066;
        mSample.longestStallMs = 1_749;
        mSample.longestUnfailedStallMs = 1_749;
        mSample.recentStalls = 1;
        mSample.recentStallMs = 1_749;
        tick(2_000, 2_000, 0, 0);

        assertTrue(mFound.toString(), mFound.isEmpty());

        // Two more within the window: a line that doesn't keep up
        mSample.stalls = 5;
        mSample.stallMs = 5_200;
        mSample.recentStalls = 3;
        mSample.recentStallMs = 3_883;
        tick(2_000, 2_000, 0, 0);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_STALLS), mFound);
    }

    /**
     * ZB3SENJ6: one stall of 12.8 s, under the long buffering's 20 s, and nothing but the attempt's totals told it. Reported once it
     * ended; one under LONG_STALL_MS isn't.
     */
    @Test
    public void oneLongStallIsReported() {
        mSample.stalls = 1;
        mSample.stallMs = 12_799;
        mSample.longestStallMs = PlaybackHealth.LONG_STALL_MS - 1;
        mSample.longestUnfailedStallMs = PlaybackHealth.LONG_STALL_MS - 1;
        tick(2_000, 2_000, 0, 0);
        assertTrue(mFound.isEmpty());

        mSample.longestStallMs = 12_799;
        mSample.longestUnfailedStallMs = 12_799;
        tick(2_000, 2_000, 60, 0);

        assertEquals(PlaybackHealth.KIND_STALLS, mFound.get(0));
    }

    /**
     * 0A4V80D1 #1-#2: a 21.7 s stall got a stall failure at its 20 s, and a "stalls" one 1.7 s later, once it played. One that got a
     * failure of its own isn't reported again.
     */
    @Test
    public void aLongStallThatGotItsOwnFailureIsntReportedAgain() {
        mSample.stalls = 1;
        mSample.stallMs = 21_742;
        mSample.longestStallMs = 21_742;
        mSample.longestUnfailedStallMs = 0;
        tick(2_000, 2_000, 0, 0);

        assertTrue(mFound.isEmpty());
    }

    /**
     * 3 stalls of 9 ms in all: nothing anyone could see
     */
    @Test
    public void stallsTooShortToSeeAreNotReported() {
        mSample.stalls = PlaybackHealth.STALLS;
        mSample.stallMs = 9;
        mSample.recentStalls = PlaybackHealth.STALLS;
        mSample.recentStallMs = 9;
        tick(2_000, 2_000, 0, 0);

        assertTrue(mFound.isEmpty());
    }

    @Test
    public void silenceIsReportedUnlessMuted() {
        mSample.isVideoRendered = true;
        mSample.silentMs = PlaybackHealth.SILENT_MS;
        mSample.isMuted = true;
        tick(2_000, 2_000, 60, 0);
        assertTrue(mFound.isEmpty());

        mSample.isMuted = false;
        tick(2_000, 2_000, 120, 0);
        assertEquals(PlaybackHealth.KIND_AUDIO_SILENT, mFound.get(0));
    }

    @Test
    public void anotherFormatIsCheckedAgain() {
        mSample.stalls = PlaybackHealth.STALLS;
        mSample.stallMs = PlaybackHealth.STALLS_MIN_MS;
        mSample.recentStalls = PlaybackHealth.STALLS;
        mSample.recentStallMs = PlaybackHealth.STALLS_MIN_MS;
        tick(2_000, 2_000, 0, 0);
        mSample.attempt = 2;
        tick(2_000, 2_000, 0, 0);

        assertEquals(2, mFound.size());
    }

    /**
     * 16 s of a 43 minute video's end were silent: the video's, not the stream's
     */
    @Test
    public void aQuietPartOfTheVideoIsNotSilence() {
        mSample.playedMs = 2_578_000;
        mSample.silentMs = PlaybackHealth.SILENT_MS + 1_000;
        tick(2_000, 2_000, 0, 0);
        assertTrue(mFound.isEmpty());
        assertFalse(PlaybackHealth.isSilentFromStart(mSample));

        mSample.silentMs = PlaybackHealth.LONG_SILENT_MS;
        tick(2_000, 2_000, 0, 0);
        assertEquals(PlaybackHealth.KIND_AUDIO_SILENT, mFound.get(0));
        assertFalse(PlaybackHealth.isSilentFromStart(mSample));
    }

    /**
     * VP4G86E9 #1: silent for its first 16 s, then 11 min more of it before another format was tried, which had sound. When the sound
     * came back is what tells a silent intro from a stream with none.
     */
    @Test
    public void theSoundComingBackAfterSilenceIsTold() {
        mSample.playedMs = 16_300;
        mSample.silentMs = PlaybackHealth.SILENT_MS + 800;
        mSample.soundBuffers = 4;
        tick(2_000, 2_000, 480, 0);
        assertEquals(PlaybackHealth.KIND_AUDIO_SILENT, mFound.get(0));
        assertEquals(-1, mHealth.takeSoundBackMs());

        // Still silent
        mSample.playedMs = 18_300;
        mSample.silentMs += 2_000;
        tick(2_000, 2_000, 540, 0);
        assertEquals(-1, mHealth.takeSoundBackMs());

        // A sound decoded
        mSample.playedMs = 20_300;
        mSample.silentMs = 300;
        mSample.soundBuffers = 5;
        tick(2_000, 2_000, 600, 0);
        assertEquals(20_300, mHealth.takeSoundBackMs());

        // Once
        assertEquals(-1, mHealth.takeSoundBackMs());
        mSample.soundBuffers = 9;
        tick(2_000, 2_000, 660, 0);
        assertEquals(-1, mHealth.takeSoundBackMs());
    }

    /**
     * A seek, or another track, starts the silence's count over: no sound was decoded
     */
    @Test
    public void aSeekAfterSilenceIsntTheSoundComingBack() {
        mSample.playedMs = 16_300;
        mSample.silentMs = PlaybackHealth.SILENT_MS + 800;
        mSample.soundBuffers = 4;
        tick(2_000, 2_000, 480, 0);
        assertEquals(PlaybackHealth.KIND_AUDIO_SILENT, mFound.get(0));

        mSample.playedMs = 18_300;
        mSample.silentMs = 0;
        tick(2_000, 2_000, 540, 0);

        assertEquals(-1, mHealth.takeSoundBackMs());
    }

    /**
     * Not reported silent: sound decoded isn't news
     */
    @Test
    public void soundWithoutSilenceReportedIsntTold() {
        mSample.playedMs = 2_000;
        mSample.soundBuffers = 10;
        tick(2_000, 2_000, 60, 0);
        mSample.soundBuffers = 20;
        tick(2_000, 2_000, 120, 0);

        assertEquals(-1, mHealth.takeSoundBackMs());
    }

    @Test
    public void silenceFromTheStartIsTheStreams() {
        mSample.playedMs = PlaybackHealth.SILENT_MS + PlaybackHealth.SILENT_START_SLACK_MS;
        mSample.silentMs = PlaybackHealth.SILENT_MS;
        assertTrue(PlaybackHealth.isSilentFromStart(mSample));

        mSample.playedMs++;
        assertFalse(PlaybackHealth.isSilentFromStart(mSample));
    }

    /**
     * MQF426T1 #1: 1.6 s with sound, then a skip to a silent outro, within the slack: the stream has a sound, the silence is the video's
     */
    @Test
    public void silenceAfterASoundInTheFormatIsntFromTheStart() {
        mSample.playedMs = PlaybackHealth.SILENT_MS + 1_600;
        mSample.silentMs = PlaybackHealth.SILENT_MS;
        assertTrue(PlaybackHealth.isSilentFromStart(mSample));

        mSample.isSoundInAttempt = true;
        assertFalse(PlaybackHealth.isSilentFromStart(mSample));
    }

    /**
     * FDM7WJN5 #1: 13 frames at the start, then the picture stood 8.5 s while the sound played, its decoder taking no sample with 33 s
     * loaded; flushed at 8.8 s, the user gone at 9.2 s. A decoder that takes nothing with plenty loaded stands from 3 s.
     */
    @Test
    public void aStartFreezeWhoseDecoderTakesNothingIsReportedAt3Seconds() {
        mSample.isVideoRendered = true;
        mSample.videoBufferedAheadMs = 33_000;
        mSample.inputBuffers = 40;
        tick(500, 500, 13, 0);

        // Still 3 s, its decoder's count the same from the second sample on: 2.5 s of it
        for (int i = 0; i < 6; i++) {
            tick(500, 500, 13, 0);
        }

        assertTrue(mFound.isEmpty());
        tick(500, 500, 13, 0);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_VIDEO_FROZEN), mFound);
    }

    /**
     * Its decoder takes its samples (e.g. on its way to a keyframe): the start's freeze has its 8 s, as before
     */
    @Test
    public void aStartFreezeWhoseDecoderTakesSamplesHasItsEightSeconds() {
        mSample.isVideoRendered = true;
        mSample.videoBufferedAheadMs = 33_000;
        mSample.inputBuffers = 40;
        tick(500, 500, 13, 0);

        for (int i = 0; i < 14; i++) {
            mSample.inputBuffers += 3;
            tick(500, 500, 13, 0);
        }

        assertTrue(mFound.isEmpty());
    }

    /**
     * As a SHIELD's: the first frame, the sound goes on, about 5 s later the renderer drops all it's late for and goes on
     */
    @Test
    public void aFreezeOfTheStartIsReportedWhenItEnds() {
        mSample.isVideoRendered = true;
        tick(500, 500, 1, 0);

        for (int i = 0; i < 9; i++) {
            tick(500, 500, 1, 0);
        }

        tick(500, 500, 1, 120);
        assertTrue(mFound.isEmpty());

        tick(500, 500, 9, 120);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_START_FROZEN), mFound);
        assertEquals(5_000, mHealth.getStartFrozenMs());
    }

    /**
     * What it dropped to catch up isn't counted again, but it hides nothing dropped later
     */
    @Test
    public void framesDroppedAfterAFreezeOfTheStartAreStillReported() {
        aFreezeOfTheStartIsReportedWhenItEnds();
        assertFalse(mHealth.isStartClockStill());
        mFound.clear();

        tick(500, 500, 21, 120);
        assertTrue(mFound.isEmpty());

        tick(500, 500, 22, 160);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * As a SHIELD's: the audio clock holds the position and the picture about 5 s, then jumps, and the renderer drops what it's late for
     */
    @Test
    public void aClockStillAtTheStartIsAFreezeNotFrameDrops() {
        mSample.isVideoRendered = true;
        tick(500, 0, 1, 0);

        for (int i = 0; i < 8; i++) {
            tick(500, 0, 1, 0);
        }

        assertTrue(mFound.isEmpty());

        tick(500, 4_977, 2, 11);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_START_FROZEN), mFound);
        assertEquals(4_000, mHealth.getStartFrozenMs());
        assertTrue(mHealth.isStartClockStill());

        tick(500, 500, 7, 115);
        tick(500, 500, 9, 132);
        tick(500, 500, 21, 132);
        assertEquals(1, mFound.size());
    }

    /**
     * 9EABRFQF #1, D8W9FGTK #1: the clock stood still 2-4.6 s with no AudioTrack position, the player waiting for its audio to start. A
     * clock held by an AudioTrack that plays (a SHIELD's timestamp) had one.
     */
    @Test
    public void aClockStillWithNoAudioPositionSaysSo() {
        aClockStillAtTheStartIsAFreezeNotFrameDrops();
        assertTrue(mHealth.isClockStillWithoutAudio());

        setUp();
        mFound.clear();
        mSample.audioPlayheadMs = 120;
        aClockStillAtTheStartIsAFreezeNotFrameDrops();
        assertFalse(mHealth.isClockStillWithoutAudio());
    }

    /**
     * 7FNNYDMQ #1, HYWXH932 #4, 94PWHG3P #1: right after a format switched in the player, the clock waited 2.1 s for the new audio with
     * no AudioTrack position: the switch's wait, not a freeze
     */
    @Test
    public void aClockStillWithNoAudioAfterAFormatSwitchIsntAFreeze() {
        mHealth.onFormatSwitched(false);
        mSample.isVideoRendered = true;
        tick(500, 0, 1, 0);

        for (int i = 0; i < 8; i++) {
            tick(500, 0, 1, 0);
        }

        tick(500, 4_977, 2, 11);
        assertTrue(mFound.isEmpty());
    }

    /**
     * MZX5291X #150: at 0:28.5 of a 0:21.7 video, the audio longer, the picture stood on its last frame: not a freeze
     */
    @Test
    public void thePictureStillPastTheVideosEndIsntAFreeze() {
        mSample.isVideoRendered = true;
        mSample.durationMs = 21_700;
        mSample.positionMs = 20_000;
        tick(2_000, 2_000, 480, 0);

        for (int i = 0; i < 5; i++) {
            tick(2_000, 2_000, 519, 0);
        }

        assertTrue(mFound.isEmpty());
    }

    /**
     * 7ZBXTZ05 #2: a static picture's video put out a frame every 0.2-1 s; its next frame held for its time isn't a freeze
     */
    @Test
    public void aFrameHeldForItsTimeIsntAFreeze() {
        mSample.isVideoRendered = true;
        tick(500, 500, 1, 0);
        mSample.nextFrameDueInMs = 300;

        for (int i = 0; i < 10; i++) {
            tick(500, 500, 1, 0);
        }

        tick(500, 500, 2, 0);
        assertTrue(mFound.isEmpty());
    }

    @Test
    public void aClockStillAtTheStartIsThePicturesLongestStill() {
        aClockStillAtTheStartIsAFreezeNotFrameDrops();

        for (int i = 0; i < 12; i++) {
            tick(500, 500, 21 + i * 12, 132);
        }

        PlaybackHealth.StartFrames frames = mHealth.takeStartFrames();

        assertEquals(4_000, frames.longestFrozenMs);
    }

    @Test
    public void framesDroppedAfterAClockStillAreStillReported() {
        aClockStillAtTheStartIsAFreezeNotFrameDrops();
        mFound.clear();

        tick(500, 500, 33, 132);
        tick(500, 500, 34, 172);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * The renderer dropping on and on past what it's late for is frame drops too, once the catch-up has had its most (see
     * PlaybackHealth#CATCH_UP_MAX_MS: still dropping, it goes on past CATCH_UP_MS)
     */
    @Test
    public void dropsThatGoOnPastTheCatchUpAreReported() {
        mSample.isVideoRendered = true;
        tick(500, 0, 1, 0);

        for (int i = 0; i < 8; i++) {
            tick(500, 0, 1, 0);
        }

        tick(500, 4_977, 2, 20);
        mFound.clear();

        // The catch up, all of it dropping
        long playedMs = 500;

        for (; playedMs <= PlaybackHealth.CATCH_UP_MAX_MS; playedMs += 500) {
            tick(500, 500, 2 + playedMs / 500, 20 + playedMs / 500 * 20);
        }

        assertTrue(mFound.isEmpty());

        tick(500, 500, 2 + playedMs / 500, 20 + playedMs / 500 * 20);
        playedMs += 500;
        tick(500, 500, 2 + playedMs / 500, 20 + playedMs / 500 * 20);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * K067TC3S #19: 1440p60 VP9 dropped 44 frames and showed 32 in the 1.35 s after a seek's resume, 12 in the 47 s before. That's its
     * decoder catching up from the new position, not frames it can't keep up with.
     */
    @Test
    public void dropsOfASeeksResumeAreItsCatchUp() {
        resumeAfterAPause(1_500);

        assertTrue(mFound.isEmpty());

        // Dropping on past it is frame drops again
        for (int i = 1; i <= 4; i++) {
            tick(500, 500, 536 + i * 10, 56 + i * 20);
        }

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * JN3YTH6J #1: a live seek's catch-up still dropped 40-50 frames a sample at 2.3 s, the timer ended it, and its next jump to a
     * keyframe was reported as frame drops. Still dropping, it goes on till a sample drops none.
     */
    @Test
    public void aCatchUpStillDroppingGoesOnPastItsTime() {
        seekAndResume();
        long rendered = 480;
        long dropped = 12;

        for (int i = 0; i < 6; i++) {
            rendered += 5;
            dropped += 45;
            tick(500, 500, rendered, dropped);
        }

        // One skip to a keyframe, then none dropped
        tick(500, 500, rendered + 5, dropped + 109);
        tick(500, 500, rendered + 35, dropped + 109);

        for (int i = 1; i <= 10; i++) {
            tick(500, 500, rendered + 35 + i * 30, dropped + 109);
        }

        assertTrue(mFound.toString(), mFound.isEmpty());
    }

    /**
     * Dropping on and on: past CATCH_UP_MAX_MS they're counted, the decoder isn't catching up
     */
    @Test
    public void aCatchUpThatNeverEndsIsFrameDropsPastItsMost() {
        seekAndResume();
        long rendered = 480;
        long dropped = 12;

        for (int i = 0; i < 30; i++) {
            rendered += 5;
            dropped += 25;
            tick(500, 500, rendered, dropped);
        }

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * 671PQG5E #2: the decoder's counters started over mid-play (a new decoder), and it dropped 125 of 154 frames in the 2 s after,
     * reported as frame drops. Its catch-up, as a seek's.
     */
    @Test
    public void aDecoderResetMidPlayIsCaughtUp() {
        mSample.isVideoRendered = true;
        playPastTheStart();
        tick(2_000, 2_000, 0, 0);
        tick(2_011, 2_000, 29, 125);

        for (int i = 1; i <= 6; i++) {
            tick(2_000, 2_000, 29 + i * 50, 125);
        }

        assertTrue(mFound.toString(), mFound.isEmpty());
    }

    /**
     * Played past the start, paused, sent elsewhere, played again: its resume's catch-up begins
     */
    private void seekAndResume() {
        mSample.isVideoRendered = true;
        playPastTheStart();
        tick(2_000, 2_000, 480, 12);
        mHealth.onInterrupted(PlaybackHealth.RESUMED_BY_PAUSE);
        mSample.isPlaying = false;
        tick(1_000, 0, 480, 12);
        mHealth.onSeek(mSample.nowMs, mSample.positionMs, mSample.positionMs + 60_000);
        tick(500, 0, 480, 12);
        mSample.isPlaying = true;
        mHealth.onResumed(mSample.nowMs);
    }

    /**
     * The same drops after a pause with no seek: the decoder had nothing to catch up on
     */
    @Test
    public void dropsOfAPausesResumeAreFrameDrops() {
        resumeAfterAPause(-1);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * FC57NGEA #1: 74 frames dropped in the 0.5 s after a 2 s pause in which the player buffered, 14 in the 5847 before. Its renderers
     * weren't ready: the resume's drops are a catch-up, as a seek's.
     */
    @Test
    public void dropsOfAResumeAfterBufferingInAPauseAreItsCatchUp() {
        resumeAfterAPause(-1, true);

        assertTrue(mFound.toString(), mFound.isEmpty());
    }

    /**
     * Resumed long after the seek (e.g. paused there a while): not its catch-up
     */
    @Test
    public void aResumeLongAfterASeekIsntItsCatchUp() {
        resumeAfterAPause(PlaybackHealth.SEEK_RESUME_MS + 1);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * YHN2G3G9 #1: a start resumed at 20:20 dropped 124 of 136 frames in its first 0.8 s, none in the 10 s after. Its decoder caught up
     * to the position it was sent to, as after a seek's resume.
     */
    @Test
    public void dropsOfAStartSentToAPositionAreItsCatchUp() {
        startDropping(RESUME_MS, true);

        assertTrue(mFound.toString(), mFound.isEmpty());
    }

    /**
     * The same with the seek and the start before the format's first sample (it may come 500 ms after the source was prepared)
     */
    @Test
    public void dropsOfAStartSentToAPositionBeforeItsFirstSampleAreItsCatchUp() {
        startDropping(RESUME_MS, false);

        assertTrue(mFound.toString(), mFound.isEmpty());
    }

    /**
     * The same drops of a start from where it begins: nothing to catch up on
     */
    @Test
    public void dropsOfAStartFromTheBeginningAreFrameDrops() {
        startDropping(-1, true);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertFalse(mHealth.isDropsAfterCatchUp());
    }

    /**
     * A seek of the video before (e.g. left right after one) isn't this start's
     */
    @Test
    public void aSeekBeforeThePrepareIsntTheStartsCatchUp() {
        mHealth.onSeek(mSample.nowMs, 0, RESUME_MS);
        startDropping(-1, true);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
        assertFalse(mHealth.isDropsAfterCatchUp());
    }

    /**
     * EY23XNK9 #1: a 0:40 video, started from 0:00 with no seek, dropped 40 of 91 frames in its first 1.1 s, reported. A video over
     * 6 min with no position saved is sent to 0:00 too (see VideoStateController#restorePosition), a seek ExoPlayer does nothing for,
     * and its same drops were let go. Where it starts, not the video's length, tells.
     */
    @Test
    public void aSeekToWhereItIsIsntTheStartsCatchUp() {
        startDropping(0, true);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_FRAME_DROPS), mFound);
    }

    /**
     * MD8RQZM2 #1: a start resumed at 0:02 (2160p60 AV1) showed no frame and dropped none in its first 571 ms, then dropped 23 by 1.08 s
     * and 75 of 83 by 1.6 s, then 29 more in the 9 s after. Its decoder hadn't put out a frame yet: the sample with nothing new isn't the
     * end of its catch-up.
     */
    @Test
    public void aCatchUpGoesOnWhileItsDecoderPutsOutNothing() {
        mSample.isVideoRendered = true;
        mSample.attempt = 2;
        mHealth.onPrepare();
        mSample.isPlaying = false;
        tick(500, 0, 0, 0);
        mHealth.onSeek(mSample.nowMs, 0, 2_066);
        mSample.positionMs = 2_066;

        mSample.nowMs += 400;
        mSample.isPlaying = true;
        mHealth.onStarted(mSample.nowMs);
        tick(40, 0, 1, 0);
        tick(571, 528, 1, 0);
        tick(513, 529, 3, 23);
        tick(516, 514, 8, 75);

        for (int i = 1; i <= 17; i++) {
            tick(518, 518, 8 + i * 30, 75 + i * 29 / 17);
        }

        assertTrue(mFound.toString(), mFound.isEmpty());
    }

    /**
     * The drops counted from where the catch-up ended went on past it: told, they aren't the catch-up's
     */
    @Test
    public void dropsPastACatchUpAreToldSo() {
        dropsOfASeeksResumeAreItsCatchUp();

        assertTrue(mHealth.isDropsAfterCatchUp());
    }

    /**
     * As YHN2G3G9 #1: prepared at 0:00, sent to a position or not, 124 of 136 frames dropped in the first 0.8 s it plays, then none in
     * 10 s
     *
     * @param sentToMs where it's sent, -1 for nowhere
     * @param isSampledFirst the format's first sample before the seek and the start, else after
     */
    private void startDropping(long sentToMs, boolean isSampledFirst) {
        mSample.isVideoRendered = true;
        mSample.attempt = 2;
        mHealth.onPrepare();
        mSample.isPlaying = false;

        if (isSampledFirst) {
            tick(500, 0, 0, 0);
        } else {
            mSample.nowMs += 500;
        }

        if (sentToMs >= 0) {
            mHealth.onSeek(mSample.nowMs, 0, sentToMs);
        }

        mSample.nowMs += 700;
        mSample.isPlaying = true;
        mHealth.onStarted(mSample.nowMs);
        tick(400, 400, 6, 62);
        tick(400, 400, 12, 124);

        for (int i = 1; i <= 10; i++) {
            tick(1_000, 1_000, 12 + i * 28, 124);
        }
    }

    /**
     * As #19: paused 7.5 s (the window holds little playing), sent elsewhere the given time before it plays again (-1 for not), then
     * 44 dropped and 26 shown in 1.5 s, then none dropped
     */
    private void resumeAfterAPause(long seekBeforeMs) {
        resumeAfterAPause(seekBeforeMs, false);
    }

    /**
     * @param bufferedInPause it buffered while paused (see PlaybackHealth#onBufferingInPause)
     */
    private void resumeAfterAPause(long seekBeforeMs, boolean bufferedInPause) {
        mSample.isVideoRendered = true;
        playPastTheStart();
        tick(2_000, 2_000, 480, 12);

        mHealth.onInterrupted(PlaybackHealth.RESUMED_BY_PAUSE);
        mSample.isPlaying = false;
        long pausedMs = 7_500;

        if (bufferedInPause) {
            mHealth.onBufferingInPause();
        }

        if (seekBeforeMs >= 0) {
            tick(pausedMs - seekBeforeMs, 0, 480, 12);
            mHealth.onSeek(mSample.nowMs, mSample.positionMs, mSample.positionMs + 60_000);
            tick(seekBeforeMs, 0, 480, 12);
        } else {
            tick(pausedMs, 0, 480, 12);
        }

        mSample.isPlaying = true;
        mHealth.onResumed(mSample.nowMs);
        tick(500, 500, 492, 24);
        tick(500, 500, 500, 44);
        tick(500, 500, 506, 56);
        tick(500, 500, 536, 56);
    }

    @Test
    public void aClockStillPastTheStartIsNotAFreezeOfIt() {
        mSample.isVideoRendered = true;
        playPastTheStart();
        tick(2_000, 0, 360, 0);
        tick(2_000, 0, 360, 0);
        tick(2_000, 6_000, 420, 0);

        assertTrue(mFound.isEmpty());
    }

    @Test
    public void aShortClockStillAtTheStartIsNothing() {
        mSample.isVideoRendered = true;
        tick(500, 0, 1, 0);
        tick(500, 0, 1, 0);
        tick(500, 0, 1, 0);
        tick(500, 1_500, 13, 0);

        assertTrue(mFound.isEmpty());
    }

    /**
     * The position and the picture stood still while it played, and never went on (51AQC7FS: 2 frames in 10.4 s after a reload): a
     * freeze of the clock, reported while it lasts, not only when it ends
     */
    @Test
    public void aClockThatStaysStillIsAFreeze() {
        mSample.isVideoRendered = true;
        tick(500, 0, 2, 0);

        for (int i = 0; i < 15; i++) {
            tick(500, 0, 2, 0);
        }

        assertTrue(mFound.isEmpty());

        tick(500, 0, 2, 0);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_VIDEO_FROZEN), mFound);
        assertTrue(mHealth.isClockStuck());
        assertEquals(8_000, mHealth.getClockStillMs());

        tick(500, 0, 2, 0);
        assertEquals(1, mFound.size());
    }

    @Test
    public void aClockThatStaysStillPastTheStartIsAFreeze() {
        mSample.isVideoRendered = true;
        playPastTheStart();

        for (int i = 0; i < 4; i++) {
            tick(2_000, 0, 360, 0);
        }

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_VIDEO_FROZEN), mFound);
        assertTrue(mHealth.isClockStuck());
    }

    /**
     * The picture stood still while the position went on: the renderer's, as before, not the clock's
     */
    @Test
    public void aPictureStillWhileTheClockGoesOnIsntTheClocks() {
        mSample.isVideoRendered = true;
        playPastTheStart();

        for (int i = 0; i < 4; i++) {
            tick(2_000, 2_000, 360, 0);
        }

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_VIDEO_FROZEN), mFound);
        assertFalse(mHealth.isClockStuck());
    }

    @Test
    public void aShortStillPictureAtTheStartIsNothing() {
        mSample.isVideoRendered = true;
        tick(500, 500, 1, 0);
        tick(500, 500, 1, 0);
        tick(500, 500, 1, 0);
        tick(500, 500, 13, 0);

        assertTrue(mFound.isEmpty());
    }

    @Test
    public void aFreezeOfTheStartThatDoesntEndIsFrozen() {
        mSample.isVideoRendered = true;
        tick(500, 500, 1, 0);

        for (int i = 0; i < 15; i++) {
            tick(500, 500, 1, 0);
        }

        assertTrue(mFound.isEmpty());
        tick(500, 500, 1, 0);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_VIDEO_FROZEN), mFound);

        // Reported already: not again when it ends
        tick(500, 500, 9, 0);
        assertEquals(1, mFound.size());
    }

    /**
     * H5B64KBE 11-21 12:00:57: the picture stood still 5.2 s at the start while the position went on, and the user paused. Nothing was
     * reported: the pause started the freeze's count over.
     */
    @Test
    public void aFreezeOfTheStartEndedByAPauseIsReported() {
        mSample.isVideoRendered = true;
        tick(500, 500, 1, 0);

        for (int i = 0; i < 10; i++) {
            tick(500, 500, 1, 0);
        }

        assertTrue(mFound.isEmpty());

        // Paused 200 ms of playing after the sample before
        pause(300, 200, 1);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_START_FROZEN), mFound);
        assertEquals(5_200, mHealth.getStartFrozenMs());
        assertEquals(5_200, mHealth.getPauseFrozenMs());

        // Once, and of that sample only
        mSample.isPlaying = true;
        mSample.isPaused = false;
        tick(500, 0, 1, 0);
        assertEquals(-1, mHealth.getPauseFrozenMs());
        assertEquals(1, mFound.size());
    }

    /**
     * Past the start: frozen 4 s as last sampled, 1.5 s more till the pause
     */
    @Test
    public void aFreezeEndedByAPauseIsReported() {
        mSample.isVideoRendered = true;
        playPastTheStart();
        tick(2_000, 2_000, 360, 0);
        tick(2_000, 2_000, 360, 0);
        assertTrue(mFound.isEmpty());

        pause(1_600, 1_500, 360);
        assertEquals(Collections.singletonList(PlaybackHealth.KIND_VIDEO_FROZEN), mFound);
        assertEquals(5_500, mHealth.getPauseFrozenMs());
        assertFalse(mHealth.isClockStuck());
    }

    /**
     * Buffering isn't the user's doing: the stall is told as one (see FormatAttempts)
     */
    @Test
    public void aFreezeEndedByBufferingIsntReportedAsPaused() {
        mSample.isVideoRendered = true;
        tick(500, 500, 1, 0);

        for (int i = 0; i < 10; i++) {
            tick(500, 500, 1, 0);
        }

        mSample.isPlaying = false;
        tick(300, 200, 1, 0);

        assertTrue(mFound.isEmpty());
    }

    /**
     * A frame was shown before the pause: the freeze ended by itself, as the ones reported when the picture goes on while it plays
     */
    @Test
    public void aFreezeOfTheStartThatEndedBeforeAPauseIsReported() {
        mSample.isVideoRendered = true;
        tick(500, 500, 1, 0);
        tick(500, 500, 1, 0);
        tick(500, 500, 1, 0);
        tick(500, 500, 1, 0);
        tick(500, 500, 1, 0);

        pause(300, 200, 4);

        assertEquals(Collections.singletonList(PlaybackHealth.KIND_START_FROZEN), mFound);
        assertEquals(2_000, mHealth.getStartFrozenMs());
        assertEquals(-1, mHealth.getPauseFrozenMs());
    }

    @Test
    public void framesNotCountedAreNeitherFrozenNorMeasured() {
        // Tunneled: the first frame was shown, the decoder reports no more (see DebugInfoMediaCodecVideoRenderer#isRenderedCountKnown)
        mSample.isVideoRendered = true;

        for (int i = 0; i < 40; i++) {
            tick(500, 500, -1, -1);
        }

        assertTrue(mFound.isEmpty());
        assertNull(mHealth.takeStartFrames());
        assertTrue(mHealth.getStartTrail().isEmpty());
    }

    @Test
    public void onlyTheStartIsSampledClosely() {
        assertEquals(500, mHealth.getTickMs());
        playPastTheStart();
        assertEquals(2_000, mHealth.getTickMs());
    }

    @Test
    public void theStartsFramesAreGivenOnceWhenItHasPlayed() {
        mSample.isVideoRendered = true;
        tick(2_000, 2_000, 1, 0);
        tick(2_000, 2_000, 1, 0);
        tick(2_000, 2_000, 1, 0);
        tick(2_000, 2_000, 40, 120);
        tick(2_000, 2_000, 65, 120);
        assertNull(mHealth.takeStartFrames());

        mSample.droppedToKeyframes = 1;
        tick(2_000, 2_000, 90, 120);

        PlaybackHealth.StartFrames frames = mHealth.takeStartFrames();
        assertEquals(PlaybackHealth.START_MS, frames.playedMs);
        assertEquals(90, frames.renderedFrames);
        assertEquals(120, frames.droppedFrames);
        assertEquals(1, frames.droppedToKeyframes);
        assertEquals(4_000, frames.longestFrozenMs);
        assertNull(mHealth.takeStartFrames());

        tick(2_000, 2_000, 140, 120);
        assertNull(mHealth.takeStartFrames());
    }

    /**
     * Left 4 s in: what it played of its start, once
     */
    @Test
    public void aStartLeftEarlyGivesWhatItPlayed() {
        mSample.videoId = "left";
        mSample.isVideoRendered = true;
        assertNull(mHealth.endStart());

        tick(2_000, 2_000, 1, 0);
        tick(2_000, 2_000, 50, 3);
        tick(2_000, 2_000, 100, 3);

        PlaybackHealth.StartFrames frames = mHealth.endStart();
        assertEquals("left", frames.videoId);
        assertEquals(4_000, frames.playedMs);
        assertEquals(100, frames.renderedFrames);
        assertEquals(3, frames.droppedFrames);
        assertNull(mHealth.endStart());
        assertNull(mHealth.takeStartFrames());
    }

    /**
     * The next video started 2 s into this one: its start goes out with the next one's first sample
     */
    @Test
    public void theNextFormatGivesWhatTheOneBeforePlayedOfItsStart() {
        mSample.videoId = "first";
        tick(2_000, 2_000, 1, 0);
        tick(2_000, 2_000, 50, 0);
        assertNull(mHealth.takeStartFrames());

        mSample.videoId = "next";
        mSample.attempt = 2;
        tick(500, 0, 0, 0);

        PlaybackHealth.StartFrames frames = mHealth.takeStartFrames();
        assertEquals("first", frames.videoId);
        assertEquals(2_000, frames.playedMs);
        assertEquals(50, frames.renderedFrames);
        assertNull(mHealth.takeStartFrames());
    }

    @Test
    public void aStartMeasuredWholeIsntGivenAgainWhenItEnds() {
        tick(2_000, 2_000, 1, 0);

        for (int i = 2; i <= 6; i++) {
            tick(2_000, 2_000, i * 50, 0);
        }

        assertEquals(PlaybackHealth.START_MS, mHealth.takeStartFrames().playedMs);
        assertNull(mHealth.endStart());
    }

    /**
     * With the video's buffer and how late the sample was: T26RECBZ #1 had no row for 2.1 s while its decoder took no input, and it
     * couldn't be told whether there was none to take or the main thread was held up
     */
    @Test
    public void theStartsTrailIsOnlyGivenDuringIt() {
        mSample.inputBuffers = 7;
        mSample.droppedToKeyframes = 1;
        mSample.audioTimestampState = 2;
        mSample.audioPlayheadMs = 480;
        mSample.audioLatencyMs = 20;
        mSample.videoBufferedAheadMs = 30_000;
        mSample.tickLateMs = 1_602;
        tick(500, 500, 3, 2);

        assertEquals(1, mHealth.getStartTrail().size());
        assertArrayEquals(new long[]{0, 500, 3, 2, 7, 1, 2, 480, 20, 30_000, 1_602}, mHealth.getStartTrail().get(0));

        playPastTheStart();
        assertTrue(mHealth.getStartTrail().isEmpty());
    }

    /**
     * The counters are of all the AudioTracks: the start has what they went up by in it, not the video's before
     */
    @Test
    public void theStartsAudioClockIsWhatItWentThroughInIt() {
        mSample.videoId = "video";
        setAudioTotals(2, 0, 5);
        mSample.audioTimestampState = 1;
        mSample.audioLongestHoldMs = 0;
        tick(500, 0, 1, 0);

        mSample.audioLongestHoldMs = 480;
        setAudioTotals(2, 0, 6);
        tick(500, 500, 2, 0);
        mSample.audioTimestampState = 2;
        playPastTheStart();

        PlaybackHealth.StartAudioClock audio = mHealth.takeStartFrames().audioClock;
        assertEquals(2, audio.timestampState);
        assertEquals(0, audio.framesMismatches);
        assertEquals(0, audio.clockMismatches);
        assertEquals(1, audio.holdReleases);
        assertEquals(480, audio.longestHoldMs);
    }

    /**
     * The engine restarted in the start: the new player's counters start over from 0
     */
    @Test
    public void anotherPlayersCountersAddToTheStart() {
        setAudioTotals(3, 1, 2);
        tick(500, 0, 1, 0);
        setAudioTotals(4, 1, 3);
        tick(500, 500, 2, 0);
        setAudioTotals(1, 0, 1);
        tick(500, 500, 3, 0);

        PlaybackHealth.StartAudioClock audio = mHealth.endStart().audioClock;
        assertEquals(2, audio.framesMismatches);
        assertEquals(0, audio.clockMismatches);
        assertEquals(2, audio.holdReleases);
    }

    @Test
    public void aStartWithoutTheAudioClockHasNone() {
        tick(2_000, 2_000, 1, 0);
        tick(2_000, 2_000, 50, 0);

        assertNull(mHealth.endStart().audioClock);
    }

    @Test
    public void playingAgainIsSampledCloselyWithItsTrail() {
        playPastTheStart();
        mHealth.onInterrupted(PlaybackHealth.RESUMED_BY_SEEK);
        mSample.isPlaying = false;
        tick(2_000, 0, 360, 0);
        assertEquals(2_000, mHealth.getTickMs());

        mSample.isPlaying = true;
        mHealth.onResumed(mSample.nowMs + 100);
        mSample.positionMs = 60_000;
        mSample.audioTimestampState = 1;
        tick(100, 0, 361, 0);
        tick(500, 0, 361, 0);

        assertEquals(500, mHealth.getTickMs());
        assertEquals(PlaybackHealth.RESUMED_BY_SEEK, mHealth.getResumedBy());
        assertEquals(2, mHealth.getResumeTrail().size());
        assertArrayEquals(new long[]{0, 60_000, 361, 0, -1, -1, 1, -1, -1, -1, -1}, mHealth.getResumeTrail().get(0));
        assertEquals(500, mHealth.getResumeTrail().get(1)[0]);
        // Past the start, it has none
        assertTrue(mHealth.getStartTrail().isEmpty());

        for (int i = 0; i < 19; i++) {
            tick(500, 500, 362 + i * 12, 0);
        }

        assertEquals(PlaybackHealth.START_MS, mHealth.getResumeTrail().get(mHealth.getResumeTrail().size() - 1)[0]);
        tick(500, 500, 600, 0);
        assertTrue(mHealth.getResumeTrail().isEmpty());
        assertEquals(2_000, mHealth.getTickMs());
    }

    /**
     * A seek makes another AudioTrack: it's what it plays again after, whatever else stopped it meanwhile. A pause goes before buffering.
     */
    @Test
    public void whatItPlaysAgainAfterIsTheMostLikelyToRestartTheClock() {
        mHealth.onInterrupted(PlaybackHealth.RESUMED_BY_PAUSE);
        mHealth.onInterrupted(PlaybackHealth.RESUMED_BY_SEEK);
        mHealth.onInterrupted(PlaybackHealth.RESUMED_BY_BUFFERING);
        mHealth.onResumed(0);
        assertEquals(PlaybackHealth.RESUMED_BY_SEEK, mHealth.getResumedBy());

        mHealth.onInterrupted(PlaybackHealth.RESUMED_BY_BUFFERING);
        mHealth.onInterrupted(PlaybackHealth.RESUMED_BY_PAUSE);
        mHealth.onResumed(0);
        assertEquals(PlaybackHealth.RESUMED_BY_PAUSE, mHealth.getResumedBy());

        mHealth.onResumed(0);
        assertNull(mHealth.getResumedBy());
    }

    /**
     * The first play since the player was prepared is the start, not a resume: what stopped the video before is forgotten
     */
    @Test
    public void theStartEndsTheResumeBefore() {
        tick(500, 500, 1, 0);
        mHealth.onResumed(mSample.nowMs);
        tick(500, 500, 2, 0);
        assertEquals(1, mHealth.getResumeTrail().size());

        mHealth.onInterrupted(PlaybackHealth.RESUMED_BY_PAUSE);
        assertFalse(mHealth.onStarted(mSample.nowMs));
        tick(500, 500, 3, 0);
        assertTrue(mHealth.getResumeTrail().isEmpty());

        mHealth.onResumed(mSample.nowMs);
        assertNull(mHealth.getResumedBy());
    }

    /**
     * H5B64KBE #1: the video opened again 35 min after it was left, sent to 21:25 with the same format, 816 s of it played. It froze 1 s
     * into the play and had neither trail: the start's is of the format's first 10 s.
     */
    @Test
    public void aSourcePreparedAgainPastTheStartHasAResumeTrail() {
        mSample.isVideoRendered = true;
        playPastTheStart();
        tick(2_000, 2_000, 420, 0);
        mHealth.onPrepare();
        mSample.isPlaying = false;
        tick(500, 0, 0, 0);
        mHealth.onSeek(mSample.nowMs, 0, 1_285_300);
        mSample.positionMs = 1_285_300;

        mSample.nowMs += 1_100;
        mSample.isPlaying = true;
        assertTrue(mHealth.onStarted(mSample.nowMs));
        tick(0, 0, 1, 0);
        tick(500, 500, 30, 0);

        assertTrue(mHealth.getStartTrail().isEmpty());
        assertEquals(PlaybackHealth.RESUMED_BY_PREPARE, mHealth.getResumedBy());
        assertEquals(2, mHealth.getResumeTrail().size());
        assertEquals(500, mHealth.getResumeTrail().get(1)[0]);
        assertEquals(PlaybackHealth.START_TICK_MS, mHealth.getTickMs());
    }

    /**
     * Another format of the video (e.g. another quality) plays on the same clock: its trail goes on. Another video's doesn't.
     */
    @Test
    public void anotherFormatGoesOnWithTheTrailAnotherVideoDoesnt() {
        mSample.videoId = "video";
        tick(500, 500, 1, 0);
        mHealth.onResumed(mSample.nowMs);
        tick(500, 500, 2, 0);

        mSample.attempt = 2;
        tick(500, 500, 3, 0);
        assertEquals(2, mHealth.getResumeTrail().size());
        assertEquals(1_000, mHealth.getResumeTrail().get(1)[0]);

        mSample.attempt = 3;
        mSample.videoId = "next";
        tick(500, 500, 0, 0);
        assertTrue(mHealth.getResumeTrail().isEmpty());
    }

    private void setAudioTotals(long framesMismatches, long clockMismatches, long holdReleases) {
        mSample.audioTotalFramesMismatches = framesMismatches;
        mSample.audioTotalClockMismatches = clockMismatches;
        mSample.audioTotalHoldReleases = holdReleases;
    }

    /**
     * Paused that long after the sample before, having played the given part of it, with the frames rendered
     */
    private void pause(long elapsedMs, long movedMs, long rendered) {
        mSample.isPlaying = false;
        mSample.isPaused = true;
        tick(elapsedMs, movedMs, rendered, mSample.droppedFrames);
    }

    private void playPastTheStart() {
        for (int i = 1; i <= 6; i++) {
            tick(2_000, 2_000, i * 60, 0);
        }
    }

    /**
     * KR3PR5X5 #2: sent to 23:56.5, it played from there, then the position was 23:50.4 half a second later with no seek, and the
     * picture stood still till the clock got back. Told as the farthest it went back.
     */
    @Test
    public void aPositionThatGoesBackWithNoSeekIsTold() {
        mSample.positionMs = 1_436_520;
        tick(500, 0, 1, 0);
        tick(500, -6_114, 1, 0);
        tick(500, 500, 1, 0);

        assertEquals(6_114, mHealth.getClockBackMs());
    }

    /**
     * A seek between the samples sent it back: not the clock's
     */
    @Test
    public void aPositionSentBackByASeekIsntTold() {
        mSample.positionMs = 1_436_520;
        tick(500, 0, 1, 0);
        mHealth.onSeek(mSample.nowMs + 100, 1_436_520, 1_430_406);
        tick(500, -6_114, 1, 0);

        assertEquals(0, mHealth.getClockBackMs());
    }

    /**
     * A live stream's window moves on, and the position in it goes back with it
     */
    @Test
    public void aLivePositionThatGoesBackIsntTold() {
        mSample.isLive = true;
        mSample.positionMs = 86_400_000;
        tick(500, 0, 1, 0);
        tick(500, -5_000, 1, 0);

        assertEquals(0, mHealth.getClockBackMs());
    }

    private void tick(long elapsedMs, long movedMs, long rendered, long dropped) {
        mSample.nowMs += elapsedMs;
        mSample.positionMs += movedMs;
        mSample.renderedFrames = rendered;
        mSample.droppedFrames = dropped;
        mFound.addAll(mHealth.onSample(mSample));
    }
}
