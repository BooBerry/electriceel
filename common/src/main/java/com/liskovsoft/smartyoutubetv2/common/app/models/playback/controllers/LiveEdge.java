package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

/**
 * The live position of a live stream: how far behind the end of its window it's played, and when it falls behind it.<br/>
 * One rule for the jump to it (Next, see {@link VideoStateController}) and the player's live indicator, so the indicator
 * reads "behind" exactly when Next would jump.
 */
public final class LiveEdge {
    /**
     * As the official app: the default of Live stream buffer (see PlayerTweaksData#getLiveBufferMs)
     */
    public static final int DEFAULT_BUFFER_MS = 15_000;
    /**
     * The choices of Live stream buffer, the default among them. At 0 (no buffer) the newest of the stream is played: nothing is loaded
     * past it, and a late segment stalls it.
     */
    public static final int[] BUFFER_CHOICES_MS = {60_000, 30_000, DEFAULT_BUFFER_MS, 10_000, 5_000, 2_000, 0};
    /**
     * Past the buffer a stream still counts as live: the playback drifts a few seconds behind it (buffering, a short pause)
     */
    private static final long BEHIND_MARGIN_MS = 5_000;

    private LiveEdge() {
    }

    /**
     * How far behind the end of the window a live stream is played: the buffer chosen. One above the default is no more than half its
     * window (e.g. 30 s of a stream without a history): before the window's start, its position isn't sought (see
     * ExoPlayerController#canSeekTo).
     * @param bufferMs Live stream buffer (see PlayerTweaksData#getLiveBufferMs)
     * @param windowMs the stream's window, the end of it; 0 or less when not known
     */
    public static long getBufferMs(long bufferMs, long windowMs) {
        return windowMs > 0 && bufferMs > DEFAULT_BUFFER_MS ? Math.min(bufferMs, Math.max(windowMs / 2, DEFAULT_BUFFER_MS)) : bufferMs;
    }

    /**
     * How far behind the end of the window a live stream counts as behind the live position
     * @param bufferMs Live stream buffer (see PlayerTweaksData#getLiveBufferMs)
     * @param windowMs the stream's window, the end of it; 0 or less when not known
     */
    public static long getThresholdMs(long bufferMs, long windowMs) {
        return getBufferMs(bufferMs, windowMs) + BEHIND_MARGIN_MS;
    }

    /**
     * The position is behind the live one (only meaningful on a live stream)
     * @param durationMs the end of the stream's window
     * @param bufferMs Live stream buffer (see PlayerTweaksData#getLiveBufferMs)
     */
    public static boolean isBehind(long durationMs, long positionMs, long bufferMs) {
        return durationMs - positionMs > getThresholdMs(bufferMs, durationMs);
    }
}
