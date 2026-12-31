package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;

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
 * A DASH init chunk that hasn't answered in a while is asked for again on another connection, and the first answer is read
 * (F0SVV9N8: two DASH starts waited 4 s, the read timeout, for a 3 KB init chunk the retry got in 95-298 ms). The first request isn't
 * cancelled: its answer may still come first, and the later one is closed. The requests flagged
 * {@link DataSpec#FLAG_INITIALIZATION}, always: small GETs a start waits for. Not SABR's: its requests carry the stream's state, and
 * one sent twice may put the stream out of step.
 * <p>
 * A media segment's GET too, while the player has nothing to play (it buffers to play: a start, a seek or a stall, see
 * FormatAttempts#isBuffering): the user waits for that one request, and a second connection costs one more of it. Z16EV9TS #2, #3: a
 * live stream's segment openings timed out in TLS at 8.0 s each, eight of them, while handshakes to the same servers a second later
 * took 0.1 s, and the stream never played; CVA62TES #4: one segment's connect took 8064 ms beside five at 120-166 ms, the start
 * waiting on it. Not while it plays from its buffer: a live segment's server holds its answer till the segment exists, and that wait
 * costs nothing. A video's segment is raced when the player had nothing to play as it was asked for (any first segment is); a live
 * stream's, an HLS or a progressive URL's also once the player runs out while it's still opening (see #wrapWatched), their buffer
 * being a few seconds.
 * <p>
 * While none of them answers, a video's request is made again every HEDGE_AGAIN_MS, up to MAX_TRIES at a time, each on the next host none
 * of the others waits on (see HedgeFactory). HY7WB9M2: a network where one request in three was answered: two tries, then nothing till
 * both timed out at 8 s, got an answer in 56 % of the cases.
 */
final class HedgedDataSource implements DataSource {
    private static final String TAG = HedgedDataSource.class.getSimpleName();
    /**
     * The init chunks of the starts that answered took 60-450 ms, the slow server's 3 s (F0SVV9N8)
     */
    static final long HEDGE_AFTER_MS = 1_200;
    /**
     * With no answer to the newest try either, another is made this long after it
     */
    @VisibleForTesting
    static final long HEDGE_AGAIN_MS = 1_500;
    /**
     * A request's tries at most, the first one with them. Of a live stream's, an HLS's or a progressive URL's media (see #wrapWatched)
     * WATCHED_MAX_TRIES: its server may hold a segment that isn't made yet, and more tries would only hold more connections.
     */
    @VisibleForTesting
    static final int MAX_TRIES = 4;
    @VisibleForTesting
    static final int WATCHED_MAX_TRIES = 2;
    /**
     * A media request past HEDGE_AFTER_MS with the player still playing from its buffer is looked at again this often (see #open)
     */
    static final long STARVED_CHECK_MS = 250;

    /**
     * Whether the player has nothing to play and waits for its loads (see FormatAttempts#isBuffering). Asked on the loaders' threads.
     */
    interface Starved {
        boolean isStarved();
    }

    private static final Starved PLAYER = FormatAttempts::isBuffering;

    /**
     * Its sources know where a request asked for again goes: another host than the first request's (see GoogleVideoFallbackDataSource)
     */
    interface HedgeFactory extends DataSource.Factory {
        /**
         * A source whose first request goes one host further on than one of #createDataSource would
         */
        DataSource createHedgeDataSource();

        /**
         * A source whose first request goes to a host none of the others waits on, when there's one
         *
         * @param opening the sources of the request's tries so far, still opening on their threads
         */
        default DataSource createHedgeDataSource(List<DataSource> opening) {
            return createHedgeDataSource();
        }
    }
    private static final Starved NEVER = () -> false;
    private static final ExecutorService sExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "HedgedOpen");
        thread.setDaemon(true);
        return thread;
    });
    private final DataSource.Factory mFactory;
    private final long mHedgeAfterMs;
    private final Starved mStarved;
    /**
     * A media request is opened where it can be asked for again later, whatever the player has as it's asked for (see #wrapWatched)
     */
    private final boolean mIsMediaWatched;
    private final List<TransferListener> mListeners = new ArrayList<>();
    /**
     * Opened first, for every request: a source keeps the state of its host (see GoogleVideoFallbackDataSource)
     */
    private DataSource mPrimary;
    /**
     * The one read and closed, null when none is open
     */
    @Nullable
    private DataSource mOpened;
    /**
     * The source of a request asked for again that answered while the first still opened: the primary once it's closed (see #onAnswer)
     */
    @Nullable
    private DataSource mAdoptOnClose;

    private HedgedDataSource(DataSource.Factory factory, long hedgeAfterMs, Starved starved, boolean isMediaWatched) {
        mFactory = factory;
        mHedgeAfterMs = hedgeAfterMs;
        mStarved = starved;
        mIsMediaWatched = isMediaWatched;
        mPrimary = factory.createDataSource();
    }

    /**
     * Of a video's formats: its init chunks, and a media segment asked for while the player has nothing to play
     */
    static DataSource.Factory wrap(DataSource.Factory factory) {
        return () -> new HedgedDataSource(factory, HEDGE_AFTER_MS, PLAYER, false);
    }

    /**
     * Of a live stream's, an HLS's or a progressive URL's requests: as #wrap, and a media request asked for while the player played is
     * raced too once the player runs out with it still opening. Each of them opens on a thread of its own for that (see Attempt).
     */
    static DataSource.Factory wrapWatched(DataSource.Factory factory) {
        return () -> new HedgedDataSource(factory, HEDGE_AFTER_MS, PLAYER, true);
    }

    /**
     * Its init chunks only: the player never has nothing to play
     */
    @VisibleForTesting
    static DataSource create(DataSource.Factory factory, long hedgeAfterMs) {
        return new HedgedDataSource(factory, hedgeAfterMs, NEVER, false);
    }

    @VisibleForTesting
    static DataSource create(DataSource.Factory factory, long hedgeAfterMs, Starved starved, boolean isMediaWatched) {
        return new HedgedDataSource(factory, hedgeAfterMs, starved, isMediaWatched);
    }

    /**
     * Of the first request only: the one asked for again isn't counted twice (e.g. by the bandwidth meter)
     */
    @Override
    public void addTransferListener(TransferListener transferListener) {
        mListeners.add(transferListener);
        mPrimary.addTransferListener(transferListener);
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        boolean isInit = isInit(dataSpec);

        if (!isInit && !isMediaHedged(dataSpec)) {
            mOpened = mPrimary;
            return mPrimary.open(dataSpec);
        }

        BlockingQueue<Attempt> finished = new LinkedBlockingQueue<>();
        List<Attempt> tries = new ArrayList<>();
        Attempt first = Attempt.start(mPrimary, dataSpec, finished);
        tries.add(first);
        int maxTries = !isInit && mIsMediaWatched ? WATCHED_MAX_TRIES : MAX_TRIES;
        IOException firstError = null;
        IOException lastError = null;
        long waitMs = mHedgeAfterMs;
        int pending = 1;

        try {
            while (pending > 0) {
                Attempt done = tries.size() < maxTries ? finished.poll(waitMs, TimeUnit.MILLISECONDS) : finished.take();

                if (done == null) {
                    // A media segment is asked for again only while the player has nothing to play: playing from its buffer, the opening
                    // may be its server's hold (a live segment not made yet), and waiting for it costs nothing. Asked again once it runs
                    // out.
                    if (!isInit && !mStarved.isStarved()) {
                        waitMs = STARVED_CHECK_MS;
                        continue;
                    }

                    Log.d(TAG, "No answer in %s ms or more: try %s on another connection", waitMs, tries.size() + 1);
                    tries.add(Attempt.start(createHedge(tries), dataSpec, finished));
                    waitMs = Math.max(HEDGE_AGAIN_MS, mHedgeAfterMs);
                    pending++;
                    continue;
                }

                pending--;

                if (done.error == null) {
                    return onAnswer(done, tries);
                }

                lastError = done.error;

                if (done == first) {
                    firstError = done.error;
                }

                // A fast failure is an answer (e.g. a 403): not asked again
                if (tries.size() == 1) {
                    break;
                }
            }
        } catch (InterruptedException e) {
            // The load was cancelled: they close when they end
            for (Attempt attempt : tries) {
                attempt.abandon();
            }

            replacePrimaryIfOpening(first);
            mOpened = null;
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }

        // All failed: the first's error, its source closed by the caller (see DataSource#close)
        for (Attempt attempt : tries) {
            if (attempt != first) {
                attempt.abandon();
            }
        }

        mOpened = mPrimary;
        throw firstError != null ? firstError : lastError;
    }

    @Override
    public int read(byte[] buffer, int offset, int readLength) throws IOException {
        if (mOpened == null) {
            throw new IOException("Not opened");
        }

        return mOpened.read(buffer, offset, readLength);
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

        try {
            if (opened != null) {
                opened.close();
            }
        } finally {
            if (opened != null && opened == mAdoptOnClose) {
                adoptAsPrimary(opened);
            }
        }
    }

    /**
     * The source of the request asked for again that answered first (see #onAnswer), closed: the next requests open on it. Counted from
     * now (its answer wasn't, see #addTransferListener): given the listeners between its requests, not in the middle of one.
     */
    private void adoptAsPrimary(DataSource source) {
        mAdoptOnClose = null;
        mPrimary = source;

        for (TransferListener listener : mListeners) {
            source.addTransferListener(listener);
        }
    }

    private long onAnswer(Attempt winner, List<Attempt> tries) {
        Attempt first = tries.get(0);

        for (Attempt attempt : tries) {
            if (attempt != winner) {
                attempt.abandon();
            }
        }

        if (winner != first) {
            Log.d(TAG, "The request asked again answered first");

            // The first still opening: its source isn't safe to use from two threads. The next requests go to the one that answered,
            // once it's closed (see #close): it holds the host it went to (see HedgeFactory), not the one still opening.
            if (!first.isEnded()) {
                mAdoptOnClose = winner.source;
            }
        }

        mOpened = winner.source;

        return winner.length;
    }

    /**
     * The source a request asked for again opens on: on another host than the ones waited on when the factory knows one (see
     * HedgeFactory). C07Y4AGE #4, #6 and 7EKQMRRX's start at 08:31: a fresh source resolved to the host the first request hung on, and
     * the second hung there too, 12 s each, while the next host answered in 126-284 ms.
     */
    private DataSource createHedge(List<Attempt> tries) {
        if (!(mFactory instanceof HedgeFactory)) {
            return mFactory.createDataSource();
        }

        List<DataSource> opening = new ArrayList<>(tries.size());

        for (Attempt attempt : tries) {
            opening.add(attempt.source);
        }

        return ((HedgeFactory) mFactory).createHedgeDataSource(opening);
    }

    /**
     * The first request still opening on its thread: the next requests go to another source than its own, which isn't safe to use from
     * two threads (it closes itself when it ends, see Attempt#abandon)
     */
    private void replacePrimaryIfOpening(Attempt first) {
        if (first.isEnded()) {
            return;
        }

        mPrimary = mFactory.createDataSource();

        for (TransferListener listener : mListeners) {
            mPrimary.addTransferListener(listener);
        }
    }

    private static boolean isInit(DataSpec dataSpec) {
        return dataSpec.isFlagSet(DataSpec.FLAG_INITIALIZATION) && dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET;
    }

    /**
     * A media segment's GET (stateless: the same bytes whichever connection asks) that may be asked for again: the player has nothing
     * to play as it's asked for, or the source watches for that while it opens (see #wrapWatched)
     */
    private boolean isMediaHedged(DataSpec dataSpec) {
        return dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET && !dataSpec.isFlagSet(DataSpec.FLAG_INITIALIZATION)
                && (mIsMediaWatched || mStarved.isStarved());
    }

    /**
     * A source's open on a thread of its own, told as the load's (see Loader#getCurrentLoadable: the requests in flight a stall tells of,
     * the connections and openings of a start, a canceled load's OkHttp call, are found by it): told to the queue when it ends
     */
    private static final class Attempt {
        final DataSource source;
        @Nullable
        private final Loader.Loadable mLoadable;
        @Nullable
        private final Thread mLoadThread;
        long length;
        @Nullable
        IOException error;
        private boolean mIsEnded;
        private boolean mIsAbandoned;

        private Attempt(DataSource source, @Nullable Loader.Loadable loadable, @Nullable Thread loadThread) {
            this.source = source;
            mLoadable = loadable;
            mLoadThread = loadThread;
        }

        /**
         * On the load's thread
         */
        static Attempt start(DataSource source, DataSpec dataSpec, BlockingQueue<Attempt> finished) {
            Attempt attempt = new Attempt(source, Loader.getCurrentLoadable(), Loader.getCurrentLoadThread());
            sExecutor.execute(() -> attempt.run(dataSpec, finished));

            return attempt;
        }

        private void run(DataSpec dataSpec, BlockingQueue<Attempt> finished) {
            Loader.setCurrentLoad(mLoadable, mLoadThread);

            try {
                length = source.open(dataSpec);
            } catch (IOException e) {
                error = e;
            } catch (RuntimeException e) {
                error = new IOException(e);
            } finally {
                // The pool's thread runs another's next
                Loader.setCurrentLoad(null, null);
            }

            synchronized (this) {
                mIsEnded = true;

                if (mIsAbandoned) {
                    closeQuietly();
                }
            }

            finished.add(this);
        }

        synchronized boolean isEnded() {
            return mIsEnded;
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
