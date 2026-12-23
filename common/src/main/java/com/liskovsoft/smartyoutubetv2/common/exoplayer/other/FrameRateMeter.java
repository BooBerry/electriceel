package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.Renderer;
import com.google.android.exoplayer2.source.SampleQueue;
import com.google.android.exoplayer2.source.SampleStream;
import com.google.android.exoplayer2.source.chunk.ChunkSampleStream;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.HashMap;
import java.util.Map;

/**
 * A video's real frame rate, timed from its frames as they're loaded, before they play (see ChunkSampleStream#videoSampleListenerFactory):
 * YouTube tells 59.94 and 60 as 60 alike (29.97 as 30, 23.976 as 24), and a display at the other one repeats or skips a frame every
 * 16.7 s (see AutoFrameRateHelper#getPlayFrameRate).<br/>
 * Timed from a keyframe over frames of one format, in a row: 1 s of them, or 3 s of a WebM's, whose times are of whole ms (59.94 against
 * 60 is 3 ms in 3 s). Known only near a common rate (not e.g. a variable one), and snapped to it. A stream's own, so a player's.<br/>
 * An MP4's is known from the durations its first fragment lists, before a frame of it is loaded (see #onFragmentFrames): its frames'
 * times are whole ms here too, and 3 s of them is 10 MB of a 2160p60. 86E5ATQ6: nine starts of a 2160p60 waited the AFR's whole 2 s for
 * the rate and began at 3.3-4.5 s, and eight more waited up to 2 s to find they needed no other mode.
 */
public final class FrameRateMeter implements SampleQueue.SampleListener {
    /**
     * Frames timed over this at least, times of whole ms: 1 ms off in 3 s is 0.033% (see MAX_ERROR)
     */
    @VisibleForTesting
    static final long MIN_SPAN_US = 3_000_000;
    /**
     * Frames timed over this at least, finer times (e.g. an MP4's)
     */
    @VisibleForTesting
    static final long MIN_FINE_SPAN_US = 1_000_000;
    /**
     * A frame of the format this far after the latest, or this far before the first, starts the timing again: not of the run (e.g. a
     * seek, or the format loaded again from later on). Frames are 42 ms apart at 24 fps.
     */
    private static final long MAX_GAP_US = 250_000;
    /**
     * A fragment of fewer frames says too little: its durations are rounded to its timescale
     */
    private static final int MIN_FRAGMENT_FRAMES = 10;
    /**
     * Frames come before ones they're shown before at most (e.g. AVC's B-frames): this many of the latest aren't timed, a frame before
     * them may still come
     */
    private static final int MAX_REORDERED = 8;
    /**
     * The rates videos are made at
     */
    private static final float[] RATES = {23.976f, 24, 25, 29.97f, 30, 47.952f, 48, 50, 59.94f, 60, 100, 119.88f, 120};
    /**
     * Off a rate by this much at most: 59.94 against 60 is 0.1%, so it's never taken for the other
     */
    private static final float MAX_ERROR = 0.0004f;
    @Nullable
    private static volatile Runnable sOnMeasured;
    /**
     * Of each format (see Format#id)
     */
    private final Map<String, Run> mRuns = new HashMap<>();
    private final Map<String, Measured> mMeasured = new HashMap<>();

    private static final class Run {
        /**
         * Of the keyframe timed from, C#TIME_UNSET till one comes
         */
        long firstUs = C.TIME_UNSET;
        long lastUs;
        /**
         * Since the keyframe, it with them
         */
        int samples;
        boolean isWholeMs;
        /**
         * The latest times (see MAX_REORDERED), the earliest first
         */
        final long[] latestUs = new long[MAX_REORDERED + 1];
        int latestCount;
    }

    private static final class Measured {
        final float frameRate;
        /**
         * The format's own (see Format#frameRate)
         */
        final float formatFrameRate;

        Measured(float frameRate, float formatFrameRate) {
            this.frameRate = frameRate;
            this.formatFrameRate = formatFrameRate;
        }
    }

    /**
     * Times each video stream's frames with the AFR on (see PlayerData#isAfrEnabled), read as a stream is made: with it off, nothing
     */
    public static void install(Context context) {
        Context appContext = context.getApplicationContext();
        ChunkSampleStream.videoSampleListenerFactory = () -> PlayerData.instance(appContext).isAfrEnabled() ? new FrameRateMeter() : null;
    }

    /**
     * Told on the main thread when a format's rate is known or changes (see AutoFrameRateController): it may be another player's
     */
    public static void setOnMeasured(@Nullable Runnable onMeasured) {
        sOnMeasured = onMeasured;
    }

    /**
     * The meter of the stream the renderer plays, null if none (e.g. the AFR off when it was made, or not a stream of chunks)
     */
    @Nullable
    public static FrameRateMeter of(@Nullable Renderer renderer) {
        SampleStream stream = renderer != null ? renderer.getStream() : null;
        SampleQueue.SampleListener listener = stream instanceof ChunkSampleStream ? ((ChunkSampleStream<?>) stream).getVideoSampleListener() : null;

        return listener instanceof FrameRateMeter ? (FrameRateMeter) listener : null;
    }

    /**
     * The format's frame rate, or if not timed, the one of another format told at the same rate (e.g. the 720p of a 1080p): the video's
     * formats are made from one source.
     *
     * @param formatFrameRate the format's own (see Format#frameRate)
     * @return 0 if not known
     */
    public synchronized float getFrameRate(@Nullable String formatId, float formatFrameRate) {
        Measured measured = mMeasured.get(toKey(formatId));

        if (measured != null) {
            return measured.frameRate;
        }

        for (Measured other : mMeasured.values()) {
            if (formatFrameRate > 0 && other.formatFrameRate == formatFrameRate) {
                return other.frameRate;
            }
        }

        return 0;
    }

    @Override
    public void onSampleQueued(long timeUs, int flags, @Nullable Format format) {
        boolean isChanged;

        synchronized (this) {
            isChanged = onSample(timeUs, (flags & C.BUFFER_FLAG_KEY_FRAME) != 0, format);
        }

        Runnable onMeasured = sOnMeasured;

        if (isChanged && onMeasured != null) {
            Utils.post(onMeasured);
        }
    }

    /**
     * Only for a format whose rate isn't known yet: the frames timed say what a fragment's rounded durations may not
     */
    @Override
    public void onFragmentFrames(int frames, long durationUs, @Nullable Format format) {
        float rate = frames >= MIN_FRAGMENT_FRAMES && durationUs > 0 ? snap(frames * 1_000_000f / durationUs) : 0;

        if (rate <= 0) {
            return;
        }

        synchronized (this) {
            String key = toKey(format != null ? format.id : null);

            if (mMeasured.containsKey(key)) {
                return;
            }

            mMeasured.put(key, new Measured(rate, format != null && format.frameRate > 0 ? format.frameRate : 0));
        }

        Runnable onMeasured = sOnMeasured;

        if (onMeasured != null) {
            Utils.post(onMeasured);
        }
    }

    @Override
    public synchronized void onReset() {
        // The frames queued are let go: timed again from the next keyframe. The rates known stay, the formats' whatever time they're from.
        mRuns.clear();
    }

    /**
     * @return true if the format's rate is known now or changed
     */
    private boolean onSample(long timeUs, boolean isKeyframe, @Nullable Format format) {
        String key = toKey(format != null ? format.id : null);
        Run run = mRuns.get(key);

        if (run == null) {
            run = new Run();
            mRuns.put(key, run);
        } else if (run.firstUs != C.TIME_UNSET && (timeUs - run.lastUs > MAX_GAP_US || run.firstUs - timeUs > MAX_GAP_US)) {
            run.firstUs = C.TIME_UNSET;
        }

        if (run.firstUs == C.TIME_UNSET) {
            // From a keyframe: no frame shown after it came before it
            if (!isKeyframe) {
                return false;
            }

            run.firstUs = timeUs;
            run.lastUs = timeUs;
            run.samples = 0;
            run.isWholeMs = true;
            run.latestCount = 0;
        }

        run.firstUs = Math.min(run.firstUs, timeUs);
        run.lastUs = Math.max(run.lastUs, timeUs);
        run.samples++;
        run.isWholeMs &= timeUs % 1_000 == 0;
        addLatest(run, timeUs);

        if (run.latestCount < run.latestUs.length) {
            return false;
        }

        // Up to the earliest of the latest, all frames came: they're timed
        long untilUs = run.latestUs[0];
        long spanUs = untilUs - run.firstUs;

        if (spanUs < (run.isWholeMs ? MIN_SPAN_US : MIN_FINE_SPAN_US)) {
            return false;
        }

        float rate = snap((run.samples - MAX_REORDERED - 1) * 1_000_000f / spanUs);

        if (rate <= 0) {
            return false;
        }

        Measured known = mMeasured.get(key);

        if (known != null && known.frameRate == rate) {
            return false;
        }

        mMeasured.put(key, new Measured(rate, format != null && format.frameRate > 0 ? format.frameRate : 0));

        return true;
    }

    /**
     * Keeps the latest times, the earliest first
     */
    private static void addLatest(Run run, long timeUs) {
        long[] latest = run.latestUs;
        int count = run.latestCount;

        if (count == latest.length) {
            if (timeUs <= latest[0]) {
                return;
            }

            // The earliest drops out
            System.arraycopy(latest, 1, latest, 0, count - 1);
            count--;
        }

        int i = count;

        while (i > 0 && latest[i - 1] > timeUs) {
            latest[i] = latest[i - 1];
            i--;
        }

        latest[i] = timeUs;
        run.latestCount = count + 1;
    }

    /**
     * @return the common rate near this one, 0 if none
     */
    @VisibleForTesting
    static float snap(float rate) {
        for (float common : RATES) {
            if (Math.abs(rate - common) <= common * MAX_ERROR) {
                return common;
            }
        }

        return 0;
    }

    private static String toKey(@Nullable String formatId) {
        return formatId != null ? formatId : "";
    }
}
