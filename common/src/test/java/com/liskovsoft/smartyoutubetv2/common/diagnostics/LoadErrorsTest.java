package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.net.Uri;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource.HttpDataSourceException;
import com.google.android.exoplayer2.upstream.HttpDataSource.InvalidResponseCodeException;
import com.google.android.exoplayer2.upstream.Loader.UnexpectedLoaderException;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.CrawlCutException;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import javax.net.ssl.SSLHandshakeException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LoadErrorsTest {
    private final AtomicLong mNow = new AtomicLong(100_000);

    @Before
    public void setUp() {
        LoadErrors.resetForTesting(mNow::get);
    }

    @After
    public void tearDown() {
        LoadErrors.resetForTesting(null);
    }

    /**
     * Its load and why: the wait before the player tries again is what follows it
     */
    @Test
    public void aLoadErrorIsAStageOfTheBuffering() {
        LoadErrors.onLoadError(1_000, 5_000, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException("timeout"));
        LoadErrors.onLoadError(6_000, 6_000, C.DATA_TYPE_MEDIA_INITIALIZATION, C.TRACK_TYPE_AUDIO,
                new InvalidResponseCodeException(403, null, Collections.emptyMap(), dataSpec()));

        List<VideoStart.Stage> stages = LoadErrors.take(500, 10_000);

        assertEquals(2, stages.size());
        assertEquals(VideoStarts.STAGE_LOAD_ERROR, stages.get(0).name);
        assertEquals("video chunk, timed out", stages.get(0).detail);
        assertEquals(1_000, stages.get(0).startMs);
        assertEquals(5_000, stages.get(0).endMs);
        assertEquals("audio init chunk, response code 403 (rr1---sn-test.googlevideo.com)", stages.get(1).detail);
        assertEquals(0, stages.get(1).getDurationMs());
    }

    /**
     * Ended before the start, it's the source before's: one that began before it is cut to it
     */
    @Test
    public void onlyTheOnesOfTheStartCutToIt() {
        LoadErrors.onLoadError(100, 400, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException());
        LoadErrors.onLoadError(300, 900, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_AUDIO, new SocketTimeoutException());

        List<VideoStart.Stage> stages = LoadErrors.take(500, 10_000);

        assertEquals(1, stages.size());
        assertEquals(500, stages.get(0).startMs);
        assertEquals(900, stages.get(0).endMs);
    }

    @Test
    public void onlyTheLastOnesAreKept() {
        for (int i = 0; i < LoadErrors.MAX_ERRORS + 3; i++) {
            LoadErrors.onLoadError(1_000 + i, 1_000 + i, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException());
        }

        assertEquals(LoadErrors.MAX_ERRORS, LoadErrors.take(0, 10_000).size());
    }

    /**
     * Wrapped as the player gets them: SABR's in an IllegalStateException, the data source's in an HttpDataSourceException
     */
    @Test
    public void aConnectionsFailureIsToldThroughItsWrappers() {
        assertTrue(LoadErrors.isConnectionError(new UnexpectedLoaderException(new IllegalStateException(new HttpDataSourceException(
                new SocketTimeoutException("timeout"), dataSpec(), HttpDataSourceException.TYPE_READ)))));
        assertTrue(LoadErrors.isConnectionError(new IllegalStateException(new UnknownHostException("www.youtube.com"))));
        assertTrue(LoadErrors.isConnectionError(new IllegalStateException(
                new SSLHandshakeException("Trust anchor for certification path not found."))));
        assertTrue(LoadErrors.isConnectionError(new ConnectException("failed to connect")));
    }

    /**
     * The server's answer, or what was in it: not the connection's
     */
    @Test
    public void anAnswerIsntTheConnections() {
        assertFalse(LoadErrors.isConnectionError(new InvalidResponseCodeException(403, null, Collections.emptyMap(), dataSpec())));
        assertFalse(LoadErrors.isConnectionError(new UnexpectedLoaderException(new IllegalStateException("Unknown part"))));
        assertFalse(LoadErrors.isConnectionError(new IOException("Response code: 403")));
        assertFalse(LoadErrors.isConnectionError(null));
    }

    @Test
    public void anErrorIsToldShort() {
        assertEquals("timed out", LoadErrors.describeError(new IOException(new SocketTimeoutException())));
        assertEquals("name not resolved", LoadErrors.describeError(new IOException(new UnknownHostException())));
        assertEquals("refused", LoadErrors.describeError(new ConnectException("ECONNREFUSED")));
        assertEquals("unreachable", LoadErrors.describeError(new ConnectException("ENETUNREACH (Network is unreachable)")));
        assertEquals("TLS failed", LoadErrors.describeError(new SSLHandshakeException("bad")));
        assertEquals("IllegalStateException", LoadErrors.describeError(new UnexpectedLoaderException(new IllegalStateException("x"))));
    }

    /**
     * A DASH segment ended for crawling (see CrawlCutDataSource): it answered, slowly. Not the connection failing, so a stall after it
     * is the slow line's, not an outage's (see ErrorFixerController#isConnectionTooSlow); told by what it crawled at.
     */
    @Test
    public void aCrawlCutIsntTheConnectionFailing() {
        IOException crawlCut = new HttpDataSourceException(new CrawlCutException("crawled at 240 kbps (rr3---sn-test.googlevideo.com)"),
                dataSpec(), HttpDataSourceException.TYPE_READ);

        assertFalse(LoadErrors.isConnectionError(crawlCut));
        assertFalse(LoadErrors.isConnectionError(new UnexpectedLoaderException(new IllegalStateException(crawlCut))));
        assertEquals("crawled at 240 kbps (rr3---sn-test.googlevideo.com)", LoadErrors.describeError(crawlCut));

        LoadErrors.onLoadError(90_000, 95_000, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, crawlCut);
        assertFalse(LoadErrors.hasConnectionErrorWithin(10_000));
    }

    /**
     * YBVDMEDF #3-#4: the video's host didn't resolve, then the reload's fallback host didn't either: two servers, the network's DNS (see
     * ErrorFixerController#applyNoAddressWait). Counted over the reload, by host, this recently.
     */
    @Test
    public void theHostsWhoseNamesDidntResolveAreCounted() {
        LoadErrors.onLoadError(60_000, 60_100, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, noAddress("r2---sn-q4fl6nds.googlevideo.com"));
        LoadErrors.onLoadError(70_000, 70_100, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, noAddress("r2---sn-q4fl6nds.googlevideo.com"));
        assertEquals(1, LoadErrors.countHostsFailedWithin("name not resolved", 60_000));

        LoadErrors.onPrepare();
        LoadErrors.onLoadError(90_000, 90_030, C.DATA_TYPE_MEDIA_INITIALIZATION, C.TRACK_TYPE_VIDEO,
                noAddress("rr1---sn-bvvbaxivnuxq5uu-q4fl.googlevideo.com"));
        assertEquals(2, LoadErrors.countHostsFailedWithin("name not resolved", 60_000));
        assertEquals(1, LoadErrors.countHostsFailedWithin("name not resolved", 20_000));
        assertEquals(0, LoadErrors.countHostsFailedWithin("refused", 60_000));
    }

    private static IOException noAddress(String host) {
        return new HttpDataSourceException(new UnknownHostException("Unable to resolve host \"" + host + "\""),
                new DataSpec(Uri.parse("https://" + host + "/videoplayback")), HttpDataSourceException.TYPE_OPEN);
    }

    /**
     * The connection is what fails a hang only when a load failed on it lately
     */
    @Test
    public void aConnectionErrorIsRecentForAWhile() {
        LoadErrors.onLoadError(90_000, 95_000, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException());
        LoadErrors.onLoadError(98_000, 99_000, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO,
                new InvalidResponseCodeException(403, null, Collections.emptyMap(), dataSpec()));

        assertTrue(LoadErrors.hasConnectionErrorWithin(10_000));
        assertFalse(LoadErrors.hasConnectionErrorWithin(4_000));
    }

    /**
     * The same video prepared again (a reload, e.g. the error fixer's after a stall): the loads that failed before it are its
     * connection's still. Another video's start over.
     */
    @Test
    public void aReloadOfTheVideoGoesOnWithTheErrorsBeforeIt() {
        mNow.set(90_000);
        LoadErrors.onPrepare("video");
        LoadErrors.onLoadError(95_000, 99_000, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException());
        mNow.set(101_000);
        LoadErrors.onPrepare("video");

        assertTrue(LoadErrors.hasConnectionErrorWithin(30_000));

        LoadErrors.onPrepare("other");

        assertFalse(LoadErrors.hasConnectionErrorWithin(30_000));
    }

    /**
     * Prepared with a video not known: another one's, as before
     */
    @Test
    public void aPrepareWithNoVideoStartsOver() {
        mNow.set(90_000);
        LoadErrors.onPrepare("video");
        LoadErrors.onLoadError(95_000, 99_000, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException());
        mNow.set(101_000);
        LoadErrors.onPrepare();

        assertFalse(LoadErrors.hasConnectionErrorWithin(30_000));

        // And the one after it isn't the same video again
        LoadErrors.onLoadError(101_500, 102_000, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException());
        mNow.set(103_000);
        LoadErrors.onPrepare("video");

        assertFalse(LoadErrors.hasConnectionErrorWithin(30_000));
    }

    /**
     * R71TW3F4 #1-#13: a source failure tells the tries of the loads that failed since it last played, each with how long it took and why.
     * Before that, they're another time's.
     */
    @Test
    public void aSourceFailureTellsTheLoadsThatFailedSinceItPlayed() throws Exception {
        mNow.set(90_000);
        LoadErrors.onPrepare("zb6EkKExF_8");
        LoadErrors.onLoadError(91_000, 91_500, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_AUDIO, new SocketTimeoutException());
        mNow.set(92_000);
        LoadErrors.onPlay();
        LoadErrors.onLoadError(120_000, 124_000, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException("timeout"));
        LoadErrors.onLoadError(125_000, 129_010, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException("timeout"));
        mNow.set(130_000);

        org.json.JSONArray errors = LoadErrors.describeSincePlay();

        assertEquals(2, errors.length());
        org.json.JSONObject first = errors.getJSONObject(0);
        assertEquals("video chunk", first.getString("load"));
        assertEquals("timed out", first.getString("error"));
        assertEquals(4_000, first.getLong("ms"));
        assertEquals(6_000, first.getLong("endAgoMs"));
        assertEquals(4_010, errors.getJSONObject(1).getLong("ms"));
    }

    /**
     * Z16EV9TS #2, #3: eight segment openings timed out in TLS at 8.0 s each, and the stalls' records had neither the errors nor their
     * servers. Each try says the host its request went to, a refusal's too, and never its query.
     */
    @Test
    public void aLoadErrorTellsItsHost() throws Exception {
        FormatAttempts.resetForTesting();
        LoadErrors.onPrepare("fuNriNPLr9o");
        DataSpec request = new DataSpec(Uri.parse("https://rr4---sn-test.googlevideo.com/videoplayback?sig=secret&id=fuNriNPLr9o"));
        LoadErrors.onLoadError(101_000, 109_009, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO,
                new HttpDataSourceException(new SocketTimeoutException("timeout"), request, HttpDataSourceException.TYPE_OPEN));
        LoadErrors.onLoadError(110_000, 110_100, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_AUDIO,
                new InvalidResponseCodeException(403, null, Collections.emptyMap(), request));
        // No request of its own to tell a host by
        LoadErrors.onLoadError(111_000, 111_001, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_AUDIO, new IOException("parse"));
        mNow.set(112_000);

        org.json.JSONArray errors = LoadErrors.describeSincePlay();

        assertEquals(3, errors.length());
        assertEquals("timed out", errors.getJSONObject(0).getString("error"));
        assertEquals("rr4---sn-test.googlevideo.com", errors.getJSONObject(0).getString("host"));
        assertEquals("response code 403", errors.getJSONObject(1).getString("error"));
        assertEquals("rr4---sn-test.googlevideo.com", errors.getJSONObject(1).getString("host"));
        assertFalse(errors.getJSONObject(2).has("host"));
        assertFalse(errors.toString(), errors.toString().contains("secret"));
        // Not a server the video's segments were told asked of: no number
        assertFalse(errors.getJSONObject(0).has("server"));
    }

    /**
     * None since: nothing to tell
     */
    @Test
    public void noLoadFailedSinceItPlayedTellsNone() {
        LoadErrors.onLoadError(91_000, 91_500, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_AUDIO, new SocketTimeoutException());
        mNow.set(95_000);
        LoadErrors.onPlay();

        assertEquals(null, LoadErrors.describeSincePlay());
    }

    private static DataSpec dataSpec() {
        return new DataSpec(Uri.parse("https://rr1---sn-test.googlevideo.com/videoplayback"));
    }
}
