package com.liskovsoft.smartyoutubetv2.common.misc;

import android.os.SystemClock;

import androidx.annotation.NonNull;

import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

public class BufferingDetector {
    private static final long BUFFERING_WINDOW_MS = 60_000;
    private static final long BUFFERING_DURATION_MS = 20_000;
    
    private long mBeginTimeMs;
    private long mStartTimeMs;
    private long mTotalDurationMs;
    private final Runnable mOnLongBuffering = this::onLongBuffering;
    private final OnLongBuffering mCallback;
    private boolean mIsPlayable;

    public interface OnLongBuffering {
        void onLongBuffering();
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
    }

    public void onStopBuffering() {
        Utils.removeCallbacks(mOnLongBuffering);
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
        Utils.removeCallbacks(mOnLongBuffering);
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

    private void onLongBuffering() {
        reset();
        mCallback.onLongBuffering();
    }
}
