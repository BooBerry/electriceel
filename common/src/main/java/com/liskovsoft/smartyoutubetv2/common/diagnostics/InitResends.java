package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.net.Uri;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.google.android.exoplayer2.upstream.Loader;
import com.liskovsoft.sharedutils.helpers.Helpers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * SABR requests whose first try didn't answer in time and were sent again (see SabrInitRetryDataSource): a start's init or first
 * request after a seek, the wait for the first try's answer and where the second went. Shown in a start's buffering (see VideoStarts):
 * the retry was told to the log only, and whether it fired, on which host and which try answered was read from its duplicate connect
 * rows, none with the default or Cronet engine (ZDE2XT95 wHkQTZDTu3A: both tries of each init answered at the same instant at 4.05 s;
 * ENHyi5kZ_kE: the second, on server 3, answered at once; BPK85E69 phSAiVI8BNY: a held body). Told on the load's thread, read on the
 * main one.<br/>
 * With them, what else a start's requests met on their way (see Note): a request that timed out and wasn't sent again, with why
 * (WE0VWJ64: four starts sat 8.0 s on one request, and their rows had only the timeout); a redirect, with where the server sent the
 * stream and the networks its URL named (35 of its 72 starts were redirected, and nothing told whether the next video could have
 * been started there); a stream started on its other host for the redirects before it (see SabrCdnSelector); and the spare
 * connection made for a track's first media request (see SabrSpareConnection).
 */
public final class InitResends {
    /**
     * A start's are a few: the last ones are kept for the start that reads them
     */
    private static final int MAX_KEPT = 32;
    /**
     * A request that timed out and wasn't sent again, its detail the load and why, e.g. "audio chunk, not a start's or a seek's first
     * request", "video init chunk, timed out before its wait of 5150 ms": from when it was made to its timeout
     */
    static final String STAGE_NOT_SENT_AGAIN = "not sent again";
    /**
     * The server sent the stream elsewhere, e.g. "video init chunk, rr1---sn-a.googlevideo.com to rr4---sn-c.googlevideo.com, its
     * networks sn-a, sn-b": the load whose answer said so, the host asked and the one it's sent to, and the networks the URL asked named
     * (its mn parameter: the ones a stream of it can be started on)
     */
    static final String STAGE_REDIRECT = "redirect";
    /**
     * The stream was started on its other host, e.g. "video init chunk, asked rr2---sn-b.googlevideo.com first: sn-a redirected there
     * 12 s ago"
     */
    static final String STAGE_REDIRECT_FOLLOWED = "redirect followed";
    /**
     * A connection made beside a track's init request for its first media request, e.g. "video init chunk, ready
     * (rr1---sn-a.googlevideo.com)", "audio init chunk, timed out (rr1---sn-a.googlevideo.com)", "video init chunk, HTTP 404
     * (rr1---sn-a.googlevideo.com)", "video init chunk, rr1---sn-a.googlevideo.com, still going": from its start to its answer
     */
    static final String STAGE_SPARE_CONNECTION = "spare connection";
    /**
     * Why a request that timed out wasn't sent again (see #onNotResent): only an init request and a track's first media request after a
     * seek or at a start are (see SabrInitRetryDataSource)
     */
    public static final String REASON_NOT_FIRST = "not a start's or a seek's first request";
    private static final ArrayDeque<Resend> sResends = new ArrayDeque<>();
    private static final ArrayDeque<Note> sNotes = new ArrayDeque<>();
    /**
     * The request none of whose tries has been answered (see Resend#onSilent), since the player was prepared: null for none
     */
    @Nullable
    private static Resend sSilent;
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;

    private InitResends() {
    }

    /**
     * Of one request sent again: told when its first try answered before the one sent again (see #onFirstAnswered)
     */
    public static final class Resend {
        final long sentMs;
        final long resentMs;
        @Nullable
        final String load;
        final boolean isHeadersIn;
        @Nullable
        final String nextHost;
        /**
         * Why it was sent again before its first try's wait ended, e.g. "the video init answered 1.0 s before", null for its wait's end
         */
        @Nullable
        final String early;
        /**
         * Of one sent again at its wait's end, why not sooner (see Connections#describeOwnConnect), e.g. "its connect 900 ms, under the
         * late 1000 ms", null for none told
         */
        @Nullable
        final String waitReason;
        volatile boolean isFirstAnsweredFirst;
        /**
         * The tries made after the one sent again, each when the one before was late connecting or unanswered too, e.g. "+0.4 s on
         * r5---sn-b.googlevideo.com"
         * (see #onRaced)
         */
        private final List<String> mRaced = new ArrayList<>();

        Resend(long sentMs, long resentMs, @Nullable String load, boolean isHeadersIn, @Nullable String nextHost, @Nullable String early,
               @Nullable String waitReason) {
            this.sentMs = sentMs;
            this.resentMs = resentMs;
            this.load = load;
            this.isHeadersIn = isHeadersIn;
            this.nextHost = nextHost;
            this.early = early;
            this.waitReason = waitReason;
        }

        /**
         * Another try was made beside the ones going, late connecting or unanswered too (see SabrInitRetryDataSource#awaitAnswer)
         *
         * @param host where it went
         */
        public synchronized void onRaced(@Nullable String host) {
            mRaced.add(String.format(Locale.US, "+%.1f s on %s", Math.max(0, sClock.now() - resentMs) / 1_000f,
                    host != null ? host : "the same host"));
        }

        synchronized List<String> getRaced() {
            return new ArrayList<>(mRaced);
        }

        /**
         * Its tries are all unanswered, a while after the last host was asked (see SabrInitRetryDataSource#awaitAnswer): the session's,
         * not a server's (see #isSilent)
         */
        public void onSilent() {
            synchronized (InitResends.class) {
                sSilent = this;
            }
        }

        /**
         * One of its tries was answered, or it isn't waited for any more (see #onSilent)
         */
        public void onEnded() {
            synchronized (InitResends.class) {
                if (sSilent == this) {
                    sSilent = null;
                }
            }
        }

        /**
         * Its first try answered before the one sent again, and its answer was the one read (see SabrInitRetryDataSource#open): the
         * server was slow, not stuck
         */
        public void onFirstAnswered() {
            isFirstAnsweredFirst = true;
        }
    }

    /**
     * The player was prepared with a source: the requests of the one before are over
     */
    public static synchronized void onPrepare() {
        sSilent = null;
    }

    /**
     * A request of the load was answered: one before it that wasn't is over (see #isSilent)
     */
    public static synchronized void onAnswered(@Nullable Loader.Loadable loadable) {
        if (sSilent != null && Helpers.equals(sSilent.load, Connections.describeLoad(loadable))) {
            sSilent = null;
        }
    }

    /**
     * A request of the source playing goes unanswered by every server it was sent to: two hosts with nothing in common, their
     * connections made, stay silent together, so it's the session's, and new formats are what ends it (see
     * ErrorFixerController#onStartUnanswered)
     */
    public static synchronized boolean isSilent() {
        return sSilent != null;
    }

    /**
     * For its failure: the load, how long it has waited since its first try and where it was sent again, e.g. "video init chunk, 4100 ms,
     * also on r5---sn-b.googlevideo.com". Null for none silent.
     */
    @Nullable
    public static synchronized String describeSilent() {
        Resend silent = sSilent;

        if (silent == null) {
            return null;
        }

        return silent.load + ", " + Math.max(0, sClock.now() - silent.sentMs) + " ms"
                + (silent.nextHost != null ? ", also on " + silent.nextHost : "");
    }

    /**
     * @param loadable of the request's load (see Loader#getCurrentLoadable), which names it, e.g. "video init chunk"
     * @param waitedMs how long its first try went unanswered
     * @param isHeadersIn its headers came, its body held
     * @param nextHost the host it was sent again on, null for the same one on another connection
     */
    public static synchronized Resend onResent(@Nullable Loader.Loadable loadable, long waitedMs, boolean isHeadersIn,
                                               @Nullable String nextHost) {
        return onResent(loadable, waitedMs, isHeadersIn, nextHost, null);
    }

    /**
     * @param early why it was sent again before its first try's wait ended (see SabrInitRetryDataSource#getEarlyResend), e.g. "its
     *              connect late (940 ms, usual 90 ms)", null for its wait's end
     */
    public static Resend onResent(@Nullable Loader.Loadable loadable, long waitedMs, boolean isHeadersIn,
                                  @Nullable String nextHost, @Nullable String early) {
        return onResent(loadable, waitedMs, isHeadersIn, nextHost, early, null);
    }

    /**
     * @param waitReason of one sent again at its wait's end, why not sooner (see Connections#describeOwnConnect), null for none told
     */
    public static synchronized Resend onResent(@Nullable Loader.Loadable loadable, long waitedMs, boolean isHeadersIn,
                                               @Nullable String nextHost, @Nullable String early, @Nullable String waitReason) {
        long nowMs = sClock.now();
        Resend result = new Resend(nowMs - Math.max(0, waitedMs), nowMs, Connections.describeLoad(loadable), isHeadersIn, nextHost,
                early, waitReason);
        sResends.addLast(result);

        if (sResends.size() > MAX_KEPT) {
            sResends.removeFirst();
        }

        return result;
    }

    /**
     * Something else a start's request met (see the class's): a row of its own in the start's buffering
     */
    public static final class Note {
        final String stage;
        final long startMs;
        /**
         * -1 while it goes on (a spare connection not answered yet)
         */
        volatile long endMs;
        @Nullable
        final String load;
        final String detail;
        /**
         * How it ended (see #onEnded), null for one with none
         */
        @Nullable
        volatile String outcome;

        Note(String stage, long startMs, long endMs, @Nullable String load, String detail) {
            this.stage = stage;
            this.startMs = startMs;
            this.endMs = endMs;
            this.load = load;
            this.detail = detail;
        }

        /**
         * Of one that went on (a spare connection): how it ended, with its host, e.g. "ready (rr1---sn-a.googlevideo.com)", "timed out
         * (rr1---sn-a.googlevideo.com)", "HTTP 404 (rr1---sn-a.googlevideo.com)": told in place of its detail. On any thread.
         */
        public void onEnded(String outcome) {
            this.outcome = outcome;
            endMs = sClock.now();
        }
    }

    /**
     * A request timed out and wasn't sent again (see SabrInitRetryDataSource)
     *
     * @param loadable of the request's load, which names it
     * @param waitedMs how long it went unanswered
     * @param reason why not, e.g. REASON_NOT_FIRST
     */
    public static void onNotResent(@Nullable Loader.Loadable loadable, long waitedMs, String reason) {
        long nowMs = sClock.now();
        add(new Note(STAGE_NOT_SENT_AGAIN, nowMs - Math.max(0, waitedMs), nowMs, Connections.describeLoad(loadable), reason));
    }

    /**
     * The server sent a SABR stream from one URL to another (see SabrStream.RedirectListener): their hosts, and the networks the first
     * URL named. Never their queries.
     *
     * @param loadable of the load whose answer said so
     */
    public static void onRedirect(@Nullable Loader.Loadable loadable, @Nullable String fromUrl, @Nullable String toUrl) {
        String fromHost = getHost(fromUrl);
        String toHost = getHost(toUrl);

        if (fromHost == null || toHost == null) {
            return;
        }

        String detail = fromHost + " to " + toHost;
        String networks = getNetworks(fromUrl);

        if (networks != null) {
            detail += ", its networks " + networks;
        }

        long nowMs = sClock.now();
        add(new Note(STAGE_REDIRECT, nowMs, nowMs, Connections.describeLoad(loadable), detail));
    }

    /**
     * A stream was started on its other host, where its first network's redirects led lately (see SabrCdnSelector): told with its first
     * request
     *
     * @param host the one asked first
     * @param fromNetwork the network that redirected, the URL's first
     * @param agoMs how long ago it did
     */
    public static void onRedirectFollowed(@Nullable Loader.Loadable loadable, @Nullable String host, String fromNetwork, long agoMs) {
        long nowMs = sClock.now();
        add(new Note(STAGE_REDIRECT_FOLLOWED, nowMs, nowMs, Connections.describeLoad(loadable), "asked " + host + " first: "
                + fromNetwork + " redirected there " + HostRecency.describeAgo(Math.max(0, agoMs)) + " ago"));
    }

    /**
     * A spare connection to the host is being made beside the load's request (see SabrSpareConnection): its end is told to the note
     */
    public static Note onSpareConnection(@Nullable Loader.Loadable loadable, String host) {
        Note note = new Note(STAGE_SPARE_CONNECTION, sClock.now(), -1, Connections.describeLoad(loadable), host);
        add(note);

        return note;
    }

    private static synchronized void add(Note note) {
        sNotes.addLast(note);

        if (sNotes.size() > MAX_KEPT) {
            sNotes.removeFirst();
        }
    }

    /**
     * The URL's host, read leniently: GoogleVideoHosts#getHost reads it as a java.net.URI, which refuses a URL with a character it
     * doesn't allow unescaped, and a redirect's row was lost for it. RD8B8MR7 SbyB07Iaq3o: the first chunks went to server 2 with
     * "network redirected 0 s ago", the network marked by the same redirect, and the start had no redirect row. Null for none.
     */
    @Nullable
    private static String getHost(@Nullable String url) {
        String host = GoogleVideoHosts.getHost(url);

        if (host != null || url == null) {
            return host;
        }

        try {
            return Uri.parse(url).getHost();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The networks a googlevideo URL names (its mn parameter), e.g. "sn-a, sn-b": null for none
     */
    @Nullable
    private static String getNetworks(@Nullable String url) {
        try {
            String networks = url != null ? Uri.parse(url).getQueryParameter("mn") : null;

            return networks != null && !networks.isEmpty() ? networks.replace(",", ", ") : null;
        } catch (RuntimeException e) {
            // Not a URL with a query
            return null;
        }
    }

    /**
     * The ones sent again between the times, as stages of a start's buffering (in the clock's time), from the first try to the second,
     * e.g. "audio init chunk, no headers, on the next host rr3---sn-4g5e6nzl.googlevideo.com", "video init chunk, body held, on another
     * connection, the first answered first". With them, the notes of the same time (see Note).
     */
    static synchronized List<VideoStart.Stage> take(long fromMs, long toMs) {
        List<VideoStart.Stage> result = new ArrayList<>();

        for (Note note : sNotes) {
            long endMs = note.endMs;
            String outcome = note.outcome;
            // One still going is told as far as it got
            long noteEndMs = endMs >= 0 ? endMs : toMs;

            if (noteEndMs < fromMs || note.startMs > toMs) {
                continue;
            }

            StringBuilder detail = new StringBuilder();

            if (note.load != null) {
                detail.append(note.load).append(", ");
            }

            // How it ended names its host itself (see Note#onEnded)
            if (outcome != null) {
                detail.append(outcome);
            } else {
                detail.append(note.detail);

                if (endMs < 0) {
                    detail.append(", ").append(VideoStarts.DETAIL_GOING);
                }
            }

            result.add(new VideoStart.Stage(note.stage, detail.toString(), 1, Math.max(note.startMs, fromMs), Math.min(noteEndMs, toMs)));
        }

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

            if (resend.early != null) {
                detail.append(", ").append(resend.early);
            } else if (resend.waitReason != null) {
                detail.append(", not sooner: ").append(resend.waitReason);
            }

            List<String> raced = resend.getRaced();

            if (!raced.isEmpty()) {
                detail.append(", more tries ").append(TextUtils.join(", ", raced));
            }

            if (resend.isFirstAnsweredFirst) {
                detail.append(", the first answered first");
            }

            result.add(new VideoStart.Stage(VideoStarts.STAGE_SENT_AGAIN, detail.toString(), 1, Math.max(resend.sentMs, fromMs),
                    Math.min(resend.resentMs, toMs)));
        }

        return result;
    }

    /**
     * Every row kept, as "stage: detail", for the tests of what tells them, in another package
     */
    @VisibleForTesting
    public static List<String> getRowsForTesting() {
        List<String> result = new ArrayList<>();

        for (VideoStart.Stage stage : take(Long.MIN_VALUE, Long.MAX_VALUE)) {
            result.add(stage.name + ": " + stage.detail);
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
        sNotes.clear();
        sClock = clock != null ? clock : SystemClock::elapsedRealtime;
    }
}
