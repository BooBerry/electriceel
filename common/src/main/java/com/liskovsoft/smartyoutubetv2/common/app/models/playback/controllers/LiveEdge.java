package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import androidx.annotation.VisibleForTesting;

/**
 * The live position of a live stream: how far behind the end of its window it's played, and when it falls behind it.<br/>
 * One rule for the jump to it (Next and the live indicator itself, clicked: see {@link VideoStateController}) and the player's live
 * indicator, so the indicator reads "behind" exactly when they would jump.
 */
public final class LiveEdge {
    /**
     * The default of Live stream buffer (see PlayerTweaksData#getLiveBufferMs)
     */
    public static final int DEFAULT_BUFFER_MS = 5_000;
    /**
     * The official app's, the default before: one above it is capped to half the window, not below it (see #getBufferMs)
     */
    public static final int OLD_DEFAULT_BUFFER_MS = 15_000;
    /**
     * As near as each stream plays (see #getBufferMs): 2 s behind of 1 s segments (ultra low latency), 3 s of 2 s ones (low latency), 6 s
     * of 5 s ones. 1 s and no buffer were choices too, and played the same.
     */
    public static final int NEAREST_BUFFER_MS = 2_000;
    /**
     * The choices of Live stream buffer, the default among them
     */
    public static final int[] BUFFER_CHOICES_MS = {60_000, 30_000, 15_000, 10_000, DEFAULT_BUFFER_MS, NEAREST_BUFFER_MS};
    /**
     * The least of the buffer, past the stream's newest segment: played nearer to the end of the window than a segment and this, a live
     * stream has no whole segment to load. A4XC89JA OQgUvDIu1Q4: joined 95 ms before the end, it loaded nothing for 11.7 s,
     * till the viewer pressed play and it began three minutes behind live.
     */
    private static final long SEGMENT_MARGIN_MS = 1_000;
    /**
     * The longest of a live stream, for one whose segments aren't known
     */
    private static final long DEFAULT_SEGMENT_MS = 5_000;
    /**
     * How long the segments of the live stream opened last are, 0 before the first (see #setSegmentDurationMs)
     */
    private static volatile long sSegmentMs;
    /**
     * Past the buffer a stream still counts as live: the playback drifts a few seconds behind it (buffering, a short pause)
     */
    private static final long BEHIND_MARGIN_MS = 5_000;

    private LiveEdge() {
    }

    /**
     * Of the stream being opened, told with its formats (see VideoStateController#setLiveSegmentDurationUs): one rule for the jump and
     * the indicator needs it here
     *
     * @param durationMs 0 or less when not known (e.g. an HLS URL's)
     */
    static void setSegmentDurationMs(long durationMs) {
        sSegmentMs = durationMs > 0 ? durationMs : DEFAULT_SEGMENT_MS;
    }

    @VisibleForTesting
    static void resetSegmentForTesting() {
        sSegmentMs = 0;
    }

    /**
     * How far behind the end of the window a live stream is played: the buffer chosen. One above 15 s is no more than half its
     * window (e.g. 30 s of a stream without a history): before the window's start, its position isn't sought (see
     * ExoPlayerController#canSeekTo). One lower than a segment of the stream, no buffer too, is as near as it has a whole one to play
     * (see SEGMENT_MARGIN_MS).
     * @param bufferMs Live stream buffer (see PlayerTweaksData#getLiveBufferMs)
     * @param windowMs the stream's window, the end of it; 0 or less when not known
     */
    public static long getBufferMs(long bufferMs, long windowMs) {
        long segmentMs = sSegmentMs;
        long leastMs = segmentMs > 0 ? Math.min(segmentMs + SEGMENT_MARGIN_MS, OLD_DEFAULT_BUFFER_MS) : 0;

        return windowMs > 0 && bufferMs > OLD_DEFAULT_BUFFER_MS ? Math.min(bufferMs, Math.max(windowMs / 2, OLD_DEFAULT_BUFFER_MS))
                : Math.max(bufferMs, leastMs);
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
     * A distance from the end of the window the stall checks tell the head by (see ErrorFixerController#isLiveHeadStill): set for a
     * stream played 15 s behind, farther by as much as it's played farther behind. A 60 s buffer stands 60 s behind at its head.
     * @param ms the distance for a stream played 15 s behind or less
     * @param bufferMs Live stream buffer (see PlayerTweaksData#getLiveBufferMs)
     * @param windowMs the stream's window, the end of it; 0 or less when not known
     */
    public static long getPastBufferMs(long ms, long bufferMs, long windowMs) {
        return ms + Math.max(0, getBufferMs(bufferMs, windowMs) - OLD_DEFAULT_BUFFER_MS);
    }

    /**
     * Near enough the head of a live stream to play no faster than 1x (see VideoStateController#restoreSpeed): within nearHeadMs, or
     * within the live position's own reach when the buffer is farther (a 60 s buffer joins 60 s behind or more, see getLiveJoinMs)
     * @param bufferMs Live stream buffer (see PlayerTweaksData#getLiveBufferMs)
     */
    public static boolean isNearHead(long durationMs, long positionMs, long bufferMs, long nearHeadMs) {
        return durationMs - positionMs < Math.max(nearHeadMs, getThresholdMs(bufferMs, durationMs));
    }

    /**
     * The position is behind the live one (only meaningful on a live stream)
     * @param durationMs the end of the stream's window
     * @param bufferMs Live stream buffer (see PlayerTweaksData#getLiveBufferMs)
     */
    public static boolean isBehind(long durationMs, long positionMs, long bufferMs) {
        return durationMs - positionMs > getThresholdMs(bufferMs, durationMs);
    }

    /**
     * A seek back on a live stream its server plays at one position only (DVR off, a "Station" too: see
     * SabrManifest#isPinnedToLiveEdge). The server answers a seek to any time with that position, so 80 s of rewinds held the picture
     * for 3.8 s and played on from the live edge, ahead of where it was (upstream SmartTube #6597, 2026-12-09): it isn't made (see
     * ExoPlayerController#isRewindRefused). Nor is one to where the playback is, answered the same way (e.g. the seek bar confirmed
     * where it began, the playback paused meanwhile). A seek ahead is, and goes to that position, as a jump to live does.
     *
     * @param positionMs where to
     * @param currentPositionMs where the playback is
     */
    public static boolean isRewindRefused(boolean isPinnedToLiveEdge, long positionMs, long currentPositionMs) {
        return isPinnedToLiveEdge && positionMs <= currentPositionMs;
    }
}
