package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.chunk.Chunk;
import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.google.android.exoplayer2.source.sabr.SabrNextHost;
import com.google.android.exoplayer2.source.sabr.SabrSessionRenewal;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource.HttpDataSourceException;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Connections;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackSpeed;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoBuffer;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A media response of a video that crawls is ended where it got to, as one whose read times out is, and the player plays on from its
 * buffer meanwhile. SABR's chunk ends with what came, the stream moves to its next host (see DefaultSabrChunkSource#onChunkLoadCompleted),
 * the next request asks for the rest of the segment, and the start of it the server sends again isn't queued twice (see
 * SabrSampleDeduplicator). DASH's load fails, and is tried again at once from the byte it got to (see ContainerMediaChunk#load), on the
 * fallback host (see GoogleVideoFallbackDataSource, which this source is under): nothing comes twice. P7RH14PQ Wr4er9npv5c:
 * after 13m28s of 4K at 43.6 Mbps, one video response brought 1.29 MB in 43 s (240 kbps of a 6.0 Mbps format), its bytes never 4 s apart
 * (the read timeout), the picture stopped 23 s into it, and the stall's fix lowered the video to 360p. The reload's connection loaded at
 * 17 Mbps, and the user's 4K played the last 7 minutes with no stall.<br/>
 * Crawls: over its last CRAWL_WINDOW_MS, from its first byte on, its bytes kept coming (see MAX_WINDOW_GAP_MS) well slower than its
 * format plays (CRAWL_NEEDED_PERCENT of the format's average bitrate times the speed), slower than MAX_CRAWL_KBPS, and CRAWL_RATIO times
 * slower than this source's responses came before (at least MIN_PROVEN_RESPONSES of them). A line slower than the format isn't cut: its
 * responses all come that slowly, and the stall's fixes are for it. A body held before its first byte is left to the read timeout.<br/>
 * Trickles: over its last TRICKLE_WINDOW_MS it brought as little, whatever the gaps between its bytes, unless it goes on at the format's
 * speed now (see #isTrickling). YB67TAES #2: after two cuts, a video response brought 295 KB in 20.5 s (115 kbps on a line proven at
 * 23.9 Mbps), its bytes more than MAX_WINDOW_GAP_MS apart and never the read timeout's 4 s, uncut, and the buffer ran out.<br/>
 * The line's speed: a source with too few responses of its own goes by the process's last ones, whatever source they came by (see
 * #getLineKbps), when they came as fast as the format plays or faster. Each video's sources begin with none of their own, so a crawl at
 * a video's start was never cut: F5D7BVNY, 41 of 55 stalls in a video's first minute at 0.1-1.5 Mbps (#43-#47, #54-#57, #2), on a line
 * that carried 8-39 Mbps on another server the same minute. With nothing recent, what the line proved in the last hours (see
 * FormatAttempts#getProvenLineKbps); with nothing at all, one crawl is cut on the format's need alone (see UNPROVEN_WINDOW_MS):
 * 208073N7 #1, the first play in 24 min, one video chunk at 0.7 of 3.1 Mbps for 11.6 s, uncut. A line slow on every request has no such
 * speed to go by (WE0VWJ64: a VPN's 0.8 Mbps under its 1080p's 1.3 Mbps), and one that slowed for good loses it to its own slow
 * responses, which are told once the cuts are spent.<br/>
 * Only the requests flagged FLAG_MEDIA_AT_LINE_SPEED: a video's, and a live stream's whose segment asked for is 3 or more segments
 * before its head (see DefaultSabrChunkSource#newMediaChunk). And, once its segment has begun to come (see SEGMENT_BEGUN_BYTES), one
 * nearer its head flagged FLAG_WHOLE_SEGMENT, which its server may hold till then: only when its bytes keep coming at a crawl on a line
 * that proved faster, not when it trickles, as the next segment of the same response may be waited for. A live stream has no
 * session renewal (its cuts move it to its next host only), and one that plays at its head has no responses of its own to go by till
 * it falls behind: the line's speed is what it's measured against then.<br/>
 * Crawling again after a cut, its next host crawling too, a SABR stream asks for a new session as well (see SabrSessionRenewal), swapped
 * in while the player plays what it buffered: before the buffer runs out, not after. KQTV8EAX #2: 4K60 at 48 Mbps for 3m32s, then a
 * response crawled at 5.5 Mbps on server 1, the next host's at 1.85 Mbps, and the next one at 280 kbps for 29 s, uncut; the buffer ran
 * out, and the reload 26 s into the stall, on other servers, played at once. A response that crawls with a session older than the one
 * in use is ended for its rest to be asked with the new one.<br/>
 * At most MAX_CUTS of a session in CUTS_WINDOW_MS: a line that slowed for good crawls on every host and with every session, and the
 * stall's fixes take over (see ErrorFixerController#onBuffering). One more of a video response when what the player has buffered of the
 * video is about to run out (see LOW_BUFFER_MS): the session's third crawl went on uncut for 20.5 s (YB67TAES #2) and 24.7-38.6 s
 * (F5D7BVNY #51-#53, #63, #64) into a stall.<br/>
 * A new session asked for is told when it's first seen in use (see FormatAttempts#onSessionRenewed): YB67TAES #2's record said "asked"
 * and not whether one ever came.
 */
final class CrawlCutDataSource implements DataSource, SabrNextHost.Receiver, SabrSessionRenewal.Receiver {
    private static final String TAG = CrawlCutDataSource.class.getSimpleName();
    /**
     * How long a response is measured over: a fast one brings several MB in it
     */
    @VisibleForTesting
    static final long CRAWL_WINDOW_MS = 3_000;
    /**
     * Slower than the responses before by this much or more (see FormatAttempts#isFarTooSlow's)
     */
    @VisibleForTesting
    static final int CRAWL_RATIO = 4;
    /**
     * One that comes this fast or faster doesn't crawl, whatever its format needs: the crawls cut so far came at 0.1 to 5.5 Mbps. What an
     * edge hasn't cached (a rarely watched video) comes in blocks of 2 MiB, one every 0.5 to 1 s, 10 to 28 Mbps on a line of several
     * hundred: under a 4K60's bitrate and many times slower than the responses before, on every host and with every session. Cut, each
     * lost about 4 s of loading for the next to come the same way (yuliskov/SmartTube #6700; several at a time add up, see
     * SabrVodPrefetcher).
     */
    @VisibleForTesting
    static final long MAX_CRAWL_KBPS = 8_000;
    /**
     * Slower than this percent of what the format needs: nearer to it, the buffer lasts while the response goes on, and the cut's new
     * request costs more than it brings. 14HBHJ4Y #1: cut at 6015 kbps of a 6151 kbps average, the new request unopened 3.0 s later and
     * the buffer gone; #2: at 2898 of 3858 kbps, reloaded for 9.8 s. The ones a cut helped came at 4-40% (P7RH14PQ, KQTV8EAX, YB67TAES).
     */
    private static final int CRAWL_NEEDED_PERCENT = 60;
    /**
     * A source's responses before it, to tell how fast the line is
     */
    @VisibleForTesting
    static final int MIN_PROVEN_RESPONSES = 3;
    /**
     * Of a response told as one before it: a smaller one (e.g. an answer with no media) says little of the line
     */
    @VisibleForTesting
    static final long MIN_PROVEN_BYTES = 64 * 1024;
    /**
     * A response's progress is noted this often
     */
    private static final long SAMPLE_MS = 100;
    /**
     * In the window, no two notes of its progress further apart than this: its bytes kept coming, slowly. A response that stood still for
     * a while under the read timeout and then went on isn't a crawl: cut as it went on, it would be cut as it recovered.
     */
    @VisibleForTesting
    static final long MAX_WINDOW_GAP_MS = 1_000;
    /**
     * How long a response that trickles is measured over, whatever the gaps between its bytes (see #isTrickling): under the read timeout
     * of a slow path (see AdaptiveReadTimeout#STRETCHED_MS), which never ends one whose bytes come a second or three apart
     */
    @VisibleForTesting
    static final long TRICKLE_WINDOW_MS = 8_000;
    /**
     * A response slow over TRICKLE_WINDOW_MS that has come at the format's speed for this long, since its last gap, goes on: not cut as
     * it recovers
     */
    @VisibleForTesting
    static final long RECOVERED_MS = 1_000;
    /**
     * Of a live response its server may hold (see DataSpec#FLAG_WHOLE_SEGMENT), its segment has begun to come after this much: what the
     * server says before it is smaller, and comes before the hold
     */
    @VisibleForTesting
    static final long SEGMENT_BEGUN_BYTES = 16 * 1024;
    @VisibleForTesting
    static final int MAX_CUTS = 2;
    @VisibleForTesting
    static final long CUTS_WINDOW_MS = 10 * 60_000;
    /**
     * Past its session's MAX_CUTS, a video response that crawls is ended once more when the player has this much of the video left
     * ahead of the position, or less: the time a new request has to bring the next of it
     */
    @VisibleForTesting
    static final long LOW_BUFFER_MS = 5_000;
    /**
     * The line's speed is of the process's last responses told, this many at most (see #getLineKbps): the newest say what it does now
     */
    @VisibleForTesting
    static final int LINE_RESPONSES = 8;
    /**
     * And of the ones that ended this long ago at most: an older one says nothing of the line now (e.g. a VPN that slowed since)
     */
    @VisibleForTesting
    static final long LINE_RECENT_MS = 10 * 60_000;
    /**
     * With nothing that tells the line's speed, a video response that crawled (see CRAWL_NEEDED_PERCENT) this long is cut, once in
     * CUTS_WINDOW_MS of the process: the line may be as slow as that, and then the next host's response says so (it's told, see #close)
     */
    @VisibleForTesting
    static final long UNPROVEN_WINDOW_MS = 5_000;
    /**
     * What a cut did of the stream's session (see FormatAttempts#onCrawlCut): asked for a new one, its next host having crawled too,
     * ended a response of the session before the one swapped in, or wasn't given one it asked for (one asked for lately or under way,
     * see SabrManifest#requestSessionRenewal)
     */
    static final String SESSION_RENEWAL_ASKED = "asked";
    static final String SESSION_RENEWAL_MOVED = "moved";
    static final String SESSION_RENEWAL_NOT_ASKED = "not_asked";

    interface Clock {
        long now();
    }

    interface AverageBitrates {
        /**
         * Of the format with this id (its itag), -1 when not known
         */
        int getAverageKbps(@Nullable String id);
    }

    interface BufferAhead {
        /**
         * How far past the position the player has the video loaded (see VideoBuffer#getAheadMs), -1 when not known
         *
         * @param now the clock's (see sClock)
         */
        long getVideoAheadMs(long now);
    }

    interface SlowConnects {
        /**
         * Of a new connection to the host that took several times the device's usual to connect, once: how long, -1 for none (see
         * Connections#takeSlowConnectMs)
         */
        long takeSlowConnectMs(@Nullable String host);

        /**
         * The host's network was slow to connect to before that one too, lately (see Connections#isSlowConnectRepeated)
         */
        boolean isRepeated(@Nullable String host);
    }

    @VisibleForTesting
    static Clock sClock = SystemClock::elapsedRealtime;
    @VisibleForTesting
    static AverageBitrates sAverageBitrates = FormatAttempts::getFormatAverageKbps;
    @VisibleForTesting
    static BufferAhead sBufferAhead = VideoBuffer::getAheadMs;
    @VisibleForTesting
    static SlowConnects sSlowConnects = new SlowConnects() {
        @Override
        public long takeSlowConnectMs(@Nullable String host) {
            return Connections.takeSlowConnectMs(host);
        }

        @Override
        public boolean isRepeated(@Nullable String host) {
            return Connections.isSlowConnectRepeated(host);
        }
    };
    /**
     * Of the process's last responses told, whatever source they came by (see #close), oldest first, as {when they ended, their bytes,
     * the time from their headers to their last byte}: the line's speed for a source with too few of its own (see #getLineKbps). Under
     * the class's lock: each track's loads have a thread of their own.
     */
    private static final ArrayDeque<long[]> sLineResponses = new ArrayDeque<>();
    /**
     * When the last cut with nothing proven was (see UNPROVEN_WINDOW_MS), -1 for none
     */
    private static volatile long sUnprovenCutAt = -1;
    private final DataSource mUpstream;
    /**
     * Of this source's responses, the ones told (see #close): their bytes, and the time from their headers to their last byte
     */
    private long mProvenBytes;
    private long mProvenMs;
    private int mProvenResponses;
    /**
     * Its responses cut, oldest first, as {when, the session they were asked with (-1 when not known)}
     */
    private final ArrayDeque<long[]> mCutTimes = new ArrayDeque<>();
    /**
     * Of the SABR stream whose requests it makes (see DefaultSabrChunkSource), null for none (DASH's, a live stream's): set before its
     * loads, read on their thread
     */
    @Nullable
    private volatile SabrSessionRenewal mSessionRenewal;
    /**
     * Of the SABR stream whose requests it makes, null for none (DASH's): moves it off a host slow to connect to (see #leaveSlowHost).
     * Set before its loads, read on their thread.
     */
    @Nullable
    private volatile SabrNextHost mNextHost;
    /**
     * Of the response open: null for none
     */
    @Nullable
    private DataSpec mDataSpec;
    private boolean mIsWatched;
    /**
     * Its server may have held it before its segment came (see DataSpec#FLAG_WHOLE_SEGMENT): how long it took says nothing of the line
     */
    private boolean mIsHeld;
    private boolean mIsCut;
    private long mOpenedAt;
    private long mLastByteAt;
    private long mBytes;
    private int mAverageKbps;
    /**
     * The session it was asked with (see SabrSessionRenewal#getRequestSessionId), -1 when not known; whether it asked for a new one
     */
    private int mSessionId = -1;
    private boolean mIsRenewalAsked;
    /**
     * The new session this source asked for and hasn't seen in use yet (see #checkRenewal): when it asked, -1 for none, and the session
     * it asked with
     */
    private long mRenewalAskedAt = -1;
    private int mRenewalAskedSessionId = -1;
    @Nullable
    private String mLoad;
    /**
     * How fast the responses before it came: this source's own, or the line's for one with too few (see #setProven). -1 for neither.
     */
    private long mProvenKbps = -1;
    private boolean mIsLineProven;
    /**
     * When its first byte came, -1 for none yet
     */
    private long mFirstByteAt = -1;
    /**
     * Of the crawl found (see #isCrawling): how fast it came over the window it was found in, and whether that's the trickle's
     */
    private long mCrawlKbps = -1;
    private boolean mIsTrickle;
    /**
     * Its progress as {when, bytes so far}, the first at its first byte, oldest first: the first is the last at or before the start of
     * the longest window (see TRICKLE_WINDOW_MS) once it's that old
     */
    private final List<long[]> mSamples = new ArrayList<>();

    private CrawlCutDataSource(DataSource upstream) {
        mUpstream = upstream;
    }

    static DataSource.Factory wrap(DataSource.Factory factory) {
        return () -> new CrawlCutDataSource(factory.createDataSource());
    }

    @VisibleForTesting
    static DataSource create(DataSource upstream) {
        return new CrawlCutDataSource(upstream);
    }

    @Override
    public void addTransferListener(TransferListener transferListener) {
        mUpstream.addTransferListener(transferListener);
    }

    @Override
    public void setNextHost(@Nullable SabrNextHost nextHost) {
        mNextHost = nextHost;

        if (mUpstream instanceof SabrNextHost.Receiver) {
            ((SabrNextHost.Receiver) mUpstream).setNextHost(nextHost);
        }
    }

    @Override
    public void setSessionRenewal(@Nullable SabrSessionRenewal renewal) {
        mSessionRenewal = renewal;
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        mDataSpec = null;
        mIsWatched = false;
        long length = mUpstream.open(dataSpec);
        SabrSessionRenewal renewal = mSessionRenewal;
        mDataSpec = dataSpec;
        mIsHeld = dataSpec.isFlagSet(DataSpec.FLAG_WHOLE_SEGMENT);
        mIsWatched = mIsHeld || dataSpec.isFlagSet(DataSpec.FLAG_MEDIA_AT_LINE_SPEED);
        mIsCut = false;
        mSessionId = renewal != null ? renewal.getRequestSessionId() : -1;
        mIsRenewalAsked = false;
        mOpenedAt = sClock.now();
        mLastByteAt = -1;
        mFirstByteAt = -1;
        mBytes = 0;
        mCrawlKbps = -1;
        mIsTrickle = false;
        mSamples.clear();

        // The format it's of, as the load's chunk says: what it plays at
        Loader.Loadable loadable = Loader.getCurrentLoadable();
        Format format = loadable instanceof Chunk ? ((Chunk) loadable).trackFormat : null;
        mAverageKbps = format != null ? sAverageBitrates.getAverageKbps(format.id) : -1;

        // One with no average known (a live stream's: its formats have no size) plays at its stream's bitrate, about. XZ10DNFN #1: a
        // live response at 563 kbps of a 2056 kbps format for 16.8 s.
        if (mAverageKbps <= 0 && format != null && format.bitrate > 0) {
            mAverageKbps = format.bitrate / 1_000;
        }

        mLoad = describeLoad(format);

        if (mIsWatched) {
            setProven(mOpenedAt);
        }

        checkRenewal(mOpenedAt);
        leaveSlowHost(dataSpec);

        return length;
    }

    /**
     * The connection its request was sent on was a new one that took several times the device's usual to connect (see
     * Connections#takeSlowConnectMs): the stream's next requests go to its next host, this one's answer read where it is. F5D7BVNY: the
     * servers that crawled took 211-646 ms to connect to against 25-130 ms, and 13 of the 14 starts with such a connect took 2 s or
     * more (median 5.2 s). A SABR stream moves as for a request with no answer (see SabrNextHost); one a redirect sent elsewhere has
     * no next host to move to.<br/>
     * The network left stays skipped by the next videos (see GoogleVideoHosts#markNetworkFailed) only when it was slow to connect to
     * before as well, lately: a first slow connect may be a lost packet's, and its mark is taken back, this stream alone moved. A
     * DASH stream moves by that mark alone (the fallback above this source asks its next request on the next host for it, see
     * GoogleVideoFallback#resolve, when the URL names one): on its network's second slow connect.
     */
    private void leaveSlowHost(DataSpec dataSpec) {
        String host = dataSpec.uri.getHost();
        long slowMs = sSlowConnects.takeSlowConnectMs(host);

        if (slowMs < 0) {
            return;
        }

        String url = dataSpec.uri.toString();
        SabrNextHost nextHost = mNextHost;
        boolean isRepeated = sSlowConnects.isRepeated(host);
        // Left already for a request that had no answer (see SabrInitRetryDataSource): its mark isn't this one's to take back
        boolean wasFailed = GoogleVideoHosts.isNetworkFailed(url);
        boolean isMoved = false;

        try {
            if (nextHost != null) {
                isMoved = nextHost.leaveSlowHost(url) != null;

                // Moved or not: a stream on its last host has none to go to, and is marked all the same (see SabrCdnSelector#maybeAdvance)
                if (!isRepeated && !wasFailed) {
                    GoogleVideoHosts.clearNetworkFailed(url);
                }
            } else if (isRepeated && GoogleVideoHosts.toFallbackUrl(url) != null) {
                GoogleVideoHosts.markNetworkFailed(url);
                isMoved = true;
            }
        } catch (RuntimeException e) {
            // Its next requests go where they went, as before
            Log.e(TAG, "No next host: %s", e.getMessage());
        }

        Log.d(TAG, "The connection to %s took %s ms: %s", host, slowMs,
                isMoved ? "the stream's next requests go to its next host" : "its stream stays");
        boolean isMovedNow = isMoved;
        Utils.post(() -> Connections.onSlowConnectMove(host, slowMs, isMovedNow));
    }

    @Override
    public int read(byte[] buffer, int offset, int readLength) throws IOException {
        int read = mUpstream.read(buffer, offset, readLength);

        if (!mIsWatched || read <= 0) {
            return read;
        }

        long now = sClock.now();
        onBytes(read, now);

        if (isCrawling(now)) {
            onCrawl(now);
        }

        return read;
    }

    @Nullable
    @Override
    public Uri getUri() {
        return mUpstream.getUri();
    }

    @Override
    public Map<String, List<String>> getResponseHeaders() {
        return mUpstream.getResponseHeaders();
    }

    @Override
    public void close() throws IOException {
        // Told as one before the next: how fast the line went (a cut one is how it crawled). The next source's too (see #getLineKbps).
        if (mDataSpec != null && mIsWatched && !mIsHeld && !mIsCut && mBytes >= MIN_PROVEN_BYTES && mLastByteAt > mOpenedAt) {
            mProvenBytes += mBytes;
            mProvenMs += mLastByteAt - mOpenedAt;
            mProvenResponses++;
            addLineResponse(mLastByteAt, mBytes, mLastByteAt - mOpenedAt);
            // Kept longer, for a start's crawl after a pause (see FormatAttempts#getProvenLineKbps)
            FormatAttempts.onLineResponse(mBytes, mLastByteAt - mOpenedAt);
        }

        if (mDataSpec != null) {
            checkRenewal(sClock.now());
        }

        mDataSpec = null;
        mIsWatched = false;
        mSamples.clear();
        mUpstream.close();
    }

    private void onBytes(int read, long now) {
        mBytes += read;
        mLastByteAt = now;

        if (mIsHeld && mBytes < SEGMENT_BEGUN_BYTES) {
            return;
        }

        if (mSamples.isEmpty()) {
            mFirstByteAt = now;
        }

        if (mSamples.isEmpty() || now - mSamples.get(mSamples.size() - 1)[0] >= SAMPLE_MS) {
            mSamples.add(new long[] {now, mBytes});
        }

        while (mSamples.size() > 1 && mSamples.get(1)[0] <= now - TRICKLE_WINDOW_MS) {
            mSamples.remove(0);
        }
    }

    /**
     * How fast the responses before this one came: this source's own, MIN_PROVEN_RESPONSES of them or more, else the line's (see
     * #getLineKbps)
     */
    private void setProven(long now) {
        if (mProvenResponses >= MIN_PROVEN_RESPONSES && mProvenMs > 0) {
            mProvenKbps = mProvenBytes * 8 / mProvenMs;
            mIsLineProven = false;
        } else {
            mProvenKbps = getLineKbps(now);

            // Nothing in the last minutes: what it did in the last hours (see the class's)
            if (mProvenKbps <= 0) {
                mProvenKbps = FormatAttempts.getProvenLineKbps();
            }

            mIsLineProven = mProvenKbps > 0;
        }
    }

    /**
     * A response of any source was told (see #close)
     */
    private static synchronized void addLineResponse(long endedAt, long bytes, long ms) {
        sLineResponses.addLast(new long[] {endedAt, bytes, ms});

        while (sLineResponses.size() > LINE_RESPONSES) {
            sLineResponses.removeFirst();
        }
    }

    /**
     * How fast the process's last responses came, whatever source they came by: the LINE_RESPONSES last told that ended in the last
     * LINE_RECENT_MS, MIN_PROVEN_RESPONSES of them or more. -1 for fewer: nothing recent tells the line's speed.
     */
    @VisibleForTesting
    static synchronized long getLineKbps(long now) {
        while (!sLineResponses.isEmpty() && now - sLineResponses.peekFirst()[0] > LINE_RECENT_MS) {
            sLineResponses.removeFirst();
        }

        if (sLineResponses.size() < MIN_PROVEN_RESPONSES) {
            return -1;
        }

        long bytes = 0;
        long ms = 0;

        for (long[] response : sLineResponses) {
            bytes += response[1];
            ms += response[2];
        }

        return ms > 0 ? bytes * 8 / ms : -1;
    }

    /**
     * The state of a test, or of a run before it
     */
    @VisibleForTesting
    static synchronized void resetLine() {
        sLineResponses.clear();
        sUnprovenCutAt = -1;
    }

    /**
     * The new session this source asked for is in use (the stream's next requests are made with another than the one it asked with):
     * told once, with how long after the ask it was first seen. One that never came stays asked for.
     */
    private void checkRenewal(long now) {
        SabrSessionRenewal renewal = mSessionRenewal;

        if (mRenewalAskedAt < 0 || renewal == null || renewal.getSessionId() == mRenewalAskedSessionId) {
            return;
        }

        long afterMs = Math.max(0, now - mRenewalAskedAt);
        mRenewalAskedAt = -1;
        Log.d(TAG, "The new session asked for is in use, seen %s ms after the ask", afterMs);
        Utils.post(() -> FormatAttempts.onSessionRenewed(afterMs));
    }

    /**
     * It crawls (see #isCrawling): ended for its rest to be asked for again, on the stream's next host, or with the session swapped in
     * since it was asked. Crawling with a session that had a cut already (its next host crawls too), a new session is asked for as well.
     * At most MAX_CUTS of a session in CUTS_WINDOW_MS, and one more of a video response when the player's buffer is about to run out
     * (see LOW_BUFFER_MS).
     */
    private void onCrawl(long now) throws IOException {
        SabrSessionRenewal renewal = mSessionRenewal;
        checkRenewal(now);

        // A new session came while it crawled (asked for by this track's crawl or the other's): its rest is asked with it. Not counted
        // toward the new one's cuts.
        if (renewal != null && mSessionId >= 0 && renewal.getSessionId() != mSessionId) {
            cut(now, SESSION_RENEWAL_MOVED, -1);
            return;
        }

        int cuts = countCuts(now, mSessionId);
        String sessionRenewal = null;

        // Once a response: the ask is refused while one is under way or soon after the last (see SabrManifest#requestSessionRenewal)
        if (renewal != null && cuts > 0 && !mIsRenewalAsked) {
            mIsRenewalAsked = true;

            if (renewal.renewSession(mSessionId)) {
                sessionRenewal = SESSION_RENEWAL_ASKED;
                mRenewalAskedAt = now;
                mRenewalAskedSessionId = mSessionId;
            } else {
                sessionRenewal = SESSION_RENEWAL_NOT_ASKED;
            }
        }

        if (cuts < MAX_CUTS) {
            cut(now, sessionRenewal, -1);
            return;
        }

        // The session's cuts are spent, and it crawls on: once more when the video's buffer is about to run out, the last try before
        // the stall (YB67TAES #2: 20.5 s of a third response at 115 kbps, uncut, into it)
        long aheadMs = cuts == MAX_CUTS && FormatAttempts.LOAD_VIDEO_CHUNK.equals(mLoad) ? sBufferAhead.getVideoAheadMs(now) : -1;

        if (aheadMs >= 0 && aheadMs <= LOW_BUFFER_MS) {
            cut(now, sessionRenewal, aheadMs);
        }
    }

    /**
     * Of the session given (-1: of the responses whose session isn't known), in the last CUTS_WINDOW_MS
     */
    private int countCuts(long now, int sessionId) {
        while (!mCutTimes.isEmpty() && now - mCutTimes.peekFirst()[0] > CUTS_WINDOW_MS) {
            mCutTimes.removeFirst();
        }

        int count = 0;

        for (long[] cut : mCutTimes) {
            if (cut[1] == sessionId) {
                count++;
            }
        }

        return count;
    }

    /**
     * See the class's
     */
    private boolean isCrawling(long now) {
        long provenKbps = mProvenKbps;

        // Fast ones end before the window is over: nothing more is looked at till then
        if (mAverageKbps <= 0 || mFirstByteAt < 0 || now - mFirstByteAt < CRAWL_WINDOW_MS) {
            return false;
        }

        float speed = PlaybackSpeed.get();
        long neededKbps = Math.round(mAverageKbps * (speed > 0 ? speed : 1));

        if (provenKbps <= 0) {
            return !mIsHeld && isUnprovenCrawl(now, neededKbps);
        }

        // The line's speed, not this source's own: only one the format plays at. A line that carries less on every request has no host
        // that does better (WE0VWJ64: 0.8 Mbps through a VPN, under its 1080p's 1.3 Mbps), and the stall's fixes lower the format.
        if (mIsLineProven && provenKbps < neededKbps) {
            return false;
        }

        int from = getWindowStart(now, CRAWL_WINDOW_MS);
        long kbps = getKbps(now, from);

        if (isSlow(kbps, neededKbps, provenKbps) && getLongestGapMs(now, from) <= MAX_WINDOW_GAP_MS) {
            mCrawlKbps = kbps;
            mIsTrickle = false;
            return true;
        }

        if (!mIsHeld && isTrickling(now, neededKbps, provenKbps)) {
            mCrawlKbps = getKbps(now, getWindowStart(now, TRICKLE_WINDOW_MS));
            mIsTrickle = true;
            return true;
        }

        return false;
    }

    /**
     * Nothing tells the line's speed (see UNPROVEN_WINDOW_MS): slower than its format needs alone, over a longer window, and once
     */
    private boolean isUnprovenCrawl(long now, long neededKbps) {
        if (now - mFirstByteAt < UNPROVEN_WINDOW_MS || !FormatAttempts.LOAD_VIDEO_CHUNK.equals(mLoad)
                || sUnprovenCutAt >= 0 && now - sUnprovenCutAt < CUTS_WINDOW_MS) {
            return false;
        }

        int from = getWindowStart(now, UNPROVEN_WINDOW_MS);
        long kbps = getKbps(now, from);

        if (!isUnderNeed(kbps, neededKbps) || getLongestGapMs(now, from) > MAX_WINDOW_GAP_MS) {
            return false;
        }

        sUnprovenCutAt = now;
        mCrawlKbps = kbps;
        mIsTrickle = false;
        return true;
    }

    /**
     * Over its last TRICKLE_WINDOW_MS, from its first byte on, it came slower than its format plays and CRAWL_RATIO times slower than
     * the responses before, whatever the gaps between its bytes: with gaps over MAX_WINDOW_GAP_MS it isn't a crawl of the short window,
     * and with none of the read timeout's length it's never ended (YB67TAES #2: 295 KB in 20.5 s). Not one that goes on now: since its
     * last gap, or over the short window when that's less far back, it has come at the format's speed for RECOVERED_MS or more. Cut as
     * it went on, it would be cut as it recovered.
     */
    private boolean isTrickling(long now, long neededKbps, long provenKbps) {
        if (now - mFirstByteAt < TRICKLE_WINDOW_MS) {
            return false;
        }

        int from = getWindowStart(now, TRICKLE_WINDOW_MS);

        if (!isSlow(getKbps(now, from), neededKbps, provenKbps)) {
            return false;
        }

        // Where it last went on from: the note after its last gap, or the short window's start
        int recent = Math.max(getWindowStart(now, CRAWL_WINDOW_MS), getStretchStart(from));

        return now - mSamples.get(recent)[0] < RECOVERED_MS || getKbps(now, recent) < neededKbps;
    }

    private static boolean isSlow(long kbps, long neededKbps, long provenKbps) {
        return isUnderNeed(kbps, neededKbps) && kbps * CRAWL_RATIO < provenKbps;
    }

    private static boolean isUnderNeed(long kbps, long neededKbps) {
        return kbps >= 0 && kbps < MAX_CRAWL_KBPS && kbps * 100 < neededKbps * CRAWL_NEEDED_PERCENT;
    }

    /**
     * Ended as a read that times out (see SabrMatroskaAdapter, SabrFragmentedMp4Adapter): the chunk ends with what came, and the
     * stream asks for the rest on its next host
     *
     * @param sessionRenewal what it did of the stream's session (see SESSION_RENEWAL_ASKED), null for nothing
     * @param bufferAheadMs of a cut past the session's MAX_CUTS (see #onCrawl): what the player had left of the video, -1 for another
     */
    private void cut(long now, @Nullable String sessionRenewal, long bufferAheadMs) throws IOException {
        DataSpec dataSpec = mDataSpec;
        long kbps = mCrawlKbps;
        long provenKbps = mProvenKbps;
        boolean isTrickle = mIsTrickle;
        boolean isLineProven = mIsLineProven;
        String host = dataSpec != null ? dataSpec.uri.getHost() : null;
        String load = mLoad;
        mIsCut = true;
        mCutTimes.addLast(new long[] {now, mSessionId});
        Log.d(TAG, "%s %s at %s kbps after %s KB, %s at %s kbps: ended for the rest to be asked again (session %s, buffer %s ms)",
                load, isTrickle ? "trickled" : "crawled", kbps, mBytes / 1024, isLineProven ? "the line's responses before" : "the responses before",
                provenKbps, sessionRenewal, bufferAheadMs);
        Utils.post(() -> FormatAttempts.onCrawlCut(load, kbps, provenKbps, host, sessionRenewal, isTrickle, isLineProven, bufferAheadMs));

        throw new HttpDataSourceException(new CrawlCutException(String.format(Locale.US, "crawled at %d kbps (%s)", kbps, host)),
                dataSpec, HttpDataSourceException.TYPE_READ);
    }

    /**
     * Of its notes, the one a window of this length begins at: the last at or before its start, the first for a response not that old
     */
    private int getWindowStart(long now, long windowMs) {
        int start = 0;

        for (int i = 1; i < mSamples.size() && mSamples.get(i)[0] <= now - windowMs; i++) {
            start = i;
        }

        return start;
    }

    /**
     * Of its notes from the one given, the one it last went on at: the first after its last gap over MAX_WINDOW_GAP_MS, the one given
     * with no such gap
     */
    private int getStretchStart(int from) {
        int start = from;

        for (int i = from + 1; i < mSamples.size(); i++) {
            if (mSamples.get(i)[0] - mSamples.get(i - 1)[0] > MAX_WINDOW_GAP_MS) {
                start = i;
            }
        }

        return start;
    }

    /**
     * Of its notes from the one given, and the last of them to now: the longest time between two
     */
    private long getLongestGapMs(long now, int from) {
        long longest = 0;
        long previous = mSamples.get(from)[0];

        for (int i = from + 1; i < mSamples.size(); i++) {
            long at = mSamples.get(i)[0];
            longest = Math.max(longest, at - previous);
            previous = at;
        }

        return Math.max(longest, now - previous);
    }

    /**
     * How fast it came from the note given to now
     */
    private long getKbps(long now, int from) {
        long[] sample = mSamples.get(from);
        long windowMs = now - sample[0];

        // Bytes per ms * 8 is kbit/s
        return windowMs > 0 ? (mBytes - sample[1]) * 8 / windowMs : -1;
    }

    /**
     * "video chunk", "audio chunk", as LoadsInFlight's loads
     */
    @Nullable
    private static String describeLoad(@Nullable Format format) {
        if (format == null) {
            return null;
        }

        int trackType = MimeTypes.getTrackType(format.sampleMimeType);

        if (trackType == C.TRACK_TYPE_UNKNOWN) {
            trackType = MimeTypes.getTrackType(format.containerMimeType);
        }

        return trackType == C.TRACK_TYPE_VIDEO ? FormatAttempts.LOAD_VIDEO_CHUNK : trackType == C.TRACK_TYPE_AUDIO ? "audio chunk" : "chunk";
    }
}
