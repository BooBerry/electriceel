package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.TransferListener;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.net.SocketTimeoutException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The media's read timeout, fitted to the path (see AdaptiveReadTimeout). 8NH2G7GE: a 57 s start, four answers cut at 4.0 s where the
 * next ones came at 3.8-4.0 s.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AdaptiveReadTimeoutTest {
    private static final DataSpec SPEC = new DataSpec(Uri.parse("https://rr1---sn-test.googlevideo.com/videoplayback"));
    private final long[] mNow = {1_000_000};
    private final FakeSource mShort = new FakeSource();
    private final FakeSource mLong = new FakeSource();

    @Before
    public void setUp() {
        AdaptiveReadTimeout.reset();
        AdaptiveReadTimeout.sClock = () -> mNow[0];
    }

    @After
    public void tearDown() {
        AdaptiveReadTimeout.reset();
        AdaptiveReadTimeout.sClock = android.os.SystemClock::elapsedRealtime;
    }

    /**
     * Z6EFKABX 17:05:09: connects of 2.8-4.2 s at a start, then three answers cut at 4.0 s, each opened before the first of them timed
     * out. A slow connect gives the long limit to the requests after it, and keeps the SABR init answer's connection (see
     * SabrExtractorInput#setInitReadPolicy), for a while.
     */
    @Test
    public void aSlowConnectGivesTheLongLimitAndKeepsTheInitConnectionForAWhile() throws Exception {
        AdaptiveReadTimeout.onConnected(AdaptiveReadTimeout.SLOW_CONNECT_MS - 1);
        assertFalse(AdaptiveReadTimeout.isStretched());
        assertFalse(AdaptiveReadTimeout.isConnectSlow());

        AdaptiveReadTimeout.onConnected(3_056);
        assertTrue(AdaptiveReadTimeout.isStretched());
        assertTrue(AdaptiveReadTimeout.isConnectSlow());
        DataSource source = AdaptiveReadTimeout.wrap(() -> mShort, () -> mLong, 4_000).createDataSource();
        source.open(SPEC);
        assertEquals(1, mLong.mOpens);

        mNow[0] += AdaptiveReadTimeout.KEEP_MS + 1;
        assertFalse(AdaptiveReadTimeout.isStretched());
        assertFalse(AdaptiveReadTimeout.isConnectSlow());
    }

    @Test
    public void aTimeoutGivesTheLongLimitForAWhile() throws Exception {
        DataSource source = AdaptiveReadTimeout.wrap(() -> mShort, () -> mLong, 4_000).createDataSource();
        mShort.mError = new SocketTimeoutException("timeout");

        try {
            source.open(SPEC);
            fail("Timed out");
        } catch (IOException e) {
            // As the request's
        }

        assertTrue(AdaptiveReadTimeout.isStretched());
        source.open(SPEC);
        source.close();
        assertEquals(1, mLong.mOpens);

        mNow[0] += AdaptiveReadTimeout.KEEP_MS + 1;
        mShort.mError = null;
        assertFalse(AdaptiveReadTimeout.isStretched());
        source.open(SPEC);
        source.close();
        // The first one timed out
        assertEquals(1, mShort.mOpens);
    }

    /**
     * An answer at half the short limit or later: the path is slow, the long limit from now
     */
    @Test
    public void aSlowAnswerGivesTheLongLimit() throws Exception {
        DataSource source = AdaptiveReadTimeout.wrap(() -> mShort, () -> mLong, 4_000).createDataSource();
        mShort.mOpenMs = 1_900;
        source.open(SPEC);
        source.close();
        assertFalse(AdaptiveReadTimeout.isStretched());

        mShort.mOpenMs = 2_000;
        source.open(SPEC);
        source.close();
        assertTrue(AdaptiveReadTimeout.isStretched());
    }

    /**
     * 6F45BBA7, 7GQ6ESED, 02RM5P3H: TLS handshakes to some googlevideo servers never finished, next to ones that connected in 61-493 ms.
     * Under the long limit each one cost 12 s (starts of 30-38 s, against 6.7-9.1 s under the short one on the same network). An OkHttp
     * call that timed out before its request was sent keeps the short limit; one that timed out waiting for its answer gives the long one.
     */
    @Test
    public void anOkHttpConnectOrHandshakeTimeoutKeepsTheShortLimit() throws Exception {
        DataSource source = AdaptiveReadTimeout.wrap(() -> mShort, () -> mLong, 4_000).createDataSource();
        mShort.mError = new SocketTimeoutException("timeout");
        mShort.mOnOpen = AdaptiveReadTimeout::onCallConnecting;
        openFailing(source);
        assertFalse(AdaptiveReadTimeout.isStretched());

        mShort.mOnOpen = () -> {
            AdaptiveReadTimeout.onCallConnecting();
            AdaptiveReadTimeout.onRequestSent();
        };
        openFailing(source);
        assertTrue(AdaptiveReadTimeout.isStretched());
    }

    /**
     * A retry of the call on a new connection, after its request was sent on a pooled one that broke: its handshake's timeout keeps the
     * short limit
     */
    @Test
    public void aRetryOnANewConnectionThatTimesOutKeepsTheShortLimit() throws Exception {
        DataSource source = AdaptiveReadTimeout.wrap(() -> mShort, () -> mLong, 4_000).createDataSource();
        mShort.mError = new SocketTimeoutException("timeout");
        mShort.mOnOpen = () -> {
            AdaptiveReadTimeout.onCallConnecting();
            AdaptiveReadTimeout.onRequestSent();
            AdaptiveReadTimeout.onCallConnecting();
        };
        openFailing(source);
        assertFalse(AdaptiveReadTimeout.isStretched());
    }

    /**
     * The default engine tells nothing of its connects: its exception does. "connect timed out", or a read timeout thrown in the TLS
     * handshake (9SPH83NE: "connect and response 12083 ms, timed out" under the long limit), keep the short limit; a timeout waiting for
     * the headers gives the long one.
     */
    @Test
    public void theDefaultEnginesConnectOrHandshakeTimeoutKeepsTheShortLimit() throws Exception {
        assertTrue(AdaptiveReadTimeout.isConnectionNotMade(new SocketTimeoutException("connect timed out"), null));
        assertTrue(AdaptiveReadTimeout.isConnectionNotMade(new SocketTimeoutException("failed to connect to /192.0.2.1 (port 443)"),
                null));

        SocketTimeoutException handshake = new SocketTimeoutException("Read timed out");
        handshake.setStackTrace(new StackTraceElement[] {
                new StackTraceElement("com.android.org.conscrypt.NativeCrypto", "SSL_do_handshake", "NativeCrypto.java", -2),
                new StackTraceElement("com.android.org.conscrypt.ConscryptFileDescriptorSocket", "startHandshake", "x.java", 1)});
        assertTrue(AdaptiveReadTimeout.isConnectionNotMade(new IOException(handshake), null));

        SocketTimeoutException headers = new SocketTimeoutException("Read timed out");
        headers.setStackTrace(new StackTraceElement[] {
                new StackTraceElement("com.android.okhttp.internal.http.Http1xStream", "readResponse", "x.java", 1)});
        assertFalse(AdaptiveReadTimeout.isConnectionNotMade(headers, null));

        DataSource source = AdaptiveReadTimeout.wrap(() -> mShort, () -> mLong, 4_000).createDataSource();
        mShort.mError = new SocketTimeoutException("connect timed out");
        openFailing(source);
        assertFalse(AdaptiveReadTimeout.isStretched());
    }

    /**
     * A body that times out: its connection was made, the long limit
     */
    @Test
    public void aBodyTimeoutGivesTheLongLimit() throws Exception {
        DataSource source = AdaptiveReadTimeout.wrap(() -> mShort, () -> mLong, 4_000).createDataSource();
        source.open(SPEC);
        mShort.mReadError = new SocketTimeoutException("timeout");

        try {
            source.read(new byte[1], 0, 1);
            fail("Timed out");
        } catch (IOException e) {
            // As the request's
        }

        assertTrue(AdaptiveReadTimeout.isStretched());
    }

    private static void openFailing(DataSource source) {
        try {
            source.open(SPEC);
            fail("Timed out");
        } catch (IOException e) {
            // As the request's
        }
    }

    /**
     * The SABR init retry waits twice the answers' median when that's longer than its shortest, 8 s at most
     */
    @Test
    public void theInitRetryGoesByTheAnswersTimes() throws Exception {
        assertEquals(2_500, AdaptiveReadTimeout.getInitRetryMs(2_500));

        DataSource source = AdaptiveReadTimeout.wrap(() -> mShort, () -> mShort, 4_000).createDataSource();

        for (long openMs : new long[] {600, 1_800, 2_200}) {
            mShort.mOpenMs = openMs;
            source.open(SPEC);
            source.close();
        }

        assertEquals(3_600, AdaptiveReadTimeout.getInitRetryMs(2_500));

        for (int i = 0; i < 8; i++) {
            mShort.mOpenMs = 9_000;
            source.open(SPEC);
            source.close();
        }

        assertEquals(8_000, AdaptiveReadTimeout.getInitRetryMs(2_500));
    }

    /**
     * WE0VWJ64 12-16 13:44:22: a video init's first try answered 3.4 s after it was made, 0.9 s after it was sent again. The next first
     * tries are waited for half as long again, not left uncut for 10 minutes as before (four of its starts then sat 8.0 s on a request
     * that wasn't sent again).
     */
    @Test
    public void aFirstTryThatAnsweredAfterAllLengthensTheWaitForAWhile() {
        AdaptiveReadTimeout.onInitRetryTooSoon(3_433);

        assertEquals(5_149, AdaptiveReadTimeout.getInitRetryMs(2_500));

        // A quicker one after it doesn't shorten the wait, and keeps it for longer
        mNow[0] += AdaptiveReadTimeout.INIT_RETRY_FLOOR_KEEP_MS - 1;
        AdaptiveReadTimeout.onInitRetryTooSoon(2_600);
        assertEquals(5_149, AdaptiveReadTimeout.getInitRetryMs(2_500));

        mNow[0] += AdaptiveReadTimeout.INIT_RETRY_FLOOR_KEEP_MS;
        assertEquals(5_149, AdaptiveReadTimeout.getInitRetryMs(2_500));

        mNow[0] += 1;
        assertEquals(2_500, AdaptiveReadTimeout.getInitRetryMs(2_500));

        // After it ran out, a new one counts by itself
        AdaptiveReadTimeout.onInitRetryTooSoon(2_600);
        assertEquals(3_900, AdaptiveReadTimeout.getInitRetryMs(2_500));
    }

    /**
     * Never past the longest wait: at the engine's timeout nothing would be sent again
     */
    @Test
    public void theLengthenedWaitIsAsLongAsTheFittedOneAtMost() {
        AdaptiveReadTimeout.onInitRetryTooSoon(7_000);

        assertEquals(8_000, AdaptiveReadTimeout.getInitRetryMs(2_500));

        AdaptiveReadTimeout.reset();
        AdaptiveReadTimeout.onInitRetryTooSoon(1_000);

        // Under the shortest: the shortest
        assertEquals(2_500, AdaptiveReadTimeout.getInitRetryMs(2_500));
    }

    /**
     * Opens in the time given (the test's clock), or fails with the error given
     */
    private final class FakeSource implements DataSource {
        private IOException mError;
        private IOException mReadError;
        private Runnable mOnOpen;
        private long mOpenMs;
        private int mOpens;

        @Override
        public void addTransferListener(TransferListener transferListener) {
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            mNow[0] += mOpenMs;

            // As Connections' listener tells it on the call's thread
            if (mOnOpen != null) {
                mOnOpen.run();
            }

            if (mError != null) {
                throw mError;
            }

            mOpens++;

            return C.LENGTH_UNSET;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) throws IOException {
            if (mReadError != null) {
                throw mReadError;
            }

            return C.RESULT_END_OF_INPUT;
        }

        @Override
        public Uri getUri() {
            return SPEC.uri;
        }

        @Override
        public void close() {
        }
    }
}
