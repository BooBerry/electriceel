package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.chunk.Chunk;
import com.google.android.exoplayer2.source.sabr.SabrNextHost;
import com.google.android.exoplayer2.source.sabr.SabrSessionRenewal;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource.HttpDataSourceException;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackSpeed;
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
 * Crawls: over its last CRAWL_WINDOW_MS, from its first byte on, its bytes kept coming (see MAX_WINDOW_GAP_MS) slower than its format
 * plays (the format's average bitrate times the speed) and CRAWL_RATIO times slower than this source's responses came before (at least
 * MIN_PROVEN_RESPONSES of them). A line slower than the format isn't cut: its responses all come that slowly, and the stall's fixes are
 * for it. A body held before its first byte is left to the read timeout.<br/>
 * Only the requests flagged FLAG_MEDIA_AT_LINE_SPEED (a video's, not a live stream's: its server may hold a request at its head).<br/>
 * Crawling again after a cut, its next host crawling too, a SABR stream asks for a new session as well (see SabrSessionRenewal), swapped
 * in while the player plays what it buffered: before the buffer runs out, not after. KQTV8EAX #2: 4K60 at 48 Mbps for 3m32s, then a
 * response crawled at 5.5 Mbps on server 1, the next host's at 1.85 Mbps, and the next one at 280 kbps for 29 s, uncut; the buffer ran
 * out, and the reload 26 s into the stall, on other servers, played at once. A response that crawls with a session older than the one
 * in use is ended for its rest to be asked with the new one.<br/>
 * At most MAX_CUTS of a session in CUTS_WINDOW_MS: a line that slowed for good crawls on every host and with every session, and the
 * stall's fixes take over (see ErrorFixerController#onBuffering).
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
    @VisibleForTesting
    static final int MAX_CUTS = 2;
    @VisibleForTesting
    static final long CUTS_WINDOW_MS = 10 * 60_000;
    /**
     * What a cut did of the stream's session (see FormatAttempts#onCrawlCut): asked for a new one, its next host having crawled too, or
     * ended a response of the session before the one swapped in
     */
    static final String SESSION_RENEWAL_ASKED = "asked";
    static final String SESSION_RENEWAL_MOVED = "moved";

    interface Clock {
        long now();
    }

    interface AverageBitrates {
        /**
         * Of the format with this id (its itag), -1 when not known
         */
        int getAverageKbps(@Nullable String id);
    }

    @VisibleForTesting
    static Clock sClock = SystemClock::elapsedRealtime;
    @VisibleForTesting
    static AverageBitrates sAverageBitrates = FormatAttempts::getFormatAverageKbps;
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
     * Of the response open: null for none
     */
    @Nullable
    private DataSpec mDataSpec;
    private boolean mIsWatched;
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
    @Nullable
    private String mLoad;
    /**
     * Its progress as {when, bytes so far}, the first at its first byte, oldest first: the first is the last at or before the window's
     * start once it's that old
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
        mIsWatched = dataSpec.isFlagSet(DataSpec.FLAG_MEDIA_AT_LINE_SPEED);
        mIsCut = false;
        mSessionId = renewal != null ? renewal.getRequestSessionId() : -1;
        mIsRenewalAsked = false;
        mOpenedAt = sClock.now();
        mLastByteAt = -1;
        mBytes = 0;
        mSamples.clear();

        // The format it's of, as the load's chunk says: what it plays at
        Loader.Loadable loadable = Loader.getCurrentLoadable();
        Format format = loadable instanceof Chunk ? ((Chunk) loadable).trackFormat : null;
        mAverageKbps = format != null ? sAverageBitrates.getAverageKbps(format.id) : -1;
        mLoad = describeLoad(format);

        return length;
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
        // Told as one before the next: how fast the line went (a cut one is how it crawled)
        if (mDataSpec != null && mIsWatched && !mIsCut && mBytes >= MIN_PROVEN_BYTES && mLastByteAt > mOpenedAt) {
            mProvenBytes += mBytes;
            mProvenMs += mLastByteAt - mOpenedAt;
            mProvenResponses++;
        }

        mDataSpec = null;
        mIsWatched = false;
        mSamples.clear();
        mUpstream.close();
    }

    private void onBytes(int read, long now) {
        mBytes += read;
        mLastByteAt = now;

        if (mSamples.isEmpty() || now - mSamples.get(mSamples.size() - 1)[0] >= SAMPLE_MS) {
            mSamples.add(new long[] {now, mBytes});
        }

        while (mSamples.size() > 1 && mSamples.get(1)[0] <= now - CRAWL_WINDOW_MS) {
            mSamples.remove(0);
        }
    }

    /**
     * It crawls (see #isCrawling): ended for its rest to be asked for again, on the stream's next host, or with the session swapped in
     * since it was asked. Crawling with a session that had a cut already (its next host crawls too), a new session is asked for as well.
     * At most MAX_CUTS of a session in CUTS_WINDOW_MS.
     */
    private void onCrawl(long now) throws IOException {
        SabrSessionRenewal renewal = mSessionRenewal;

        // A new session came while it crawled (asked for by this track's crawl or the other's): its rest is asked with it. Not counted
        // toward the new one's cuts.
        if (renewal != null && mSessionId >= 0 && renewal.getSessionId() != mSessionId) {
            cut(now, SESSION_RENEWAL_MOVED);
            return;
        }

        int cuts = countCuts(now, mSessionId);
        String sessionRenewal = null;

        // Once a response: the ask is refused while one is under way or soon after the last (see SabrManifest#requestSessionRenewal)
        if (renewal != null && cuts > 0 && !mIsRenewalAsked) {
            mIsRenewalAsked = true;

            if (renewal.renewSession(mSessionId)) {
                sessionRenewal = SESSION_RENEWAL_ASKED;
            }
        }

        if (cuts < MAX_CUTS) {
            cut(now, sessionRenewal);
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
        if (mAverageKbps <= 0 || mProvenResponses < MIN_PROVEN_RESPONSES || mProvenMs <= 0 || mSamples.isEmpty()) {
            return false;
        }

        long[] from = mSamples.get(0);
        long windowMs = now - from[0];

        if (windowMs < CRAWL_WINDOW_MS || getLongestGapMs(now) > MAX_WINDOW_GAP_MS) {
            return false;
        }

        float speed = PlaybackSpeed.get();
        long neededKbps = Math.round(mAverageKbps * (speed > 0 ? speed : 1));
        long kbps = getKbps(windowMs, from);

        return kbps < neededKbps && kbps * CRAWL_RATIO < getProvenKbps();
    }

    /**
     * Ended as a read that times out (see SabrMatroskaAdapter, SabrFragmentedMp4Adapter): the chunk ends with what came, and the
     * stream asks for the rest on its next host
     *
     * @param sessionRenewal what it did of the stream's session (see SESSION_RENEWAL_ASKED), null for nothing
     */
    private void cut(long now, @Nullable String sessionRenewal) throws IOException {
        DataSpec dataSpec = mDataSpec;
        long[] from = mSamples.get(0);
        long kbps = getKbps(now - from[0], from);
        long provenKbps = getProvenKbps();
        String host = dataSpec != null ? dataSpec.uri.getHost() : null;
        String load = mLoad;
        mIsCut = true;
        mCutTimes.addLast(new long[] {now, mSessionId});
        Log.d(TAG, "%s crawled at %s kbps after %s KB, the responses before at %s kbps: ended for the rest to be asked again (session %s)",
                load, kbps, mBytes / 1024, provenKbps, sessionRenewal);
        Utils.post(() -> FormatAttempts.onCrawlCut(load, kbps, provenKbps, host, sessionRenewal));

        throw new HttpDataSourceException(new CrawlCutException(String.format(Locale.US, "crawled at %d kbps (%s)", kbps, host)),
                dataSpec, HttpDataSourceException.TYPE_READ);
    }

    /**
     * Of the window's notes of its progress, and the last of them to now: the longest time between two
     */
    private long getLongestGapMs(long now) {
        long longest = 0;
        long previous = mSamples.get(0)[0];

        for (int i = 1; i < mSamples.size(); i++) {
            long at = mSamples.get(i)[0];
            longest = Math.max(longest, at - previous);
            previous = at;
        }

        return Math.max(longest, now - previous);
    }

    private long getKbps(long windowMs, long[] from) {
        // Bytes per ms * 8 is kbit/s
        return windowMs > 0 ? (mBytes - from[1]) * 8 / windowMs : -1;
    }

    private long getProvenKbps() {
        return mProvenMs > 0 ? mProvenBytes * 8 / mProvenMs : -1;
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
