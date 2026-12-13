package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.chunk.Chunk;
import com.google.android.exoplayer2.source.sabr.SabrNextHost;
import com.google.android.exoplayer2.source.sabr.SabrSessionRenewal;
import com.google.android.exoplayer2.source.sabr.parser.SabrStream;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource.HttpDataSourceException;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackSpeed;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * P7RH14PQ Wr4er9npv5c: after 13m28s of 4K at 43.6 Mbps, one video response brought 1.29 MB in 43 s (240 kbps of a 6.0 Mbps format),
 * never 4 s without a byte, and the stall's fix lowered the video to 360p. A response that crawls on a line that has shown it's faster is
 * ended where it got to, as a read that times out, for the rest to be asked for again.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CrawlCutDataSourceTest {
    private static final String HOST = "rr3---sn-test.googlevideo.com";
    private static final Uri URI = Uri.parse("https://" + HOST + "/videoplayback");
    private static final DataSpec MEDIA = new DataSpec(URI, DataSpec.HTTP_METHOD_POST, new byte[] {0}, 0, 0, C.LENGTH_UNSET, null,
            DataSpec.FLAG_MEDIA_AT_LINE_SPEED);
    /**
     * A live stream's: its server may hold it at its head
     */
    private static final DataSpec LIVE_MEDIA = new DataSpec(URI, DataSpec.HTTP_METHOD_POST, new byte[] {0}, 0, 0, C.LENGTH_UNSET, null, 0);
    /**
     * The 4K VP9's average, P7RH14PQ's videoAverageBitrateKbps
     */
    private static final int AVERAGE_KBPS = 5_976;
    private static final Format VIDEO = Format.createVideoContainerFormat("313", null, MimeTypes.VIDEO_WEBM, MimeTypes.VIDEO_VP9,
            "vp9", null, 18_614_000, 3840, 2160, 30, null, 0, 0);
    private long mNow = 1_000_000;
    private FakeUpstream mUpstream;
    private DataSource mSource;

    @Before
    public void setUp() {
        CrawlCutDataSource.sClock = () -> mNow;
        CrawlCutDataSource.sAverageBitrates = id -> "313".equals(id) ? AVERAGE_KBPS : -1;
        mUpstream = new FakeUpstream();
        mSource = CrawlCutDataSource.create(mUpstream);
        Loader.setCurrentLoad(chunk(VIDEO), Thread.currentThread());
    }

    @After
    public void tearDown() {
        CrawlCutDataSource.sClock = SystemClock::elapsedRealtime;
        CrawlCutDataSource.sAverageBitrates = FormatAttempts::getFormatAverageKbps;
        Loader.setCurrentLoad(null, null);
        PlaybackSpeed.onChanged(1f);
    }

    @Test
    public void aCrawlAfterFastResponsesIsEndedAsAReadThatTimesOut() throws Exception {
        loadFast(3);

        // 240 kbps: 3 KB every 100 ms
        IOException error = read(MEDIA, 3_000, 100, 600);

        assertNotNull("not cut", error);
        assertTrue(error instanceof HttpDataSourceException);
        assertTrue(error.getCause() instanceof CrawlCutException);
        assertTrue(error.getCause().getMessage(), error.getCause().getMessage().endsWith("(" + HOST + ")"));
        // What the SABR adapters end a chunk with, as a read that times out (see SabrFragmentedMp4Adapter#read)
        assertSame(error, SabrStream.getConnectionError(new IllegalStateException(error)));
        // Measured over its first 3 s from its first byte
        assertTrue(String.valueOf(mUpstream.mElapsedMs), mUpstream.mElapsedMs >= CrawlCutDataSource.CRAWL_WINDOW_MS);
        assertTrue(String.valueOf(mUpstream.mElapsedMs), mUpstream.mElapsedMs < CrawlCutDataSource.CRAWL_WINDOW_MS + 500);
        mSource.close();
    }

    /**
     * A line slower than the format: every response came that slowly, the stall's fixes are for it
     */
    @Test
    public void aLineThatWasNeverFasterIsntCut() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertNull(read(MEDIA, 3_000, 100, 40));
            mSource.close();
        }

        assertNull(read(MEDIA, 3_000, 100, 100));
        mSource.close();
    }

    /**
     * Slower than before, but faster than the format plays: the buffer grows all the same
     */
    @Test
    public void aResponseFasterThanTheFormatPlaysIsntCut() throws Exception {
        loadFast(3);

        // 8 Mbps: 100 KB every 100 ms, a fifth of the 40 Mbps before
        assertNull(read(MEDIA, 100_000, 100, 60));
        mSource.close();
    }

    /**
     * At 2x the format plays twice as fast: 8 Mbps of a 6 Mbps format is too slow then
     */
    @Test
    public void theSpeedIsWhatTheFormatPlaysAt() throws Exception {
        PlaybackSpeed.onChanged(2f);
        loadFast(3);

        assertNotNull(read(MEDIA, 100_000, 100, 60));
        mSource.close();
    }

    @Test
    public void aLiveStreamsResponseIsntCut() throws Exception {
        loadFast(3);

        assertNull(read(LIVE_MEDIA, 3_000, 100, 100));
        mSource.close();
    }

    /**
     * Too few responses before it to tell the line's speed
     */
    @Test
    public void aCrawlWithTooFewResponsesBeforeIsntCut() throws Exception {
        loadFast(CrawlCutDataSource.MIN_PROVEN_RESPONSES - 1);

        assertNull(read(MEDIA, 3_000, 100, 100));
        mSource.close();
    }

    /**
     * A format whose average isn't known: what it plays at isn't either
     */
    @Test
    public void aFormatWithNoAverageIsntCut() throws Exception {
        CrawlCutDataSource.sAverageBitrates = id -> -1;
        loadFast(3);

        assertNull(read(MEDIA, 3_000, 100, 100));
        mSource.close();
    }

    /**
     * A line that slowed for good crawls on every host: two cuts in 10 minutes, then the stall's fixes
     */
    @Test
    public void atMostTwoCutsInTenMinutes() throws Exception {
        loadFast(3);

        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertNull(read(MEDIA, 3_000, 100, 100));
        mSource.close();

        mNow += CrawlCutDataSource.CUTS_WINDOW_MS;
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
    }

    /**
     * KQTV8EAX #2: a response crawled at 5.5 Mbps on server 1, the next host's at 1.85 Mbps. Crawling again after a cut, its next host
     * crawling too, a new session is asked for with the cut: before the buffer runs out, not after.
     */
    @Test
    public void aCrawlAgainAfterACutAsksForANewSession() throws Exception {
        FakeRenewal renewal = renew();
        loadFast(3);

        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertEquals("the first cut moves to the next host only", Collections.emptyList(), renewal.mAsks);

        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertEquals(Collections.singletonList(0), renewal.mAsks);
    }

    /**
     * A new session came while a response of the one before crawled: its rest is asked with the new one, and the new one has cuts of its
     * own, its second crawl asking for another session
     */
    @Test
    public void aCrawlOfTheSessionBeforeIsCutForTheNewOne() throws Exception {
        FakeRenewal renewal = renew();
        loadFast(3);
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();

        // Asked with session 0, swapped for 1 since
        renewal.mSessionId = 1;
        assertNotNull("not cut for the new session", read(MEDIA, 3_000, 100, 600));
        mSource.close();

        renewal.mRequestSessionId = 1;
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertEquals(Arrays.asList(0, 1), renewal.mAsks);
    }

    /**
     * Two cuts of the session, and the new one wasn't had (e.g. one asked for lately): it crawls on uncut, a new session asked for once
     */
    @Test
    public void aCrawlPastTheSessionsCutsAsksAgainUncut() throws Exception {
        FakeRenewal renewal = renew();
        renewal.mIsAskTaken = false;
        loadFast(3);
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();

        assertNull(read(MEDIA, 3_000, 100, 100));
        mSource.close();
        assertEquals(Arrays.asList(0, 0), renewal.mAsks);
    }

    /**
     * A body held before its first byte is the read timeout's: the window begins at the first byte
     */
    @Test
    public void theWindowBeginsAtTheFirstByte() throws Exception {
        loadFast(3);
        mUpstream.mFirstByteDelayMs = 2_500;

        assertNotNull(read(MEDIA, 3_000, 100, 600));
        assertTrue(String.valueOf(mUpstream.mElapsedMs), mUpstream.mElapsedMs >= 2_500 + CrawlCutDataSource.CRAWL_WINDOW_MS);
        mSource.close();
    }

    /**
     * The stream's next host is given to the source under it (see SabrInitRetryDataSource)
     */
    @Test
    public void theNextHostIsPassedOn() {
        SabrNextHost nextHost = url -> null;

        ((SabrNextHost.Receiver) mSource).setNextHost(nextHost);

        assertSame(nextHost, mUpstream.mNextHost);
    }

    private FakeRenewal renew() {
        FakeRenewal renewal = new FakeRenewal();
        ((SabrSessionRenewal.Receiver) mSource).setSessionRenewal(renewal);

        return renewal;
    }

    /**
     * Responses of 1 MB at 40 Mbps
     */
    private void loadFast(int count) throws IOException {
        for (int i = 0; i < count; i++) {
            assertNull(read(MEDIA, 100_000, 20, 10));
            mSource.close();
        }
    }

    /**
     * Opens the request and reads it to its end, each read bringing bytesPerRead after msPerRead
     *
     * @return the error a read ended with, null when it was read to its end
     */
    @Nullable
    private IOException read(DataSpec dataSpec, int bytesPerRead, long msPerRead, int reads) throws IOException {
        mUpstream.serve(bytesPerRead, msPerRead, reads);
        mSource.open(dataSpec);
        byte[] buffer = new byte[bytesPerRead];

        try {
            while (mSource.read(buffer, 0, buffer.length) != C.RESULT_END_OF_INPUT) {
                // Read on
            }
        } catch (IOException e) {
            return e;
        }

        return null;
    }

    private Chunk chunk(Format format) {
        return new Chunk(new FakeUpstream(), new DataSpec(URI), C.DATA_TYPE_MEDIA, format, 0, null, 0, 1_000_000) {
            @Override
            public void cancelLoad() {
            }

            @Override
            public void load() {
                fail("not loaded");
            }
        };
    }

    /**
     * The stream's sessions, as the test sets them, and the renewals asked for, by the session the request was made with
     */
    private static final class FakeRenewal implements SabrSessionRenewal {
        private int mSessionId;
        private int mRequestSessionId;
        private boolean mIsAskTaken = true;
        private final List<Integer> mAsks = new ArrayList<>();

        @Override
        public int getSessionId() {
            return mSessionId;
        }

        @Override
        public int getRequestSessionId() {
            return mRequestSessionId;
        }

        @Override
        public boolean renewSession(int requestSessionId) {
            mAsks.add(requestSessionId);

            return mIsAskTaken;
        }
    }

    /**
     * Gives each read its bytes after its time on the test's clock
     */
    private final class FakeUpstream implements DataSource, SabrNextHost.Receiver {
        private int mBytesPerRead;
        private long mMsPerRead;
        private int mReadsLeft;
        private long mFirstByteDelayMs;
        private boolean mIsFirstRead;
        private long mElapsedMs;
        @Nullable
        private SabrNextHost mNextHost;

        void serve(int bytesPerRead, long msPerRead, int reads) {
            mBytesPerRead = bytesPerRead;
            mMsPerRead = msPerRead;
            mReadsLeft = reads;
        }

        @Override
        public void setNextHost(@Nullable SabrNextHost nextHost) {
            mNextHost = nextHost;
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
        }

        @Override
        public long open(DataSpec dataSpec) {
            mIsFirstRead = true;
            mElapsedMs = 0;
            return C.LENGTH_UNSET;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) {
            if (mReadsLeft <= 0) {
                return C.RESULT_END_OF_INPUT;
            }

            long ms = mMsPerRead + (mIsFirstRead ? mFirstByteDelayMs : 0);
            mIsFirstRead = false;
            mNow += ms;
            mElapsedMs += ms;
            mReadsLeft--;

            return Math.min(readLength, mBytesPerRead);
        }

        @Nullable
        @Override
        public Uri getUri() {
            return null;
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return Collections.emptyMap();
        }

        @Override
        public void close() {
        }
    }
}
