package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource.InvalidResponseCodeException;
import com.google.android.exoplayer2.upstream.TransferListener;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A DASH init chunk that doesn't answer soon is asked for again on another connection, the first answer read (F0SVV9N8: 4 s waits
 * for a 3 KB init chunk the retry got in 95-298 ms). See HedgedDataSource.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HedgedDataSourceTest {
    /**
     * Waited out where a request is asked for again: long enough for the first one to have begun on a busy computer
     */
    private static final long HEDGE_MS = 500;
    /**
     * Never waited out: of the requests answered at once
     */
    private static final long LONG_HEDGE_MS = 20_000;
    /**
     * Past HEDGE_MS, and answered all the same
     */
    private static final long SLOW_MS = 1_500;
    private static final long HUNG_MS = 20_000;
    /**
     * Past it, the hung request was waited for
     */
    private static final long LATE_MS = 10_000;
    private static final DataSpec INIT = new DataSpec(Uri.parse("https://rr1---sn-test.googlevideo.com/videoplayback"), 0, 3_000, null,
            DataSpec.FLAG_INITIALIZATION);
    private static final DataSpec MEDIA = new DataSpec(Uri.parse("https://rr1---sn-test.googlevideo.com/videoplayback"), 3_000, 500_000,
            null);
    private final List<FakeSource> mMade = new ArrayList<>();

    @Test
    public void aMediaChunkIsAskedForOnce() throws Exception {
        FakeSource first = willAnswerAfter(SLOW_MS, 500_000);
        DataSource source = HedgedDataSource.create(this::next, HEDGE_MS);

        assertEquals(500_000, source.open(MEDIA));

        assertEquals(1, mMade.size());
    }

    @Test
    public void anInitChunkAnsweredSoonIsAskedForOnce() throws Exception {
        willAnswerAfter(0, 3_000);
        DataSource source = HedgedDataSource.create(this::next, LONG_HEDGE_MS);

        assertEquals(3_000, source.open(INIT));

        assertEquals(1, mMade.size());
    }

    @Test
    public void anInitChunkThatHangsIsAskedForAgainAndTheFirstAnswerIsRead() throws Exception {
        FakeSource hung = willAnswerAfter(HUNG_MS, 3_000);
        FakeSource again = willAnswerAfter(0, 3_000);
        DataSource source = HedgedDataSource.create(this::next, HEDGE_MS);

        long startMs = System.currentTimeMillis();
        source.open(INIT);
        assertTrue(System.currentTimeMillis() - startMs < LATE_MS);

        byte[] buffer = new byte[16];
        source.read(buffer, 0, buffer.length);
        assertEquals(1, again.reads);
        assertEquals(0, hung.reads);

        source.close();
        assertTrue(again.isClosed);
    }

    /**
     * The first, still opening, closes itself when it ends; the next request goes to the source that answered, which holds the host it
     * went to (see HedgedDataSource#adoptAsPrimary), not to the first nor to a fresh one
     */
    @Test
    public void theFirstStillOpeningIsClosedWhenItEndsAndTheNextRequestGoesToTheOneThatAnswered() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        FakeSource hung = willAnswerOn(release, 3_000);
        FakeSource again = willAnswerAfter(0, 3_000);
        DataSource source = HedgedDataSource.create(this::next, HEDGE_MS);

        source.open(INIT);
        source.close();
        source.open(MEDIA);

        assertEquals(1, hung.opens);
        assertEquals(2, again.opens);
        assertEquals(2, mMade.size());

        release.countDown();
        assertTrue(hung.closed.await(LATE_MS, TimeUnit.MILLISECONDS));
    }

    /**
     * C07Y4AGE #4, #6: the second request went to the host the first hung on, a fresh source resolving to it again. A factory that
     * knows another host gives the second request's source (see HedgedDataSource.HedgeFactory).
     */
    @Test
    public void theRequestAskedForAgainOpensOnTheFactorysHedgeSource() throws Exception {
        FakeSource hung = willAnswerAfter(HUNG_MS, 3_000);
        FakeSource hedge = new FakeSource(0, 3_000, null, null);
        HedgedDataSource.HedgeFactory factory = new HedgedDataSource.HedgeFactory() {
            @Override
            public DataSource createDataSource() {
                return next();
            }

            @Override
            public DataSource createHedgeDataSource() {
                mMade.add(hedge);
                return hedge;
            }
        };
        DataSource source = HedgedDataSource.create(factory, HEDGE_MS);

        source.open(INIT);
        byte[] buffer = new byte[16];
        source.read(buffer, 0, buffer.length);

        assertEquals(1, hung.opens);
        assertEquals(1, hedge.opens);
        assertEquals(1, hedge.reads);
    }

    /**
     * An answer that's an error (e.g. a 403) comes back at once: not asked again
     */
    @Test
    public void aFastFailureIsntAskedForAgain() throws Exception {
        willFailAfter(0);
        DataSource source = HedgedDataSource.create(this::next, LONG_HEDGE_MS);

        try {
            source.open(INIT);
            fail();
        } catch (InvalidResponseCodeException e) {
            assertEquals(403, e.responseCode);
        }

        assertEquals(1, mMade.size());
    }

    @Test
    public void bothFailingGivesTheFirstsError() throws Exception {
        FakeSource first = willFailAfter(SLOW_MS);
        willFailAfter(0);
        DataSource source = HedgedDataSource.create(this::next, HEDGE_MS);

        try {
            source.open(INIT);
            fail();
        } catch (InvalidResponseCodeException e) {
            assertSame(first.error, e);
        }
    }

    /**
     * The one asked again isn't counted by the listeners (e.g. the bandwidth meter): the first request's are
     */
    @Test
    public void theListenersAreTheFirstRequestsOnly() throws Exception {
        FakeSource hung = willAnswerAfter(HUNG_MS, 3_000);
        FakeSource again = willAnswerAfter(0, 3_000);
        DataSource source = HedgedDataSource.create(this::next, HEDGE_MS);
        source.addTransferListener(new TransferListener() {
            @Override
            public void onTransferInitializing(DataSource source, DataSpec dataSpec, boolean isNetwork) {
            }

            @Override
            public void onTransferStart(DataSource source, DataSpec dataSpec, boolean isNetwork) {
            }

            @Override
            public void onBytesTransferred(DataSource source, DataSpec dataSpec, boolean isNetwork, int bytesTransferred) {
            }

            @Override
            public void onTransferEnd(DataSource source, DataSpec dataSpec, boolean isNetwork) {
            }
        });

        source.open(INIT);

        assertEquals(1, hung.listeners);
        assertEquals(0, again.listeners);

        // Closed, it's the next requests' source (see HedgedDataSource#adoptAsPrimary): counted from its next request
        source.close();
        assertEquals(1, again.listeners);
    }

    /**
     * Z16EV9TS #2, #3, CVA62TES #4: a segment's opening hung 8 s in its handshake while others to the same server took 0.1 s, the
     * player with nothing to play. Asked for again on another connection, the first answer read.
     */
    @Test
    public void aMediaChunkThatHangsWithNothingToPlayIsAskedForAgainAndTheFirstAnswerIsRead() throws Exception {
        FakeSource hung = willAnswerAfter(HUNG_MS, 500_000);
        FakeSource again = willAnswerAfter(0, 500_000);
        DataSource source = HedgedDataSource.create(this::next, HEDGE_MS, () -> true, false);

        long startMs = System.currentTimeMillis();
        assertEquals(500_000, source.open(MEDIA));
        assertTrue(System.currentTimeMillis() - startMs < LATE_MS);

        byte[] buffer = new byte[16];
        source.read(buffer, 0, buffer.length);
        assertEquals(1, again.reads);
        assertEquals(0, hung.reads);
    }

    /**
     * With nothing to play, one that answers soon is asked for once
     */
    @Test
    public void aMediaChunkAnsweredSoonWithNothingToPlayIsAskedForOnce() throws Exception {
        willAnswerAfter(0, 500_000);
        DataSource source = HedgedDataSource.create(this::next, LONG_HEDGE_MS, () -> true, false);

        assertEquals(500_000, source.open(MEDIA));

        assertEquals(1, mMade.size());
    }

    /**
     * Playing from its buffer, a live segment's opening may be its server's hold till the segment exists: waited for, not asked again
     */
    @Test
    public void aWatchedMediaChunkSlowToOpenWhileThePlayerPlaysIsAskedForOnce() throws Exception {
        willAnswerAfter(SLOW_MS, 500_000);
        DataSource source = HedgedDataSource.create(this::next, HEDGE_MS, () -> false, true);

        assertEquals(500_000, source.open(MEDIA));

        assertEquals(1, mMade.size());
    }

    /**
     * Asked for while the player played, still opening when it runs out: asked for again then
     */
    @Test
    public void aWatchedMediaChunkStillOpeningIsAskedForAgainOnceThePlayerRunsOut() throws Exception {
        FakeSource hung = willAnswerAfter(HUNG_MS, 500_000);
        FakeSource again = willAnswerAfter(0, 500_000);
        long ranOutAtMs = System.currentTimeMillis() + 2 * HEDGE_MS;
        DataSource source = HedgedDataSource.create(this::next, HEDGE_MS, () -> System.currentTimeMillis() >= ranOutAtMs, true);

        long startMs = System.currentTimeMillis();
        assertEquals(500_000, source.open(MEDIA));
        long tookMs = System.currentTimeMillis() - startMs;

        // Not at the hedge's time, the player still playing; once it ran out
        assertTrue(tookMs >= 2 * HEDGE_MS);
        assertTrue(tookMs < LATE_MS);
        // Asked for twice, and no third source made: the next requests go to the one that answered once it's closed (see
        // HedgedDataSource#adoptAsPrimary), the first still opening on its own thread
        assertEquals(1, hung.opens);
        assertEquals(1, again.opens);
        assertEquals(2, mMade.size());
        byte[] buffer = new byte[16];
        source.read(buffer, 0, buffer.length);
        assertEquals(1, again.reads);
        assertEquals(0, hung.reads);
    }

    /**
     * A video's segment asked for while the player played isn't watched: opened as before, once, whatever comes after
     */
    @Test
    public void anUnwatchedMediaChunkAskedForWhileThePlayerPlayedIsAskedForOnce() throws Exception {
        willAnswerAfter(SLOW_MS, 500_000);
        long ranOutAtMs = System.currentTimeMillis() + HEDGE_MS;
        DataSource source = HedgedDataSource.create(this::next, HEDGE_MS, () -> System.currentTimeMillis() >= ranOutAtMs, false);

        assertEquals(500_000, source.open(MEDIA));

        assertEquals(1, mMade.size());
    }

    /**
     * A request with a body carries its stream's state (SABR's): never sent twice
     */
    @Test
    public void aPostIsAskedForOnceWithNothingToPlay() throws Exception {
        willAnswerAfter(SLOW_MS, 500_000);
        DataSource source = HedgedDataSource.create(this::next, HEDGE_MS, () -> true, true);
        DataSpec post = new DataSpec(MEDIA.uri, DataSpec.HTTP_METHOD_POST, new byte[]{1}, 0, 0, 500_000, null, 0);

        assertEquals(500_000, source.open(post));

        assertEquals(1, mMade.size());
    }

    private final List<FakeSource> mPlanned = new ArrayList<>();

    private DataSource next() {
        FakeSource source = mPlanned.isEmpty() ? new FakeSource(0, 0, null, null) : mPlanned.remove(0);
        mMade.add(source);

        return source;
    }

    private FakeSource willAnswerAfter(long delayMs, long length) {
        FakeSource source = new FakeSource(delayMs, length, null, null);
        mPlanned.add(source);

        return source;
    }

    private FakeSource willAnswerOn(CountDownLatch release, long length) {
        FakeSource source = new FakeSource(0, length, null, release);
        mPlanned.add(source);

        return source;
    }

    private FakeSource willFailAfter(long delayMs) {
        FakeSource source = new FakeSource(delayMs, 0, new InvalidResponseCodeException(403, null, Collections.emptyMap(), INIT),
                null);
        mPlanned.add(source);

        return source;
    }

    private static final class FakeSource implements DataSource {
        final long delayMs;
        final long length;
        @Nullable
        final IOException error;
        @Nullable
        final CountDownLatch release;
        final CountDownLatch closed = new CountDownLatch(1);
        volatile int opens;
        volatile int reads;
        volatile int listeners;
        volatile boolean isClosed;

        FakeSource(long delayMs, long length, @Nullable IOException error, @Nullable CountDownLatch release) {
            this.delayMs = delayMs;
            this.length = length;
            this.error = error;
            this.release = release;
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
            listeners++;
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            opens++;

            try {
                if (release != null) {
                    release.await();
                } else {
                    Thread.sleep(delayMs);
                }
            } catch (InterruptedException e) {
                throw new IOException(e);
            }

            if (error != null) {
                throw error;
            }

            return length;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) {
            reads++;
            return readLength;
        }

        @Nullable
        @Override
        public Uri getUri() {
            return INIT.uri;
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return Collections.emptyMap();
        }

        @Override
        public void close() {
            isClosed = true;
            closed.countDown();
        }
    }
}
