package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.google.android.exoplayer2.source.sabr.SabrNextHost;
import com.google.android.exoplayer2.source.chunk.Chunk;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Connections;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.InitResends;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * A SABR init request whose first try hasn't answered in a while is sent again at once on another connection, and the one of the two
 * that answers first is read: the other is left to end on its own, closed unread. A3SA0W4B: 11 of 21 starts waited for both init chunks
 * of a first connection that never answered till it timed out (8 s, Cronet's open timeout), where the try after it answered in 2.7 s
 * and the next connections in 0.25 s. Answered is its first bytes, not its headers: on Cronet's HTTP/3 the headers came in 13 ms and
 * the body was held 8 s (98JSRGK2 H99ONpx4W68, 63PNQNKW Mw8c9XSM7Iw: "response 13 ms, then 8.0 s for 0 KB"), so each try reads them
 * ahead (see Attempt#run).<br/>
 * An init's answer is its whole init segment, read ahead the same way: its first bytes came and the rest trickled in 53 starts on 12
 * devices, 1.5 s in the middle and up to 9.5 s for 2-60 KB (NP6NAV29 lNQLVykmR-Y: 15 KB in 7.0 s; ZD2DGF9V: 2-9 KB in 1.1-3.8 s in 8
 * starts; YC5SSART: 28 KB in 3.2 s), where a try sent again when only the first bytes were late never was. The first of the tries
 * whose segment is in whole is read.<br/>
 * SABR's requests carry the stream's state, so one answer is read, never two: both tries ask the same, and the one not read is dropped
 * whole. The second try is the one the loader makes after a timeout, made sooner, and not counted as a failure of the load. Only a
 * request's first try is cut short: the second has the engine's timeouts.<br/>
 * A first try with no headers, no connection or one stuck in TLS, is sent again on the stream's next host (see SabrNextHost), which the
 * stream's next requests go to as well: on the same host it hung as the first did (GCGHXXNM lU4CBJN8QJc and F9roB6vIFBw: server 1 dead,
 * server 2 answered in 92-137 ms). So is an init whose headers came and its body was held: the same host held the try after it too
 * (ZDE2XT95 wHkQTZDTu3A: both tries of each init on server 1 answered at the same instant, 4.05 s in; BPK85E69 phSAiVI8BNY: a body held
 * 3.6 s, the same host's second try 1.1 s), where the next host answered at once (ZDE2XT95 ENHyi5kZ_kE: server 3). On the same host
 * when the stream has no other.<br/>
 * The first media request after a seek, or at a start, is sent again the same way when its first bytes don't come in that while: the
 * playback waits for it as a start waits for the init (Q3MW53RV #1: both loads after a seek unopened for 6.8 s and 9.6 s, the stall
 * called 21 s in). Its first bytes, not all of it: a media response's body takes long when it's large, its start doesn't (8JH4YXGS
 * fnM715jBiUg: a start's first audio and video chunks had their headers in 12-21 ms on HTTP/3, then "4.0 s for 0 KB", and the start
 * never played).<br/>
 * A first try sent again that answers after all, before the second does, is the one read, and says the network is slow, not stuck: the
 * first tries are waited for longer for a while (see AdaptiveReadTimeout#onInitRetryTooSoon). Before, its answer was dropped and the
 * second waited for, and no try was cut short for 10 minutes after: WE0VWJ64 12-16 13:44:22 had a video init's first try answer 0.9 s
 * after it was sent again, and the start waited 8.0 s for the second, which never answered; four of its starts sat 8.0 s on a request
 * that wasn't sent again at all.<br/>
 * A request that times out and wasn't sent again says why in the start's record, and an init request's host gets a spare connection
 * for the track's first media request (see #openSpare).<br/>
 * While the newest try's own connect is late too, or it has no answer after NEXT_TRY_MS, another is made beside the ones going, up to
 * MAX_TRIES (see #awaitAnswer): on a line that drops about half the TLS handshakes, a try sent again met a dropped one as often, and
 * waited out the handshake's 4 s limit with the first (07GRPCHC #1: three rounds of two 4 s TLS timeouts, the start reloaded at 10 s;
 * -M8xVAKq_iY 10.2 s; M90SRQ58 #1, #3, #4).<br/>
 * A media request in the middle of a video made with little buffered (see DataSpec#FLAG_LOW_BUFFER) is sent again for two reasons only:
 * its own connect is late, and nothing of it was sent yet, or the player has run out and waits for it. 7BXY6FG3 #9: handshakes dropped one
 * after the other with 10 s buffered at 2x, 4 s each, and the picture stood still for 11.6 s; 3VXG8AVE #2: a start's second audio request,
 * 4.0 + 4.1 s; HY7WB9M2 #3, #5, #9: stalls of 5.5-14.9 s on one hung request each. A live stream's (see DataSpec#FLAG_LIVE_MEDIA) for the
 * first of them only: its server may hold one it got, at the stream's head (N71QMDHZ #1).<br/>
 * The subtitle track's one request is sent again too, on another connection each time, up to MAX_SUBTITLE_TRIES: the start waits for the
 * subtitles that are on. ZACZPH99 mMMcExKh6-o and three starts of RR8299Q4: 7.8-8.5 s, all of it one subtitle request that timed out,
 * and its next one answered at once.<br/>
 * When the first try is the one that answers, or one made on its host, the stream goes back there (see SabrNextHost#returnToHost), unless
 * the one sent again has its headers already.
 */
final class SabrInitRetryDataSource implements DataSource, SabrNextHost.Receiver {
    private static final String TAG = SabrInitRetryDataSource.class.getSimpleName();
    /**
     * The init requests of the starts that answered took 50-500 ms, 1-1.4 s on slow networks (4S77V21F, XA3TBZEF), whose first tries are
     * waited for longer once they're known (see AdaptiveReadTimeout#getInitRetryMs). 2.5 s before: HG9ASG7C #83, #84, NMVGZXDW's six
     * starts and PGNZNC6R's waited it out on a server that never answered, and the next one did in 0.1-0.3 s.
     */
    static final long FIRST_TRY_MS = 1_200;
    /**
     * A try sent again that's unanswered for this long isn't the last one either: another is made beside them (see #awaitAnswer), this
     * long after each. HY7WB9M2: a network where one request in three was answered. Two tries, then nothing till both timed out 8 s in,
     * got an answer in 56 % of the cases; five in the same time would in 87 %. Of 96 with no answer in 2 s, 4 got one later.
     */
    @VisibleForTesting
    static final long NEXT_TRY_MS = 1_500;
    /**
     * A body that comes this long after its headers is held by its server (see #tellIfHeld): a cached one comes with them
     */
    private static final long HELD_MS = 300;
    /**
     * While a first try waits, how often it's looked at for a reason to send it again sooner (see #getEarlyResend)
     */
    private static final long EARLY_CHECK_MS = 100;
    /**
     * The same while its spare connection waits for it to take its own (see SpareConnection#isAfterOwn), which takes OkHttp a few ms
     */
    private static final long SPARE_CHECK_MS = 5;
    /**
     * The spare connection waits for it no longer than this, all of it on an engine that doesn't tell of its connections (as Cronet's
     * does, see CronetHostWarmUp#openSpare)
     */
    private static final long SPARE_WAIT_MS = 50;
    /**
     * A first try whose connection is still connecting past its lookup this long, and several times the device's usual connect, is sent
     * again then (see Connections#getLateConnectMs)
     */
    @VisibleForTesting
    static final long MIN_LATE_CONNECT_MS = 300;
    /**
     * An init's first try unanswered this long after the other track's init of the same start answered is sent again then: the path
     * answers, its server holds this one (see #getEarlyResend)
     */
    @VisibleForTesting
    static final long OTHER_TRACK_WAIT_MS = 1_000;
    /**
     * A first try whose headers came is sent again when its body's first bytes haven't come this long after them, or HELD_BODY_TIMES the
     * time they took themselves (see #getEarlyResend)
     */
    @VisibleForTesting
    static final long HELD_BODY_MS = 500;
    private static final int HELD_BODY_TIMES = 3;
    /**
     * A request's tries at most, the first one with them (see #awaitAnswer)
     */
    @VisibleForTesting
    static final int MAX_TRIES = 5;
    /**
     * A subtitle request's: its server answers 429 to a client that asks too often
     */
    @VisibleForTesting
    static final int MAX_SUBTITLE_TRIES = 3;
    /**
     * Its tries are silent together this long after the second was made, and SILENT_REQUEST_MS after the first (see
     * InitResends#isSilent). K06D7ST9: nine loads were answered 9.3-9.8 s in by two unrelated hosts at the same millisecond, and new
     * formats played in 1-2 s each time.
     */
    @VisibleForTesting
    static final long SILENT_MS = 1_500;
    /**
     * As a start with no answer is looked at from (see BufferingDetector#SILENT_START_MS): a third try is under way by then
     */
    private static final long SILENT_REQUEST_MS = 4_000;
    /**
     * The other track's init answered no earlier than this before the first try was made: of the same start (an init asked for alone,
     * e.g. at a format switch, has no other one with it)
     */
    private static final long SAME_START_MS = 1_000;
    /**
     * Read ahead of a first try's body, for its first bytes to have come: the init responses are 2-3 KB
     */
    private static final int PEEK_BYTES = 4_096;
    /**
     * Read ahead of an init's body at most, for its init segment to be in whole (see InitAnswer): a long video's index takes 60 KB. A live
     * stream's answer may have none, and is media from its start.
     */
    @VisibleForTesting
    static final int MAX_INIT_BYTES = 64 * 1_024;
    /**
     * An init's body that comes slower than this trickles (see #getEarlyResend): far slower than any format plays, it's the server's.
     * Bytes a ms, 20 KB a second.
     */
    private static final int TRICKLE_BYTES_PER_MS = 20;
    private static final ExecutorService sExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "SabrInitOpen");
        thread.setDaemon(true);
        return thread;
    });
    private final DataSource.Factory mFactory;
    private final long mFirstTryMs;
    /**
     * Makes the spare connections (see #openSpare), null for none
     */
    @Nullable
    private final SpareConnection mSpare;
    /**
     * The host the last spare connection was made to, null for none yet
     */
    @Nullable
    private String mSpareHost;
    private final List<TransferListener> mListeners = new ArrayList<>();
    /**
     * Opened for every request: the second try's source once that's the one read, and a new one when a cancelled load's tries are
     * still opening on their threads (see #replacePrimary)
     */
    private DataSource mPrimary;
    /**
     * The one read and closed, null when none is open
     */
    @Nullable
    private DataSource mOpened;
    /**
     * The try that's read, with the first bytes of its body read ahead, till they're read: null for none
     */
    @Nullable
    private Attempt mPeeked;
    private int mPeekedOffset;
    /**
     * Of the stream whose requests it makes (see DefaultSabrChunkSource), null for none: a first try with no headers is sent again on
     * the same host then. Set before its loads, read on their thread.
     */
    @Nullable
    private volatile SabrNextHost mNextHost;

    /**
     * Makes a connection to a host ahead of the request that will want one (see #openSpare)
     */
    interface SpareConnection {
        /**
         * Never blocks, never throws for what the network does. On the load's thread.
         *
         * @param requestUri of the init request it's made beside: its host is the one to connect to
         */
        void open(Uri requestUri);

        /**
         * To be opened once the init request took its own connection, or began to make one (see Connections#isOwnConnectionBegun): asked
         * for first, it takes the idle one the pool has, and the init request makes a new one
         */
        default boolean isAfterOwn() {
            return false;
        }
    }

    private SabrInitRetryDataSource(DataSource.Factory factory, long firstTryMs, @Nullable SpareConnection spare) {
        mFactory = factory;
        mFirstTryMs = firstTryMs;
        mSpare = spare;
        mPrimary = factory.createDataSource();
    }

    static DataSource.Factory wrap(DataSource.Factory factory) {
        return wrap(factory, null);
    }

    /**
     * @param spare makes a spare connection beside each init request (see #openSpare), null for none: an engine whose connection
     * survives an answer cut short, or whose pool isn't known
     */
    static DataSource.Factory wrap(DataSource.Factory factory, @Nullable SpareConnection spare) {
        return () -> new SabrInitRetryDataSource(factory, FIRST_TRY_MS, spare);
    }

    @VisibleForTesting
    static DataSource create(DataSource.Factory factory, long firstTryMs) {
        return new SabrInitRetryDataSource(factory, firstTryMs, null);
    }

    @VisibleForTesting
    static DataSource create(DataSource.Factory factory, long firstTryMs, @Nullable SpareConnection spare) {
        return new SabrInitRetryDataSource(factory, firstTryMs, spare);
    }

    @Override
    public void addTransferListener(TransferListener transferListener) {
        mListeners.add(transferListener);
        mPrimary.addTransferListener(transferListener);
    }

    @Override
    public void setNextHost(@Nullable SabrNextHost nextHost) {
        mNextHost = nextHost;
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        boolean isInit = isInitRequest(dataSpec);
        // In the middle of a video: only a connect that's late, or a player that ran out, is a reason to send it again, however long
        // it's waited for
        boolean isSubtitle = isSubtitleRequest(dataSpec);
        boolean isConnectOnly = !isInit && !isSubtitle && !isAfterSeekRequest(dataSpec);
        // Its server may hold it: no answer says nothing of it, a connect of its own that's late does
        boolean isLive = isConnectOnly && isLiveMediaRequest(dataSpec);

        if (isConnectOnly && !isLive && !isLowBufferRequest(dataSpec)) {
            mOpened = mPrimary;
            long sentMs = SystemClock.elapsedRealtime();

            try {
                return mPrimary.open(dataSpec);
            } catch (IOException e) {
                // Not one that's sent again: said with its timeout, which otherwise reads as one that should have been
                tellNotResent(e, sentMs, InitResends.REASON_NOT_FIRST);
                throw e;
            }
        }

        boolean isSpareWaiting = isInit && mSpare != null && mSpare.isAfterOwn();

        if (isInit) {
            tellRedirectFollowed(dataSpec);

            if (!isSpareWaiting) {
                openSpare(dataSpec);
            }
        }

        BlockingQueue<Attempt> finished = new LinkedBlockingQueue<>();
        // Its answer is its first bytes, not its headers (see the class's)
        Attempt first = Attempt.start(mPrimary, dataSpec, isInit, finished);
        Attempt done = null;

        // Fitted to the path: twice its answers' time when that's longer, or what a first try cut too soon asked for (see
        // AdaptiveReadTimeout#getInitRetryMs)
        long retryMs = AdaptiveReadTimeout.getInitRetryMs(mFirstTryMs);
        long firstTryMs = isConnectOnly ? Long.MAX_VALUE : retryMs;
        // Sent again sooner for a reason of its own (see #getEarlyResend). The other track's answer isn't one on a path whose answers
        // take longer than the shortest wait, whose first tries are waited for longer (the China paths, WE0VWJ64). A connect of its own
        // that's late is, whatever the wait: it isn't a slow answer. AE7JK8ER 3A6OspZ12hA: a wait fitted to 6.5 s turned every early
        // reason off, and each round waited it out while its openings hung; the start gave up at 60 s.
        boolean isOtherTrackAllowed = firstTryMs <= mFirstTryMs;
        Boolean isVideo = isInit && isOtherTrackAllowed ? isVideoLoad(Loader.getCurrentLoadable()) : null;
        String early = null;
        // Only a media server's held body says something of its host, and not a live stream's
        boolean isHeld = isSubtitle || isLive;
        // The wait's own time, as the queue's poll counts it: not the system's clock, which a test's runner holds still
        long waitStartNs = System.nanoTime();

        try {
            while (true) {
                long leftMs = firstTryMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - waitStartNs);

                if (leftMs <= 0) {
                    break;
                }

                done = finished.poll(Math.min(leftMs, isSpareWaiting ? SPARE_CHECK_MS : EARLY_CHECK_MS), TimeUnit.MILLISECONDS);

                if (isSpareWaiting && (done != null || TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - waitStartNs) >= SPARE_WAIT_MS
                        || Connections.isOwnConnectionBegun(Loader.getCurrentLoadable(), first.startMs))) {
                    isSpareWaiting = false;
                    openSpare(dataSpec);
                }

                if (done != null) {
                    break;
                }

                isHeld = tellIfHeld(first, isHeld);
                early = getEarlyResend(first, isVideo, isConnectOnly);

                // The player ran out (or it waits for this very segment at a start): waited for as a start's is
                if (early == null && isConnectOnly && !isLive && !first.isOpened() && FormatAttempts.isBuffering()
                        && TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - waitStartNs) >= retryMs) {
                    isConnectOnly = false;
                    early = "the player waits for it";
                }

                if (early != null) {
                    break;
                }
            }
        } catch (InterruptedException e) {
            // The load was cancelled (e.g. a seek): the first try closes when it ends, and its answer says nothing of the network
            first.cancel();
            throw onCancelled();
        }

        if (isSpareWaiting) {
            openSpare(dataSpec);
        }

        // Its answer, or its failure (e.g. a 403), in time: as the source's own open. Its source is closed by the caller either way.
        if (done != null) {
            mOpened = mPrimary;

            if (done.runtimeError != null) {
                throw done.runtimeError;
            }

            if (done.error != null) {
                // The engine gave up on it before the wait for it ended (e.g. its 4 s against a wait fitted to a slow path)
                tellNotResent(done.error, first.startMs,
                        isConnectOnly ? InitResends.REASON_NOT_FIRST : "timed out before its wait of " + firstTryMs + " ms");
                throw done.error;
            }

            InitResends.onAnswered(Loader.getCurrentLoadable());
            mPeeked = done;
            mPeekedOffset = 0;

            return done.length;
        }

        // No headers, or an init's body held: on the stream's next host, else on another connection to the same one (see the class's)
        boolean isOpened = first.isOpened();
        // The subtitles' server isn't one of the stream's
        String nextUrl = !isSubtitle ? getNextHostUrl(dataSpec) : null;
        DataSpec secondSpec = nextUrl != null ? dataSpec.withUri(Uri.parse(nextUrl)) : dataSpec;
        long waitedMs = early != null ? TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - waitStartNs) : firstTryMs;
        Log.d(TAG, "%s not answered in %s ms (%s): sent again %s%s",
                isInit ? "Init request" : isSubtitle ? "Subtitle request" : isConnectOnly ? "Media request" : "Media request after a seek",
                waitedMs,
                isOpened ? first.peekedBytes > 0 ? "its body trickles" : "headers came, no body" : "no headers",
                nextUrl != null ? "on the next host, " + secondSpec.uri.getHost() : "on another connection",
                early != null ? ", " + early : "");

        // A row of the start's (see InitResends): on the load's thread, which names the load. Sent again at its wait's end with no
        // headers: why not sooner, as its connection went (07GRPCHC 7h-qPDLZfNk, KPPJA1QV 17:25:31 had to be worked out)
        String nextHost = nextUrl != null ? secondSpec.uri.getHost() : null;
        String waitReason = early == null && !isOpened ? Connections.describeOwnConnect(Loader.getCurrentLoadable(), first.startMs) : null;
        InitResends.Resend resend = InitResends.onResent(Loader.getCurrentLoadable(), waitedMs, isOpened, nextHost, early, waitReason);

        // Both go on from here, each on a source and a thread of its own, and the one that answers first is read (see the class's)
        Attempt second = Attempt.start(newSource(), secondSpec, isInit, finished);
        List<Attempt> tries = new ArrayList<>();
        tries.add(first);
        tries.add(second);
        Attempt answered;

        try {
            // On a path whose answers take longer than NEXT_TRY_MS, each try is waited for as long as the first
            answered = awaitAnswer(tries, dataSpec, secondSpec, finished, resend, isConnectOnly,
                    isLive ? Long.MAX_VALUE : Math.max(NEXT_TRY_MS, retryMs));
        } catch (InterruptedException e) {
            // The load cancelled meanwhile (e.g. a seek, the loader interrupts its thread): no answer says anything, and their opens,
            // still waiting, are ended (see Attempt#cancel)
            for (Attempt attempt : tries) {
                attempt.cancel();
            }

            resend.onEnded();

            throw onCancelled();
        }

        // Unanswered to the end, it stays silent: the loader asks again
        if (answered.isAnswered()) {
            resend.onEnded();
        }

        // The others end on their own, closed unread
        for (Attempt attempt : tries) {
            if (attempt != answered) {
                attempt.abandon();
            }
        }

        if (answered == first) {
            // Slow, not stuck: its answer is the one there is
            mOpened = mPrimary;
            long answeredMs = first.getEndedAfterMs();
            Log.d(TAG, "The first try answered after %s ms, before the one sent again: read, and the next ones are waited for longer",
                    answeredMs);

            // One sent again for its own late connect, or its held body, says nothing of how long the other requests take
            if (!isConnectOnly && !isSubtitle && !isOpened) {
                AdaptiveReadTimeout.onInitRetryTooSoon(answeredMs);
            }

            resend.onFirstAnswered();

            if (nextUrl != null) {
                returnToFirstHost(dataSpec, second);
            }

            mPeeked = first;
            mPeekedOffset = 0;

            return first.length;
        }

        // A try made beside them on the first try's host answered (see #awaitAnswer): its host answers, as above
        if (nextUrl != null && answered != second && answered.isAnswered() && isSameHost(answered.dataSpec, dataSpec)) {
            returnToFirstHost(dataSpec, second);
        }

        // Its answer, or its failure, as its source's own open: the next requests go to its source, which no other thread uses any more
        mPrimary = answered.source;
        mOpened = mPrimary;

        if (answered.runtimeError != null) {
            throw answered.runtimeError;
        }

        if (answered.error != null) {
            throw answered.error;
        }

        mPeeked = answered;
        mPeekedOffset = 0;

        return answered.length;
    }

    /**
     * Of a request sent again: the first of its tries that answers. One that fails meanwhile says nothing more: it's closed, and the
     * others are waited for; when none but the first try is left going, the failure is the load's (the first one isn't waited for, as
     * before). While the newest try's own connect is late too (see Connections#getLateConnectMs), or it has no byte of an answer after
     * nextTryMs, another try is made beside them, up to MAX_TRIES (a subtitle request's MAX_SUBTITLE_TRIES), each on a new connection:
     * where the other track's loads come from when that's a host none was sent to (see SabrNextHost#followAnsweringTrack), else on the
     * first try's host and the second's in turn. On a line that drops about half the TLS handshakes and answers the rest in ~110 ms
     * (07GRPCHC: 15 of 31 handshakes timed out at 4 s), a dropped one costs ~0.4 s, not 4. On the load's thread.
     *
     * @param tries the first try and the second, which the ones made are added to
     * @param isConnectOnly a media request in the middle of a video: one unanswered is made again only once the player waits for it
     * @param nextTryMs how long the newest try goes unanswered before another is made, Long.MAX_VALUE for a live stream's media request:
     *                  its server may hold it, so only a late connect makes another, and its servers aren't told silent
     */
    private Attempt awaitAnswer(List<Attempt> tries, DataSpec firstSpec, DataSpec secondSpec, BlockingQueue<Attempt> finished,
                                InitResends.Resend resend, boolean isConnectOnly, long nextTryMs) throws InterruptedException {
        Loader.Loadable loadable = Loader.getCurrentLoadable();
        Attempt first = tries.get(0);
        Attempt newest = tries.get(tries.size() - 1);
        int goingAfterFirst = tries.size() - 1;
        long secondMs = newest.startMs;
        boolean isSubtitle = isSubtitleRequest(firstSpec);
        int maxTries = isSubtitle ? MAX_SUBTITLE_TRIES : MAX_TRIES;
        // The subtitles' server silent isn't the session's media servers silent
        boolean isSilentTold = isSubtitle || nextTryMs == Long.MAX_VALUE;

        while (true) {
            Attempt ended = tries.size() < maxTries || !isSilentTold ? finished.poll(EARLY_CHECK_MS, TimeUnit.MILLISECONDS)
                    : finished.take();

            if (ended == null) {
                // Every host asked is silent, not still connecting (see InitResends#isSilent). The tries go on: whichever comes first.
                if (!isSilentTold && SystemClock.elapsedRealtime() - secondMs >= SILENT_MS
                        && SystemClock.elapsedRealtime() - first.startMs >= SILENT_REQUEST_MS && isSilent(tries)
                        && Connections.isOwnConnectionMade(loadable, first.startMs)) {
                    isSilentTold = true;
                    resend.onSilent();
                }

                if (tries.size() >= maxTries) {
                    continue;
                }

                boolean isUnanswered = newest.peekedBytes <= 0 && SystemClock.elapsedRealtime() - newest.startMs >= nextTryMs
                        && (!isConnectOnly || FormatAttempts.isBuffering());

                if (isUnanswered || !newest.isOpened()
                        && Connections.getLateConnectMs(loadable, MIN_LATE_CONNECT_MS, newest.startMs) >= 0) {
                    DataSpec answering = !isSubtitle ? getAnsweringSpec(tries, firstSpec) : null;
                    DataSpec spec = answering != null ? answering : tries.size() % 2 == 0 ? firstSpec : secondSpec;
                    Log.d(TAG, "The newest try %s too: another on %s", isUnanswered ? "is unanswered" : "is late connecting",
                            spec.uri.getHost());
                    newest = Attempt.start(newSource(), spec, first.isInit, finished);
                    tries.add(newest);
                    goingAfterFirst++;
                    resend.onRaced(spec.uri.getHost());
                }

                continue;
            }

            if (ended.isAnswered()) {
                return ended;
            }

            if (ended != first && --goingAfterFirst == 0) {
                return ended;
            }

            ended.abandon();
        }
    }

    /**
     * The request on the host the other track's loads come from, which the stream moved to (see SabrNextHost#followAnsweringTrack): null
     * for none, or one of the tries was sent there already
     */
    @Nullable
    private DataSpec getAnsweringSpec(List<Attempt> tries, DataSpec firstSpec) {
        SabrNextHost nextHost = mNextHost;
        String url = null;

        try {
            url = nextHost != null ? nextHost.followAnsweringTrack() : null;
        } catch (RuntimeException e) {
            // On the hosts it has, as before
            Log.e(TAG, "No answering host: %s", e.getMessage());
        }

        if (url == null) {
            return null;
        }

        DataSpec result = firstSpec.withUri(Uri.parse(url));

        for (Attempt attempt : tries) {
            if (isSameHost(attempt.dataSpec, result)) {
                return null;
            }
        }

        return result;
    }

    /**
     * None of them has a byte of its body
     */
    private static boolean isSilent(List<Attempt> tries) {
        for (Attempt attempt : tries) {
            if (attempt.peekedBytes > 0) {
                return false;
            }
        }

        return true;
    }

    /**
     * Its server hadn't cached what it asks for: 12 of 12 videos never watched before had their headers at once and their first bytes
     * after 0.4 to 24 s (2026-12-23)
     *
     * @param isHeld told already
     * @return whether it's told now
     */
    private boolean tellIfHeld(Attempt first, boolean isHeld) {
        SabrNextHost nextHost = mNextHost;

        if (isHeld || nextHost == null || !first.isOpened()
                || SystemClock.elapsedRealtime() - first.getOpenedMs() < HELD_MS
                || first.peekedBytes > 0 && !first.isTrickling(SystemClock.elapsedRealtime())) {
            return isHeld;
        }

        nextHost.onBodyHeld();

        return true;
    }

    /**
     * The host the stream was moved off for the request answers: the move marked its media network failed (see
     * SabrCdnSelector#maybeAdvance), and the next playbacks of this run don't skip it for half an hour. The stream goes back to it too,
     * where it's connected (see SabrNextHost#returnToHost), unless the next host answers as well: the next requests stay there then.
     *
     * @param second the request sent again on the next host
     */
    private void returnToFirstHost(DataSpec firstSpec, Attempt second) {
        String url = firstSpec.uri.toString();
        GoogleVideoHosts.clearNetworkFailed(url);
        SabrNextHost nextHost = mNextHost;

        if (nextHost == null || second.isOpened()) {
            return;
        }

        try {
            nextHost.returnToHost(url);
        } catch (RuntimeException e) {
            // It stays where it moved, as before
            Log.e(TAG, "Not back to %s: %s", firstSpec.uri.getHost(), e.getMessage());
        }
    }

    private static boolean isSameHost(DataSpec spec, DataSpec other) {
        String host = spec.uri.getHost();

        return host != null && host.equalsIgnoreCase(other.uri.getHost());
    }

    /**
     * Why a first try still unanswered is sent again before its wait ends, null for none yet. On the load's thread.
     * <ul>
     *     <li>Its own new connection is late connecting (see Connections#getLateConnectMs): its first packet was most likely lost, and
     *     the resend is a second or three away, where another connection gets through at once. 14KKKM13: 41 of 181 connects took 1.1 s
     *     or 3.1 s where the usual one took 60-90 ms, most of its 33 slow starts; the re-send came at 2.5 s, often after them.</li>
     *     <li>An init whose other track's init of the same start answered OTHER_TRACK_WAIT_MS before: the path answers, and the server
     *     holds this one. G4G8F6R7 GrPhOEsAHEE: the video's init answered at 1.07 s, the audio's was sent again at 2.5 s and answered
     *     on the next host at 3.37 s; JENX1QHQ 1Tpd-gJv3pk: the video's at 0.47 s, the audio's sent again at 2.5 s, in at 3.11 s.</li>
     *     <li>Its headers came and its body is held (see HELD_BODY_MS): the first bytes are due with them. On Cronet's HTTP/3, 83 of 547
     *     init requests got their headers in 10-160 ms and their body 0.8-4 s later (TMGWMHG0: seven starts of 3.0-10.0 s; 4XSMHQTK,
     *     JHX5G8QQ), on OkHttp's HTTP/1.1 one of 765.</li>
     *     <li>An init's first bytes came, and the rest trickles that long after its headers (see TRICKLE_BYTES_PER_MS).</li>
     * </ul>
     *
     * @param isVideo of an init's track, null for a request that isn't an init, or a track not known
     * @param isConnectOnly the first of them only
     */
    @Nullable
    private static String getEarlyResend(Attempt first, @Nullable Boolean isVideo, boolean isConnectOnly) {
        if (!first.isOpened()) {
            long lateMs = Connections.getLateConnectMs(Loader.getCurrentLoadable(), MIN_LATE_CONNECT_MS);

            if (lateMs >= 0) {
                long usualMs = Connections.getUsualMediaConnectMs();

                return "its connect late (" + lateMs + " ms, " + (usualMs >= 0 ? "usual " + usualMs + " ms" : "usual not known yet") + ")";
            }
        }

        if (isConnectOnly) {
            return null;
        }

        long nowMs = SystemClock.elapsedRealtime();

        if (first.isOpened()) {
            long openedMs = first.getOpenedMs();
            long heldMs = nowMs - openedMs;

            if (heldMs >= Math.max(HELD_BODY_MS, HELD_BODY_TIMES * (openedMs - first.startMs))) {
                int bytes = first.peekedBytes;

                if (bytes <= 0) {
                    return "its body held " + heldMs + " ms after its headers";
                } else if (first.isTrickling(nowMs)) {
                    return "its body trickles, " + bytes + " bytes " + heldMs + " ms after its headers";
                }
            }
        }

        if (isVideo == null) {
            return null;
        }

        long otherMs = VideoStarts.getInitLoadedAtMs(!isVideo);

        if (otherMs < 0 || otherMs < first.startMs - SAME_START_MS || nowMs - Math.max(otherMs, first.startMs) < OTHER_TRACK_WAIT_MS) {
            return null;
        }

        return "the " + (isVideo ? "audio" : "video") + " init answered " + (nowMs - otherMs) + " ms before";
    }

    /**
     * Of a load's chunk, whether it's the video track's (false: the audio's), null when not known
     */
    @Nullable
    private static Boolean isVideoLoad(@Nullable Loader.Loadable loadable) {
        Format format = loadable instanceof Chunk ? ((Chunk) loadable).trackFormat : null;

        if (format == null) {
            return null;
        }

        String mimeType = format.sampleMimeType != null ? format.sampleMimeType : format.containerMimeType;

        if (MimeTypes.isVideo(mimeType)) {
            return true;
        }

        return MimeTypes.isAudio(mimeType) ? false : null;
    }

    /**
     * The load was cancelled while its tries went on: their sources close when they end (see Attempt#cancel), and the next request gets
     * one of its own
     */
    private InterruptedIOException onCancelled() {
        replacePrimary();
        mOpened = null;
        Thread.currentThread().interrupt();

        return new InterruptedIOException();
    }

    /**
     * A request that timed out and wasn't sent again, told to the start's record with why (see InitResends#onNotResent): WE0VWJ64's four
     * starts that sat 8.0 s on one request had only "timed out" in their rows, and nothing told whether it wasn't one that's sent again,
     * or the re-sends were off. Only a load's own (not e.g. a segment asked for ahead, see SabrLivePrefetcher).
     *
     * @param sentMs when it was made (elapsed realtime)
     */
    private static void tellNotResent(IOException e, long sentMs, String reason) {
        Loader.Loadable loadable = Loader.getCurrentLoadable();

        if (loadable != null && ConnectionErrors.TIMED_OUT.equals(ConnectionErrors.describe(e))) {
            InitResends.onNotResent(loadable, SystemClock.elapsedRealtime() - sentMs, reason);
        }
    }

    /**
     * The stream was started on its other host for the redirects its first network made lately (see SabrCdnSelector): told with its
     * first request, a row of the start's
     */
    private static void tellRedirectFollowed(DataSpec dataSpec) {
        GoogleVideoHosts.Redirected followed = GoogleVideoHosts.pollRedirectFollowed(dataSpec.uri.toString());

        if (followed != null) {
            InitResends.onRedirectFollowed(Loader.getCurrentLoadable(), dataSpec.uri.getHost(), followed.fromNetwork, followed.agoMs);
        }
    }

    /**
     * A spare connection to the init request's host, made while the request goes on: the track's first media request finds it in the
     * pool. The init answer is cut at its init segment (see SabrExtractorInput), and an HTTP/1.1 connection whose answer isn't read to
     * its end is dropped (OkHttp reads on for 100 ms at most), so the first media request made a new one: 84-340 ms a track on
     * 4PPT8PRE's VPN (starts 16:54:46, 16:55:59, 23:32:55, 23:46:47), 83-86 ms on PQY6RA3A's, each start. Once a host: this source is
     * one track's of one playback. Not while new connections are slow: the init answer is read whole then, and its connection kept
     * (see AdaptiveReadTimeout#isConnectSlow).<br/>
     * After the init request has its own connection, where the engine tells (see SpareConnection#isAfterOwn): 3Y7RK039's two starts of
     * 20:46:23 and 20:47:34 had idle connections to the server in the pool, which the spare ones took for their requests for nothing,
     * and the inits looked the name up again, 0.65-0.71 s three times and one with no end.
     */
    private void openSpare(DataSpec dataSpec) {
        String host = dataSpec.uri.getHost();

        if (mSpare == null || host == null || host.equalsIgnoreCase(mSpareHost) || AdaptiveReadTimeout.isConnectSlow()) {
            return;
        }

        mSpareHost = host;

        try {
            mSpare.open(dataSpec.uri);
        } catch (RuntimeException e) {
            // The first media request makes its own, as before
            Log.e(TAG, "No spare connection to %s: %s", host, e.getMessage());
        }
    }

    @Override
    public int read(byte[] buffer, int offset, int readLength) throws IOException {
        if (mOpened == null) {
            throw new IOException("Not opened");
        }

        Attempt peeked = mPeeked;

        if (peeked == null || readLength == 0) {
            return mOpened.read(buffer, offset, readLength);
        }

        // What its body began with, read ahead (see Attempt#run), as the source's own read would have given it
        if (peeked.peekError != null || peeked.peekLength == C.RESULT_END_OF_INPUT) {
            mPeeked = null;

            if (peeked.peekError != null) {
                throw peeked.peekError;
            }

            return C.RESULT_END_OF_INPUT;
        }

        int length = Math.min(readLength, peeked.peekLength - mPeekedOffset);
        System.arraycopy(peeked.peekBuffer, mPeekedOffset, buffer, offset, length);
        mPeekedOffset += length;

        if (mPeekedOffset >= peeked.peekLength) {
            mPeeked = null;
        }

        return length;
    }

    @Nullable
    @Override
    public Uri getUri() {
        return mOpened != null ? mOpened.getUri() : null;
    }

    @Override
    public Map<String, List<String>> getResponseHeaders() {
        return mOpened != null ? mOpened.getResponseHeaders() : mPrimary.getResponseHeaders();
    }

    @Override
    public void close() throws IOException {
        DataSource opened = mOpened;
        mOpened = null;
        mPeeked = null;

        if (opened != null) {
            opened.close();
        }
    }

    /**
     * The first try still opening on its thread: the next requests go to another source than its own, which isn't safe to use from two
     * threads (it closes itself when it ends, see Attempt#abandon)
     */
    private void replacePrimary() {
        mPrimary = newSource();
    }

    /**
     * A source of its own for a try, told what the first one is (see #addTransferListener)
     */
    private DataSource newSource() {
        DataSource source = mFactory.createDataSource();

        for (TransferListener listener : mListeners) {
            source.addTransferListener(listener);
        }

        return source;
    }

    /**
     * The request's URL on the stream's next host, which the stream moved to (see SabrNextHost): null for none
     */
    @Nullable
    private String getNextHostUrl(DataSpec dataSpec) {
        SabrNextHost nextHost = mNextHost;

        if (nextHost == null) {
            return null;
        }

        try {
            return nextHost.moveToNextHost(dataSpec.uri.toString());
        } catch (RuntimeException e) {
            // Sent again where it was, as before
            Log.e(TAG, "No next host: %s", e.getMessage());
            return null;
        }
    }

    /**
     * Its init requests are POSTs flagged as such (see DefaultSabrChunkSource#newInitializationChunk)
     */
    private static boolean isInitRequest(DataSpec dataSpec) {
        return dataSpec.isFlagSet(DataSpec.FLAG_INITIALIZATION) && dataSpec.httpMethod == DataSpec.HTTP_METHOD_POST;
    }

    /**
     * A track's first media request after a seek: a POST flagged as such (see DefaultSabrChunkSource#newMediaChunk)
     */
    private static boolean isAfterSeekRequest(DataSpec dataSpec) {
        return dataSpec.isFlagSet(DataSpec.FLAG_AFTER_SEEK) && dataSpec.httpMethod == DataSpec.HTTP_METHOD_POST;
    }

    /**
     * The subtitle track's: a GET flagged as such (see DefaultSabrChunkSource#newMediaChunk)
     */
    private static boolean isSubtitleRequest(DataSpec dataSpec) {
        return dataSpec.isFlagSet(DataSpec.FLAG_AFTER_SEEK) && dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET;
    }

    /**
     * A video's media request with little buffered: a POST flagged as such (see DefaultSabrChunkSource#getLowBufferFlag)
     */
    private static boolean isLowBufferRequest(DataSpec dataSpec) {
        return dataSpec.isFlagSet(DataSpec.FLAG_LOW_BUFFER) && dataSpec.httpMethod == DataSpec.HTTP_METHOD_POST;
    }

    /**
     * A SABR live stream's media request: a POST flagged as such (see DefaultSabrChunkSource#getLiveMediaFlag)
     */
    private static boolean isLiveMediaRequest(DataSpec dataSpec) {
        return dataSpec.isFlagSet(DataSpec.FLAG_LIVE_MEDIA) && dataSpec.httpMethod == DataSpec.HTTP_METHOD_POST;
    }

    /**
     * A source's open on a thread of its own, told as the load's (see Loader#getCurrentLoadable: the connections and openings of a start
     * name their load by it): told to the queue when it ends. Its answer is its first bytes too, read ahead, and an init's its whole init
     * segment (see #peek).
     */
    private static final class Attempt {
        final DataSource source;
        /**
         * What it asks for, on its host
         */
        final DataSpec dataSpec;
        /**
         * When it was made (elapsed realtime)
         */
        final long startMs;
        /**
         * An init request's: read ahead till its init segment is in whole
         */
        final boolean isInit;
        @Nullable
        private final Loader.Loadable mLoadable;
        @Nullable
        private final Thread mLoadThread;
        long length;
        @Nullable
        IOException error;
        /**
         * Thrown as it was, as the source's own open would
         */
        @Nullable
        RuntimeException runtimeError;
        /**
         * The first bytes of its body, read ahead once it opened (see #run): peekLength of them, RESULT_END_OF_INPUT for none, or the
         * error the read failed with. Its thread's till it ends.
         */
        byte[] peekBuffer = new byte[PEEK_BYTES];
        int peekLength;
        @Nullable
        IOException peekError;
        /**
         * Of those, how many came so far, told while it goes on
         */
        volatile int peekedBytes;
        private volatile boolean mIsOpened;
        /**
         * When its headers came (elapsed realtime), told before mIsOpened
         */
        private volatile long mOpenedMs;
        /**
         * When it ended (elapsed realtime), told before it's given to the queue
         */
        private long mEndedMs;
        private boolean mIsEnded;
        private boolean mIsAbandoned;
        /**
         * The pool's thread it runs on, null till it runs
         */
        @Nullable
        private Thread mThread;

        private Attempt(DataSource source, DataSpec dataSpec, boolean isInit, @Nullable Loader.Loadable loadable,
                        @Nullable Thread loadThread) {
            this.source = source;
            this.dataSpec = dataSpec;
            this.isInit = isInit;
            startMs = SystemClock.elapsedRealtime();
            mLoadable = loadable;
            mLoadThread = loadThread;
        }

        /**
         * On the load's thread: its request is the load's, found by its thread when the load is canceled (e.g. OkHttp's call, see
         * CancelableCalls)
         */
        static Attempt start(DataSource source, DataSpec dataSpec, boolean isInit, BlockingQueue<Attempt> finished) {
            Attempt attempt = new Attempt(source, dataSpec, isInit, Loader.getCurrentLoadable(), Loader.getCurrentLoadThread());
            sExecutor.execute(() -> attempt.run(dataSpec, finished));

            return attempt;
        }

        private void run(DataSpec dataSpec, BlockingQueue<Attempt> finished) {
            synchronized (this) {
                // Cancelled before it ran: nobody waits for it
                if (mIsAbandoned) {
                    mIsEnded = true;
                    return;
                }

                mThread = Thread.currentThread();
            }

            Loader.setCurrentLoad(mLoadable, mLoadThread);

            try {
                length = source.open(dataSpec);
                mOpenedMs = SystemClock.elapsedRealtime();
                mIsOpened = true;

                // Answered is its first bytes too: its headers may come at once and its body be held (see the class's)
                try {
                    peek();
                } catch (IOException e) {
                    peekError = e;
                }
            } catch (IOException e) {
                error = e;
            } catch (RuntimeException e) {
                runtimeError = e;
            } catch (Exception e) {
                // Thrown though not declared: OkHttp's Kotlin declares none. Interrupted by its cancel (see #cancel) while OkHttp raced its
                // IPv4 and IPv6 connects, its FastFallbackExchangeFinder#awaitTcpConnect threw InterruptedException, which ended the
                // pool's thread and the app (9M7RCJD9 #1). An interrupted open, as Cronet's.
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                    error = new InterruptedIOException();
                } else {
                    error = new IOException(e);
                }
            } finally {
                // The pool's thread runs another's next
                Loader.setCurrentLoad(null, null);
            }

            mEndedMs = SystemClock.elapsedRealtime();

            synchronized (this) {
                mIsEnded = true;
                mThread = null;

                if (mIsAbandoned) {
                    closeQuietly();
                }
            }

            finished.add(this);
        }

        /**
         * Reads its body's first bytes ahead, an init's till its init segment is in whole (see InitAnswer), its body ends or
         * MAX_INIT_BYTES came. Ended by its abandon too: nobody reads it then.
         */
        private void peek() throws IOException {
            peekLength = source.read(peekBuffer, 0, peekBuffer.length);
            peekedBytes = Math.max(0, peekLength);

            if (!isInit || peekLength <= 0) {
                return;
            }

            InitAnswer answer = new InitAnswer();

            while (peekLength < MAX_INIT_BYTES && !answer.isSegmentIn(peekBuffer, peekLength) && !isAbandoned()) {
                if (peekLength == peekBuffer.length) {
                    peekBuffer = Arrays.copyOf(peekBuffer, Math.min(peekBuffer.length * 2, MAX_INIT_BYTES));
                }

                int read = source.read(peekBuffer, peekLength, peekBuffer.length - peekLength);

                if (read == C.RESULT_END_OF_INPUT) {
                    // The next read of the source says so again
                    return;
                }

                peekLength += read;
                peekedBytes = peekLength;
            }
        }

        private synchronized boolean isAbandoned() {
            return mIsAbandoned;
        }

        /**
         * Of one whose first bytes came: its body comes slower than TRICKLE_BYTES_PER_MS, from its headers to now
         */
        boolean isTrickling(long nowMs) {
            return peekedBytes < (nowMs - mOpenedMs) * TRICKLE_BYTES_PER_MS;
        }

        /**
         * Its headers came (its open returned), whatever its body did
         */
        boolean isOpened() {
            return mIsOpened;
        }

        /**
         * Of one whose headers came (see #isOpened): when
         */
        long getOpenedMs() {
            return mOpenedMs;
        }

        /**
         * Of one that ended (taken from the queue): its headers and its first bytes came, an init's whole init segment
         */
        boolean isAnswered() {
            return error == null && runtimeError == null && peekError == null;
        }

        /**
         * Of one that ended (taken from the queue): how long after it was made
         */
        long getEndedAfterMs() {
            return Math.max(0, mEndedMs - startMs);
        }

        /**
         * Not read: closed now if it ended, else when it does
         */
        synchronized void abandon() {
            // Once: closed once (see #cancel, after an abandon)
            if (mIsAbandoned) {
                return;
            }

            mIsAbandoned = true;

            if (mIsEnded) {
                closeQuietly();
            }
        }

        /**
         * Not read, the load cancelled (e.g. a seek): its open is interrupted too. One that waits for its connection otherwise holds its
         * request and the pool's thread till the connect timeout: Cronet's (see CronetDataSource#open), which no call cancel reaches as
         * OkHttp's does (see CancelableCalls). The pool clears a leftover interrupt before its thread runs another.
         */
        synchronized void cancel() {
            abandon();

            if (!mIsEnded && mThread != null) {
                mThread.interrupt();
            }
        }

        private void closeQuietly() {
            try {
                source.close();
            } catch (IOException | RuntimeException e) {
                // Not read, nothing to keep
            }
        }
    }
}
