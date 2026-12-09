package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.upstream.Loader;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * SABR requests whose first try didn't answer in time and were sent again (see SabrInitRetryDataSource): a start's init or first
 * request after a seek, the wait for the first try's answer and where the second went. Shown in a start's buffering (see VideoStarts):
 * the retry was told to the log only, and whether it fired, on which host and which try answered was read from its duplicate connect
 * rows, none with the default or Cronet engine (ZDE2XT95 wHkQTZDTu3A: both tries of each init answered at the same instant at 4.05 s;
 * ENHyi5kZ_kE: the second, on server 3, answered at once; BPK85E69 phSAiVI8BNY: a held body). Told on the load's thread, read on the
 * main one.
 */
public final class InitResends {
    /**
     * A start's are a few: the last ones are kept for the start that reads them
     */
    private static final int MAX_KEPT = 32;
    private static final ArrayDeque<Resend> sResends = new ArrayDeque<>();
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;

    private InitResends() {
    }

    /**
     * Of one request sent again: the first try's answer is told to it when it ends after all (see #onFirstAnswered)
     */
    public static final class Resend {
        final long sentMs;
        final long resentMs;
        @Nullable
        final String load;
        final boolean isHeadersIn;
        @Nullable
        final String nextHost;
        volatile boolean isFirstAnsweredFirst;

        Resend(long sentMs, long resentMs, @Nullable String load, boolean isHeadersIn, @Nullable String nextHost) {
            this.sentMs = sentMs;
            this.resentMs = resentMs;
            this.load = load;
            this.isHeadersIn = isHeadersIn;
            this.nextHost = nextHost;
        }

        /**
         * Its first try answered before the one sent again (see SabrInitRetryDataSource.Cut#onFirstEnded): the server was slow, not stuck
         */
        public void onFirstAnswered() {
            isFirstAnsweredFirst = true;
        }
    }

    /**
     * @param loadable of the request's load (see Loader#getCurrentLoadable), which names it, e.g. "video init chunk"
     * @param waitedMs how long its first try went unanswered
     * @param isHeadersIn its headers came, its body held
     * @param nextHost the host it was sent again on, null for the same one on another connection
     */
    public static synchronized Resend onResent(@Nullable Loader.Loadable loadable, long waitedMs, boolean isHeadersIn,
                                               @Nullable String nextHost) {
        long nowMs = sClock.now();
        Resend result = new Resend(nowMs - Math.max(0, waitedMs), nowMs, Connections.describeLoad(loadable), isHeadersIn, nextHost);
        sResends.addLast(result);

        if (sResends.size() > MAX_KEPT) {
            sResends.removeFirst();
        }

        return result;
    }

    /**
     * The ones sent again between the times, as stages of a start's buffering (in the clock's time), from the first try to the second,
     * e.g. "audio init chunk, no headers, on the next host rr3---sn-4g5e6nzl.googlevideo.com", "video init chunk, body held, on another
     * connection, the first answered first"
     */
    static synchronized List<VideoStart.Stage> take(long fromMs, long toMs) {
        List<VideoStart.Stage> result = new ArrayList<>();

        for (Resend resend : sResends) {
            if (resend.resentMs < fromMs || resend.sentMs > toMs) {
                continue;
            }

            StringBuilder detail = new StringBuilder();

            if (resend.load != null) {
                detail.append(resend.load).append(", ");
            }

            detail.append(resend.isHeadersIn ? "body held" : "no headers")
                    .append(resend.nextHost != null ? ", on the next host " + resend.nextHost : ", on another connection");

            if (resend.isFirstAnsweredFirst) {
                detail.append(", the first answered first");
            }

            result.add(new VideoStart.Stage(VideoStarts.STAGE_SENT_AGAIN, detail.toString(), 1, Math.max(resend.sentMs, fromMs),
                    Math.min(resend.resentMs, toMs)));
        }

        return result;
    }

    @VisibleForTesting
    public static void resetForTesting() {
        resetForTesting(null);
    }

    @VisibleForTesting
    static synchronized void resetForTesting(VideoStarts.Clock clock) {
        sResends.clear();
        sClock = clock != null ? clock : SystemClock::elapsedRealtime;
    }
}
