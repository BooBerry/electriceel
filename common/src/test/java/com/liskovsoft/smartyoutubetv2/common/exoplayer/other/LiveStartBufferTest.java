package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.DefaultLoadControl;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * What a live stream's start buffers before it plays: the player's own, a segment more where its first media came from its head (see
 * LiveStartBuffer)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LiveStartBufferTest {
    private static final long START_US = 2_500_000;
    private static final long REBUFFER_US = 5_000_000;
    private static final long SEGMENT_2S_US = 2_000_000;
    private static final long NOW_MS = 100_000;

    @Before
    public void setUp() {
        LiveStartBuffer.resetForTesting();
    }

    @After
    public void tearDown() {
        LiveStartBuffer.resetForTesting();
    }

    /**
     * From its head, a segment more: no more than a rebuffer's, the one 5 s segment the head gave
     */
    @Test
    public void aStartFromTheHeadNeedsASegmentMore() {
        assertEquals(3_750_000, LiveStartBuffer.getHeadStartUs(START_US, REBUFFER_US, 2_000_000));
        assertEquals(2_750_000, LiveStartBuffer.getHeadStartUs(START_US, REBUFFER_US, 1_000_000));
        assertEquals(4_750_000, LiveStartBuffer.getHeadStartUs(START_US, REBUFFER_US, 5_000_000));
    }

    /**
     * A video's 2.5 s was measured and kept: the load control's own answer, either way
     */
    @Test
    public void aVideosStartIsTheLoadControlsOwn() {
        LiveStartBuffer.onSource(C.TIME_UNSET, false);

        assertFalse(LiveStartBuffer.shouldStart(false, 2_400_000, NOW_MS));
        assertTrue(LiveStartBuffer.shouldStart(true, 2_500_000, NOW_MS));
    }

    /**
     * Served where it was asked, a live start buffers its second 2 s segment as it always did: the load control's own answer
     */
    @Test
    public void aLiveStartServedWhereItWasAskedIsTheLoadControlsOwn() {
        LiveStartBuffer.onSource(SEGMENT_2S_US, false);

        assertFalse(LiveStartBuffer.shouldStart(false, 2_000_000, NOW_MS));
        assertTrue(LiveStartBuffer.shouldStart(true, 2_500_000, NOW_MS));
    }

    /**
     * 6J5HH7NN 03:21:24: sought 3:57:42.4, its first media from 3:57:56.3, 13.9 s later, the stream's head. Started on what the
     * server gave, it stalled 23 s in: a segment more first.
     */
    @Test
    public void aLiveStartWhoseFirstMediaCameFromTheHeadWaitsForASegmentMore() {
        LiveStartBuffer.onSource(SEGMENT_2S_US, false);
        LiveStartBuffer.onFirstMedia(14_262_400, 14_276_300);

        assertFalse(LiveStartBuffer.shouldStart(false, 2_000_000, NOW_MS));
        assertFalse(LiveStartBuffer.shouldStart(true, 3_000_000, NOW_MS + 500));
        assertTrue(LiveStartBuffer.shouldStart(true, 3_750_000, NOW_MS + 1_000));
    }

    /**
     * The first media within a segment of the position asked is the segment that has it: served where it was asked
     */
    @Test
    public void firstMediaWithinASegmentOfThePositionAskedIsntTheHeads() {
        LiveStartBuffer.onSource(SEGMENT_2S_US, false);
        LiveStartBuffer.onFirstMedia(14_262_100, 14_262_000);
        LiveStartBuffer.onFirstMedia(14_262_100, 14_264_000);
        // Not known: nothing to tell by
        LiveStartBuffer.onFirstMedia(-1, 14_276_300);
        LiveStartBuffer.onFirstMedia(14_262_100, -1);

        assertTrue(LiveStartBuffer.shouldStart(true, 2_500_000, NOW_MS));
    }

    /**
     * A stream with its DVR off is played at one position only, whatever is asked: known before its first media comes
     */
    @Test
    public void aLiveStartOfAStreamPlayedAtItsHeadOnlyWaitsForASegmentMore() {
        LiveStartBuffer.onSource(SEGMENT_2S_US, true);

        assertFalse(LiveStartBuffer.shouldStart(false, 2_000_000, NOW_MS));
        assertTrue(LiveStartBuffer.shouldStart(true, 4_000_000, NOW_MS));
    }

    /**
     * The segment more is the stream's to make: one that hasn't come in two segments' time isn't waited for
     */
    @Test
    public void theHeadsSegmentMoreIsWaitedForTwoSegmentsTimeAtMost() {
        LiveStartBuffer.onSource(SEGMENT_2S_US, true);

        assertFalse(LiveStartBuffer.shouldStart(true, 2_500_000, NOW_MS));
        assertFalse(LiveStartBuffer.shouldStart(true, 2_500_000, NOW_MS + 3_999));
        assertTrue(LiveStartBuffer.shouldStart(true, 2_500_000, NOW_MS + 4_000));
    }

    /**
     * Sent elsewhere (a seek), its buffer gone: the wait for the segment more begins anew once the player's own is there
     */
    @Test
    public void theHeadsWaitBeginsAnewAfterASeek() {
        LiveStartBuffer.onSource(SEGMENT_2S_US, true);
        LiveStartBuffer.shouldStart(true, 2_500_000, NOW_MS);

        assertFalse(LiveStartBuffer.shouldStart(false, 0, NOW_MS + 5_000));
        assertFalse(LiveStartBuffer.shouldStart(true, 2_500_000, NOW_MS + 6_000));
        assertTrue(LiveStartBuffer.shouldStart(true, 2_500_000, NOW_MS + 10_000));
    }

    /**
     * Another source is another stream's: what the last one's first media told isn't its
     */
    @Test
    public void aNewSourceForgetsTheHead() {
        LiveStartBuffer.onSource(SEGMENT_2S_US, false);
        LiveStartBuffer.onFirstMedia(14_262_400, 14_276_300);
        LiveStartBuffer.onSource(SEGMENT_2S_US, false);

        assertTrue(LiveStartBuffer.shouldStart(true, 2_500_000, NOW_MS));
    }

    /**
     * The load control's yes below its own time is its byte target's, the buffer full: never held past that
     */
    @Test
    public void aFullBufferStartsWhateverTheSegments() {
        LiveStartBuffer.onSource(SEGMENT_2S_US, true);

        assertTrue(LiveStartBuffer.shouldStart(true, 1_000_000, NOW_MS));
    }

    /**
     * Through the player's load control: a live start at its head buffers a segment more than the control's 2.5 s, a rebuffer keeps
     * the control's 5 s, and a start served where it was asked the control's 2.5 s, as a video's
     */
    @Test
    public void theLoadControlAsksALiveStartAtItsHeadForASegmentMoreAndARebufferForItsOwn() {
        DefaultLoadControl control = new DefaultLoadControl();
        TimedLoadControl timed = new TimedLoadControl(control);
        LiveStartBuffer.onSource(SEGMENT_2S_US, true);

        assertTrue(control.shouldStartPlayback(2_500_000, 1f, false));
        assertFalse(timed.shouldStartPlayback(2_500_000, 1f, false));
        assertTrue(timed.shouldStartPlayback(3_750_000, 1f, false));
        assertFalse(timed.shouldStartPlayback(2_000_000, 1f, true));
        assertTrue(timed.shouldStartPlayback(5_000_000, 1f, true));

        LiveStartBuffer.onSource(SEGMENT_2S_US, false);

        assertFalse(timed.shouldStartPlayback(2_000_000, 1f, false));
        assertTrue(timed.shouldStartPlayback(2_500_000, 1f, false));
    }

    /**
     * At 2x, 4 s of media play out in 2 s: under what a start at the head needs
     */
    @Test
    public void theLoadControlCountsTheBufferAtThePlaybacksSpeed() {
        TimedLoadControl timed = new TimedLoadControl(new DefaultLoadControl());
        LiveStartBuffer.onSource(SEGMENT_2S_US, true);

        assertFalse(timed.shouldStartPlayback(4_000_000, 2f, false));
        assertTrue(timed.shouldStartPlayback(7_500_000, 2f, false));
    }
}
