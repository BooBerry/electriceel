package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LiveEdgeTest {
    private static final long WINDOW_MS = 4 * 60 * 60 * 1_000;

    @Before
    @After
    public void resetSegment() {
        LiveEdge.resetSegmentForTesting();
    }

    @Test
    public void playedFiveSecondsBehindAndFromTheEndWithoutIt() {
        assertEquals(5_000, LiveEdge.NORMAL_LATENCY_BUFFER_MS);
        assertEquals(5_000, LiveEdge.getBufferMs(LiveEdge.NORMAL_LATENCY_BUFFER_MS, WINDOW_MS));
        assertEquals(0, LiveEdge.getBufferMs(0, WINDOW_MS));
    }

    /**
     * As the stats overlay tells it
     */
    @Test
    public void theLatencyOfTheStatsOverlay() {
        assertNull(LiveEdge.getLatency());
        LiveEdge.setLatency("ultra low", 1_000);
        assertEquals("ultra low (1s)", LiveEdge.getLatency());
        LiveEdge.setLatency(null, 2_002);
        assertEquals("unknown (2.0s)", LiveEdge.getLatency());
        LiveEdge.setLatency("normal", 0);
        assertEquals("normal", LiveEdge.getLatency());
        LiveEdge.setLatency(null, -1);
        assertNull(LiveEdge.getLatency());

        LiveEdge.setSegmentDurationMs(2_000);
        assertEquals("6.4s / 6s (auto)", LiveEdge.describeBehind(WINDOW_MS, WINDOW_MS - 6_400, LiveEdge.AUTO_BUFFER));
        assertEquals("3.0s / 3s", LiveEdge.describeBehind(WINDOW_MS, WINDOW_MS - 3_000, LiveEdge.NEAREST_BUFFER_MS));
    }

    /**
     * Automatic: three segments, as the official app on a normal stream (or one not known). The indicator goes by the same.
     */
    @Test
    public void automaticByTheStreamsSegments() {
        long[][] expected = {{5_000, 15_000}, {2_000, 6_000}, {1_000, 3_000}, {500, 2_000}, {10_000, 15_000}, {0, 15_000}};
        assertEquals(15_000, LiveEdge.getBufferMs(LiveEdge.AUTO_BUFFER, WINDOW_MS)); // none opened yet

        for (long[] each : expected) {
            LiveEdge.setSegmentDurationMs(each[0]);
            assertEquals(each[1], LiveEdge.getBufferMs(LiveEdge.AUTO_BUFFER, WINDOW_MS));
            assertEquals(each[1] + 5_000, LiveEdge.getThresholdMs(LiveEdge.AUTO_BUFFER, WINDOW_MS));
            assertEquals(30_000, LiveEdge.getPastBufferMs(30_000, LiveEdge.AUTO_BUFFER, WINDOW_MS));
        }
    }

    /**
     * Of 5 s segments, or not known (HLS): none is played nearer than a whole one, where there's nothing to load yet. Of 1 s ones as
     * near as chosen. 1 s and no buffer, choices before, are the nearest one.
     */
    @Test
    public void noNearerThanAWholeSegment() {
        for (long segmentMs : new long[] {5_000, 0}) {
            LiveEdge.setSegmentDurationMs(segmentMs);

            for (int bufferMs : LiveEdge.BUFFER_CHOICES_MS) {
                assertEquals(Math.max(bufferMs, 6_000), LiveEdge.getBufferMs(bufferMs, WINDOW_MS));
            }
        }

        for (long segmentMs : new long[] {1_000, 2_000, 5_000, 0}) {
            LiveEdge.setSegmentDurationMs(segmentMs);
            long nearestMs = LiveEdge.getBufferMs(LiveEdge.NEAREST_BUFFER_MS, WINDOW_MS);
            assertEquals(nearestMs, LiveEdge.getBufferMs(1_000, WINDOW_MS));
            assertEquals(nearestMs, LiveEdge.getBufferMs(0, WINDOW_MS));
        }

        LiveEdge.setSegmentDurationMs(2_000);
        assertEquals(3_000, LiveEdge.getBufferMs(LiveEdge.NEAREST_BUFFER_MS, WINDOW_MS));
        assertEquals(3_000, LiveEdge.getBufferMs(LiveEdge.LOW_LATENCY_BUFFER_MS, WINDOW_MS));
        LiveEdge.setSegmentDurationMs(1_000);

        for (int bufferMs : LiveEdge.BUFFER_CHOICES_MS) {
            assertEquals(Math.max(bufferMs, 2_000), LiveEdge.getBufferMs(bufferMs, WINDOW_MS));
        }
    }

    /**
     * Live stream buffer's choices, in its order: the default among them, the nearest last
     */
    @Test
    public void theChoicesOfTheBuffer() {
        assertEquals("[30000, 15000, 10000, 5000, 3000, 2000]", java.util.Arrays.toString(LiveEdge.BUFFER_CHOICES_MS));

        for (int bufferMs : LiveEdge.BUFFER_CHOICES_MS) {
            assertEquals(bufferMs, LiveEdge.getBufferMs(bufferMs, WINDOW_MS));
        }
    }

    /**
     * A stream without a history: a buffer above 15 s (the official app's) is no more than half its window, not less than 15 s. 15 s
     * and less, as they were.
     */
    @Test
    public void aBufferAboveFifteenSecondsFitsAShortWindow() {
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
        assertFalse(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 20_000, 15_000));
        assertTrue(LiveEdge.isBehind(WINDOW_MS, WINDOW_MS - 20_001, 15_000));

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
        assertFalse(LiveEdge.isRewindRefused(true, WINDOW_MS - LiveEdge.getBufferMs(LiveEdge.NORMAL_LATENCY_BUFFER_MS, WINDOW_MS), positionMs));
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
        assertFalse(LiveEdge.isBehind(-1, -1, LiveEdge.NORMAL_LATENCY_BUFFER_MS));
        assertFalse(LiveEdge.isBehind(-1, 0, LiveEdge.NORMAL_LATENCY_BUFFER_MS));
        assertFalse(LiveEdge.isBehind(-1, 0, 60_000));
    }

    /**
     * The stall checks' distances (see ErrorFixerController#getLiveHeadNearMs): as they were for 15 s and less, farther by as much as a
     * buffer above 15 s is played farther behind, as far as the window lets it (see getBufferMs)
     */
    @Test
    public void theStallChecksMoveWithTheBuffer() {
        long tenMinutes = 10 * 60 * 1_000;

        for (int bufferMs : LiveEdge.BUFFER_CHOICES_MS) {
            long expected = 30_000 + Math.max(0, bufferMs - 15_000);
            assertEquals(expected, LiveEdge.getPastBufferMs(30_000, bufferMs, tenMinutes));
            assertEquals(expected + 30_000, LiveEdge.getPastBufferMs(60_000, bufferMs, tenMinutes));
            // Past the buffer and the stand of a stall at the head (as LIVE_HEAD_NEAR_MS is past 15 s)
            assertTrue(LiveEdge.getPastBufferMs(30_000, bufferMs, tenMinutes) >= LiveEdge.getBufferMs(bufferMs, tenMinutes) + 15_000);
        }

        // A short window: no farther than the buffer it lets
        assertEquals(30_000, LiveEdge.getPastBufferMs(30_000, 60_000, 30_000));
        assertEquals(60_000, LiveEdge.getPastBufferMs(30_000, 60_000, 90_000));
        // Not known
        assertEquals(75_000, LiveEdge.getPastBufferMs(30_000, 60_000, -1));
    }

    /**
     * A saved speed above 1x isn't played near the head: with a 60 s buffer the join (60 s behind, or the segment start before it)
     * counts as near too, a DVR position past the live one doesn't
     */
    @Test
    public void nearTheHeadReachesTheBufferJoin() {
        long hour = 60 * 60 * 1_000;
        long near = 60_000;

        for (int bufferMs : LiveEdge.BUFFER_CHOICES_MS) {
            assertTrue(LiveEdge.isNearHead(hour, hour - bufferMs, bufferMs, near));
        }

        assertTrue(LiveEdge.isNearHead(hour, hour - 59_999, 60_000, near));
        assertTrue(LiveEdge.isNearHead(hour, hour - 60_000, 60_000, near));
        // Segment-aligned join
        assertTrue(LiveEdge.isNearHead(hour, hour - 62_000, 60_000, near));
        // DVR, behind the live position
        assertFalse(LiveEdge.isNearHead(hour, hour - 90_000, 60_000, near));
        assertTrue(LiveEdge.isBehind(hour, hour - 90_000, 60_000));
        // Smaller buffers keep the old 60 s reach
        assertTrue(LiveEdge.isNearHead(hour, hour - 59_999, LiveEdge.NORMAL_LATENCY_BUFFER_MS, near));
        assertFalse(LiveEdge.isNearHead(hour, hour - 60_000, LiveEdge.NORMAL_LATENCY_BUFFER_MS, near));
    }
}
