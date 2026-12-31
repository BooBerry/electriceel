package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.StartPlaybackCheck;
import com.google.android.exoplayer2.util.Util;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * FIX (fork): how much a video buffers before it starts to play (see PlayerTweaksData#getStartBufferMs), for a box whose first seconds
 * load no faster than they play: from the player's own 2.5 s the buffer hovered at 1 s and dropped frames, and a pause to let it fill
 * was the only way out (Homatics Box R 4K Plus). Of a video's start, and of a stall that follows none lately (see #shouldResume): any
 * other buffering is the player's own.
 */
public final class StartBuffer {
    /**
     * 0 is the player's own (see ExoPlayerInitializer#createLoadControl). None above MAX_CHOICE_MS: a start waits MAX_WAIT_MS at most,
     * on a slow line more played the same (15 and 20 s were choices too).
     */
    public static final int MAX_CHOICE_MS = 10_000;
    public static final int[] CHOICES_MS = {0, 5_000, MAX_CHOICE_MS};
    /**
     * Since the video was opened, it's waited for no longer: before the start is checked for a hang (see
     * BufferingDetector#HUNG_START_MS)
     */
    @VisibleForTesting
    static final long MAX_WAIT_MS = 9_000;
    /**
     * A stall this soon after another isn't refilled again: its fixes are the quality's (see BufferingDetector)
     */
    @VisibleForTesting
    static final long STALL_AGAIN_MS = 60_000;
    /**
     * Of each player made (see ExoPlayerInitializer#createPlayer), on the main thread
     */
    private static final Map<Player, StartBuffer> sPlayers = new WeakHashMap<>();
    /**
     * Of the video this player opened last, 0 for the player's own: told on the main thread, read on the playback one. FIX (fork): each
     * player's own: another's (a card's preview) opened meanwhile gave it its own.
     */
    private volatile long mVideoUs;
    /**
     * The most the player loads ahead: no more can be waited for
     */
    private volatile long mMaxUs = Long.MAX_VALUE;
    private long mNeededUs;
    private long mPreparedAtMs;
    private volatile boolean mIsStart;
    private int mStallId = -1;
    private long mStallAtMs = -1;
    private boolean mIsRefill;

    /**
     * The player is about to open a video
     *
     * @param bufferMs 0 for the player's own, e.g. a live stream's, which has little to load ahead
     */
    public static void onVideo(Player player, int bufferMs) {
        StartBuffer buffer = sPlayers.get(player);

        if (buffer != null) {
            buffer.onVideo(bufferMs);
        }
    }

    static void onPlayerMade(Player player, StartBuffer buffer) {
        sPlayers.put(player, buffer);
    }

    void onVideo(int bufferMs) {
        mVideoUs = C.msToUs(bufferMs);
    }

    void onLimits(int maxBufferMs) {
        mMaxUs = C.msToUs(maxBufferMs);
    }

    void onPrepared(long nowMs) {
        mNeededUs = Math.min(mVideoUs, mMaxUs);
        mPreparedAtMs = nowMs;
        mIsStart = mNeededUs > 0;
        mStallAtMs = -1;
        mIsRefill = false;
    }

    /**
     * It was ready to play once: what it buffers from now on is a seek's or a stall's
     */
    void onReady() {
        mIsStart = false;
    }

    /**
     * @param canStart the load control's own answer
     * @param isFull the buffer has all the bytes it may
     */
    boolean shouldStart(boolean canStart, long bufferedUs, float speed, boolean isFull, long nowMs) {
        return canStart && (!mIsStart || isFull || nowMs - mPreparedAtMs >= MAX_WAIT_MS || isFilled(bufferedUs, speed));
    }

    /**
     * A stall's buffering: the first one fills as much as a start, not the player's 5 s, which drained again. The next one within
     * STALL_AGAIN_MS is the player's own, and lowers the quality as it did: a refill counts as its wait.
     *
     * @param stallId each stall has its own
     * @param stallAtMs when it began
     */
    boolean shouldResume(boolean canStart, long bufferedUs, float speed, boolean isFull, int stallId, long stallAtMs, long nowMs) {
        if (mNeededUs <= 0) {
            return canStart;
        }

        if (stallId != mStallId) {
            mStallId = stallId;
            mIsRefill = mStallAtMs < 0 || stallAtMs - mStallAtMs >= STALL_AGAIN_MS;
            mStallAtMs = stallAtMs;
        }

        return canStart && (!mIsRefill || isFull || nowMs - stallAtMs >= MAX_WAIT_MS || isFilled(bufferedUs, speed));
    }

    private boolean isFilled(long bufferedUs, float speed) {
        // As the player's own limits: of the time it plays for, but no more media than it loads ahead
        long neededUs = Math.min(Util.getMediaDurationForPlayoutDuration(mNeededUs, speed), mMaxUs);
        StartPlaybackCheck.onLoadControl(bufferedUs, neededUs);

        return bufferedUs >= neededUs;
    }
}
