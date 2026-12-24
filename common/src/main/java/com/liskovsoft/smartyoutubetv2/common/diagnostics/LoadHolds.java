package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import androidx.annotation.VisibleForTesting;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * When the player held its loading back (see LoadControl#shouldContinueLoading): e.g. its buffer was full, so a segment of the video
 * that started was asked for late (see VideoStarts). Told on the player's thread, read on the main one.
 */
public final class LoadHolds {
    /**
     * The last ones: a start only needs the ones since it was prepared
     */
    static final int MAX_HOLDS = 8;
    /**
     * Past it, what's buffered isn't a time: the player was told the period ended (see C#TIME_END_OF_SOURCE)
     */
    private static final long MAX_BUFFERED_MS = 24 * 60 * 60 * 1_000L;
    private static final ArrayDeque<Hold> sHolds = new ArrayDeque<>();
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    /**
     * The one going on, null when the player loads
     */
    private static Hold sOpen;
    /**
     * The load control's limits, as the player in use was made with (see #onLimits): -1 till one is
     */
    private static long sMinBufferMs = -1;
    private static long sMaxBufferMs = -1;

    private static final class Hold {
        final long startMs;
        final long bufferedMs;
        final long allocatedBytes;
        long endMs = -1;
        /**
         * The times the player loaded all the same, for a renderer that starved (see #onStarvedLoad)
         */
        int starvedLoads;

        Hold(long startMs, long bufferedMs, long allocatedBytes) {
            this.startMs = startMs;
            this.bufferedMs = bufferedMs;
            this.allocatedBytes = allocatedBytes;
        }
    }

    private LoadHolds() {
    }

    /**
     * The player decided whether to load more
     *
     * @param allocatedBytes what its buffer holds
     */
    public static synchronized void onDecision(boolean isLoading, long bufferedDurationUs, long allocatedBytes) {
        if (isLoading) {
            if (sOpen != null) {
                sOpen.endMs = sClock.now();
                sOpen = null;
            }

            return;
        }

        if (sOpen == null) {
            sOpen = new Hold(sClock.now(), bufferedDurationUs / 1_000, allocatedBytes);
            sHolds.addLast(sOpen);

            if (sHolds.size() > MAX_HOLDS) {
                sHolds.removeFirst();
            }
        }
    }

    /**
     * The hold going on (the load control's own decision, see #onDecision) was let through: the player buffers with play asked, a
     * renderer has nothing to play, and it loads all the same (see TimedLoadControl#isStarvedLoad). The hold goes on: its buffer is
     * as full as its limits allow.
     */
    public static synchronized void onStarvedLoad() {
        if (sOpen != null) {
            sOpen.starvedLoads++;
        }
    }

    /**
     * A player was made with a load control of these limits (see ExoPlayerInitializer#createLoadControl): it loads below the first,
     * and holds its loading back from the second
     */
    public static synchronized void onLimits(long minBufferMs, long maxBufferMs) {
        sMinBufferMs = minBufferMs;
        sMaxBufferMs = maxBufferMs;
    }

    /**
     * The player was prepared with a source (see LoadControl#onPrepared): it let go of the buffer before, so the hold going on ends,
     * and the ones before aren't of this source. Kept, the hold of the video before (e.g. its buffer full) showed in the next one's
     * start, from its prepare till its first decision to load.
     */
    public static synchronized void onPrepared() {
        if (sOpen != null) {
            sOpen.endMs = sClock.now();
            sOpen = null;
        }

        sHolds.clear();
    }

    /**
     * How long the player has held its loading back so far, -1 when it loads: a stall meanwhile has what it buffered, and waits for a
     * renderer that has nothing to play (see ErrorFixerController#runLongBufferingAction)
     */
    public static synchronized long getHeldMs() {
        return sOpen != null ? sClock.now() - sOpen.startMs : -1;
    }

    /**
     * As a stall's details (see ErrorFixerController#onLongBuffering): loadHeldMs, how long the player has held its loading back so far
     * (null when it loads), and loadHeldBufferedMs, what it had buffered when it began to (null when not a time, e.g. to the end).
     * While it holds: loadMinMs and loadMaxMs, the load control's limits (it loads below the first, holds from the second), and
     * loadStarvedLoads, the times the hold was let through for a renderer that starved (see #onStarvedLoad; null for none). KWBGDHPX's
     * 47 held stalls had to be matched by hand with the failure's buffer type to see the 5 s limit under their 5.0-9.8 s buffered.
     * And whether each track's source had told its end (see TrackEnds#addDetails).
     */
    public static synchronized void addDetails(PlayerFailure failure) {
        boolean isBufferedTime = sOpen != null && sOpen.bufferedMs >= 0 && sOpen.bufferedMs <= MAX_BUFFERED_MS;
        failure.detail("loadHeldMs", sOpen != null ? sClock.now() - sOpen.startMs : null)
                .detail("loadHeldBufferedMs", isBufferedTime ? sOpen.bufferedMs : null)
                .detail("loadMinMs", sOpen != null && sMinBufferMs >= 0 ? sMinBufferMs : null)
                .detail("loadMaxMs", sOpen != null && sMaxBufferMs >= 0 ? sMaxBufferMs : null)
                .detail("loadStarvedLoads", sOpen != null && sOpen.starvedLoads > 0 ? sOpen.starvedLoads : null);

        if (sOpen != null) {
            TrackEnds.addDetails(failure);
        }
    }

    /**
     * The ones between the times, cut to them, as stages of a start's buffering (in the clock's time)
     */
    static synchronized List<VideoStart.Stage> take(long fromMs, long toMs) {
        List<VideoStart.Stage> result = new ArrayList<>();

        for (Hold hold : sHolds) {
            long startMs = Math.max(hold.startMs, fromMs);
            long endMs = Math.min(hold.endMs >= 0 ? hold.endMs : toMs, toMs);

            if (endMs - startMs >= 1) {
                long megabytes = Math.round(hold.allocatedBytes / 1_000_000f);
                String detail = hold.bufferedMs >= 0 && hold.bufferedMs <= MAX_BUFFERED_MS
                        ? String.format(Locale.US, "buffered %.1f s, %d MB", hold.bufferedMs / 1_000f, megabytes)
                        : String.format(Locale.US, "buffered to the end, %d MB", megabytes);

                // It loaded all the same meanwhile, for a renderer that starved (see #onStarvedLoad)
                if (hold.starvedLoads > 0) {
                    detail += hold.starvedLoads == 1 ? ", let through once"
                            : String.format(Locale.US, ", let through %d times", hold.starvedLoads);
                }

                result.add(new VideoStart.Stage(VideoStarts.STAGE_LOADING_HELD, detail, 1, startMs, endMs));
            }
        }

        return result;
    }

    @VisibleForTesting
    static synchronized void resetForTesting(VideoStarts.Clock clock) {
        sHolds.clear();
        sOpen = null;
        sMinBufferMs = -1;
        sMaxBufferMs = -1;
        sClock = clock != null ? clock : SystemClock::elapsedRealtime;
    }
}
