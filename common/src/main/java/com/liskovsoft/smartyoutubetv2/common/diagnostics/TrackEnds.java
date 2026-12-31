package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;

/**
 * Whether the source of each of a SABR video's tracks told the player its end (see DefaultSabrChunkSource.TrackEndListener): a
 * renderer waits for its track till it's told, and a stall at a video's end didn't say which track hadn't been. KWBGDHPX's 32 end
 * stalls: the video renderer not ready on the last frame, the audio's ready, and nothing told that the video's source was never
 * asked again (see TimedLoadControl#isStarvedLoad). Told on the playback thread, read on the main one. A DASH source tells nothing
 * here.
 */
public final class TrackEnds {
    private static final Track sVideo = new Track();
    private static final Track sAudio = new Track();
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;

    private static final class Track {
        /**
         * Why its end was told (see DefaultSabrChunkSource.TrackEndListener), null while it wasn't
         */
        @Nullable
        String reason;
        long atMs;
        /**
         * How far before the video's duration its last segment ends, -1 when not known
         */
        long shortMs = -1;
        /**
         * Told at least once since the player was prepared: a SABR source's
         */
        boolean isKnown;
    }

    private TrackEnds() {
    }

    /**
     * See DefaultSabrChunkSource.TrackEndListener#onTrackEnd
     *
     * @param trackType the others (e.g. the subtitles') hold nothing up
     * @param reason null when the track loads again after its end was told (a seek back)
     */
    public static synchronized void onTrackEnd(int trackType, @Nullable String reason, long endMs, long durationMs) {
        Track track = trackType == C.TRACK_TYPE_VIDEO ? sVideo : trackType == C.TRACK_TYPE_AUDIO ? sAudio : null;

        if (track == null) {
            return;
        }

        track.isKnown = true;
        track.reason = reason;
        track.atMs = sClock.now();
        track.shortMs = reason != null && endMs >= 0 && durationMs >= 0 ? durationMs - endMs : -1;
    }

    /**
     * The player was prepared with a source (see TimedLoadControl#onPrepared): the ends told before aren't this one's
     */
    public static synchronized void onPrepared() {
        for (Track track : new Track[]{sVideo, sAudio}) {
            track.reason = null;
            track.shortMs = -1;
            track.isKnown = false;
        }
    }

    /**
     * Of a stall while the loading is held (see LoadHolds#addDetails), once a track's source told an end since the player was
     * prepared, for each track: videoEndTold / audioEndTold, whether its end is told (false: never, or it loads again since);
     * videoEndReason / audioEndReason, why ("duration": its loads reached the video's duration; "last_segment": short of it, the
     * segment its server numbered last came; "no_media": short of it, its server answered with no media; "format_end": sought past where
     * its format ends, as its init said); videoEndToldAgoMs / audioEndToldAgoMs, how long ago; videoEndShortMs / audioEndShortMs, how far
     * before the video's duration its last segment ends. None of them with a DASH source, or before either track told one.
     */
    static synchronized void addDetails(PlayerFailure failure) {
        if (!sVideo.isKnown && !sAudio.isKnown) {
            return;
        }

        long nowMs = sClock.now();

        for (Track track : new Track[]{sVideo, sAudio}) {
            String name = track == sVideo ? "video" : "audio";
            boolean isTold = track.reason != null;
            failure.detail(name + "EndTold", isTold)
                    .detail(name + "EndReason", track.reason)
                    .detail(name + "EndToldAgoMs", isTold ? nowMs - track.atMs : null)
                    .detail(name + "EndShortMs", isTold && track.shortMs >= 0 ? track.shortMs : null);
        }
    }

    @VisibleForTesting
    static synchronized void resetForTesting(@Nullable VideoStarts.Clock clock) {
        onPrepared();
        sClock = clock != null ? clock : SystemClock::elapsedRealtime;
    }
}
