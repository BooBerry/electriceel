package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.google.android.exoplayer2.LoadControl;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.Renderer;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.trackselection.TrackSelectionArray;
import com.google.android.exoplayer2.upstream.Allocation;
import com.google.android.exoplayer2.upstream.Allocator;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadHolds;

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
 * A hold of the loading is let through while a renderer starves (see TimedLoadControl#isStarvedLoad). KWBGDHPX: 47 stalls with the
 * loading held by the low buffer's 5 s limit, 5.0-9.8 s "buffered" and a renderer with nothing to play; the source was never asked
 * again, and told neither its next segment nor its end.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TimedLoadControlTest {
    private static final long MAX_BYTES = 100_000_000;
    private final FakeLoadControl mControl = new FakeLoadControl();
    private final TimedLoadControl mTimed = new TimedLoadControl(mControl, MAX_BYTES);

    @Before
    public void setUp() {
        mTimed.onPrepared();
        mTimed.onTracksSelected(new Renderer[0], TrackGroupArray.EMPTY, new TrackSelectionArray());
        mControl.isLoading = false; // its buffer is full
    }

    @After
    public void tearDown() {
        LoadHolds.onPrepared();
    }

    @Test
    public void aHoldStandsWhileItPlays() {
        mTimed.onPlayerStateChanged(true, Player.STATE_READY);

        assertFalse(mTimed.shouldContinueLoading(5_400_000, 1f));
    }

    /**
     * It buffers with play asked and 5.4 s "buffered": a renderer has none of it. Loaded all the same, and the hold goes on for what
     * goes by it (see ErrorFixerController#checkHeldLoad).
     */
    @Test
    public void aHoldIsLetThroughWhileARendererStarves() {
        mTimed.onPlayerStateChanged(true, Player.STATE_READY);
        assertFalse(mTimed.shouldContinueLoading(9_000_000, 1f));

        mTimed.onPlayerStateChanged(true, Player.STATE_BUFFERING);

        assertTrue(mTimed.shouldContinueLoading(5_400_000, 1f));
        assertTrue(LoadHolds.getHeldMs() >= 0);
    }

    /**
     * Paused while it buffers: nothing waits for the media
     */
    @Test
    public void aHoldStandsWhilePaused() {
        mTimed.onPlayerStateChanged(false, Player.STATE_BUFFERING);

        assertFalse(mTimed.shouldContinueLoading(5_400_000, 1f));
    }

    /**
     * A decoder that shows nothing of what it has starves the same way: it isn't given more than STARVED_LOAD_US past what was
     * buffered when the starve's first hold was let through
     */
    @Test
    public void aStarveLoadsNoMoreThanItsShare() {
        mTimed.onPlayerStateChanged(true, Player.STATE_BUFFERING);

        assertTrue(mTimed.shouldContinueLoading(5_400_000, 1f));
        assertTrue(mTimed.shouldContinueLoading(5_400_000 + TimedLoadControl.STARVED_LOAD_US - 1, 1f));
        assertFalse(mTimed.shouldContinueLoading(5_400_000 + TimedLoadControl.STARVED_LOAD_US, 1f));
    }

    /**
     * It played, and starves again: counted from what's buffered then
     */
    @Test
    public void theNextStarveHasItsOwnShare() {
        mTimed.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        assertTrue(mTimed.shouldContinueLoading(5_400_000, 1f));
        assertFalse(mTimed.shouldContinueLoading(20_000_000, 1f));

        mTimed.onPlayerStateChanged(true, Player.STATE_READY);
        assertFalse(mTimed.shouldContinueLoading(20_000_000, 1f));
        mTimed.onPlayerStateChanged(true, Player.STATE_BUFFERING);

        assertTrue(mTimed.shouldContinueLoading(20_000_000, 1f));
    }

    /**
     * q1hkPJvQDQ0, 2026-12-24: a video segment of 30 s and 195 MB filled the buffer, and the sound ran out 16 s into it
     */
    @Test
    public void aTrackThatRunsOutIsLoadedWhateverTheBytes() {
        mTimed.onPlayerStateChanged(true, Player.STATE_READY);
        mControl.allocatedBytes = (int) MAX_BYTES * 2;

        assertFalse(mTimed.shouldContinueLoading(TimedLoadControl.MIN_LOADED_US, 1f));
        assertTrue(mTimed.shouldContinueLoading(TimedLoadControl.MIN_LOADED_US - 1, 1f));
    }

    /**
     * It's kept from its keyframe on, for a resume: 195 MB till the segment's end
     */
    @Test
    public void whatWasPlayedIsLetGoWhenItsBytesHoldWhatComesNext() {
        mTimed.onPlayerStateChanged(true, Player.STATE_READY);
        mTimed.shouldContinueLoading(TimedLoadControl.SHORT_US - 1, 1f);
        assertTrue(mTimed.retainBackBufferFromKeyframe()); // held by the time, as the low buffer's

        mControl.allocatedBytes = (int) MAX_BYTES;
        mTimed.shouldContinueLoading(TimedLoadControl.SHORT_US, 1f);
        assertTrue(mTimed.retainBackBufferFromKeyframe()); // enough is buffered ahead

        mTimed.shouldContinueLoading(TimedLoadControl.SHORT_US - 1, 1f);
        assertFalse(mTimed.retainBackBufferFromKeyframe());

        mControl.allocatedBytes = (int) MAX_BYTES / 2;
        mTimed.shouldContinueLoading(TimedLoadControl.SHORT_US - 1, 1f);
        assertTrue(mTimed.retainBackBufferFromKeyframe());
    }

    /**
     * The heap's share of bytes is buffered (see ExoPlayerInitializer#applyByteLimit): held, whatever starves
     */
    @Test
    public void aHoldStandsWithTheHeapsShareBuffered() {
        mControl.allocatedBytes = MAX_BYTES;
        mTimed.onPlayerStateChanged(true, Player.STATE_BUFFERING);

        assertFalse(mTimed.shouldContinueLoading(5_400_000, 1f));
    }

    @Test
    public void theControlsOwnLoadIsNoHold() {
        mControl.isLoading = true;
        mTimed.onPlayerStateChanged(true, Player.STATE_BUFFERING);

        assertTrue(mTimed.shouldContinueLoading(1_000_000, 1f));
        assertEquals(-1, LoadHolds.getHeldMs());
    }

    private static final class FakeLoadControl implements LoadControl, Allocator {
        boolean isLoading;
        long allocatedBytes;

        @Override
        public void onPrepared() {
        }

        @Override
        public void onTracksSelected(Renderer[] renderers, TrackGroupArray trackGroups, TrackSelectionArray trackSelections) {
        }

        @Override
        public void onStopped() {
        }

        @Override
        public void onReleased() {
        }

        @Override
        public Allocator getAllocator() {
            return this;
        }

        @Override
        public long getBackBufferDurationUs() {
            return 0;
        }

        @Override
        public boolean retainBackBufferFromKeyframe() {
            return true;
        }

        @Override
        public boolean shouldContinueLoading(long bufferedDurationUs, float playbackSpeed) {
            return isLoading;
        }

        @Override
        public boolean shouldStartPlayback(long bufferedDurationUs, float playbackSpeed, boolean rebuffering) {
            return true;
        }

        @Override
        public Allocation allocate() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void release(Allocation allocation) {
        }

        @Override
        public void release(Allocation[] allocations) {
        }

        @Override
        public void trim() {
        }

        @Override
        public int getTotalBytesAllocated() {
            return (int) allocatedBytes;
        }

        @Override
        public int getIndividualAllocationLength() {
            return 0;
        }
    }
}
