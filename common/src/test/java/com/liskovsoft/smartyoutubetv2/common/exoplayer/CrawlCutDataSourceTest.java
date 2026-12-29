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
import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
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
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoBuffer;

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
    private static final Format AUDIO = Format.createAudioContainerFormat("251", null, MimeTypes.AUDIO_WEBM, MimeTypes.AUDIO_OPUS,
            "opus", null, 128_000, 2, 48_000, null, 0, 0, "en");
    /**
     * A video URL that names its fallback host (fvip, and a second network in mn)
     */
    private static final String DASH_URL = "https://rr3---sn-first.googlevideo.com/videoplayback?fvip=5&mn=sn-first%2Csn-second&sig=a";
    private long mNow = 1_000_000;
    private FakeUpstream mUpstream;
    private DataSource mSource;
    private CrawlCutDataSource.SlowConnects mSlowConnects;
    /**
     * What the player has left of the video, -1 for not known
     */
    private long mBufferAheadMs = -1;

    @Before
    public void setUp() {
        CrawlCutDataSource.sClock = () -> mNow;
        CrawlCutDataSource.sAverageBitrates = id -> "313".equals(id) ? AVERAGE_KBPS : -1;
        CrawlCutDataSource.sBufferAhead = now -> mBufferAheadMs;
        mSlowConnects = CrawlCutDataSource.sSlowConnects;
        CrawlCutDataSource.sSlowConnects = new FakeSlowConnects();
        resetLine();
        mUpstream = new FakeUpstream();
        mSource = CrawlCutDataSource.create(mUpstream);
        Loader.setCurrentLoad(chunk(VIDEO), Thread.currentThread());
    }

    @After
    public void tearDown() {
        CrawlCutDataSource.sClock = SystemClock::elapsedRealtime;
        CrawlCutDataSource.sAverageBitrates = FormatAttempts::getFormatAverageKbps;
        CrawlCutDataSource.sBufferAhead = VideoBuffer::getAheadMs;
        CrawlCutDataSource.sSlowConnects = mSlowConnects;
        resetLine();
        GoogleVideoHosts.clearFailedNetworks();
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
     * At 2x the format plays twice as fast: 6 Mbps of a 6 Mbps format is half of what it needs then
     */
    @Test
    public void theSpeedIsWhatTheFormatPlaysAt() throws Exception {
        PlaybackSpeed.onChanged(2f);
        loadFast(3);

        assertNotNull(read(MEDIA, 75_000, 100, 60));
        mSource.close();
    }

    /**
     * yuliskov/SmartTube #6700, Xu4QvXqRGh0: a 4K60 video of 27.7 Mbps that the edge hadn't cached came in blocks of 2 MiB, one every 750 ms
     * (22 Mbps), on a line whose cached responses came at several hundred. Every host and session sends it so.
     */
    @Test
    public void aResponsePacedInBlocksIsntCut() throws Exception {
        CrawlCutDataSource.sAverageBitrates = id -> 27_724;

        for (int i = 0; i < 3; i++) {
            assertNull(read(MEDIA, 4 * 1024 * 1024, 100, 10)); // 336 Mbps
            mSource.close();
        }

        assertNull(read(MEDIA, 2 * 1024 * 1024, 750, 16));
        mSource.close();
        // Its slowest blocks, a second apart (17 Mbps)
        assertNull(read(MEDIA, 2 * 1024 * 1024, 1_000, 16));
        mSource.close();

        // Of the same video on the same line, a crawl is one still: KQTV8EAX #2's 5.5 Mbps
        assertNotNull(read(MEDIA, 69_000, 100, 100));
        mSource.close();
    }

    @Test
    public void aLiveStreamsResponseIsntCut() throws Exception {
        loadFast(3);

        assertNull(read(LIVE_MEDIA, 3_000, 100, 100));
        mSource.close();
    }

    /**
     * YB67TAES #2: after two cuts a video response brought 295 KB in 20.5 s on a line proven at 23.9 Mbps, its bytes more than a second
     * apart and never the read timeout's 4 s, uncut. Over 8 s it's a crawl whatever its gaps.
     */
    @Test
    public void aResponseThatTricklesWithGapsIsCut() throws Exception {
        loadFast(3);

        // 160 kbps: 30 KB every 1.5 s
        IOException error = read(MEDIA, 30_000, 1_500, 20);

        assertNotNull("not cut", error);
        assertTrue(error.getCause() instanceof CrawlCutException);
        // Not by the short window: its bytes come more than MAX_WINDOW_GAP_MS apart
        assertTrue(String.valueOf(mUpstream.mElapsedMs), mUpstream.mElapsedMs >= 1_500 + CrawlCutDataSource.TRICKLE_WINDOW_MS);
        assertTrue(String.valueOf(mUpstream.mElapsedMs), mUpstream.mElapsedMs < 1_500 + CrawlCutDataSource.TRICKLE_WINDOW_MS + 3_000);
        mSource.close();
    }

    /**
     * A response that stood still and came slowly for a while, and has come at the format's speed since: cut then, it would be cut as it
     * recovered
     */
    @Test
    public void aTrickleThatGoesOnAtTheFormatsSpeedIsntCut() throws Exception {
        loadFast(3);

        // 30 KB every 1.5 s for 6 s, then 8 Mbps (100 KB every 100 ms) of the 6 Mbps format: 3.6 Mbps over the 8 s
        assertNull(read(mSource, MEDIA, new long[] {30_000, 1_500, 4}, new long[] {100_000, 100, 60}));
        mSource.close();
    }

    /**
     * F5D7BVNY: 41 of 55 stalls in a video's first minute, its loads at 0.1-1.5 Mbps on a line that carried 8-39 Mbps on another
     * server the same minute. A new video's source has no responses of its own: it goes by the last ones of the process.
     */
    @Test
    public void aVideosFirstResponseIsCutByTheLinesSpeed() throws Exception {
        loadFast(3);
        assertEquals(40_000, CrawlCutDataSource.getLineKbps(mNow));
        DataSource next = CrawlCutDataSource.create(mUpstream);

        IOException error = read(next, MEDIA, new long[] {3_000, 100, 600});

        assertNotNull("not cut", error);
        assertTrue(error.getCause() instanceof CrawlCutException);
        next.close();
    }

    /**
     * WE0VWJ64: a VPN's line at 0.8 Mbps on every request, under what its format plays at. No host does better: a new video's first
     * response isn't cut for being slower still.
     */
    @Test
    public void aLineSlowerThanTheFormatIsntGoneBy() throws Exception {
        // 800 kbps: 10 KB every 100 ms, 300 KB each
        for (int i = 0; i < 3; i++) {
            assertNull(read(MEDIA, 10_000, 100, 30));
            mSource.close();
        }

        assertEquals(800, CrawlCutDataSource.getLineKbps(mNow));
        DataSource next = CrawlCutDataSource.create(mUpstream);

        // 160 kbps, a fifth of the line's
        assertNull(read(next, MEDIA, new long[] {2_000, 100, 100}));
        next.close();
    }

    /**
     * The line's speed is of its last minutes. With none of them, what it proved in its last hours (see
     * FormatAttempts#getProvenLineKbps); without that too, the format's need alone, over a longer window.
     */
    @Test
    public void theLinesSpeedIsRecentElseOfTheLastHours() throws Exception {
        loadFast(3);
        mNow += CrawlCutDataSource.LINE_RECENT_MS + 1;
        assertEquals(-1, CrawlCutDataSource.getLineKbps(mNow));
        DataSource next = CrawlCutDataSource.create(mUpstream);

        assertCrawlCut(read(next, MEDIA, new long[] {3_000, 100, 100}), CrawlCutDataSource.CRAWL_WINDOW_MS);
        next.close();

        FormatAttempts.resetForTesting();
        next = CrawlCutDataSource.create(mUpstream);

        assertCrawlCut(read(next, MEDIA, new long[] {3_000, 100, 100}), CrawlCutDataSource.UNPROVEN_WINDOW_MS);
        next.close();
    }

    /**
     * A line that slowed for good: its slow responses, told once the cuts are spent, take the line's speed down with them
     */
    @Test
    public void slowResponsesToldTakeTheLinesSpeedDown() throws Exception {
        loadFast(3);
        DataSource next = CrawlCutDataSource.create(mUpstream);
        assertNotNull(read(next, MEDIA, new long[] {3_000, 100, 600}));
        next.close();
        assertNotNull(read(next, MEDIA, new long[] {3_000, 100, 600}));
        next.close();
        assertEquals("a cut response isn't told", 40_000, CrawlCutDataSource.getLineKbps(mNow));

        // Uncut, 300 KB in 10 s
        assertNull(read(next, MEDIA, new long[] {3_000, 100, 100}));
        next.close();

        // 3.3 MB in 10.6 s
        assertEquals(3_300_000L * 8 / 10_600, CrawlCutDataSource.getLineKbps(mNow));
    }

    /**
     * YB67TAES #2, F5D7BVNY #51-#53: two cuts, then a third response uncut for 20-39 s into a stall. Once more when the video's buffer
     * is about to run out, and no more after it.
     */
    @Test
    public void oneMoreCutWhenTheBufferIsAboutToRunOut() throws Exception {
        loadFast(3);
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();

        mBufferAheadMs = 20_000;
        assertNull("cut with 20 s buffered", read(MEDIA, 3_000, 100, 100));
        mSource.close();

        mBufferAheadMs = CrawlCutDataSource.LOW_BUFFER_MS;
        assertNotNull("not cut as the buffer runs out", read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertNull("cut a fourth time", read(MEDIA, 3_000, 100, 100));
        mSource.close();
    }

    /**
     * The buffer told is the video's: an audio response past its session's cuts goes on
     */
    @Test
    public void noCutMoreOfAnAudioResponse() throws Exception {
        CrawlCutDataSource.sAverageBitrates = id -> AVERAGE_KBPS;
        Loader.setCurrentLoad(chunk(AUDIO), Thread.currentThread());
        loadFast(3);
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();
        assertNotNull(read(MEDIA, 3_000, 100, 600));
        mSource.close();

        mBufferAheadMs = 0;
        assertNull(read(MEDIA, 3_000, 100, 100));
        mSource.close();
    }

    /**
     * F5D7BVNY: the servers that crawled took 211-646 ms to connect to against 25-130 ms. A SABR stream whose request went on a
     * connection that slow to make moves to its next host, once, and its network isn't skipped for a first slow connect.
     */
    @Test
    public void aSlowConnectMovesASabrStreamToItsNextHost() throws Exception {
        FakeSlowConnects slow = (FakeSlowConnects) CrawlCutDataSource.sSlowConnects;
        List<String> moved = new ArrayList<>();
        ((SabrNextHost.Receiver) mSource).setNextHost(url -> {
            moved.add(url);
            GoogleVideoHosts.markNetworkFailed(url);
            return "https://rr3---sn-second.googlevideo.com/videoplayback";
        });
        DataSpec request = new DataSpec(Uri.parse(DASH_URL), DataSpec.HTTP_METHOD_POST, new byte[] {0}, 0, 0, C.LENGTH_UNSET, null,
                DataSpec.FLAG_MEDIA_AT_LINE_SPEED);
        slow.mSlowMs = 480;
        slow.mHost = "rr3---sn-first.googlevideo.com";

        assertNull(read(mSource, request, new long[] {100_000, 20, 10}));
        mSource.close();

        assertEquals(Collections.singletonList(DASH_URL), moved);
        assertTrue("a first slow connect's network stays skipped", !GoogleVideoHosts.isNetworkFailed(DASH_URL));

        assertNull(read(mSource, request, new long[] {100_000, 20, 10}));
        mSource.close();
        assertEquals("moved again with no slow connect", 1, moved.size());
    }

    /**
     * Slow to connect to again: its network stays skipped, for the next videos too
     */
    @Test
    public void aRepeatedSlowConnectKeepsTheNetworkSkipped() throws Exception {
        FakeSlowConnects slow = (FakeSlowConnects) CrawlCutDataSource.sSlowConnects;
        ((SabrNextHost.Receiver) mSource).setNextHost(url -> {
            GoogleVideoHosts.markNetworkFailed(url);
            return "https://rr3---sn-second.googlevideo.com/videoplayback";
        });
        DataSpec request = new DataSpec(Uri.parse(DASH_URL), DataSpec.HTTP_METHOD_POST, new byte[] {0}, 0, 0, C.LENGTH_UNSET, null,
                DataSpec.FLAG_MEDIA_AT_LINE_SPEED);
        slow.mSlowMs = 480;
        slow.mHost = "rr3---sn-first.googlevideo.com";
        slow.mIsRepeated = true;

        assertNull(read(mSource, request, new long[] {100_000, 20, 10}));
        mSource.close();

        assertTrue(GoogleVideoHosts.isNetworkFailed(DASH_URL));
    }

    /**
     * A DASH stream has no next host to be moved to here: its network is left as one that failed, on its second slow connect, and the
     * fallback above this source asks the next request on the next host
     */
    @Test
    public void aRepeatedSlowConnectLeavesADashStreamsNetwork() throws Exception {
        FakeSlowConnects slow = (FakeSlowConnects) CrawlCutDataSource.sSlowConnects;
        DataSpec request = new DataSpec(Uri.parse(DASH_URL), DataSpec.FLAG_MEDIA_AT_LINE_SPEED);
        slow.mSlowMs = 480;
        slow.mHost = "rr3---sn-first.googlevideo.com";

        assertNull(read(mSource, request, new long[] {100_000, 20, 10}));
        mSource.close();
        assertTrue("left for a first slow connect", !GoogleVideoHosts.isNetworkFailed(DASH_URL));

        slow.mSlowMs = 480;
        slow.mIsRepeated = true;
        assertNull(read(mSource, request, new long[] {100_000, 20, 10}));
        mSource.close();
        assertTrue(GoogleVideoHosts.isNetworkFailed(DASH_URL));
    }

    /**
     * Too few responses before it to tell the line's speed: cut on the format's need alone, over a longer window, and once, as the
     * line may be as slow as that
     */
    @Test
    public void aCrawlWithTooFewResponsesBeforeIsCutOnce() throws Exception {
        loadFast(CrawlCutDataSource.MIN_PROVEN_RESPONSES - 1);

        assertNull(read(MEDIA, 3_000, 100, 45)); // over before the window is
        mSource.close();

        resetLine();
        mSource = CrawlCutDataSource.create(mUpstream);
        assertCrawlCut(read(MEDIA, 3_000, 100, 100), CrawlCutDataSource.UNPROVEN_WINDOW_MS);
        mSource.close();

        mSource = CrawlCutDataSource.create(mUpstream);
        assertNull(read(MEDIA, 3_000, 100, 100));
        mSource.close();
    }

    /**
     * A format whose average isn't known, nor its stream's bitrate: what it plays at isn't either
     */
    @Test
    public void aFormatWithNoAverageIsntCut() throws Exception {
        CrawlCutDataSource.sAverageBitrates = id -> -1;
        Loader.setCurrentLoad(chunk(Format.createVideoContainerFormat("313", null, MimeTypes.VIDEO_WEBM, MimeTypes.VIDEO_VP9, "vp9",
                null, Format.NO_VALUE, 3840, 2160, 30, null, 0, 0)), Thread.currentThread());
        loadFast(3);

        assertNull(read(MEDIA, 3_000, 100, 100));
        mSource.close();
    }

    /**
     * A live stream's formats have no size, so no average: its stream's bitrate is what it plays at, about. XZ10DNFN #1: a live
     * response behind the head at 563 kbps of a 2056 kbps format for 16.8 s.
     */
    @Test
    public void aFormatWithNoAverageGoesByItsStreamsBitrate() throws Exception {
        CrawlCutDataSource.sAverageBitrates = id -> -1;
        Loader.setCurrentLoad(chunk(Format.createVideoContainerFormat("299", null, MimeTypes.VIDEO_MP4, MimeTypes.VIDEO_H264, "avc1",
                null, 2_056_000, 1920, 1080, 60, null, 0, 0)), Thread.currentThread());
        loadFast(3);

        // 560 kbps: 7 KB every 100 ms
        assertNotNull(read(MEDIA, 7_000, 100, 600));
        mSource.close();

        // 2.4 Mbps: 30 KB every 100 ms, over the stream's bitrate
        assertNull(read(MEDIA, 30_000, 100, 100));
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

    private static void resetLine() {
        CrawlCutDataSource.resetLine();
        FormatAttempts.resetForTesting(); // what the line proved in its last hours
    }

    /**
     * @param windowMs it was looked at for so long from its first byte
     */
    private void assertCrawlCut(IOException error, long windowMs) {
        assertNotNull("not cut", error);
        assertTrue(error.getCause() instanceof CrawlCutException);
        assertTrue(String.valueOf(mUpstream.mElapsedMs), mUpstream.mElapsedMs >= windowMs);
        assertTrue(String.valueOf(mUpstream.mElapsedMs), mUpstream.mElapsedMs < windowMs + 500);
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
        return read(mSource, dataSpec, new long[] {bytesPerRead, msPerRead, reads});
    }

    /**
     * Opens the request with the source and reads it to its end, in stretches of {bytes per read, ms per read, reads} one after the
     * other
     *
     * @return the error a read ended with, null when it was read to its end
     */
    @Nullable
    private IOException read(DataSource source, DataSpec dataSpec, long[]... stretches) throws IOException {
        int bufferSize = 0;

        for (long[] stretch : stretches) {
            bufferSize = Math.max(bufferSize, (int) stretch[0]);
        }

        mUpstream.serve(stretches);
        source.open(dataSpec);
        byte[] buffer = new byte[bufferSize];

        try {
            while (source.read(buffer, 0, buffer.length) != C.RESULT_END_OF_INPUT) {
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
     * A new connection to a host that was slow to connect, as the test sets it: taken once
     */
    private static final class FakeSlowConnects implements CrawlCutDataSource.SlowConnects {
        private long mSlowMs = -1;
        @Nullable
        private String mHost;
        private boolean mIsRepeated;

        @Override
        public long takeSlowConnectMs(@Nullable String host) {
            if (mSlowMs < 0 || host == null || !host.equals(mHost)) {
                return -1;
            }

            long slowMs = mSlowMs;
            mSlowMs = -1;

            return slowMs;
        }

        @Override
        public boolean isRepeated(@Nullable String host) {
            return mIsRepeated;
        }
    }

    /**
     * Gives each read its bytes after its time on the test's clock
     */
    private final class FakeUpstream implements DataSource, SabrNextHost.Receiver {
        private int mBytesPerRead;
        private long mMsPerRead;
        private int mReadsLeft;
        /**
         * The stretches after the one being read, as {bytes per read, ms per read, reads}
         */
        private final List<long[]> mNextStretches = new ArrayList<>();
        private long mFirstByteDelayMs;
        private boolean mIsFirstRead;
        private long mElapsedMs;
        @Nullable
        private SabrNextHost mNextHost;

        void serve(long[]... stretches) {
            mNextStretches.clear();
            mNextStretches.addAll(Arrays.asList(stretches));
            mReadsLeft = 0;
            nextStretch();
        }

        private void nextStretch() {
            if (mReadsLeft > 0 || mNextStretches.isEmpty()) {
                return;
            }

            long[] stretch = mNextStretches.remove(0);
            mBytesPerRead = (int) stretch[0];
            mMsPerRead = stretch[1];
            mReadsLeft = (int) stretch[2];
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
            nextStretch();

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
