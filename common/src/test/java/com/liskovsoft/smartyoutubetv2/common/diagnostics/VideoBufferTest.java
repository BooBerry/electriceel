package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * What the player has left of the video ahead of the position, for the loads' threads: a crawling response past its session's cuts is
 * ended once more as it runs out (YB67TAES #2: a third response trickled for 20.5 s uncut, and the buffer ran out)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VideoBufferTest {
    @Before
    public void setUp() {
        VideoBuffer.reset();
        PlaybackSpeed.onChanged(1f);
    }

    @After
    public void tearDown() {
        VideoBuffer.reset();
        PlaybackSpeed.onChanged(1f);
    }

    @Test
    public void noneIsKnownBeforeASample() {
        assertEquals(-1, VideoBuffer.getAheadMs(10_000));
    }

    /**
     * Playing, what the last sample had less what played since
     */
    @Test
    public void itRunsDownWhileItPlays() {
        VideoBuffer.onSample(10_000, 12_000, true);

        assertEquals(12_000, VideoBuffer.getAheadMs(10_000));
        assertEquals(10_500, VideoBuffer.getAheadMs(11_500));
    }

    /**
     * At 2x the buffer runs out twice as fast
     */
    @Test
    public void itRunsDownAtThePlaybacksSpeed() {
        PlaybackSpeed.onChanged(2f);
        VideoBuffer.onSample(10_000, 12_000, true);

        assertEquals(9_000, VideoBuffer.getAheadMs(11_500));
    }

    /**
     * Paused or buffering, it stays what it was
     */
    @Test
    public void itStaysWhileItDoesntPlay() {
        VideoBuffer.onSample(10_000, 3_000, false);

        assertEquals(3_000, VideoBuffer.getAheadMs(12_000));
    }

    @Test
    public void itIsNeverUnderNone() {
        VideoBuffer.onSample(10_000, 1_000, true);

        assertEquals(0, VideoBuffer.getAheadMs(13_000));
    }

    /**
     * A sample too old tells nothing (the player was released, the main thread held up), nor one that didn't know it
     */
    @Test
    public void anOldOrUnknownSampleTellsNothing() {
        VideoBuffer.onSample(10_000, 30_000, true);
        assertEquals(-1, VideoBuffer.getAheadMs(10_000 + VideoBuffer.MAX_AGE_MS + 1));

        VideoBuffer.onSample(20_000, -1, true);
        assertEquals(-1, VideoBuffer.getAheadMs(20_000));
    }
}
