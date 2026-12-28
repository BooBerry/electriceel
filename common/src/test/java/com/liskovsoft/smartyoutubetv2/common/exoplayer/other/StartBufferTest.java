package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.os.SystemClock;

import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.Player;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Buffer before playback: a video's start waits for what was chosen, for no longer than MAX_WAIT_MS
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class StartBufferTest {
    private final TimedLoadControl mControl = new TimedLoadControl(new DefaultLoadControl(), 100_000_000);

    @Before
    public void setUp() {
        SystemClock.setCurrentTimeMillis(100_000);
        mControl.getStartBuffer().onLimits(30_000);
    }

    @Test
    public void thePlayersOwnByDefault() {
        open(0);

        assertFalse(canStart(2_400));
        assertTrue(canStart(2_500));
    }

    @Test
    public void aStartWaitsForTheChosenBuffer() {
        open(10_000);

        assertFalse(canStart(2_500));
        assertFalse(canStart(9_900));
        assertTrue(canStart(10_000));
    }

    @Test
    public void notPastTheLongestWait() {
        open(10_000);

        advance(StartBuffer.MAX_WAIT_MS - 1);
        assertFalse(canStart(5_000));
        advance(1);
        assertTrue(canStart(5_000));
        // The player's own is waited for still
        assertFalse(canStart(1_000));
    }

    /**
     * Played once, a seek plays as soon as it did; the next video waits again
     */
    @Test
    public void aSeekDoesntWait() {
        open(10_000);
        mControl.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        assertFalse(canStart(2_500));

        mControl.onPlayerStateChanged(true, Player.STATE_READY);
        mControl.onPlayerStateChanged(true, Player.STATE_BUFFERING);
        assertTrue(canStart(2_500));

        open(10_000);
        assertFalse(canStart(2_500));
    }

    /**
     * The first stall fills as much as a start; the next one soon after is the player's own 5 s, its quality lowered as before; one
     * long after fills again
     */
    @Test
    public void aStallRefillsUnlessItComesAgain() {
        open(10_000);
        stall();
        assertFalse(canResume(5_000));
        assertTrue(canResume(10_000));

        advance(StartBuffer.STALL_AGAIN_MS - 1);
        stall();
        assertFalse(canResume(4_900));
        assertTrue(canResume(5_000));

        advance(StartBuffer.STALL_AGAIN_MS);
        stall();
        assertFalse(canResume(5_000));
    }

    @Test
    public void aRefillIsntWaitedForLonger() {
        open(10_000);
        advance(60_000);
        stall();

        advance(StartBuffer.MAX_WAIT_MS - 1);
        assertFalse(canResume(5_000));
        advance(1);
        assertTrue(canResume(5_000));
        assertFalse(canResume(4_900));
    }

    @Test
    public void aStallIsThePlayersOwnByDefault() {
        open(0);
        stall();

        assertFalse(canResume(4_900));
        assertTrue(canResume(5_000));
    }

    @Test
    public void theNextVideosFirstStallRefills() {
        open(10_000);
        stall();
        assertFalse(canResume(5_000));

        open(10_000);
        stall();
        assertFalse(canResume(5_000));
    }

    /**
     * The low buffer loads 10 s ahead: 20 s would never come
     */
    @Test
    public void noMoreThanThePlayerLoads() {
        mControl.getStartBuffer().onLimits(10_000);
        open(20_000);

        assertFalse(canStart(9_900));
        assertTrue(canStart(10_000));
        assertTrue(mControl.shouldStartPlayback(10_000_000, 2f, false));
    }

    @Test
    public void theSpeedCounts() {
        open(10_000);

        assertFalse(mControl.shouldStartPlayback(19_000_000, 2f, false));
        assertTrue(mControl.shouldStartPlayback(20_000_000, 2f, false));
    }

    /**
     * No more is loaded with the heap's share of bytes taken
     */
    @Test
    public void aFullBufferPlays() {
        TimedLoadControl full = new TimedLoadControl(new DefaultLoadControl(), 0);
        full.getStartBuffer().onVideo(10_000);
        full.onPrepared();

        assertTrue(full.shouldStartPlayback(3_000_000, 1f, false));
    }

    /**
     * A card's preview, opened between a video and its preparing on the playback thread, and the other way round
     */
    @Test
    public void eachPlayersIsItsOwn() {
        TimedLoadControl preview = new TimedLoadControl(new DefaultLoadControl(), 100_000_000);
        mControl.getStartBuffer().onVideo(10_000);
        preview.getStartBuffer().onVideo(0);
        preview.getStartBuffer().onLimits(5_000);
        preview.onPrepared();
        mControl.onPrepared();

        assertFalse(canStart(9_900));
        assertTrue(canStart(10_000));
        assertTrue(preview.shouldStartPlayback(2_500_000, 1f, false));
    }

    /**
     * Prepared before the one after it: the last one's
     */
    @Test
    public void theLastVideosOfAPlayer() {
        mControl.getStartBuffer().onVideo(0);
        mControl.getStartBuffer().onVideo(10_000);
        mControl.onPrepared();
        mControl.onPrepared();

        assertFalse(canStart(2_500));
        assertTrue(canStart(10_000));
    }

    private void open(int bufferMs) {
        mControl.getStartBuffer().onVideo(bufferMs);
        mControl.onPrepared();
    }

    private void stall() {
        mControl.onPlayerStateChanged(true, Player.STATE_READY);
        mControl.onPlayerStateChanged(true, Player.STATE_BUFFERING);
    }

    private boolean canResume(long bufferedMs) {
        return mControl.shouldStartPlayback(bufferedMs * 1_000, 1f, true);
    }

    private boolean canStart(long bufferedMs) {
        return mControl.shouldStartPlayback(bufferedMs * 1_000, 1f, false);
    }

    private static void advance(long ms) {
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + ms);
    }
}
