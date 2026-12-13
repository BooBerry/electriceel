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
     * Opens in the time given (the test's clock), or fails with the error given
     */
    private final class FakeSource implements DataSource {
        private IOException mError;
        private long mOpenMs;
        private int mOpens;

        @Override
        public void addTransferListener(TransferListener transferListener) {
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            mNow[0] += mOpenMs;

            if (mError != null) {
                throw mError;
            }

            mOpens++;

            return C.LENGTH_UNSET;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) {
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
