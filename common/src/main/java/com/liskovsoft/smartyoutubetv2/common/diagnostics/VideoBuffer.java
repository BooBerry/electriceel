package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

/**
 * How far past the position the video track is loaded, as the player's health was last sampled (see PlaybackHealth#onSample, every 2 s
 * or closer), for the loads' threads: a crawling response past its session's cuts is ended once more when the buffer is about to run out
 * (see the app's CrawlCutDataSource). YB67TAES #2: two cuts, then a third response trickled 295 KB in 20.5 s uncut, and the buffer ran
 * out. Told on the main thread, read on any.
 */
public final class VideoBuffer {
    /**
     * A sample older than this tells nothing (e.g. the player was released, or the main thread is held up)
     */
    static final long MAX_AGE_MS = 5_000;
    /**
     * {when (elapsed realtime), ahead of the position in ms, 1 when it played}, null for none
     */
    private static volatile long[] sSample;

    private VideoBuffer() {
    }

    /**
     * @param aheadMs of the video track alone (see PlaybackHealth.Sample#videoBufferedAheadMs), -1 when unknown
     */
    public static void onSample(long nowMs, long aheadMs, boolean isPlaying) {
        sSample = aheadMs >= 0 ? new long[] {nowMs, aheadMs, isPlaying ? 1 : 0} : null;
    }

    /**
     * What's left of it now: what the last sample had, less what played since at the playback's speed. -1 when not known.
     */
    public static long getAheadMs() {
        return getAheadMs(SystemClock.elapsedRealtime());
    }

    /**
     * @param nowMs elapsed realtime
     */
    public static long getAheadMs(long nowMs) {
        long[] sample = sSample;

        if (sample == null || nowMs < sample[0] || nowMs - sample[0] > MAX_AGE_MS) {
            return -1;
        }

        if (sample[2] == 0) {
            return sample[1];
        }

        float speed = PlaybackSpeed.get();

        return Math.max(0, sample[1] - Math.round((nowMs - sample[0]) * (speed > 0 ? speed : 1)));
    }

    /**
     * The player was released, or a test ended
     */
    public static void reset() {
        sSample = null;
    }
}
