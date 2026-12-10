package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LiveEdgeTest {
    private static final long WINDOW_MS = 4 * 60 * 60 * 1_000;

    @Test
    public void playedFromTheOfficialBufferByDefaultAndFromTheEndWithoutIt() {
        assertEquals(15_000, LiveEdge.getBufferMs(false));
        assertEquals(0, LiveEdge.getBufferMs(true));
    }

    @Test
    public void theStartPositionIsAtTheLivePosition() {
        assertFalse(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - LiveEdge.getBufferMs(false), false));
        assertFalse(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - LiveEdge.getBufferMs(true), true));
    }

    @Test
    public void behindOnlyPastFiveSecondsMoreThanTheBuffer() {
        assertFalse(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 20_000, false));
        assertTrue(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 20_001, false));

        assertFalse(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 5_000, true));
        assertTrue(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 5_001, true));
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
        assertFalse(LiveEdge.isRewindRefused(true, WINDOW_MS - LiveEdge.getBufferMs(false), positionMs));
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
        assertFalse(LiveEdge.isBehind(-1, -1, false));
        assertFalse(LiveEdge.isBehind(-1, 0, false));
    }
}
