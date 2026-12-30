package com.liskovsoft.smartyoutubetv2.common.misc;

import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

public class BufferingDetector {
    private static final long BUFFERING_WINDOW_MS = 60_000;
    private static final long BUFFERING_DURATION_MS = 20_000;
    /**
     * A start that hangs where a wait doesn't help (see OnLongBuffering#isStartHung) is acted on from this far into its loading, checked
     * every HUNG_START_CHECK_MS till the long buffering's time. DMSTNYZ2 #1, WJC1078J #1: one track's first segment came and the other's
     * request hung, and the reload after 20 s played in 0.8 s; XJHG3WD3 #1-#3: TLS handshakes to the video's servers hung, 20 s a time.
     */
    @VisibleForTesting
    static final long HUNG_START_MS = 10_000;
    private static final long HUNG_START_CHECK_MS = 2_000;
    /**
     * A start whose servers don't answer (see OnLongBuffering#onStartUnanswered) is looked at from this far into its loading, every
     * SILENT_START_CHECK_MS, till it's looked at as a hung one: the first tries are waited for 1.2 s, the ones sent again 1.5 s
     * each (see SabrInitRetryDataSource)
     */
    @VisibleForTesting
    static final long SILENT_START_MS = 4_000;
    private static final long SILENT_START_CHECK_MS = 500;
    /**
     * A stall of a video that played whose loads can't keep up (see OnLongBuffering#isStallHopeless) is acted on from this far into it,
     * checked every HUNG_START_CHECK_MS till the long buffering's time. 0A4V80D1 #1: a 4K60 at 35.6 Mbps of a 50 Mbps need stalled 21.7 s
     * on a load that came at a quarter of real time, then the long buffering's lowering played 1440p with no stall.
     */
    @VisibleForTesting
    static final long HOPELESS_STALL_MS = 10_000;
    /**
     * A start that showed a frame, then seeks to its keyframe (a resume's, see ErrorFixerController#onSeekEnd), has at least this long
     * left before its long buffering: YBVDMEDF #14, the 20 s ran out 0.3 s after the first frame, during that seek, and the reload played
     * in 0.22 s. Not its whole 20 s again: PB228QS1's keyframe seek came 9.8 s into a start that never played.
     */
    @VisibleForTesting
    static final long AFTER_FIRST_FRAME_MS = 5_000;
    
    private long mBeginTimeMs;
    private long mStartTimeMs;
    private long mTotalDurationMs;
    private long mHungStartMs = -1;
    private long mHopelessStallMs = -1;
    private final Runnable mOnLongBuffering = this::onLongBuffering;
    private final Runnable mCheckHungStart = this::checkHungStart;
    private final Runnable mCheckSilentStart = this::checkSilentStart;
    private final Runnable mCheckHopelessStall = this::checkHopelessStall;
    private final OnLongBuffering mCallback;
    private boolean mIsPlayable;

    public interface OnLongBuffering {
        void onLongBuffering();

        /**
         * The start hangs where waiting longer doesn't help (e.g. a request stuck in its connect): its long buffering comes now
         */
        default boolean isStartHung() {
            return false;
        }

        /**
         * The start may be one whose servers don't answer: something is done for it beside its loads, which go on
         *
         * @return whether it's seen to: not asked again
         */
        default boolean onStartUnanswered() {
            return false;
        }

        /**
         * A stall of a video that played, whose loads come slower than it plays and aren't failing on their connection: waiting longer
         * doesn't help, its long buffering comes now
         */
        default boolean isStallHopeless() {
            return false;
        }
    }

    public BufferingDetector(@NonNull OnLongBuffering callback) {
        mCallback = callback;
    }

    public void onStartBuffering() {
        // The start's loading goes on, timed from where it began: a seek of its own before it played (a resume's, its keyframe's, see
        // ErrorFixerController#onSeekEnd) doesn't start it over. PB228QS1 XUwkOmZLyOo: the app's keyframe seek 9.8 s into a start that
        // never played began its 20 s anew, and the user left at 22.7 s with no fix tried.
        if (isStartBuffering()) {
            return;
        }

        // The device's uptime: a wall clock set meanwhile (e.g. at boot) would move the totals
        long currentTimeMs = SystemClock.elapsedRealtime();
        if (mBeginTimeMs == 0 || currentTimeMs - mBeginTimeMs > BUFFERING_WINDOW_MS) {
            mBeginTimeMs = currentTimeMs;
            mTotalDurationMs = 0;
        }
        mStartTimeMs = currentTimeMs;
        Utils.postDelayed(mOnLongBuffering, Math.max(0, BUFFERING_DURATION_MS - mTotalDurationMs));

        if (!mIsPlayable) {
            Utils.postDelayed(mCheckSilentStart, SILENT_START_MS);
            Utils.postDelayed(mCheckHungStart, HUNG_START_MS);
        } else {
            Utils.postDelayed(mCheckHopelessStall, HOPELESS_STALL_MS);
        }
    }

    public void onStopBuffering() {
        Utils.removeCallbacks(mOnLongBuffering, mCheckSilentStart, mCheckHungStart, mCheckHopelessStall);
        if (!mIsPlayable) {
            // The start's own loading: it had its own timer, and the stalls after it are added up from here. XH499Y5E #2: a 29.8 s
            // start's 18 s of loading counted, and a format switch's 1.2 s rebuffer 15 s later was called a stall and reloaded.
            mBeginTimeMs = mStartTimeMs = mTotalDurationMs = 0;
        } else if (mStartTimeMs > 0) {
            long stopTimeMs = SystemClock.elapsedRealtime();
            mTotalDurationMs += (stopTimeMs - mStartTimeMs);
            mStartTimeMs = 0;
        }
        mIsPlayable = true;
    }

    public void start() {
        mIsPlayable = false;
        reset();
    }

    /**
     * Reset buffering stats
     */
    public void reset() {
        mBeginTimeMs = mStartTimeMs = mTotalDurationMs = 0;
        Utils.removeCallbacks(mOnLongBuffering, mCheckSilentStart, mCheckHungStart, mCheckHopelessStall);
    }

    public boolean isPlayable() {
        return mIsPlayable;
    }

    /**
     * The video hasn't played since it was set (see #start), and its loading is timed (see #onStartBuffering)
     */
    public boolean isStartBuffering() {
        return !mIsPlayable && mStartTimeMs > 0;
    }

    /**
     * The start showed a frame and seeks on (see AFTER_FIRST_FRAME_MS): its long buffering comes no sooner than AFTER_FIRST_FRAME_MS
     * from now
     */
    public void onStartSeekAfterFrame() {
        if (!isStartBuffering()) {
            return;
        }

        long leftMs = BUFFERING_DURATION_MS - (SystemClock.elapsedRealtime() - mStartTimeMs);

        if (leftMs < AFTER_FIRST_FRAME_MS) {
            Utils.removeCallbacks(mOnLongBuffering);
            Utils.postDelayed(mOnLongBuffering, AFTER_FIRST_FRAME_MS);
        }
    }

    /**
     * The user sought while the start loads (the player's controls or the media session, see PlayerCommands#onUserSeek): its loads
     * were cancelled for new ones, and its wait is timed again from now, the hang's check and the long buffering both. Not the app's
     * own seeks (see #onStartBuffering). DC36KVQY #1: the user skipped forward five times in a start's first 7 s, each cancelling its
     * loads, and 2.7 s after the last, with its video chunk reading at 9.2 Mbps, the start was taken for hung and reloaded; the user
     * left 6 s later.
     */
    public void onStartUserSeek() {
        if (!isStartBuffering()) {
            return;
        }

        Utils.removeCallbacks(mOnLongBuffering, mCheckSilentStart, mCheckHungStart);
        mStartTimeMs = SystemClock.elapsedRealtime();
        Utils.postDelayed(mOnLongBuffering, BUFFERING_DURATION_MS);
        Utils.postDelayed(mCheckSilentStart, SILENT_START_MS);
        Utils.postDelayed(mCheckHungStart, HUNG_START_MS);
    }

    /**
     * How long the start had loaded when it was found hung (see OnLongBuffering#isStartHung), -1 for a long buffering of its full time.
     * Read once, in the long buffering it came with.
     */
    public long takeHungStartMs() {
        long result = mHungStartMs;
        mHungStartMs = -1;

        return result;
    }

    /**
     * How long the stall had gone on when its loads were found too slow for it (see OnLongBuffering#isStallHopeless), -1 for a long
     * buffering of its full time. Read once, in the long buffering it came with.
     */
    public long takeHopelessStallMs() {
        long result = mHopelessStallMs;
        mHopelessStallMs = -1;

        return result;
    }

    private void checkHopelessStall() {
        if (!mIsPlayable || mStartTimeMs <= 0) {
            return;
        }

        long stallMs = SystemClock.elapsedRealtime() - mStartTimeMs;

        if (mCallback.isStallHopeless()) {
            mHopelessStallMs = stallMs;
            onLongBuffering();
            mHopelessStallMs = -1;
        } else if (mTotalDurationMs + stallMs + HUNG_START_CHECK_MS < BUFFERING_DURATION_MS) {
            Utils.postDelayed(mCheckHopelessStall, HUNG_START_CHECK_MS);
        }
    }

    private void checkSilentStart() {
        if (!isStartBuffering() || mCallback.onStartUnanswered()) {
            return;
        }

        if (SystemClock.elapsedRealtime() - mStartTimeMs + SILENT_START_CHECK_MS < HUNG_START_MS) {
            Utils.postDelayed(mCheckSilentStart, SILENT_START_CHECK_MS);
        }
    }

    private void checkHungStart() {
        if (!isStartBuffering()) {
            return;
        }

        long loadingMs = SystemClock.elapsedRealtime() - mStartTimeMs;

        if (mCallback.isStartHung()) {
            mHungStartMs = loadingMs;
            onLongBuffering();
        } else if (loadingMs + HUNG_START_CHECK_MS < BUFFERING_DURATION_MS) {
            Utils.postDelayed(mCheckHungStart, HUNG_START_CHECK_MS);
        }
    }

    private void onLongBuffering() {
        reset();
        mCallback.onLongBuffering();
        mHungStartMs = -1;
    }
}
