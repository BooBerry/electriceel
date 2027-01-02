package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A live stream's waits for its next segment at its head (see DefaultSabrChunkSource#setLiveHeadWaitListener): its request got none,
 * the segment not there yet, and the next one waits. Shown in a start's buffering (see VideoStarts): a live start resumed at the head
 * had its first frame at 1177 ms and played at 3249 ms, with no row for the 1.25 s between (AFQQ49Z4 RJFwMQBXPUQ: a quarter of its 5 s
 * segments). Told on the loader's thread, read on the main one.
 */
public final class LiveHeadWaits {
    /**
     * Of a start, rows of their own: more are one row (see #take)
     */
    static final int MAX_ROWS = 8;
    /**
     * The last ones: a start only needs the ones since it was prepared. The shortest wait is 250 ms (DefaultSabrChunkSource), a start
     * is timed for a minute at most, two tracks.
     */
    private static final int MAX_KEPT = 500;
    private static final ArrayDeque<long[]> sWaits = new ArrayDeque<>(); // {told, waitMs, trackType, 1 for an ad break's hold}
    private static long sSeekMs = Long.MIN_VALUE;
    private static long sHeadPositionMs = -1;
    /**
     * The heads told lately, a new one for each move: {position, when it was first told, when last}
     */
    private static final ArrayDeque<long[]> sHeads = new ArrayDeque<>();
    /**
     * When each init request was answered with no init segment (see #onInitWait)
     */
    private static final ArrayDeque<Long> sInitWaits = new ArrayDeque<>();
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;

    private LiveHeadWaits() {
    }

    public static synchronized void onWait(int trackType, long waitMs) {
        addWait(trackType, waitMs, false);
    }

    /**
     * A request answered with no media too, and the next one waits, but for the broadcaster's ad break (see LiveAdHolds): a row of a start,
     * not a wait for the head (see #countWithin)
     */
    public static synchronized void onAdHold(int trackType, long waitMs) {
        addWait(trackType, waitMs, true);
    }

    private static void addWait(int trackType, long waitMs, boolean isAdHold) {
        sWaits.addLast(new long[]{sClock.now(), waitMs, trackType, isAdHold ? 1 : 0});

        if (sWaits.size() > MAX_KEPT) {
            sWaits.removeFirst();
        }
    }

    /**
     * With each wait: where the newest segment the server has begins, on the player's timeline, -1 when it hasn't said
     */
    public static synchronized void onHead(long positionMs) {
        sHeadPositionMs = positionMs;

        if (positionMs < 0) {
            return;
        }

        long nowMs = sClock.now();
        long[] last = sHeads.peekLast();

        if (last != null && last[0] == positionMs) {
            last[2] = nowMs;
            return;
        }

        sHeads.addLast(new long[]{positionMs, nowMs, nowMs});

        if (sHeads.size() > MAX_KEPT) {
            sHeads.removeFirst();
        }
    }

    /**
     * A request for the init segment was answered with none, and the next one waits: not the head's wait, nor an ad break's
     */
    public static synchronized void onInitWait() {
        sInitWaits.addLast(sClock.now());

        if (sInitWaits.size() > MAX_KEPT) {
            sInitWaits.removeFirst();
        }
    }

    /**
     * For a live stall, the head its server told at sinceMs or after (in the clock's time): liveHeadFirstMs, the first, and how long ago
     * (liveHeadFirstAgoMs), or the last, liveHeadLastMs and liveHeadLastAgoMs. K7D9RQA1's stands of up to 221 s: nothing told whether
     * the stream had gone on while the player still waited. None for no head told since.
     */
    public static synchronized void addHeadDetails(PlayerFailure failure, long sinceMs, boolean isFirst) {
        long[] head = null;

        for (long[] told : sHeads) {
            if (told[2] >= sinceMs) {
                head = told;

                if (isFirst) {
                    break;
                }
            }
        }

        if (head == null) {
            return;
        }

        String name = isFirst ? "liveHeadFirst" : "liveHeadLast";
        failure.detail(name + "Ms", head[0])
                .detail(name + "AgoMs", Math.max(0, sClock.now() - (isFirst ? Math.max(head[1], sinceMs) : head[2])));
    }

    /**
     * What a live stream waited for since (in the clock's time), by its requests answered with no media: e.g. "head 4, init 2, ad break
     * 12". Null for none.
     */
    @Nullable
    public static synchronized String describeSince(long sinceMs) {
        int heads = 0;
        int adHolds = 0;
        int inits = 0;

        for (long[] wait : sWaits) {
            if (wait[0] >= sinceMs) {
                if (isAdHold(wait)) {
                    adHolds++;
                } else {
                    heads++;
                }
            }
        }

        for (long toldMs : sInitWaits) {
            if (toldMs >= sinceMs) {
                inits++;
            }
        }

        List<String> parts = new ArrayList<>(3);

        if (heads > 0) {
            parts.add("head " + heads);
        }

        if (inits > 0) {
            parts.add("init " + inits);
        }

        if (adHolds > 0) {
            parts.add("ad break " + adHolds);
        }

        return !parts.isEmpty() ? TextUtils.join(", ", parts) : null;
    }

    /**
     * Told with the last wait (see #countWithin, which says how lately): -1 when not known
     */
    public static synchronized long getHeadPositionMs() {
        return sHeadPositionMs;
    }

    /**
     * The ones told between the times, from then for as long as the next request waits, cut to the end, as stages of a start's buffering
     * (in the clock's time), e.g. "video, next asked in 1250 ms", or "video, held for an ad break, next asked in 5000 ms". One told before
     * is of the stream before. Past MAX_ROWS, one row from the first told to the end of the last, with how many there were of each track,
     * e.g. "12 waits, video 7, audio 5", and how many of them for an ad break, e.g. ", 12 for an ad break".
     */
    static synchronized List<VideoStart.Stage> take(long fromMs, long toMs) {
        List<long[]> told = new ArrayList<>();

        for (long[] wait : sWaits) {
            if (wait[0] >= fromMs && getEndMs(wait, toMs) - wait[0] >= 1) {
                told.add(wait);
            }
        }

        List<VideoStart.Stage> result = new ArrayList<>();

        if (told.size() <= MAX_ROWS) {
            for (long[] wait : told) {
                String detail = String.format(Locale.US, "%s%s, next asked in %d ms", describeTrack(wait[2]),
                        isAdHold(wait) ? ", held for an ad break" : "", wait[1]);
                result.add(new VideoStart.Stage(VideoStarts.STAGE_LIVE_HEAD, detail, 1, wait[0], getEndMs(wait, toMs)));
            }

            return result;
        }

        int videoWaits = 0;
        int audioWaits = 0;
        int adHolds = 0;
        long endMs = told.get(0)[0];

        for (long[] wait : told) {
            endMs = Math.max(endMs, getEndMs(wait, toMs));

            if (isAdHold(wait)) {
                adHolds++;
            }

            if (wait[2] == C.TRACK_TYPE_VIDEO) {
                videoWaits++;
            } else if (wait[2] == C.TRACK_TYPE_AUDIO) {
                audioWaits++;
            }
        }

        String detail = String.format(Locale.US, "%d waits, video %d, audio %d%s", told.size(), videoWaits, audioWaits,
                adHolds > 0 ? ", " + adHolds + " for an ad break" : "");
        result.add(new VideoStart.Stage(VideoStarts.STAGE_LIVE_HEAD, detail, 1, told.get(0)[0], endMs));

        return result;
    }

    private static boolean isAdHold(long[] wait) {
        return wait[3] == 1;
    }

    private static String describeTrack(long trackType) {
        return trackType == C.TRACK_TYPE_VIDEO ? "video" : trackType == C.TRACK_TYPE_AUDIO ? "audio" : "track " + trackType;
    }

    /**
     * The player went to another position: the waits told till now are of the one before (see countWithin)
     */
    public static synchronized void onSeek() {
        sSeekMs = sClock.now();
    }

    /**
     * The waits told in the last ms given: a live stall with some is the stream's head standing still, its server answering that
     * the next segment isn't there yet (see ErrorFixerController#runLongBufferingAction). Not one told before the last seek: a rewind
     * from the head buffers where the segments exist, and with the head's last wait counted, it was taken for a stream that ended and
     * reloaded at its live end (xCLTpcx9aO8, 2026-12-21: 3 of 10 rewinds). Nor an ad break's hold (see #onAdHold).
     */
    public static synchronized int countWithin(long windowMs) {
        return countWithin(C.TRACK_TYPE_UNKNOWN, windowMs);
    }

    /**
     * Of the track's, C.TRACK_TYPE_UNKNOWN for any
     */
    public static synchronized int countWithin(int trackType, long windowMs) {
        long nowMs = sClock.now();
        int result = 0;

        for (long[] wait : sWaits) {
            if (!isAdHold(wait) && (trackType == C.TRACK_TYPE_UNKNOWN || wait[2] == trackType) && wait[0] >= sSeekMs
                    && nowMs - wait[0] <= windowMs) {
                result++;
            }
        }

        return result;
    }

    /**
     * The track's next segment wasn't there yet at some time between these (the device's uptime): a wait told by then, its next request
     * not sent before
     */
    public static synchronized boolean isWaitedWithin(int trackType, long fromMs, long toMs) {
        for (long[] wait : sWaits) {
            if (wait[2] == trackType && wait[0] <= toMs && wait[0] + wait[1] >= fromMs) {
                return true;
            }
        }

        return false;
    }

    /**
     * When the next request is sent, cut to the time
     */
    private static long getEndMs(long[] wait, long toMs) {
        return Math.min(wait[0] + wait[1], toMs);
    }

    /**
     * None told, on the device's clock: another package's test's
     */
    @VisibleForTesting
    public static void resetForTesting() {
        resetForTesting(null);
    }

    @VisibleForTesting
    static synchronized void resetForTesting(VideoStarts.Clock clock) {
        sWaits.clear();
        sSeekMs = Long.MIN_VALUE;
        sHeadPositionMs = -1;
        sHeads.clear();
        sInitWaits.clear();
        sClock = clock != null ? clock : SystemClock::elapsedRealtime;
    }
}
