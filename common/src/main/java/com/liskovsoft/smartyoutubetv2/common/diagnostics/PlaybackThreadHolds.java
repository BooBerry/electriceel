package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.Debug;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * How long the player's playback thread was held lately (a message of it ran that long, or it was kept from running), and the runtime's
 * garbage collections then: told with frame drops and freezes (see #addDetails). 8GM3WZN2: a frame drop's record had the main thread's
 * longest hold only, so a renderer that stood still while a chunk landed on its thread couldn't be told from a decoder that can't keep
 * up.
 * <p>
 * A probe is posted to the playback thread every PROBE_MS, one at a time, from a thread of its own while a player is set (see #start):
 * how late it ran is how long the thread was held before it. The collections are sampled once a second. Kept per second for
 * SECONDS_KEPT.
 * <p>
 * A hold of MIN_HOLD_MS or more is kept with where the thread stood in it, for a start (see #take). QES7H56H: two starts did nothing
 * for 3.1 and 4.0 s after the player was prepared, not even its seek, and a third had enough buffered and began 3.4 s later, all within
 * 34 s over Bluetooth sound. Most likely the audio output held the thread, and the report couldn't tell.
 */
public final class PlaybackThreadHolds {
    @VisibleForTesting
    static final long PROBE_MS = 100;
    private static final long GC_SAMPLE_MS = 1_000;
    @VisibleForTesting
    static final int SECONDS_KEPT = 30;
    /**
     * The shortest hold told with a start (see #take)
     */
    @VisibleForTesting
    static final long MIN_HOLD_MS = 500;
    /**
     * Held this long, the thread is looked at: before MIN_HOLD_MS is over, so a hold that's told has been seen
     */
    private static final long LOOK_AFTER_MS = 300;
    private static final int MAX_HOLDS = 8;
    private static final int MAX_FRAMES = 4;
    private static final String[] GC_STATS = {"art.gc.gc-count", "art.gc.gc-time", "art.gc.blocking-gc-count", "art.gc.blocking-gc-time"};
    private static final String[] GC_NAMES = {"count", "timeMs", "blockingCount", "blockingTimeMs"};
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    /**
     * By second (the clock's time / 1000) modulo SECONDS_KEPT: the second it holds, -1 for none; the longest lateness of a probe that
     * ran in it
     */
    private static final long[] sSeconds = new long[SECONDS_KEPT];
    private static final long[] sLongestMs = new long[SECONDS_KEPT];
    /**
     * By second as above: the collections' stats (see GC_STATS) sampled in it, null for none
     */
    private static final long[][] sGc = new long[SECONDS_KEPT][];
    /**
     * When the probe in flight was posted, -1 for none: held now, the thread is late by the time since
     */
    private static long sPostedAtMs = -1;
    /**
     * Where the thread stood in the hold going on (see #describe), null when it wasn't looked at
     */
    @Nullable
    private static String sHeldIn;
    private static final ArrayDeque<Hold> sHolds = new ArrayDeque<>();
    @Nullable
    private static Handler sWatchHandler;
    @Nullable
    private static Handler sPlaybackHandler;
    private static final Runnable sTick = PlaybackThreadHolds::tick;
    private static long sLastGcSampleMs = -1;

    private static final class Hold {
        final long startMs;
        final long endMs;
        @Nullable
        final String heldIn;

        Hold(long startMs, long endMs, @Nullable String heldIn) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.heldIn = heldIn;
        }
    }

    static {
        reset();
    }

    private PlaybackThreadHolds() {
    }

    /**
     * The player's playback thread is watched from now on (a new player's replaces the one before's). On the main thread.
     */
    public static synchronized void start(@Nullable Looper playbackLooper) {
        if (playbackLooper == null) {
            return;
        }

        if (sWatchHandler == null) {
            HandlerThread thread = new HandlerThread("PlaybackThreadWatch");
            thread.start();
            sWatchHandler = new Handler(thread.getLooper());
        }

        sPlaybackHandler = new Handler(playbackLooper);
        sPostedAtMs = -1;
        sHeldIn = null;
        sWatchHandler.removeCallbacks(sTick);
        sWatchHandler.post(sTick);
    }

    /**
     * The player is released: not watched till another is set
     */
    public static synchronized void stop() {
        sPlaybackHandler = null;
        sPostedAtMs = -1;
        sHeldIn = null;

        if (sWatchHandler != null) {
            sWatchHandler.removeCallbacks(sTick);
        }
    }

    private static void tick() {
        Handler playbackHandler;
        long nowMs = sClock.now();

        synchronized (PlaybackThreadHolds.class) {
            playbackHandler = sPlaybackHandler;

            if (playbackHandler == null || sWatchHandler == null) {
                return;
            }

            sWatchHandler.postDelayed(sTick, PROBE_MS);
        }

        if (sLastGcSampleMs < 0 || nowMs - sLastGcSampleMs >= GC_SAMPLE_MS) {
            sLastGcSampleMs = nowMs;
            onGcSample(nowMs, readGcStats());
        }

        lookAtHold(playbackHandler.getLooper().getThread(), nowMs);

        synchronized (PlaybackThreadHolds.class) {
            // The one before hasn't run yet: the thread is held, and its lateness grows till it does
            if (sPostedAtMs >= 0) {
                return;
            }

            long postedAtMs = nowMs;
            sPostedAtMs = postedAtMs;
            sHeldIn = null;

            if (!playbackHandler.post(() -> onProbe(postedAtMs, sClock.now()))) {
                // Its looper quit (the player released)
                sPostedAtMs = -1;
            }
        }
    }

    /**
     * Held for a while: where the thread stands, looked at once a hold
     */
    private static void lookAtHold(Thread thread, long nowMs) {
        long postedAtMs;

        synchronized (PlaybackThreadHolds.class) {
            postedAtMs = sPostedAtMs;

            if (postedAtMs < 0 || sHeldIn != null || nowMs - postedAtMs < LOOK_AFTER_MS) {
                return;
            }
        }

        String heldIn = describe(thread.getStackTrace());

        synchronized (PlaybackThreadHolds.class) {
            // Still the same hold: one that ended meanwhile isn't where it is now
            if (sPostedAtMs == postedAtMs) {
                sHeldIn = heldIn;
            }
        }
    }

    /**
     * The innermost frames, MAX_FRAMES at most, the language's own left out, e.g. "AudioTrack.native_release < AudioTrack.release <
     * DefaultAudioSink.reset < MediaCodecAudioRenderer.onReset": null for none
     */
    @VisibleForTesting
    @Nullable
    static String describe(StackTraceElement[] stack) {
        StringBuilder result = new StringBuilder();
        int count = 0;

        for (StackTraceElement frame : stack) {
            String className = frame.getClassName();

            if (className.startsWith("java.") || className.startsWith("jdk.") || className.startsWith("sun.")
                    || className.startsWith("libcore.") || className.startsWith("dalvik.")) {
                continue;
            }

            result.append(count > 0 ? " < " : "").append(className.substring(className.lastIndexOf('.') + 1)).append('.')
                    .append(frame.getMethodName());

            if (++count >= MAX_FRAMES) {
                break;
            }
        }

        return count > 0 ? result.toString() : null;
    }

    /**
     * A probe posted at a time ran at another, on the playback thread
     */
    @VisibleForTesting
    static synchronized void onProbe(long postedAtMs, long ranAtMs) {
        long lateMs = Math.max(0, ranAtMs - postedAtMs);

        if (sPostedAtMs == postedAtMs) {
            sPostedAtMs = -1;

            if (lateMs >= MIN_HOLD_MS) {
                sHolds.addLast(new Hold(postedAtMs, ranAtMs, sHeldIn));

                if (sHolds.size() > MAX_HOLDS) {
                    sHolds.removeFirst();
                }
            }

            sHeldIn = null;
        }

        int index = indexOf(ranAtMs);
        sLongestMs[index] = Math.max(sLongestMs[index], lateMs);
    }

    /**
     * The holds of MIN_HOLD_MS or more between the times, one going on too, cut to them, as stages of a start's buffering (in the clock's
     * time): its detail where the thread stood, e.g. "in AudioTrack.native_release < AudioTrack.release < …"
     */
    static synchronized List<VideoStart.Stage> take(long fromMs, long toMs) {
        List<Hold> holds = new ArrayList<>(sHolds);

        if (sPostedAtMs >= 0 && toMs - sPostedAtMs >= MIN_HOLD_MS) {
            holds.add(new Hold(sPostedAtMs, toMs, sHeldIn));
        }

        List<VideoStart.Stage> result = new ArrayList<>();

        for (Hold hold : holds) {
            long startMs = Math.max(hold.startMs, fromMs);
            long endMs = Math.min(hold.endMs, toMs);

            if (endMs > startMs) {
                result.add(new VideoStart.Stage(VideoStarts.STAGE_PLAYBACK_THREAD, hold.heldIn != null ? "in " + hold.heldIn : null, 1,
                        startMs, endMs));
            }
        }

        return result;
    }

    /**
     * The collections' stats (see GC_STATS) at a time, null for not known
     */
    @VisibleForTesting
    static synchronized void onGcSample(long atMs, @Nullable long[] stats) {
        if (stats == null) {
            return;
        }

        int index = indexOf(atMs);

        // The first of its second: the window from it has what ran in the second after
        if (sGc[index] == null) {
            sGc[index] = stats;
        }
    }

    /**
     * The longest the playback thread was held in the last windowMs (one held still counted), -1 when it wasn't watched
     */
    public static synchronized long getLongestHoldMs(long windowMs) {
        long nowMs = sClock.now();
        long fromSecond = (nowMs - windowMs) / 1_000;
        long nowSecond = nowMs / 1_000;
        long longestMs = sPostedAtMs >= 0 ? nowMs - sPostedAtMs : -1;

        for (int i = 0; i < SECONDS_KEPT; i++) {
            if (sSeconds[i] >= fromSecond && sSeconds[i] <= nowSecond) {
                longestMs = Math.max(longestMs, sLongestMs[i]);
            }
        }

        return longestMs;
    }

    /**
     * Of the last windowMs, as the details of frame drops and freezes: playbackThreadHoldMs, the longest the playback thread was held
     * (one held still counted), playbackThreadHeldIn, where it stood in the longest hold of MIN_HOLD_MS or more (left out for none), and
     * gc, the collections that ran then, {"count", "timeMs", "blockingCount", "blockingTimeMs"} (left out when not known)
     */
    public static synchronized void addDetails(PlayerFailure failure, long windowMs) {
        long nowMs = sClock.now();
        long fromSecond = (nowMs - windowMs) / 1_000;
        long nowSecond = nowMs / 1_000;
        long longestMs = sPostedAtMs >= 0 ? nowMs - sPostedAtMs : 0;
        boolean isWatched = sPostedAtMs >= 0;
        long[] firstGc = null;
        long firstGcSecond = Long.MAX_VALUE;

        for (int i = 0; i < SECONDS_KEPT; i++) {
            long second = sSeconds[i];

            if (second < fromSecond || second > nowSecond) {
                continue;
            }

            isWatched = true;
            longestMs = Math.max(longestMs, sLongestMs[i]);

            if (sGc[i] != null && second < firstGcSecond) {
                firstGcSecond = second;
                firstGc = sGc[i];
            }
        }

        if (!isWatched) {
            return;
        }

        failure.detail("playbackThreadHoldMs", longestMs);
        String heldIn = getLongestHeldIn(nowMs - windowMs, nowMs);

        if (heldIn != null) {
            failure.detail("playbackThreadHeldIn", heldIn);
        }

        long[] nowGc = firstGc != null ? readGcStats() : null;

        if (firstGc == null || nowGc == null) {
            return;
        }

        try {
            JSONObject gc = new JSONObject();

            for (int i = 0; i < GC_NAMES.length; i++) {
                if (firstGc[i] >= 0 && nowGc[i] >= 0) {
                    gc.put(GC_NAMES[i], Math.max(0, nowGc[i] - firstGc[i]));
                }
            }

            if (gc.length() > 0) {
                failure.detail("gc", gc);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Where the thread stood in the longest hold of MIN_HOLD_MS or more that reached into the times, one going on too: null for none, or
     * not looked at
     */
    @Nullable
    private static String getLongestHeldIn(long fromMs, long toMs) {
        Hold longest = sPostedAtMs >= 0 && toMs - sPostedAtMs >= MIN_HOLD_MS ? new Hold(sPostedAtMs, toMs, sHeldIn) : null;

        for (Hold hold : sHolds) {
            if (hold.endMs >= fromMs && (longest == null || hold.endMs - hold.startMs > longest.endMs - longest.startMs)) {
                longest = hold;
            }
        }

        return longest != null ? longest.heldIn : null;
    }

    /**
     * The slot of the time's second, cleared when it held an older one
     */
    private static int indexOf(long atMs) {
        long second = atMs / 1_000;
        int index = (int) (second % SECONDS_KEPT);

        if (sSeconds[index] != second) {
            sSeconds[index] = second;
            sLongestMs[index] = 0;
            sGc[index] = null;
        }

        return index;
    }

    /**
     * The runtime's stats (see GC_STATS), -1 for one not told; null when none is (e.g. the tests' JVM)
     */
    @VisibleForTesting
    static long[] readGcStats() {
        long[] result = new long[GC_STATS.length];
        boolean hasAny = false;

        for (int i = 0; i < GC_STATS.length; i++) {
            result[i] = -1;

            try {
                String value = Debug.getRuntimeStat(GC_STATS[i]);

                if (value != null) {
                    result[i] = Long.parseLong(value.trim());
                    hasAny = true;
                }
            } catch (RuntimeException | LinkageError e) {
                // Not told as a number, or not at all
            }
        }

        return hasAny ? result : null;
    }

    @VisibleForTesting
    static synchronized void reset() {
        for (int i = 0; i < SECONDS_KEPT; i++) {
            sSeconds[i] = -1;
            sLongestMs[i] = 0;
            sGc[i] = null;
        }

        sPostedAtMs = -1;
        sHeldIn = null;
        sHolds.clear();
    }
}
