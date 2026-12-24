package com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer;

/**
 * Counts the refreshes of the screen that get a new picture, from when each frame is given to be shown: of two frames for one refresh only
 * the last is seen. What the frames dropped don't tell: a Fire TV Stick 4K (AFTKRT) dropped 54 of 180 frames a second late at 3x, and its
 * 60 Hz screen still got a new picture at 92 % of its refreshes.
 * <p>
 * Frames are counted on the playback thread, the rest is of any.
 */
final class NewPictureCounter {
    private static final double NANOS_PER_SECOND = 1_000_000_000;
    /**
     * Of how far off a frame's time is from the refresh it's taken for, this part moves the refreshes to come: the rate told is off by a
     * little from the screen's
     */
    private static final double CORRECTION = 1 / 64d;
    private volatile float mRefreshRate = -1;
    private volatile long mCount;
    private boolean mHasRefresh;
    /**
     * Of the last refresh with a new picture, in the time of {@link System#nanoTime()}
     */
    private double mLastRefreshNs;

    /**
     * @param refreshRate the screen's, -1 when not known: nothing is counted then
     */
    void setRefreshRate(float refreshRate) {
        mRefreshRate = refreshRate;
    }

    /**
     * @param showAtNs when it's shown, in the time of {@link System#nanoTime()}: not before now
     */
    void onFrame(long showAtNs) {
        float refreshRate = mRefreshRate;

        if (refreshRate <= 0) {
            return;
        }

        if (!mHasRefresh) {
            mHasRefresh = true;
            mLastRefreshNs = showAtNs;
            mCount++;
            return;
        }

        double refreshNs = NANOS_PER_SECOND / refreshRate;
        long refreshes = Math.round((showAtNs - mLastRefreshNs) / refreshNs);

        // In place of the last one, or before it
        if (refreshes < 1) {
            return;
        }

        mLastRefreshNs += refreshes * refreshNs;
        mLastRefreshNs += (showAtNs - mLastRefreshNs) * CORRECTION;
        mCount++;
    }

    /**
     * The refreshes that got a new picture so far, -1 when the screen's rate isn't known
     */
    long getCount() {
        return mRefreshRate > 0 ? mCount : -1;
    }
}
