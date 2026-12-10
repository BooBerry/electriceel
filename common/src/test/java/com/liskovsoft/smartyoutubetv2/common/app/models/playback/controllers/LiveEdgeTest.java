package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LiveEdgeTest {
    private static final long WINDOW_MS = 4 * 60 * 60 * 1_000;

    @Test
    public void playedFromTheOfficialBufferByDefaultAndFromTheEndWithoutIt() {
        assertEquals(15_000, LiveEdge.DEFAULT_BUFFER_MS);
        assertEquals(15_000, LiveEdge.getBufferMs(LiveEdge.DEFAULT_BUFFER_MS, WINDOW_MS));
        assertEquals(0, LiveEdge.getBufferMs(0, WINDOW_MS));
    }

    /**
     * Live stream buffer's choices, in its order: the default among them, no buffer last
     */
    @Test
    public void theChoicesOfTheBuffer() {
        assertEquals("[60000, 30000, 15000, 10000, 5000, 2000, 0]", java.util.Arrays.toString(LiveEdge.BUFFER_CHOICES_MS));

        for (int bufferMs : LiveEdge.BUFFER_CHOICES_MS) {
            assertEquals(bufferMs, LiveEdge.getBufferMs(bufferMs, WINDOW_MS));
        }
    }

    /**
     * A stream without a history: a buffer above the default is no more than half its window, not less than the default. The default
     * and less, as they were.
     */
    @Test
    public void aBufferAboveTheDefaultFitsAShortWindow() {
        assertEquals(15_000, LiveEdge.getBufferMs(60_000, 30_000));
        assertEquals(15_000, LiveEdge.getBufferMs(30_000, 20_000));
        assertEquals(45_000, LiveEdge.getBufferMs(60_000, 90_000));
        assertEquals(30_000, LiveEdge.getBufferMs(30_000, 90_000));

        assertEquals(15_000, LiveEdge.getBufferMs(15_000, 10_000));
        assertEquals(2_000, LiveEdge.getBufferMs(2_000, 3_000));
        // Not known yet
        assertEquals(60_000, LiveEdge.getBufferMs(60_000, -1));
    }

    @Test
    public void theStartPositionIsAtTheLivePosition() {
        for (int bufferMs : LiveEdge.BUFFER_CHOICES_MS) {
            assertFalse(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - LiveEdge.getBufferMs(bufferMs, WINDOW_MS), bufferMs));
        }
    }

    @Test
    public void behindOnlyPastFiveSecondsMoreThanTheBuffer() {
        assertFalse(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 20_000, LiveEdge.DEFAULT_BUFFER_MS));
        assertTrue(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 20_001, LiveEdge.DEFAULT_BUFFER_MS));

        assertFalse(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 5_000, 0));
        assertTrue(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 5_001, 0));

        assertFalse(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 65_000, 60_000));
        assertTrue(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 65_001, 60_000));

        assertFalse(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 7_000, 2_000));
        assertTrue(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 7_001, 2_000));
    }

    /**
     * A "Station" (DVR off): eight rewinds of 10 s were each answered with the live position, the picture held for 3.8 s and it played
     * on from the live edge (upstream SmartTube #6597, 2026-12-09)
     */
    @Test
    public void aSeekBackIsRefusedOnAStreamPlayedAtOnePositionOnly() {
        long positionMs = WINDOW_MS - 13_000;

        assertTrue(LiveEdge.isRewindRefused(true, positionMs - 10_000, positionMs));
        assertTrue(LiveEdge.isRewindRefused(true, positionMs - 1, positionMs));
        assertTrue(LiveEdge.isRewindRefused(true, 0, positionMs));
        // To where it is: answered with the live position too (the seek bar confirmed where it began, paused meanwhile)
        assertTrue(LiveEdge.isRewindRefused(true, positionMs, positionMs));
    }

    /**
     * Ahead goes to its live position, as a jump to live does: e.g. back to it after a pause
     */
    @Test
    public void aSeekAheadIsMadeOnAStreamPlayedAtOnePositionOnly() {
        long positionMs = WINDOW_MS - 60_000;

        assertFalse(LiveEdge.isRewindRefused(true, positionMs + 1, positionMs));
        assertFalse(LiveEdge.isRewindRefused(true, WINDOW_MS - LiveEdge.getBufferMs(LiveEdge.DEFAULT_BUFFER_MS, WINDOW_MS), positionMs));
        assertFalse(LiveEdge.isRewindRefused(true, WINDOW_MS, positionMs));
    }

    @Test
    public void aSeekBackIsMadeOnAStreamThatCanBeRewound() {
        long positionMs = WINDOW_MS - 13_000;

        assertFalse(LiveEdge.isRewindRefused(false, positionMs - 10_000, positionMs));
        assertFalse(LiveEdge.isRewindRefused(false, 0, positionMs));
    }

    @Test
    public void unknownDurationOrPositionIsntBehind() {
        // Not prepared yet: the controls show -1 for both
        assertFalse(LiveEdge.isBehind(-1, -1, LiveEdge.DEFAULT_BUFFER_MS));
        assertFalse(LiveEdge.isBehind(-1, 0, LiveEdge.DEFAULT_BUFFER_MS));
        assertFalse(LiveEdge.isBehind(-1, 0, 60_000));
    }
}
