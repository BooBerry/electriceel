package com.liskovsoft.leanbackassistant.channels;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

/**
 * How long a run of the home channels' update may go on (see UpdateChannelsTask#run): asked before each row, so a run ends between two
 * rows, not inside one. The work is every few minutes, and WorkManager stops a worker after 10: a worker that doesn't look goes on
 * all the same, the next ones waiting behind it. electriceel 3VJH4Y29 #1: a process with no screen ran 38 minutes till it died with
 * its heap full; this update is the one job that fetches rows with no screen, by inference. Hardening, not a cause found.
 */
public final class UpdateRunLimit {
    /**
     * Of a run: half of what WorkManager gives a worker. The next one begins with the rows it didn't come to (see RowOrder).
     */
    public static final long MAX_RUN_MS = 5 * 60 * 1_000;
    /**
     * How a run that came to its limit ended (see #getReached)
     */
    public static final String REACHED_TIME_LIMIT = "time_limit";
    public static final String REACHED_STOPPED = "stopped";

    /**
     * The worker was told to stop (see ListenableWorker#isStopped)
     */
    public interface StopCheck {
        boolean isStopped();
    }

    @VisibleForTesting
    interface Clock {
        long now();
    }

    private final StopCheck mStop;
    private final Clock mClock;
    private final long mDeadlineMs;
    @Nullable
    private String mReached;

    public UpdateRunLimit(StopCheck stop) {
        this(stop, SystemClock::elapsedRealtime, MAX_RUN_MS);
    }

    @VisibleForTesting
    UpdateRunLimit(StopCheck stop, Clock clock, long maxRunMs) {
        mStop = stop;
        mClock = clock;
        mDeadlineMs = clock.now() + maxRunMs;
    }

    /**
     * Whether the run is to end before its next row: the worker was stopped, or the run has gone on MAX_RUN_MS. Once reached, it stays.
     */
    public boolean isReached() {
        if (mReached == null) {
            if (mStop.isStopped()) {
                mReached = REACHED_STOPPED;
            } else if (mClock.now() >= mDeadlineMs) {
                mReached = REACHED_TIME_LIMIT;
            }
        }

        return mReached != null;
    }

    /**
     * Which limit the run came to (REACHED_STOPPED, REACHED_TIME_LIMIT), null for none
     */
    @Nullable
    public String getReached() {
        return mReached;
    }
}
