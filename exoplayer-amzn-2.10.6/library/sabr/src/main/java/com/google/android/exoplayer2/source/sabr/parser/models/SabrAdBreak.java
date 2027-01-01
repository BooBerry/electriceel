package com.google.android.exoplayer2.source.sabr.parser.models;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.source.sabr.parser.misc.Utils;
import com.google.android.exoplayer2.source.sabr.protos.videostreaming.Cuepoint;
import com.google.android.exoplayer2.source.sabr.protos.videostreaming.Cuepoint.CuepointEvent;
import com.google.android.exoplayer2.source.sabr.protos.videostreaming.CuepointInfo;
import com.google.android.exoplayer2.source.sabr.protos.videostreaming.CuepointList;
import com.google.android.exoplayer2.source.sabr.protos.videostreaming.TimeRange;

/**
 * The broadcaster's ad break that the segment asked of a live stream is in, as its server tells it (see CuepointList). To a client whose
 * ads the server stitches in (TV, IOS) it sends no media for such a segment, during the break and after it, and tells the break
 * instead; the others (VISIONOS) get the break's segments as any others (electriceel #300, GTaENpC2aF0).
 */
public final class SabrAdBreak {
    private static final int TYPE_AD = 1;
    /**
     * YouTube's name of it, e.g. "yt-broadcast:GTaENpC2aF0.2-1798764958816", null when it has none
     */
    @Nullable
    public final String id;
    /**
     * Of the segment asked for, -1 when not told
     */
    public final long sequenceNumber;
    /**
     * -1 when not told, e.g. a break with no end set yet
     */
    public final long durationMs;
    /**
     * In the media's time, -1 when not known
     */
    public final long endMs;

    private SabrAdBreak(@Nullable String id, long sequenceNumber, long durationMs, long endMs) {
        this.id = id;
        this.sequenceNumber = sequenceNumber;
        this.durationMs = durationMs;
        this.endMs = endMs;
    }

    /**
     * @return the break that holds the segment asked for, null for none: a break to come (PREDICT_START, sent with the media of the segments
     * before it) or one that's over (STOP) doesn't
     */
    @Nullable
    public static SabrAdBreak from(CuepointList cuepoints) {
        for (CuepointInfo info : cuepoints.getCuepointsList()) {
            Cuepoint cuepoint = info.getCuepoint();
            CuepointEvent event = cuepoint.getEvent();

            if (cuepoint.getType() != TYPE_AD || event != CuepointEvent.START && event != CuepointEvent.CONTINUE) {
                continue;
            }

            long durationMs = cuepoint.getTotalDurationSec() > 0 ? Math.round(cuepoint.getTotalDurationSec() * 1_000) : -1;

            return new SabrAdBreak(cuepoint.hasIdentifier() ? cuepoint.getIdentifier() : null,
                    info.hasSequenceNumber() ? info.getSequenceNumber() : -1, durationMs, getEndMs(info, durationMs));
        }

        return null;
    }

    /**
     * The segment begins playheadTimeSec into the break
     */
    private static long getEndMs(CuepointInfo info, long durationMs) {
        TimeRange timeRange = info.getTimeRange();

        if (durationMs < 0 || !timeRange.hasStartTicks() || timeRange.getTimescale() <= 0 || !info.getCuepoint().hasPlayheadTimeSec()) {
            return -1;
        }

        return Utils.ticksToMs(timeRange.getStartTicks(), timeRange.getTimescale())
                - Math.round(info.getCuepoint().getPlayheadTimeSec() * 1_000) + durationMs;
    }
}
