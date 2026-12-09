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

    @Test
    public void unknownDurationOrPositionIsntBehind() {
        // Not prepared yet: the controls show -1 for both
        assertFalse(LiveEdge.isBehind(-1, -1, LiveEdge.DEFAULT_BUFFER_MS));
        assertFalse(LiveEdge.isBehind(-1, 0, LiveEdge.DEFAULT_BUFFER_MS));
        assertFalse(LiveEdge.isBehind(-1, 0, 60_000));
    }
}
