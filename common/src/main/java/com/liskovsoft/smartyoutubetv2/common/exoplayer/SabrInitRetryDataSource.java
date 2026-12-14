package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.google.android.exoplayer2.source.sabr.SabrNextHost;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.InitResends;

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
 * A SABR init request whose first try hasn't answered in a while is sent again at once on another connection, and the first one is left
 * to end on its own, closed unread. A3SA0W4B: 11 of 21 starts waited for both init chunks of a first connection that never answered
 * till it timed out (8 s, Cronet's open timeout), where the try after it answered in 2.7 s and the next connections in 0.25 s. Answered
 * is its first bytes, not its headers: on Cronet's HTTP/3 the headers came in 13 ms and the body was held 8 s (98JSRGK2 H99ONpx4W68,
 * 63PNQNKW Mw8c9XSM7Iw: "response 13 ms, then 8.0 s for 0 KB"), so the first try reads them ahead (see Attempt#run).<br/>
 * Not a hedge (see HedgedDataSource): SABR's requests carry the stream's state, so one answer is read, never two. The second try is the
 * one the loader makes after a timeout, made sooner, and not counted as a failure of the load. Only a request's first try is cut short:
 * the second has the engine's timeouts.<br/>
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
 * A first try cut short that answered after all, before the second did, says the network is slow, not stuck: no try is cut short for a
 * while then (see #sCutsOffUntilMs).
 */
final class SabrInitRetryDataSource implements DataSource, SabrNextHost.Receiver {
    private static final String TAG = SabrInitRetryDataSource.class.getSimpleName();
    /**
     * The init requests of the starts that answered took 50-500 ms, 1-1.4 s on slow networks (4S77V21F, XA3TBZEF)
     */
    static final long FIRST_TRY_MS = 2_500;
    /**
     * Read ahead of a first try's body, for its first bytes to have come: the init responses are 2-3 KB
     */
    private static final int PEEK_BYTES = 4_096;
    /**
     * How long no first try is cut short once one that was cut answered before the try after it (see Cut#onFirstEnded)
     */
    static final long CUTS_OFF_MS = 10 * 60_000;
    private static final ExecutorService sExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "SabrInitOpen");
        thread.setDaemon(true);
        return thread;
    });
    /**
     * Elapsed realtime till which no first try is cut short, 0 for none
     */
    private static volatile long sCutsOffUntilMs;
    private final DataSource.Factory mFactory;
    private final long mFirstTryMs;
    private final List<TransferListener> mListeners = new ArrayList<>();
    /**
     * Opened for every request: replaced when a first try cut short is still opening on its thread (see #replacePrimary)
     */
    private DataSource mPrimary;
    /**
     * The one read and closed, null when none is open
     */
    @Nullable
    private DataSource mOpened;
    /**
     * The first try opened, with the first bytes of its body read ahead, till they're read: null for none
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

    private SabrInitRetryDataSource(DataSource.Factory factory, long firstTryMs) {
        mFactory = factory;
        mFirstTryMs = firstTryMs;
        mPrimary = factory.createDataSource();
    }

    static DataSource.Factory wrap(DataSource.Factory factory) {
        return () -> new SabrInitRetryDataSource(factory, FIRST_TRY_MS);
    }

    @VisibleForTesting
    static DataSource create(DataSource.Factory factory, long firstTryMs) {
        return new SabrInitRetryDataSource(factory, firstTryMs);
    }

    @VisibleForTesting
    static void resetCutsOff() {
        sCutsOffUntilMs = 0;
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

        if (!(isInit || isAfterSeekRequest(dataSpec)) || SystemClock.elapsedRealtime() < sCutsOffUntilMs) {
            mOpened = mPrimary;
            return mPrimary.open(dataSpec);
        }

        BlockingQueue<Attempt> finished = new LinkedBlockingQueue<>();
        Cut cut = new Cut();
        // Its answer is its first bytes, not its headers (see the class's)
        Attempt first = Attempt.start(mPrimary, dataSpec, finished, cut, /* peeks= */ true);
        Attempt done;

        // Fitted to the path: twice its answers' time when that's longer (see AdaptiveReadTimeout#getInitRetryMs)
        long firstTryMs = AdaptiveReadTimeout.getInitRetryMs(mFirstTryMs);

        try {
            done = finished.poll(firstTryMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            // The load was cancelled (e.g. a seek): the first try closes when it ends, and its answer says nothing of the network
            cut.onCancelled();
            first.cancel();
            replacePrimary();
            mOpened = null;
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }

        // Its answer, or its failure (e.g. a 403), in time: as the source's own open. Its source is closed by the caller either way.
        if (done != null) {
            mOpened = mPrimary;

            if (done.runtimeError != null) {
                throw done.runtimeError;
            }

            if (done.error != null) {
                throw done.error;
            }

            mPeeked = done.peeks ? done : null;
            mPeekedOffset = 0;

            return done.length;
        }

        // No headers, or an init's body held: on the stream's next host, else on another connection to the same one (see the class's)
        boolean isOpened = first.isOpened();
        String nextUrl = getNextHostUrl(dataSpec);
        DataSpec secondSpec = nextUrl != null ? dataSpec.withUri(Uri.parse(nextUrl)) : dataSpec;
        Log.d(TAG, "%s not answered in %s ms (%s): sent again %s", isInit ? "Init request" : "Media request after a seek", firstTryMs,
                isOpened ? "headers came, no body" : "no headers",
                nextUrl != null ? "on the next host, " + secondSpec.uri.getHost() : "on another connection");

        if (nextUrl != null) {
            cut.onMoved(dataSpec.uri.toString());
        }

        // A row of the start's (see InitResends): on the load's thread, which names the load
        String nextHost = nextUrl != null ? secondSpec.uri.getHost() : null;
        cut.onResent(InitResends.onResent(Loader.getCurrentLoadable(), firstTryMs, isOpened, nextHost));

        first.abandon();
        replacePrimary();
        mOpened = mPrimary;
        long length;

        try {
            length = mPrimary.open(secondSpec);
        } catch (IOException | RuntimeException e) {
            // The load cancelled meanwhile (e.g. a seek, the loader interrupts its thread): the first try's answer says nothing either,
            // and its open, still waiting, is ended as on a cancel before (see Attempt#cancel)
            if (Thread.currentThread().isInterrupted()) {
                cut.onCancelled();
                first.cancel();
            }

            throw e;
        }

        cut.onSecondOpened();

        return length;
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
        mPrimary = mFactory.createDataSource();

        for (TransferListener listener : mListeners) {
            mPrimary.addTransferListener(listener);
        }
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
     * A first try cut short, and the second's open: when the first answers before the second, cutting it was the wrong call
     */
    private static final class Cut {
        private boolean mIsSecondOpened;
        private boolean mIsCancelled;
        /**
         * The first try's URL, when the second went to the stream's next host: the move marked its media network failed (see
         * SabrCdnSelector#maybeAdvance)
         */
        @Nullable
        private String mMovedFromUrl;
        /**
         * The start's row of it (see InitResends), told when the first answered first
         */
        @Nullable
        private InitResends.Resend mResend;

        synchronized void onMoved(String firstUrl) {
            mMovedFromUrl = firstUrl;
        }

        synchronized void onResent(InitResends.Resend resend) {
            mResend = resend;
        }

        synchronized void onSecondOpened() {
            mIsSecondOpened = true;
        }

        synchronized void onCancelled() {
            mIsCancelled = true;
        }

        /**
         * On the first try's thread, once it ended, cut short or not
         */
        synchronized void onFirstEnded(boolean isAnswered, boolean isAbandoned) {
            if (!isAnswered || !isAbandoned || mIsSecondOpened || mIsCancelled) {
                return;
            }

            Log.d(TAG, "A request cut short answered before the one sent again: none cut short for %s ms", CUTS_OFF_MS);
            sCutsOffUntilMs = SystemClock.elapsedRealtime() + CUTS_OFF_MS;

            if (mResend != null) {
                mResend.onFirstAnswered();
            }

            if (mMovedFromUrl != null) {
                // Its host answers, slowly: the next playbacks of this run don't skip it for half an hour (the stream stays where it
                // moved)
                GoogleVideoHosts.clearNetworkFailed(mMovedFromUrl);
            }
        }
    }

    /**
     * A source's open on a thread of its own, told as the load's (see Loader#getCurrentLoadable: the connections and openings of a start
     * name their load by it): told to the queue when it ends
     */
    private static final class Attempt {
        final DataSource source;
        /**
         * Its answer is its first bytes too, read ahead: else its headers alone
         */
        final boolean peeks;
        private final Cut mCut;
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
        private boolean mIsEnded;
        private boolean mIsAbandoned;
        /**
         * The pool's thread it runs on, null till it runs
         */
        @Nullable
        private Thread mThread;

        private Attempt(DataSource source, boolean peeks, Cut cut, @Nullable Loader.Loadable loadable, @Nullable Thread loadThread) {
            this.source = source;
            this.peeks = peeks;
            mCut = cut;
            mLoadable = loadable;
            mLoadThread = loadThread;
        }

        /**
         * On the load's thread: its request is the load's, found by its thread when the load is canceled (e.g. OkHttp's call, see
         * CancelableCalls)
         */
        static Attempt start(DataSource source, DataSpec dataSpec, BlockingQueue<Attempt> finished, Cut cut, boolean peeks) {
            Attempt attempt = new Attempt(source, peeks, cut, Loader.getCurrentLoadable(), Loader.getCurrentLoadThread());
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
                if (peeks) {
                    try {
                        peekLength = source.read(peekBuffer, 0, peekBuffer.length);
                    } catch (IOException e) {
                        peekError = e;
                    }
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

            boolean isAbandoned;

            synchronized (this) {
                mIsEnded = true;
                mThread = null;
                isAbandoned = mIsAbandoned;

                if (isAbandoned) {
                    closeQuietly();
                }
            }

            mCut.onFirstEnded(error == null && runtimeError == null && peekError == null, isAbandoned);
            finished.add(this);
        }

        /**
         * Its headers came (its open returned), whatever its body did
         */
        boolean isOpened() {
            return mIsOpened;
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
