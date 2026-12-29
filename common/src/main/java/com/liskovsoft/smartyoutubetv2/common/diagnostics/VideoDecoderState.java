package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

/**
 * The player's video decoder as its health was last sampled (see ExoPlayerController#checkHealth, every 2 s or closer), for the failures
 * recorded where the renderer isn't at hand (e.g. a long stall's, see ErrorFixerController#onLongBuffering) and the fixes that depend on
 * it. Main thread.
 */
public final class VideoDecoderState {
    private static boolean sIsSampled;
    /**
     * -1 when unknown, e.g. a tunneled decoder that doesn't report each frame it shows
     */
    private static long sInputBuffers = -1;
    private static long sRenderedFrames = -1;
    private static boolean sIsTunneling;
    @Nullable
    private static TunneledFrames sTunneledFrames;
    /**
     * With this much of the video loaded past the position or more, a decoder that gives nothing out isn't waiting for its media (see
     * #getNoOutputMs): far more than its input buffers hold
     */
    static final long LOADED_AHEAD_MS = 3_000;
    /**
     * When it was last sampled, when the count of samples given to it last changed, and since when it has given nothing out with
     * input taken and the video loaded ahead (see #getNoOutputMs): in the clock's time, -1 for none. As sampled: a change between two
     * samples is seen at the second.
     */
    private static long sSampledAtMs = -1;
    private static long sInputChangedAtMs = -1;
    private static long sNoOutputSinceMs = -1;
    /**
     * What came out of it: frames shown, dropped, or decoded only to reach a position. -1 when unknown.
     */
    private static long sOutputBuffers = -1;
    /**
     * The frames shown as it was last flushed (see #onFlushed), -1 for not since its source was prepared
     */
    private static long sFlushedAtFrames = -1;
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;

    private VideoDecoderState() {
    }

    /**
     * @param tunneledFrames null when it isn't tunneled
     */
    public static void onSample(long inputBuffers, long renderedFrames, boolean isTunneling, @Nullable TunneledFrames tunneledFrames) {
        onSample(inputBuffers, renderedFrames, -1, -1, isTunneling, tunneledFrames);
    }

    /**
     * @param outputBuffers what came out of it so far: frames shown, dropped, or decoded only to reach a position (see
     *                      DecoderCounters), -1 when unknown
     * @param loadedAheadMs how far past the position the video track's samples are loaded, -1 when unknown
     * @param tunneledFrames null when it isn't tunneled
     */
    public static void onSample(long inputBuffers, long renderedFrames, long outputBuffers, long loadedAheadMs, boolean isTunneling,
                                @Nullable TunneledFrames tunneledFrames) {
        long nowMs = sClock.now();

        // It took a sample, or its count starts over with its renderer enabled again (e.g. a reload)
        if (!sIsSampled || inputBuffers != sInputBuffers) {
            sInputChangedAtMs = nowMs;
        }

        // Nothing out since the sample before, with input taken and the video loaded ahead: not a decoder with nothing to take, nor
        // one on its way to a position (its frames decoded only to get there come out). A tunneled one's frames aren't seen.
        boolean isIdle = sIsSampled && !isTunneling && inputBuffers > 0 && outputBuffers >= 0 && outputBuffers == sOutputBuffers
                && loadedAheadMs >= LOADED_AHEAD_MS;

        // From this sample: the one before may have had less loaded
        if (!isIdle) {
            sNoOutputSinceMs = -1;
        } else if (sNoOutputSinceMs < 0) {
            sNoOutputSinceMs = nowMs;
        }

        // Its renderer was enabled again (e.g. the video turned off and on): its frames count from 0, and the flush was of the one before
        if (renderedFrames < sRenderedFrames) {
            sFlushedAtFrames = -1;
        }

        sIsSampled = true;
        sSampledAtMs = nowMs;
        sInputBuffers = inputBuffers;
        sRenderedFrames = renderedFrames;
        sOutputBuffers = outputBuffers;
        sIsTunneling = isTunneling;
        sTunneledFrames = tunneledFrames;
    }

    /**
     * The player was prepared with a source (e.g. another video, or the same one again by a reload): its renderers start over, and
     * how long the decoder stood before isn't this source's. What was sampled last stays till its first sample.
     */
    public static void onPrepare() {
        sInputChangedAtMs = sClock.now();
        sNoOutputSinceMs = -1;
        sOutputBuffers = -1;
        sFlushedAtFrames = -1;
    }

    /**
     * It was flushed for a picture that stood still (see ErrorFixerController#applyDecoderFlush): its frames count from here (see
     * #isFlushedInVain)
     */
    public static void onFlushed() {
        sFlushedAtFrames = Math.max(0, sRenderedFrames);
        sNoOutputSinceMs = -1;
    }

    /**
     * As last sampled, it has shown no frame since it was flushed. 2VZF9GV7 #5: 100 frames shown before the flush and none after, 8
     * buffers taken in 16 s with 117 s loaded; the count of all its frames took it for a decoder that works, till the stall's 20 s.
     */
    public static boolean isFlushedInVain() {
        return sIsSampled && !sIsTunneling && sFlushedAtFrames >= 0 && sRenderedFrames >= 0 && sRenderedFrames <= sFlushedAtFrames;
    }

    /**
     * The player was released: what's known is of no decoder in use
     */
    public static void reset() {
        sIsSampled = false;
        sInputBuffers = -1;
        sRenderedFrames = -1;
        sOutputBuffers = -1;
        sSampledAtMs = -1;
        sInputChangedAtMs = -1;
        sNoOutputSinceMs = -1;
        sFlushedAtFrames = -1;
        sIsTunneling = false;
        sTunneledFrames = null;
    }

    @VisibleForTesting
    static void resetForTesting(@Nullable VideoStarts.Clock clock) {
        reset();
        sClock = clock != null ? clock : SystemClock::elapsedRealtime;
    }

    /**
     * As last sampled, how long the decoder has taken no sample: the count given to it stood still. -1 when it wasn't sampled, or has
     * no count. A picture that stands still while it plays is told apart by it: a decoder that takes nothing (KWBGDHPX #39-#41, #48:
     * 54, 76, 102 and 25 buffers standing for 8 s with 5-9 s buffered) from one that takes its input and shows nothing.
     */
    public static long getInputStillMs() {
        // Not sampled yet since its source was prepared (see #onPrepare): none of it so far
        return sIsSampled && sInputBuffers >= 0 && sInputChangedAtMs >= 0 ? Math.max(0, sSampledAtMs - sInputChangedAtMs) : -1;
    }

    /**
     * As last sampled, how long the decoder, not tunneled, has given nothing out (no frame shown, dropped, or decoded on its way to a
     * position) with input taken and LOADED_AHEAD_MS or more of the video loaded past the position: it has what it needs and stands.
     * -1 when it doesn't, or that isn't known. YB67TAES #3: a kept AV1 decoder took 16 buffers 1.7 s into a reload and showed nothing,
     * with 30 s buffered from 4.4 s on.
     */
    public static long getNoOutputMs() {
        return sIsSampled && sNoOutputSinceMs >= 0 ? sSampledAtMs - sNoOutputSinceMs : -1;
    }

    /**
     * The decoder shows the frames itself, in step with the audio (see DebugInfoMediaCodecVideoRenderer#isTunneling)
     */
    public static boolean isTunneling() {
        return sIsTunneling;
    }

    /**
     * The frames the decoder showed are counted (see DebugInfoMediaCodecVideoRenderer#isRenderedCountKnown). Not a tunneled decoder's
     * that has reported no frame past its first in this run, or none at all (its callback isn't promised for each frame): it tells
     * none whatever it shows.
     */
    public static boolean isRenderedCountKnown() {
        return sIsSampled && sRenderedFrames >= 0;
    }

    /**
     * As a failure's details: videoInputBuffers and videoRenderedFrames (null when unknown), videoInputStillMs and videoNoOutputMs (see
     * #getInputStillMs, #getNoOutputMs; null when not known, or it doesn't stand), videoFlushedInVain (see #isFlushedInVain), and a
     * tunneled decoder's (see #addTunnelingDetails). None when nothing was sampled.
     */
    public static void addDetails(PlayerFailure failure) {
        if (!sIsSampled) {
            return;
        }

        long inputStillMs = getInputStillMs();
        long noOutputMs = getNoOutputMs();
        failure.detail("videoInputBuffers", sInputBuffers >= 0 ? sInputBuffers : null)
                .detail("videoRenderedFrames", sRenderedFrames >= 0 ? sRenderedFrames : null)
                .detail("videoInputStillMs", inputStillMs >= 0 ? inputStillMs : null)
                .detail("videoNoOutputMs", noOutputMs >= 0 ? noOutputMs : null)
                .detail("videoFlushedInVain", isFlushedInVain() ? true : null);
        addTunnelingDetails(failure);
    }

    /**
     * Where a tunneled decoder is at against the position (see TunneledFrames#addTo), none when it isn't tunneled
     */
    public static void addTunnelingDetails(PlayerFailure failure) {
        TunneledFrames frames = sTunneledFrames;

        if (sIsTunneling && frames != null) {
            frames.addTo(failure);
        }
    }
}
