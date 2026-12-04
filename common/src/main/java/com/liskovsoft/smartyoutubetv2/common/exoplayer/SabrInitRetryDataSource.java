package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.liskovsoft.sharedutils.mylogger.Log;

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
 * A first try cut short that answered after all, before the second did, says the network is slow, not stuck: no try is cut short for a
 * while then (see #sCutsOffUntilMs).
 */
final class SabrInitRetryDataSource implements DataSource {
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
    public long open(DataSpec dataSpec) throws IOException {
        if (!isInitRequest(dataSpec) || SystemClock.elapsedRealtime() < sCutsOffUntilMs) {
            mOpened = mPrimary;
            return mPrimary.open(dataSpec);
        }

        BlockingQueue<Attempt> finished = new LinkedBlockingQueue<>();
        Cut cut = new Cut();
        Attempt first = Attempt.start(mPrimary, dataSpec, finished, cut);
        Attempt done;

        try {
            done = finished.poll(mFirstTryMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            // The load was cancelled (e.g. a seek): the first try closes when it ends, and its answer says nothing of the network
            cut.onCancelled();
            first.abandon();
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

            mPeeked = done;
            mPeekedOffset = 0;

            return done.length;
        }

        Log.d(TAG, "Init request not answered in %s ms (%s): sent again on another connection", mFirstTryMs,
                first.isOpened() ? "headers came, no body" : "no headers");
        first.abandon();
        replacePrimary();
        mOpened = mPrimary;
        long length;

        try {
            length = mPrimary.open(dataSpec);
        } catch (IOException | RuntimeException e) {
            // The load cancelled meanwhile (e.g. a seek, the loader interrupts its thread): the first try's answer says nothing either
            if (Thread.currentThread().isInterrupted()) {
                cut.onCancelled();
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
     * Its init requests are POSTs flagged as such (see DefaultSabrChunkSource#newInitializationChunk)
     */
    private static boolean isInitRequest(DataSpec dataSpec) {
        return dataSpec.isFlagSet(DataSpec.FLAG_INITIALIZATION) && dataSpec.httpMethod == DataSpec.HTTP_METHOD_POST;
    }

    /**
     * A first try cut short, and the second's open: when the first answers before the second, cutting it was the wrong call
     */
    private static final class Cut {
        private boolean mIsSecondOpened;
        private boolean mIsCancelled;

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

            Log.d(TAG, "An init request cut short answered before the one sent again: none cut short for %s ms", CUTS_OFF_MS);
            sCutsOffUntilMs = SystemClock.elapsedRealtime() + CUTS_OFF_MS;
        }
    }

    /**
     * A source's open on a thread of its own, told as the load's (see Loader#getCurrentLoadable: the connections and openings of a start
     * name their load by it): told to the queue when it ends
     */
    private static final class Attempt {
        final DataSource source;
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

        private Attempt(DataSource source, Cut cut, @Nullable Loader.Loadable loadable, @Nullable Thread loadThread) {
            this.source = source;
            mCut = cut;
            mLoadable = loadable;
            mLoadThread = loadThread;
        }

        /**
         * On the load's thread: its request is the load's, found by its thread when the load is canceled (e.g. OkHttp's call, see
         * CancelableCalls)
         */
        static Attempt start(DataSource source, DataSpec dataSpec, BlockingQueue<Attempt> finished, Cut cut) {
            Attempt attempt = new Attempt(source, cut, Loader.getCurrentLoadable(), Loader.getCurrentLoadThread());
            sExecutor.execute(() -> attempt.run(dataSpec, finished));

            return attempt;
        }

        private void run(DataSpec dataSpec, BlockingQueue<Attempt> finished) {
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
            } finally {
                // The pool's thread runs another's next
                Loader.setCurrentLoad(null, null);
            }

            boolean isAbandoned;

            synchronized (this) {
                mIsEnded = true;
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
            mIsAbandoned = true;

            if (mIsEnded) {
                closeQuietly();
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
