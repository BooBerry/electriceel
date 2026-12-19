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
import com.liskovsoft.smartyoutubetv2.common.diagnostics.InitResends;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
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
 * for the track's first media request (see #openSpare).
 */
final class SabrInitRetryDataSource implements DataSource, SabrNextHost.Receiver {
    private static final String TAG = SabrInitRetryDataSource.class.getSimpleName();
    /**
     * The init requests of the starts that answered took 50-500 ms, 1-1.4 s on slow networks (4S77V21F, XA3TBZEF)
     */
    static final long FIRST_TRY_MS = 2_500;
    /**
     * While a first try waits, how often it's looked at for a reason to send it again sooner (see #getEarlyResend)
     */
    private static final long EARLY_CHECK_MS = 100;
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
     * The other track's init answered no earlier than this before the first try was made: of the same start (an init asked for alone,
     * e.g. at a format switch, has no other one with it)
     */
    private static final long SAME_START_MS = 1_000;
    /**
     * Read ahead of a first try's body, for its first bytes to have come: the init responses are 2-3 KB
     */
    private static final int PEEK_BYTES = 4_096;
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

        if (!(isInit || isAfterSeekRequest(dataSpec))) {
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

        if (isInit) {
            tellRedirectFollowed(dataSpec);
            openSpare(dataSpec);
        }

        BlockingQueue<Attempt> finished = new LinkedBlockingQueue<>();
        // Its answer is its first bytes, not its headers (see the class's)
        Attempt first = Attempt.start(mPrimary, dataSpec, finished);
        Attempt done = null;

        // Fitted to the path: twice its answers' time when that's longer, or what a first try cut too soon asked for (see
        // AdaptiveReadTimeout#getInitRetryMs)
        long firstTryMs = AdaptiveReadTimeout.getInitRetryMs(mFirstTryMs);
        // Sent again sooner for a reason of its own (see #getEarlyResend): not on a path whose answers take longer than the shortest
        // wait, whose first tries are waited for longer (the China paths, WE0VWJ64)
        boolean isEarlyAllowed = firstTryMs <= mFirstTryMs;
        Boolean isVideo = isInit ? isVideoLoad(Loader.getCurrentLoadable()) : null;
        String early = null;
        // The wait's own time, as the queue's poll counts it: not the system's clock, which a test's runner holds still
        long waitStartNs = System.nanoTime();

        try {
            while (true) {
                long leftMs = firstTryMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - waitStartNs);

                if (leftMs <= 0) {
                    break;
                }

                done = finished.poll(isEarlyAllowed ? Math.min(leftMs, EARLY_CHECK_MS) : leftMs, TimeUnit.MILLISECONDS);

                if (done != null) {
                    break;
                }

                early = isEarlyAllowed ? getEarlyResend(first, isVideo) : null;

                if (early != null) {
                    break;
                }
            }
        } catch (InterruptedException e) {
            // The load was cancelled (e.g. a seek): the first try closes when it ends, and its answer says nothing of the network
            first.cancel();
            throw onCancelled();
        }

        // Its answer, or its failure (e.g. a 403), in time: as the source's own open. Its source is closed by the caller either way.
        if (done != null) {
            mOpened = mPrimary;

            if (done.runtimeError != null) {
                throw done.runtimeError;
            }

            if (done.error != null) {
                // The engine gave up on it before the wait for it ended (e.g. its 4 s against a wait fitted to a slow path)
                tellNotResent(done.error, first.startMs, "timed out before its wait of " + firstTryMs + " ms");
                throw done.error;
            }

            mPeeked = done;
            mPeekedOffset = 0;

            return done.length;
        }

        // No headers, or an init's body held: on the stream's next host, else on another connection to the same one (see the class's)
        boolean isOpened = first.isOpened();
        String nextUrl = getNextHostUrl(dataSpec);
        DataSpec secondSpec = nextUrl != null ? dataSpec.withUri(Uri.parse(nextUrl)) : dataSpec;
        long waitedMs = early != null ? TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - waitStartNs) : firstTryMs;
        Log.d(TAG, "%s not answered in %s ms (%s): sent again %s%s", isInit ? "Init request" : "Media request after a seek", waitedMs,
                isOpened ? "headers came, no body" : "no headers",
                nextUrl != null ? "on the next host, " + secondSpec.uri.getHost() : "on another connection",
                early != null ? ", " + early : "");

        // A row of the start's (see InitResends): on the load's thread, which names the load
        String nextHost = nextUrl != null ? secondSpec.uri.getHost() : null;
        InitResends.Resend resend = InitResends.onResent(Loader.getCurrentLoadable(), waitedMs, isOpened, nextHost, early);

        // Both go on from here, each on a source and a thread of its own, and the one that answers first is read (see the class's)
        Attempt second = Attempt.start(newSource(), secondSpec, finished);
        Attempt answered;

        try {
            answered = awaitAnswer(second, finished);
        } catch (InterruptedException e) {
            // The load cancelled meanwhile (e.g. a seek, the loader interrupts its thread): neither answer says anything, and their
            // opens, still waiting, are ended (see Attempt#cancel)
            first.cancel();
            second.cancel();
            throw onCancelled();
        }

        if (answered == first) {
            // Slow, not stuck: its answer is the one there is. The try sent again ends on its own, closed unread.
            second.abandon();
            mOpened = mPrimary;
            long answeredMs = first.getEndedAfterMs();
            Log.d(TAG, "The first try answered after %s ms, before the one sent again: read, and the next ones are waited for longer",
                    answeredMs);
            AdaptiveReadTimeout.onInitRetryTooSoon(answeredMs);
            resend.onFirstAnswered();

            if (nextUrl != null) {
                // Its host answers, slowly: the move marked its media network failed (see SabrCdnSelector#maybeAdvance), and the next
                // playbacks of this run don't skip it for half an hour (the stream stays where it moved)
                GoogleVideoHosts.clearNetworkFailed(dataSpec.uri.toString());
            }

            mPeeked = first;
            mPeekedOffset = 0;

            return first.length;
        }

        // The second's answer, or its failure, as its source's own open. The first ends on its own, closed unread: the next requests go
        // to the second's source, which no other thread uses any more.
        first.abandon();
        mPrimary = second.source;
        mOpened = mPrimary;

        if (second.runtimeError != null) {
            throw second.runtimeError;
        }

        if (second.error != null) {
            throw second.error;
        }

        mPeeked = second;
        mPeekedOffset = 0;

        return second.length;
    }

    /**
     * Of a request sent again: the first try when it answers before the second ends, else the second, answered or failed. A first try
     * that fails meanwhile says nothing more: it's closed, and the second is waited for.
     */
    private static Attempt awaitAnswer(Attempt second, BlockingQueue<Attempt> finished) throws InterruptedException {
        while (true) {
            Attempt ended = finished.take();

            if (ended == second || ended.isAnswered()) {
                return ended;
            }

            ended.abandon();
        }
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
     * </ul>
     *
     * @param isVideo of an init's track, null for a request that isn't an init, or a track not known
     */
    @Nullable
    private static String getEarlyResend(Attempt first, @Nullable Boolean isVideo) {
        if (!first.isOpened()) {
            long lateMs = Connections.getLateConnectMs(Loader.getCurrentLoadable(), MIN_LATE_CONNECT_MS);

            if (lateMs >= 0) {
                return "its connect late (" + lateMs + " ms, usual " + Connections.getUsualMediaConnectMs() + " ms)";
            }
        }

        if (isVideo == null) {
            return null;
        }

        long otherMs = VideoStarts.getInitLoadedAtMs(!isVideo);
        long nowMs = SystemClock.elapsedRealtime();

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
     * (see AdaptiveReadTimeout#isConnectSlow).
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
     * A source's open on a thread of its own, told as the load's (see Loader#getCurrentLoadable: the connections and openings of a start
     * name their load by it): told to the queue when it ends. Its answer is its first bytes too, read ahead.
     */
    private static final class Attempt {
        final DataSource source;
        /**
         * When it was made (elapsed realtime)
         */
        final long startMs;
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
         * error the read failed with
         */
        final byte[] peekBuffer = new byte[PEEK_BYTES];
        int peekLength;
        @Nullable
        IOException peekError;
        private volatile boolean mIsOpened;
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

        private Attempt(DataSource source, @Nullable Loader.Loadable loadable, @Nullable Thread loadThread) {
            this.source = source;
            startMs = SystemClock.elapsedRealtime();
            mLoadable = loadable;
            mLoadThread = loadThread;
        }

        /**
         * On the load's thread: its request is the load's, found by its thread when the load is canceled (e.g. OkHttp's call, see
         * CancelableCalls)
         */
        static Attempt start(DataSource source, DataSpec dataSpec, BlockingQueue<Attempt> finished) {
            Attempt attempt = new Attempt(source, Loader.getCurrentLoadable(), Loader.getCurrentLoadThread());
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
                mIsOpened = true;

                // Answered is its first bytes too: its headers may come at once and its body be held (see the class's)
                try {
                    peekLength = source.read(peekBuffer, 0, peekBuffer.length);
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
         * Its headers came (its open returned), whatever its body did
         */
        boolean isOpened() {
            return mIsOpened;
        }

        /**
         * Of one that ended (taken from the queue): its headers and its first bytes came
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
