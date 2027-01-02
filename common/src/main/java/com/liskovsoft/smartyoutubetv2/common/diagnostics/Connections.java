package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.net.Uri;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.ext.cronet.CronetDataSource;
import com.google.android.exoplayer2.source.chunk.Chunk;
import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.ParsingLoadable;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.AdaptiveReadTimeout;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URISyntaxException;
import java.net.URI;
import java.net.UnknownHostException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.SSLException;

import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.Protocol;

import org.json.JSONException;
import org.json.JSONObject;

import org.chromium.net.CronetException;
import org.chromium.net.NetworkException;
import org.chromium.net.QuicException;
import org.chromium.net.RequestFinishedInfo;
import org.chromium.net.UrlResponseInfo;

/**
 * The connections the player's OkHttp client opened, from the name's lookup to the connection being ready (with the lookup's time and
 * each address tried in their detail), and its requests that waited long for their answer, from being sent to its first byte. A
 * segment that took long with no response in its time was slow to come, one with a long response waited for the server. The other
 * engines' requests are timed whole, from being made to their answer's headers, connect included (see timeOpenings), Cronet's with
 * where that time went once they ended (see onRequestFinished). Each names the load it's of, e.g. the video's init chunk (see
 * describeLoad). Any thread: OkHttp's, Cronet's and the loaders'.
 */
public final class Connections {
    /**
     * The last ones: a start only needs the ones since it was prepared
     */
    static final int MAX_CONNECTIONS = 8;
    /**
     * A start has a request for each first segment, and more while it buffers
     */
    static final int MAX_RESPONSES = 16;
    /**
     * Shorter, a response says nothing more than none: the server answered at once. Each request of a start's buffering shown, its
     * segments' rows went past what the graph shows (see StartGraphView#MAX_ROWS).
     */
    static final long MIN_RESPONSE_MS = 200;
    /**
     * An opening's body this slow after its headers, and this small, was held back by its server (see describeHeldBody)
     */
    static final long HELD_BODY_MS = 1_000;
    /**
     * A lookup this slow or slower says when its name was looked up before (see HostRecency): a cached one is quick whatever it was
     */
    static final long HOST_RECENCY_DNS_MS = 100;
    static final long HELD_BODY_MAX_BYTES = 64 * 1024;
    /**
     * Of an address given up on: another connected first, or the call was cancelled
     */
    static final String FAILURE_CANCELLED = "cancelled";
    /**
     * A lookup still going this long is one that fails (see isLookupStuck): as long as an address that doesn't answer is given (the
     * connect timeout, see OkHttpCommons)
     */
    static final long LOOKUP_STUCK_MS = 5_000;
    /**
     * Of a load (see describeLoad): the format's header, after its track, e.g. "video init chunk"
     */
    static final String LOAD_INIT_CHUNK = "init chunk";
    /**
     * Of a load (see describeLoad): a segment of the media, after its track, e.g. "audio chunk"
     */
    static final String LOAD_CHUNK = "chunk";
    /**
     * Of a load (see describeLoad): a DASH manifest or an HLS playlist
     */
    static final String LOAD_MANIFEST = "manifest";
    /**
     * A subtitle file loaded whole, beside the streams (see SingleSampleMediaSource): until it's loaded, the merged source's buffered
     * position is its own, nothing (see MergingMediaPeriod), and a start waits for it
     */
    static final String LOAD_SUBTITLE = "subtitle file";
    /**
     * What a subtitle load's name begins with (see describeLoad): its file, or its track's chunks
     */
    public static final String TRACK_SUBTITLE = "subtitle";
    /**
     * What a video load's name begins with (see describeLoad): its init chunk, or its chunks
     */
    public static final String TRACK_VIDEO = "video";
    /**
     * Package-private in ExoPlayer: told by its name
     */
    private static final String SINGLE_SAMPLE_LOADABLE = "com.google.android.exoplayer2.source.SingleSampleMediaPeriod$SourceLoadable";
    /**
     * Of a connection whose call took one from the pool after its lookup, no address tried (see Listener#connectionAcquired)
     */
    static final String POOLED = "pooled";
    /**
     * Cronet starts a request as it's opened (see CronetDataSource#open): one of the same URL made further from an opening is another
     * (see onRequestFinished)
     */
    static final long MAX_OPENING_MATCH_MS = 1_000;

    /**
     * For the client of the player only: the API's connections aren't the video's. Each call is made on the thread of the load it's
     * of (e.g. OkHttpDataSource#open), and its listener with it: that's when the load is known.
     */
    public static final EventListener.Factory LISTENER = call -> new Listener(describeLoad(Loader.getCurrentLoadable()));
    private static final ArrayDeque<Connection> sConnections = new ArrayDeque<>();
    private static final ArrayDeque<TimedRequest> sResponses = new ArrayDeque<>();
    private static final ArrayDeque<TimedRequest> sOpenings = new ArrayDeque<>();
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    /**
     * Cronet's metrics are dates (see onRequestFinished)
     */
    @VisibleForTesting
    static VideoStarts.Clock sWallClock = System::currentTimeMillis;
    /**
     * When the player was last prepared with a source, in the clock's time, -1 for not yet (see getLookup)
     */
    private static long sPreparedMs = -1;
    /**
     * A new connection to a media server that took this many times the device's usual connect or more, and SLOW_CONNECT_MIN_MS or
     * more, is a slow one (see #onMediaConnect): its stream goes to its next host (see the app's CrawlCutDataSource#leaveSlowHost).
     * F5D7BVNY: the servers that crawled in the evenings took 211-646 ms to connect to, the fast ones 25-130 ms the same minute, and
     * 13 of the 14 starts with such a connect took 2 s or more (median 5.2 s, up to 19.0 s).
     */
    @VisibleForTesting
    static final int SLOW_CONNECT_RATIO = 3;
    @VisibleForTesting
    static final long SLOW_CONNECT_MIN_MS = 200;
    /**
     * The device's usual connect is the median of its last media connects, this many at most, and none with fewer than
     * MIN_USUAL_CONNECTS: a VPN's are all several hundred ms (4PPT8PRE: 165-586 ms), and none of them is slow for it
     */
    @VisibleForTesting
    static final int MAX_USUAL_CONNECTS = 16;
    @VisibleForTesting
    static final int MIN_USUAL_CONNECTS = 5;
    /**
     * A connect is late after this while the device's usual one isn't known yet (see #getLateConnectMs): one stuck in its handshake
     * waited the first try's whole 2.5 s before. 07GRPCHC 7h-qPDLZfNk (both inits' TCP connects unanswered 3.8 s) and KPPJA1QV 17:25:31
     * (both TLS-stuck 4 s), each a process's second start: the usual connect counted only the player's own new connections, and the
     * first start's were mostly spare ones (see #onSpareConnect), so fewer than MIN_USUAL_CONNECTS were counted. A VPN's connects
     * take several hundred ms: a second is late on most.
     */
    @VisibleForTesting
    static final long UNKNOWN_USUAL_LATE_MS = 1_000;
    /**
     * A TCP connect unanswered this long lost its first packet, whatever the usual connect is (see #getLateConnectMs): the system sends
     * it again only 1, 3 and 7 s in. PYPESHJF: all four connects of two starts took 1,108-1,133 ms, so the usual one read 1,108 ms and
     * a connect was late after 3.3 s; R2CZKTF9: the ones that got through came at 1.1, 3.2 and 7.4 s. A round trip is under it on every
     * path seen (4PPT8PRE's VPN: 165-586 ms for the connect and its TLS handshake together).
     */
    @VisibleForTesting
    static final long LOST_SYN_MS = 500;
    /**
     * A slow connect is taken by a request made on it this long after it at most (see #takeSlowConnectMs): later, it's of a
     * connection whose requests are over
     */
    @VisibleForTesting
    static final long SLOW_CONNECT_TAKEN_MS = 10_000;
    /**
     * A media network slow to connect to again this long after its last slow connect at most is slow for now, not once (see
     * #isSlowConnectRepeated): as long as a network left stays skipped (see GoogleVideoHosts)
     */
    @VisibleForTesting
    static final long SLOW_NETWORK_WINDOW_MS = 30 * 60_000;
    /**
     * By media network (see GoogleVideoHosts#getNetwork), when a new connection to it was last slow to connect, in the clock's time
     */
    private static final Map<String, Long> sSlowNetworks = new HashMap<>();
    /**
     * How long the last new connections to media servers took to connect, oldest first (see MAX_USUAL_CONNECTS), in this process
     */
    private static final ArrayDeque<Long> sMediaConnects = new ArrayDeque<>();
    /**
     * Of the first new connection to a media server since the player was prepared: how long it took to connect, -1 for none yet (the
     * requests went on connections kept, or none connected)
     */
    private static long sFirstMediaConnectMs = -1;
    /**
     * The last slow connect, not taken yet (see #takeSlowConnectMs), and the last one since the player was prepared, for a stall's
     * record (see #addMediaConnectDetails): null for none
     */
    @Nullable
    private static SlowConnect sSlowConnect;
    @Nullable
    private static SlowConnect sToldSlowConnect;

    /**
     * A new connection to a media server that was slow to connect (see SLOW_CONNECT_RATIO)
     */
    private static final class SlowConnect {
        final String host;
        final long connectMs;
        final long usualMs;
        final long atMs;
        /**
         * Its network was slow to connect to before, in the last SLOW_NETWORK_WINDOW_MS: slow for now, not once
         */
        final boolean isRepeated;
        /**
         * Whether its stream went to its next host for it, null till a request on it says (see #onSlowConnectMove)
         */
        @Nullable
        Boolean isMoved;

        SlowConnect(String host, long connectMs, long usualMs, long atMs, boolean isRepeated) {
            this.host = host;
            this.connectMs = connectMs;
            this.usualMs = usualMs;
            this.atMs = atMs;
            this.isRepeated = isRepeated;
        }
    }

    /**
     * What the player's new connections since it was prepared say of their name's lookup (see getLookup)
     */
    public enum Lookup {
        /**
         * None ended, or none made by OkHttp (the default and Cronet engines tell nothing of their connections, see timeOpenings):
         * nothing to tell
         */
        UNKNOWN,
        /**
         * One connected: the lookup gave an address that answers. A hang isn't the DNS's.
         */
        WORKING,
        /**
         * Each one that ended failed in its lookup, or at every address it gave, or one's lookup has gone on with no answer (see
         * LOOKUP_STUCK_MS): the DNS can be what fails (or the network: told by the formats' fetch, which connected)
         */
        FAILING
    }

    private Connections() {
    }

    /**
     * A new connection: its name's lookup, then each address tried till one connects. OkHttp tries the next when one fails (e.g. after
     * the connect timeout), and 250 ms into one that hasn't connected yet. Its fields change on OkHttp's threads (an attempt has its
     * own), and are read by take: under the class's lock.
     */
    @VisibleForTesting
    static final class Connection {
        final long startMs;
        /**
         * Of the call that opened it (see describeLoad), null for one not known
         */
        @Nullable
        final String load;
        long endMs = -1;
        boolean isDnsStarted;
        /**
         * The name's lookup ended, -1 for none or one going on
         */
        long dnsEndMs = -1;
        /**
         * The addresses tried, in the order they were: e.g. "IPv4 timed out after 5000 ms", "IPv6 70 ms". They can overlap: OkHttp 5
         * starts the next 250 ms into one whose TCP connect hasn't ended yet (fast fallback). Its TLS handshake isn't raced: one that
         * hangs there holds the next one back till the read timeout (see Attempt#tlsStartMs).
         */
        final List<Attempt> attempts = new ArrayList<>(2);
        /**
         * The server's name, only to number it as the video's (see FormatAttempts#getHostNumber): it isn't recorded
         */
        @Nullable
        String host;
        /**
         * Of a slow lookup (see HOST_RECENCY_DNS_MS): when the name was looked up before, e.g. "host seen 2 h ago" (see HostRecency).
         * Null for a fast one, or when not known.
         */
        @Nullable
        String hostRecency;
        /**
         * What its server's media network did before it began, e.g. "network failed 6 min ago" (see MediaNetworks), null for nothing
         * kept
         */
        @Nullable
        String networkHistory;
        /**
         * Of one to a media server that was slow to connect (see #onMediaConnect): the device's usual connect then, -1 for another
         */
        long slowUsualMs = -1;
        /**
         * What it agreed on with the server, once connected: e.g. HTTP/1.1, where a response closed before its end loses the connection
         */
        @Nullable
        Protocol protocol;
        /**
         * Its call was cancelled (e.g. a seek's): where it ended (its lookup, an address) says nothing of them (see getLookup)
         */
        boolean isCancelled;
        /**
         * Its call took a connection from the pool after its lookup, one another call opened meanwhile: no address of its own connected
         * (see Listener#connectionAcquired)
         */
        boolean isPooled;

        Connection(long startMs, @Nullable String load) {
            this.startMs = startMs;
            this.load = load;
        }

        /**
         * E.g. "video init chunk, server 1, DNS 2 ms, IPv4 70 ms, h2", "audio chunk, DNS 5003 ms, IPv4 68 ms, http/1.1", "DNS 1 ms,
         * IPv4 (at 1 ms) timed out after 5000 ms, IPv6 (at 5001 ms) 70 ms" (its load not known), "video init chunk, DNS 840 ms, pooled,
         * http/1.1". With "still going" for one that hasn't ended, after what it's at: "DNS, still going", "DNS 2 ms, IPv4, still
         * going". Null for nothing known.
         *
         * @param hostNumber of its server among the video's (see FormatAttempts#getHostNumber), -1 for one not known
         */
        @Nullable
        String describe(boolean isGoing, int hostNumber) {
            List<String> parts = new ArrayList<>(attempts.size() + 5);

            if (load != null) {
                parts.add(load);
            }

            if (hostNumber > 0) {
                parts.add("server " + hostNumber);
            }

            if (networkHistory != null) {
                parts.add(networkHistory);
            }

            // Its load and its server say nothing of the connection itself
            int named = parts.size();

            if (dnsEndMs >= 0) {
                parts.add("DNS " + (dnsEndMs - startMs) + " ms");

                if (hostRecency != null) {
                    parts.add(hostRecency);
                }
            } else if (isDnsStarted) {
                // Ended in its lookup: the name didn't resolve (OkHttp tells no end of a lookup that fails)
                parts.add(isGoing ? "DNS" : "DNS failed after " + (endMs - startMs) + " ms");
            }

            // When each began tells a race from a sequence: W6k1qMUmzJs (MD8RQZM2) tried IPv4 only once IPv6 gave up 4 s in, and its
            // rows read the same as a race would have
            boolean isSeveral = attempts.size() > 1;

            for (Attempt attempt : attempts) {
                parts.add(attempt.describe(isSeveral ? startMs : -1));
            }

            if (isPooled) {
                parts.add(POOLED);
            }

            // Several times the device's usual connect (see #onMediaConnect): its stream goes to its next host for it
            if (slowUsualMs >= 0) {
                parts.add("slow (usual " + slowUsualMs + " ms)");
            }

            if (protocol != null) {
                parts.add(protocol.toString());
            }

            if (isGoing) {
                parts.add(VideoStarts.DETAIL_GOING);
            }

            return parts.size() > named ? TextUtils.join(", ", parts) : load;
        }
    }

    /**
     * A request that waited for its answer: a response (from being sent to its first byte) or an opening (from being made to its
     * answer's headers). Its end changes under the class's lock.
     */
    @VisibleForTesting
    static final class TimedRequest {
        final long startMs;
        /**
         * -1 while it waits
         */
        long endMs;
        /**
         * Of the load it's of (see describeLoad), null for one not known
         */
        @Nullable
        final String load;
        /**
         * Why its answer didn't come, e.g. "timed out" (see describeFailure), null for one that came or waits
         */
        @Nullable
        String failure;
        /**
         * Of an opening: what it asked for, to find it by when Cronet tells its metrics (see onRequestFinished). Null for a response.
         */
        @Nullable
        final String url;
        /**
         * Of an opening on Cronet: where its time went once its request ended, e.g. "DNS 2 ms, connect 70 ms (TLS 45 ms), h2, response
         * 230 ms" (see describeTimings). Null till then, and on the other engines.
         */
        @Nullable
        String timings;
        /**
         * Of an opening: what its server's media network did before it was made, e.g. "network redirected 40 s ago" (see
         * MediaNetworks), null for nothing kept
         */
        @Nullable
        String networkHistory;
        /**
         * Of an opening: when its body was done with (the load closed it), -1 till then, and the bytes read of it
         */
        long bodyEndMs = -1;
        /**
         * Counted on the load's thread alone, for each read: no lock
         */
        volatile long bodyBytes;

        TimedRequest(long startMs, long endMs, @Nullable String load) {
            this(startMs, endMs, load, null);
        }

        TimedRequest(long startMs, long endMs, @Nullable String load, @Nullable String url) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.load = load;
            this.url = url;
        }
    }

    /**
     * An address tried. Its end changes under the class's lock.
     */
    static final class Attempt {
        final InetSocketAddress address;
        final String family;
        final long startMs;
        long endMs = -1;
        /**
         * Why it didn't connect, e.g. "timed out", null for one that did or is going
         */
        @Nullable
        String failure;
        /**
         * Its TCP connect ended and its TLS handshake began then, -1 for not known (one not there, or another address going too: which of
         * them got there isn't told). A failure from then on is the handshake's, which OkHttp's fast fallback doesn't race: it waits the
         * read timeout (W6k1qMUmzJs, MD8RQZM2: "IPv6 timed out after 4026 ms", the SABR loads' 4 s, not the 5 s connect timeout, and
         * only then IPv4).
         */
        long tlsStartMs = -1;
        /**
         * Its TLS handshake began with the requests' long read limit (see AdaptiveReadTimeout#isStretched): a handshake that times out
         * waits the read timeout, 4 s (the SABR loads' short one) or 12 s. DMSTNYZ2, XJHG3WD3: handshakes cut at 4 s and at 12 s, and
         * which limit ended each wasn't told.
         */
        boolean isTlsLongLimit;

        Attempt(InetSocketAddress address, String family, long startMs) {
            this.address = address;
            this.family = family;
            this.startMs = startMs;
        }

        /**
         * E.g. "IPv4 70 ms", "IPv6 timed out after 5000 ms", "IPv6 TLS timed out after 4026 ms (short limit)", just "IPv4" for one
         * going. With when it began, for one of several: "IPv6 (at 43 ms) TLS timed out after 4026 ms (short limit)", "IPv4 (at 4069 ms)
         * 1050 ms".
         *
         * @param connectionStartMs of its connection, -1 to leave when it began out
         */
        String describe(long connectionStartMs) {
            String name = connectionStartMs >= 0 ? family + " (at " + (startMs - connectionStartMs) + " ms)" : family;

            if (endMs < 0) {
                return name;
            }

            long durationMs = endMs - startMs;

            if (failure == null) {
                return name + " " + durationMs + " ms";
            }

            String failed = tlsStartMs >= 0 && !failure.startsWith("TLS") ? "TLS " + failure : failure;
            // Which read limit the handshake waited out
            String limit = tlsStartMs >= 0 && ConnectionErrors.TIMED_OUT.equals(failure)
                    ? (isTlsLongLimit ? " (long limit)" : " (short limit)") : "";

            return name + " " + failed + " after " + durationMs + " ms" + limit;
        }
    }

    /**
     * Of a call. Its dead ends count: they're the time it took to connect.
     */
    private static final class Listener extends EventListener {
        /**
         * Of the call (see describeLoad), null for one not known
         */
        @Nullable
        private final String mLoad;
        private volatile Connection mConnection;
        private volatile TimedRequest mResponse;
        /**
         * When its first address was tried (elapsed realtime), -1 before: its dead ends count (see AdaptiveReadTimeout#onConnected)
         */
        private volatile long mConnectStartMs = -1;

        Listener(@Nullable String load) {
            mLoad = load;
        }

        private void onStart(Call call) {
            if (mConnection == null) {
                mConnection = add(sClock.now(), -1, mLoad);
                String host = call.request().url().host();
                // Out of the lock: the first one reads the networks kept (see MediaNetworks). As it was before this connection.
                setHost(mConnection, host, MediaNetworks.describe(host));
            }
        }

        private void onEnd() {
            Connection connection = mConnection;

            if (connection != null) {
                end(connection);
                mConnection = null;
            }
        }

        private void onResponseEnd() {
            onResponseEnd(null);
        }

        /**
         * @param failure why its answer didn't come, null for one that did
         */
        private void onResponseEnd(@Nullable IOException failure) {
            TimedRequest response = mResponse;

            if (response != null) {
                end(response, failure);
                mResponse = null;
            }
        }

        /**
         * On the thread that opens the request (see AdaptiveReadTimeout#onCallConnecting): a timeout from now till its request is sent is
         * a connection's that wasn't made
         */
        @Override
        public void callStart(@NonNull Call call) {
            AdaptiveReadTimeout.onCallConnecting();
        }

        @Override
        public void dnsStart(@NonNull Call call, @NonNull String domainName) {
            onStart(call);
            startDns(mConnection);
        }

        @Override
        public void dnsEnd(@NonNull Call call, @NonNull String domainName, @NonNull List<InetAddress> inetAddressList) {
            Connection connection = mConnection;

            if (connection != null) {
                // Out of the lock: the first one reads the names kept (see HostRecency)
                endDns(connection, HostRecency.onLookup(domainName));
            }
        }

        @Override
        public void connectStart(@NonNull Call call, @NonNull InetSocketAddress inetSocketAddress, @NonNull Proxy proxy) {
            onStart(call);
            startAttempt(mConnection, inetSocketAddress);
            // A retry of the call on a new connection after a request sent on a pooled one that broke
            AdaptiveReadTimeout.onCallConnecting();

            if (mConnectStartMs < 0) {
                mConnectStartMs = SystemClock.elapsedRealtime();
            }
        }

        /**
         * OkHttp tries the next address, if there's one
         */
        @Override
        public void connectFailed(@NonNull Call call, @NonNull InetSocketAddress inetSocketAddress, @NonNull Proxy proxy,
                                  @Nullable Protocol protocol, @NonNull IOException ioe) {
            Connection connection = mConnection;

            if (connection != null) {
                endAttempt(connection, inetSocketAddress, describeFailure(ioe));
            }
        }

        @Override
        public void secureConnectStart(@NonNull Call call) {
            Connection connection = mConnection;

            if (connection != null) {
                // Out of the lock: the read limit's own
                startTls(connection, AdaptiveReadTimeout.isStretched());
            }
        }

        @Override
        public void connectEnd(@NonNull Call call, @NonNull InetSocketAddress inetSocketAddress, @NonNull Proxy proxy, Protocol protocol) {
            Connection connection = mConnection;

            if (connection != null) {
                setProtocol(connection, protocol);
                endAttempt(connection, inetSocketAddress, null);
                // Its dead ends count: from its first address tried to this one connected
                onMediaConnect(connection, call.request().url().host());
            }

            // A slow path's: the requests after it wait longer for their answers, and keep their connection (see AdaptiveReadTimeout)
            if (mConnectStartMs >= 0) {
                AdaptiveReadTimeout.onConnected(SystemClock.elapsedRealtime() - mConnectStartMs);
                mConnectStartMs = -1;
            }

            onEnd();
        }

        /**
         * Told after connectEnd of a connection the call opened, which ended it. One that hasn't ended is the pool's: another call opened
         * it while this one looked the name up (93HXRTB5 G0s4r2KS3ok: the video init chunk's "connect 1474 ms" was a lookup of 840 ms,
         * then the audio init chunk's connection, its request sent 1 ms later; it ran to the call's end), or while its own addresses
         * were being tried.
         */
        @Override
        public void connectionAcquired(@NonNull Call call, @NonNull okhttp3.Connection connection) {
            Connection timed = mConnection;

            if (timed != null) {
                endPooled(timed, connection.protocol());
                mConnection = null;
            }
        }

        /**
         * A follow-up of the call (e.g. a redirect) ends the response before: its body isn't read
         */
        @Override
        public void requestHeadersStart(@NonNull Call call) {
            // Its connection was made: a timeout from now is its answer's (see AdaptiveReadTimeout#onRequestSent)
            AdaptiveReadTimeout.onRequestSent();
            onResponseEnd();
            mResponse = addResponse(sClock.now(), -1, mLoad);
        }

        /**
         * Told after the first read of the body returned (OkHttp 4): its first byte came
         */
        @Override
        public void responseBodyStart(@NonNull Call call) {
            onResponseEnd();
        }

        @Override
        public void requestFailed(@NonNull Call call, @NonNull IOException ioe) {
            onResponseEnd(ioe);
        }

        /**
         * E.g. its headers timed out (S4PGCB6X: a video chunk's "response 4002" twice, OkHttp's read timeout)
         */
        @Override
        public void responseFailed(@NonNull Call call, @NonNull IOException ioe) {
            onResponseEnd(ioe);
        }

        @Override
        public void callEnd(@NonNull Call call) {
            onEnd();
            onResponseEnd();
        }

        @Override
        public void callFailed(@NonNull Call call, @NonNull IOException ioe) {
            Connection connection = mConnection;

            if (connection != null && FAILURE_CANCELLED.equals(describeFailure(ioe))) {
                setCancelled(connection);
            }

            onEnd();
            onResponseEnd(ioe);
        }
    }

    /**
     * The player was prepared with a source (e.g. another video, or the same one again by a reload)
     */
    public static synchronized void onPrepare() {
        sPreparedMs = sClock.now();
        sFirstMediaConnectMs = -1;
        sToldSlowConnect = null;
    }

    /**
     * A new connection of OkHttp's connected: from its first address tried to now
     */
    private static synchronized void onMediaConnect(Connection connection, @Nullable String host) {
        if (connection.attempts.isEmpty()) {
            return;
        }

        long nowMs = sClock.now();
        long usualMs = onMediaConnect(host, nowMs - connection.attempts.get(0).startMs, nowMs);

        if (usualMs >= 0) {
            connection.slowUsualMs = usualMs;
        }
    }

    /**
     * A new connection to the host connected (its TLS handshake too), whatever the engine: counted toward the device's usual connect
     * when it's a media server's (a googlevideo one's), the first since the player was prepared kept for a stall's record, and a
     * slow one kept for the request made on it (see #takeSlowConnectMs).
     *
     * @return the device's usual connect when this one is slow against it (see SLOW_CONNECT_RATIO), -1 when it isn't
     */
    @VisibleForTesting
    static synchronized long onMediaConnect(@Nullable String host, long connectMs, long nowMs) {
        String network = GoogleVideoHosts.getNetwork(host);

        if (host == null || connectMs < 0 || network == null) {
            return -1;
        }

        // Before this one is counted: what it's set against
        long usualMs = getUsualConnectMs();
        addMediaConnect(connectMs);

        if (sFirstMediaConnectMs < 0) {
            sFirstMediaConnectMs = connectMs;
        }

        if (usualMs < 0 || connectMs < SLOW_CONNECT_MIN_MS || connectMs < usualMs * SLOW_CONNECT_RATIO) {
            return -1;
        }

        Long lastSlowMs = sSlowNetworks.put(network, nowMs);
        sSlowConnect = new SlowConnect(host, connectMs, usualMs, nowMs, lastSlowMs != null && nowMs - lastSlowMs <= SLOW_NETWORK_WINDOW_MS);
        sToldSlowConnect = sSlowConnect;

        return usualMs;
    }

    /**
     * A spare connection to a media server connected (see the app's SabrSpareConnection): counted toward the device's usual connect, and
     * nothing else, as no request of the player's was made on it yet. CW46K6EB g5gUzxgLmQ4, a run's first start: its audio init's lost
     * handshake was sent again after 1.1 s, the usual one "not known yet", with the spares to the same host connected in 132 and 144 ms.
     */
    public static synchronized void onSpareConnect(@Nullable String host, long connectMs) {
        if (connectMs >= 0 && GoogleVideoHosts.getNetwork(host) != null) {
            addMediaConnect(connectMs);
        }
    }

    private static void addMediaConnect(long connectMs) {
        sMediaConnects.addLast(connectMs);

        if (sMediaConnects.size() > MAX_USUAL_CONNECTS) {
            sMediaConnects.removeFirst();
        }
    }

    /**
     * How long a new connection to a media server takes to connect on this device: the median of the last ones (see
     * MAX_USUAL_CONNECTS), -1 with fewer than MIN_USUAL_CONNECTS
     */
    @VisibleForTesting
    static synchronized long getUsualConnectMs() {
        if (sMediaConnects.size() < MIN_USUAL_CONNECTS) {
            return -1;
        }

        List<Long> sorted = new ArrayList<>(sMediaConnects);
        Collections.sort(sorted);

        return sorted.get(sorted.size() / 2);
    }

    /**
     * A request was made to the host (see the app's CrawlCutDataSource#leaveSlowHost): the new connection to it that was slow to
     * connect in the last SLOW_CONNECT_TAKEN_MS, how long it took. Once: the next request to the host has none. -1 for none.
     */
    public static synchronized long takeSlowConnectMs(@Nullable String host) {
        SlowConnect slow = sSlowConnect;

        if (slow == null || host == null || !slow.host.equalsIgnoreCase(host)) {
            return -1;
        }

        sSlowConnect = null;

        return sClock.now() - slow.atMs <= SLOW_CONNECT_TAKEN_MS ? slow.connectMs : -1;
    }

    /**
     * The last slow connect was to the host, and its network had been slow to connect to before, in the SLOW_NETWORK_WINDOW_MS before
     * it: its server is slow for now, and is left for the next videos too (see the app's CrawlCutDataSource#leaveSlowHost). A first one
     * may be a lost packet's: only the stream it was of leaves the host.
     */
    public static synchronized boolean isSlowConnectRepeated(@Nullable String host) {
        SlowConnect told = sToldSlowConnect;

        return told != null && host != null && told.host.equalsIgnoreCase(host) && told.isRepeated;
    }

    /**
     * A new connection to a media server was slow to connect since the player was prepared (see #onMediaConnect): a load that crawls
     * then may be the network's (C07Y4AGE: connects of 4-5 s), not its server's
     */
    public static synchronized boolean isSlowConnectSincePrepared() {
        return sToldSlowConnect != null;
    }

    /**
     * The stream of a request made on a connection slow to connect went to its next host, or had none to go to (see the app's
     * CrawlCutDataSource#leaveSlowHost): told with the slow connect in a stall's record
     */
    public static synchronized void onSlowConnectMove(@Nullable String host, long connectMs, boolean isMoved) {
        SlowConnect told = sToldSlowConnect;

        if (told != null && told.host.equalsIgnoreCase(String.valueOf(host)) && told.connectMs == connectMs) {
            told.isMoved = isMoved;
        }
    }

    /**
     * For a stall (see FormatAttempts#addStallDetails): firstMediaConnectMs, how long the first new connection to a media server took
     * to connect since the player was prepared; usualMediaConnectMs, the device's usual one (see #getUsualConnectMs); and slowConnect,
     * the last one since then that took several times the usual, as {ms, usualMs, server (its number among the video's, null when not
     * known), agoMs, repeated (its network was slow to connect to before, in the last SLOW_NETWORK_WINDOW_MS), moved (whether its
     * stream went to its next host for it, null when no request said)}. Each only when known: a
     * player whose requests went on connections kept has no first connect. F5D7BVNY's stalls couldn't be set against its servers'
     * connects (211-646 ms on the slow ones), which only its starts' rows had. On the player's thread.
     */
    public static synchronized void addMediaConnectDetails(PlayerFailure failure) {
        long usualMs = getUsualConnectMs();

        if (sFirstMediaConnectMs >= 0) {
            failure.detail("firstMediaConnectMs", sFirstMediaConnectMs);
        }

        if (usualMs >= 0) {
            failure.detail("usualMediaConnectMs", usualMs);
        }

        SlowConnect slow = sToldSlowConnect;

        if (slow == null) {
            return;
        }

        try {
            int server = FormatAttempts.getHostNumber(slow.host);
            JSONObject item = new JSONObject();
            item.put("ms", slow.connectMs);
            item.put("usualMs", slow.usualMs);
            item.put("server", server > 0 ? server : JSONObject.NULL);
            item.put("agoMs", Math.max(0, sClock.now() - slow.atMs));
            item.put("repeated", slow.isRepeated);
            item.put("moved", slow.isMoved != null ? slow.isMoved : JSONObject.NULL);
            failure.detail("slowConnect", item);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * What the player's new connections since it was prepared say of their name's lookup. One cancelled (e.g. a seek's, or another
     * address that connected first) tells nothing.
     */
    public static synchronized Lookup getLookup() {
        boolean isFailing = false;
        long nowMs = sClock.now();

        for (Connection connection : sConnections) {
            if (connection.startMs < sPreparedMs) {
                continue;
            }

            if (isConnected(connection)) {
                return Lookup.WORKING;
            }

            isFailing |= isLookupFailed(connection) || isEveryAddressFailed(connection) || isLookupStuck(connection, nowMs);
        }

        return isFailing ? Lookup.FAILING : Lookup.UNKNOWN;
    }

    /**
     * Of the player's new connections since it was prepared, one's name didn't resolve, or its lookup goes on with no answer: of the ways
     * a lookup fails (see Lookup#FAILING), the ones that tell nothing of the server. Addresses that were given and don't answer aren't.
     */
    public static synchronized boolean isNameUnresolved() {
        long nowMs = sClock.now();

        for (Connection connection : sConnections) {
            if (connection.startMs >= sPreparedMs && (isLookupFailed(connection) || isLookupStuck(connection, nowMs))) {
                return true;
            }
        }

        return false;
    }

    /**
     * How #getStuckConnection starts for a connection past its lookup, still connecting (its TLS handshake too)
     */
    public static final String STUCK_CONNECT = "connect ";

    /**
     * Of the player's new connections since it was prepared, the oldest one still in its name's lookup or still connecting after
     * minMs, e.g. "DNS 9752 ms", "connect 5003 ms": null for none. A stall whose loads hang there is the network's, not the client's
     * (QYZPW0FN #3: lookups still going after 20 s, no load error yet, and the stall switched the client). Only OkHttp's are told.
     */
    @Nullable
    public static synchronized String getStuckConnection(long minMs) {
        long now = sClock.now();
        Connection stuck = null;

        for (Connection connection : sConnections) {
            if (connection.startMs < sPreparedMs || connection.endMs >= 0 || connection.isCancelled || isConnected(connection)
                    || now - connection.startMs < minMs) {
                continue;
            }

            if (stuck == null || connection.startMs < stuck.startMs) {
                stuck = connection;
            }
        }

        if (stuck == null) {
            return null;
        }

        boolean isInLookup = stuck.isDnsStarted && stuck.dnsEndMs < 0;

        return (isInLookup ? "DNS " : STUCK_CONNECT) + (now - stuck.startMs) + " ms";
    }

    /**
     * Of the player's new connections since it was prepared made for the load (see #describeLoad), how long the oldest one still
     * connecting past its lookup (its TLS handshake too) has been at it, when that's SLOW_CONNECT_RATIO times the device's usual connect
     * or more, minMs at least: e.g. a first packet lost, its resend a second away (14KKKM13: 41 of 181 connects took 1.1 s or 3.1 s where
     * the usual was 60-90 ms). With the usual connect not known yet (see getUsualConnectMs), UNKNOWN_USUAL_LATE_MS. LOST_SYN_MS at most
     * while its one address hasn't answered at all. -1 for none.
     */
    public static long getLateConnectMs(@Nullable Loader.Loadable loadable, long minMs) {
        return getLateConnectMs(loadable, minMs, Long.MIN_VALUE);
    }

    /**
     * Of the load's connections made at sinceMs or after (in the clock's time, e.g. a try sent again's own, see the app's
     * SabrInitRetryDataSource), as #getLateConnectMs
     */
    public static synchronized long getLateConnectMs(@Nullable Loader.Loadable loadable, long minMs, long sinceMs) {
        String load = describeLoad(loadable);

        if (load == null) {
            return -1;
        }

        long now = sClock.now();
        long lateMs = getLateLimitMs(minMs);
        long result = -1;

        for (Connection connection : sConnections) {
            if (connection.startMs < sPreparedMs || connection.startMs < sinceMs || connection.endMs >= 0 || connection.isCancelled
                    || isConnected(connection)
                    || !load.equals(connection.load) || connection.isDnsStarted && connection.dnsEndMs < 0 || connection.attempts.isEmpty()) {
                continue;
            }

            // From its first address tried, as the usual connect is counted (see #onMediaConnect): its lookup isn't its connect, and a
            // slow one made a connect just begun late
            long connectingMs = now - connection.attempts.get(0).startMs;

            // With another address beside it (see OkHttp's fast fallback), which of them got to its TLS handshake isn't told
            boolean isUnanswered = connection.attempts.size() == 1 && connection.attempts.get(0).tlsStartMs < 0;

            if (connectingMs >= (isUnanswered ? Math.min(lateMs, Math.max(minMs, LOST_SYN_MS)) : lateMs)) {
                result = Math.max(result, connectingMs);
            }
        }

        return result;
    }

    /**
     * How long a connect goes on before it's late (see #getLateConnectMs): SLOW_CONNECT_RATIO times the device's usual one, minMs at
     * least; UNKNOWN_USUAL_LATE_MS, minMs at least, while the usual one isn't known
     */
    private static long getLateLimitMs(long minMs) {
        long usualMs = getUsualConnectMs();

        return Math.max(minMs, usualMs >= 0 ? usualMs * SLOW_CONNECT_RATIO : UNKNOWN_USUAL_LATE_MS);
    }

    /**
     * The device's usual connect to a media server (see #getUsualConnectMs), -1 when not known yet
     */
    public static synchronized long getUsualMediaConnectMs() {
        return getUsualConnectMs();
    }

    /**
     * Of the load's requests made at sinceMs or after (in the clock's time): one has its connection, made for it, reused, or the
     * engine's own (Cronet tells none), as far as is known. False while all of its new ones still connect: the network's, not a
     * server that doesn't answer.
     */
    public static synchronized boolean isOwnConnectionMade(@Nullable Loader.Loadable loadable, long sinceMs) {
        String load = describeLoad(loadable);
        boolean hasOwn = false;

        for (Connection connection : sConnections) {
            if (load == null || connection.startMs < sinceMs || connection.startMs < sPreparedMs || !load.equals(connection.load)) {
                continue;
            }

            if (isConnected(connection)) {
                return true;
            }

            hasOwn = true;
        }

        return !hasOwn;
    }

    /**
     * Of the load's requests made at sinceMs or after (in the clock's time): one has its connection, or found none in the pool and makes
     * its own (its name's lookup began). Told by OkHttp alone.
     */
    public static synchronized boolean isOwnConnectionBegun(@Nullable Loader.Loadable loadable, long sinceMs) {
        String load = describeLoad(loadable);

        return load != null && (hasOfLoad(sConnections, load, sinceMs) || isRequestSent(load, sinceMs));
    }

    private static boolean hasOfLoad(ArrayDeque<Connection> connections, String load, long sinceMs) {
        for (Connection connection : connections) {
            if (connection.startMs >= sinceMs && load.equals(connection.load)) {
                return true;
            }
        }

        return false;
    }

    /**
     * On whichever connection it took: one from the pool isn't among the new ones
     */
    private static boolean isRequestSent(String load, long sinceMs) {
        for (TimedRequest response : sResponses) {
            if (response.startMs >= sinceMs && load.equals(response.load)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Of a request whose first try wasn't sent again before its wait ended (see the app's SabrInitRetryDataSource), why its connection
     * didn't make it: e.g. "its connection made in 84 ms, no answer", "its connect 900 ms, under the late 1000 ms (usual not known yet:
     * 3 of 5 connects)", "no new connection of its own (reused, or the engine's own)". 07GRPCHC 7h-qPDLZfNk and KPPJA1QV 17:25:31: both
     * inits' connects were stuck and sent again only at 2.5 s, and the record didn't say why; fewer than MIN_USUAL_CONNECTS had been
     * counted (spare connections weren't then, see #onSpareConnect). Null for no load known.
     *
     * @param sinceMs when the first try was made, in the clock's time
     */
    @Nullable
    public static synchronized String describeOwnConnect(@Nullable Loader.Loadable loadable, long sinceMs) {
        String load = describeLoad(loadable);

        if (load == null) {
            return null;
        }

        Connection own = null;

        for (Connection connection : sConnections) {
            if (connection.startMs >= sinceMs && connection.startMs >= sPreparedMs && load.equals(connection.load)
                    && !connection.attempts.isEmpty() && (own == null || connection.startMs < own.startMs)) {
                own = connection;
            }
        }

        if (own == null) {
            return "no new connection of its own (reused, or the engine's own)";
        }

        long connectStartMs = own.attempts.get(0).startMs;

        for (Attempt attempt : own.attempts) {
            if (attempt.endMs >= 0 && attempt.failure == null) {
                return "its connection made in " + (attempt.endMs - connectStartMs) + " ms, no answer";
            }
        }

        long now = sClock.now();
        long usualMs = getUsualConnectMs();
        String limit = "under the late " + getLateLimitMs(0) + " ms" + (usualMs >= 0 ? "" : " (usual not known yet: "
                + sMediaConnects.size() + " of " + MIN_USUAL_CONNECTS + " connects)");

        return own.endMs >= 0 ? "its connect ended unconnected" : "its connect " + (now - connectStartMs) + " ms, " + limit;
    }

    /**
     * The new connections the load's requests made since (in the clock's time), e.g. "DNS 2 ms, IPv4 TLS failed after 685 ms", one after
     * the other for several. Null for none: one of the pool, or the engine's own.
     *
     * @param load as #describeLoad tells it, e.g. "video chunk"
     */
    @Nullable
    static synchronized String describeConnects(@Nullable String load, long sinceMs) {
        if (load == null) {
            return null;
        }

        List<String> connects = new ArrayList<>(2);

        for (Connection connection : sConnections) {
            if (connection.startMs >= sinceMs && load.equals(connection.load)) {
                String connect = connection.describe(connection.endMs < 0, -1);

                if (connect != null && connect.startsWith(load + ", ")) {
                    connects.add(connect.substring(load.length() + 2));
                }
            }
        }

        return !connects.isEmpty() ? TextUtils.join("; ", connects) : null;
    }

    /**
     * Of the player's new connections since it was prepared, the oldest one still connecting (its TLS handshake too, not its lookup) after
     * minMs, as the user is told of it: e.g. "timed out (rr1---sn-a.googlevideo.com)". Null for none, or its host not known.
     */
    @Nullable
    public static synchronized String describeStuckConnect(long minMs) {
        long now = sClock.now();
        Connection stuck = null;

        for (Connection connection : sConnections) {
            if (connection.startMs < sPreparedMs || connection.endMs >= 0 || connection.isCancelled || isConnected(connection)
                    || now - connection.startMs < minMs || connection.host == null || connection.isDnsStarted && connection.dnsEndMs < 0) {
                continue;
            }

            if (stuck == null || connection.startMs < stuck.startMs) {
                stuck = connection;
            }
        }

        return stuck != null ? RetrofitHelper.withHost(ConnectionErrors.TIMED_OUT, stuck.host) : null;
    }

    /**
     * Of the player's new connections since it was prepared, an address that timed out connecting (its TLS handshake too), or a
     * connection still connecting past its lookup after minMs: a network that lets no connect through to the server (e.g. TLS to the
     * media servers filtered), which every client streams from. Not a reset nor a refusal: a host's, which another client may not ask
     * (V6Q9HA5D #3-#5).
     */
    public static synchronized boolean hasConnectTimeout(long minMs) {
        long now = sClock.now();

        for (Connection connection : sConnections) {
            // One that connected after an address timed out (e.g. IPv6 broken, IPv4 then) got through
            if (connection.startMs < sPreparedMs || connection.isCancelled || isConnected(connection)) {
                continue;
            }

            for (Attempt attempt : connection.attempts) {
                if (ConnectionErrors.TIMED_OUT.equals(attempt.failure)) {
                    return true;
                }
            }

            if (connection.endMs < 0 && !(connection.isDnsStarted && connection.dnsEndMs < 0)
                    && !connection.attempts.isEmpty() && now - connection.startMs >= minMs) {
                return true;
            }
        }

        return false;
    }

    private static boolean isConnected(Connection connection) {
        for (Attempt attempt : connection.attempts) {
            if (attempt.endMs >= 0 && attempt.failure == null) {
                return true;
            }
        }

        return false;
    }

    /**
     * It ended in its lookup: the name didn't resolve (OkHttp tells no end of a lookup that fails)
     */
    private static boolean isLookupFailed(Connection connection) {
        return connection.endMs >= 0 && !connection.isCancelled && connection.isDnsStarted && connection.dnsEndMs < 0;
    }

    /**
     * Its lookup has gone on this long with no answer: the name doesn't resolve, and the resolver hasn't said so yet. Going on, it told
     * nothing (QYZPW0FN: a reload's connections were at "DNS, still going" for 9.7 s when it was given up; the stall 26 s later, #3,
     * went by "unknown" and switched the client on a network that was down, and www.youtube.com didn't resolve 21 s after that).
     */
    private static boolean isLookupStuck(Connection connection, long nowMs) {
        return connection.endMs < 0 && connection.isDnsStarted && connection.dnsEndMs < 0
                && nowMs - connection.startMs >= LOOKUP_STUCK_MS;
    }

    /**
     * It ended, each address the lookup gave tried and failed (not cancelled): none answers
     */
    private static boolean isEveryAddressFailed(Connection connection) {
        if (connection.endMs < 0 || connection.isCancelled || connection.attempts.isEmpty()) {
            return false;
        }

        for (Attempt attempt : connection.attempts) {
            if (attempt.endMs < 0 || attempt.failure == null || FAILURE_CANCELLED.equals(attempt.failure)) {
                return false;
            }
        }

        return true;
    }

    @VisibleForTesting
    static synchronized Connection add(long startMs, long endMs, @Nullable String load) {
        Connection connection = new Connection(startMs, load);
        connection.endMs = endMs;
        sConnections.addLast(connection);

        if (sConnections.size() > MAX_CONNECTIONS) {
            sConnections.removeFirst();
        }

        return connection;
    }

    @VisibleForTesting
    static synchronized TimedRequest addResponse(long sentMs, long firstByteMs, @Nullable String load) {
        TimedRequest response = new TimedRequest(sentMs, firstByteMs, load);
        sResponses.addLast(response);

        if (sResponses.size() > MAX_RESPONSES) {
            sResponses.removeFirst();
        }

        return response;
    }

    /**
     * For the player's engines with no OkHttp client (the default one, Cronet): their connections and responses aren't told apart, a
     * request is timed whole, its open, from being made to its answer's headers. One that fails to open (e.g. a connect timeout) or is
     * cancelled ends then. Cronet tells where the time went once the request ended (see onRequestFinished).
     */
    public static DataSource timeOpenings(DataSource dataSource) {
        return new OpeningTimer(dataSource, false);
    }

    /**
     * For the default engine, which tells nothing of where a request's time went (Cronet tells it once the request ended, see
     * onRequestFinished): its server's name is looked up first, timed, and the rest is its connect and response, e.g. "DNS 412 ms,
     * connect and response 230 ms". The engine's own lookup then finds it cached. 6Z4EERJW, 4SQY5Z3J, HEA368GM, K7VGXXJ8 and C09YGXD5's
     * slow openings on the default engine couldn't be put down to the DNS or the server.
     */
    public static DataSource timeOpeningsWithLookup(DataSource dataSource) {
        return new OpeningTimer(dataSource, true);
    }

    private static synchronized void setOpeningTimings(TimedRequest opening, String timings) {
        opening.timings = timings;
    }

    private static final class OpeningTimer implements DataSource {
        private final DataSource mDataSource;
        /**
         * Of the request open, null for none (e.g. not a network one)
         */
        @Nullable
        private TimedRequest mOpening;

        /**
         * Its server's name is looked up first, timed (see #timeOpeningsWithLookup)
         */
        private final boolean mIsLookedUpFirst;

        OpeningTimer(DataSource dataSource, boolean isLookedUpFirst) {
            mDataSource = dataSource;
            mIsLookedUpFirst = isLookedUpFirst;
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
            mDataSource.addTransferListener(transferListener);
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            // Made on the thread of the load it's of
            // Out of the lock: the first one reads the networks kept (see MediaNetworks)
            String networkHistory = isNetwork(dataSpec) ? MediaNetworks.describe(dataSpec.uri.getHost()) : null;
            TimedRequest opening = isNetwork(dataSpec)
                    ? addOpening(sClock.now(), -1, describeLoad(Loader.getCurrentLoadable()), dataSpec.uri.toString(), networkHistory)
                    : null;
            mOpening = opening;
            IOException failure = null;
            // What the name was looked up to, when it isn't a public address (see describeAddressKind)
            String[] addressKind = new String[1];
            long lookupMs = opening != null && mIsLookedUpFirst ? lookUp(dataSpec.uri, addressKind) : -1;
            long openStartMs = sClock.now();

            if (lookupMs >= 0) {
                // Of a request before on this thread: this one's is its own
                DefaultHttpDataSource.takeLastConnectMs();
            }

            try {
                return mDataSource.open(dataSpec);
            } catch (IOException e) {
                // E.g. Cronet's connect timed out (S4PGCB6X #4)
                failure = e;
                throw e;
            } finally {
                if (opening != null) {
                    if (lookupMs >= 0) {
                        long openMs = sClock.now() - openStartMs;
                        // Its connect apart from the server's answer (see DefaultHttpDataSource#takeLastConnectMs), when told: DA5VWJ06,
                        // J6KE16NP and PEXG2QKG's slow openings couldn't be put down to the connection or the server
                        long connectMs = DefaultHttpDataSource.takeLastConnectMs();
                        String dns = addressKind[0] != null ? String.format(Locale.US, "DNS %d ms (%s)", lookupMs, addressKind[0])
                                : String.format(Locale.US, "DNS %d ms", lookupMs);
                        setOpeningTimings(opening, (connectMs >= 0 && connectMs <= openMs
                                ? String.format(Locale.US, "%s, connect %d ms, response %d ms", dns, connectMs, openMs - connectMs)
                                : String.format(Locale.US, "%s, connect and response %d ms", dns, openMs)) + describeTimeoutPhase(failure));

                        if (connectMs >= 0) {
                            // A slow path's: the requests after it wait longer for their answers (see AdaptiveReadTimeout)
                            AdaptiveReadTimeout.onConnected(connectMs);
                            // Counted against its server when it's several times the device's usual (see #takeSlowConnectMs)
                            onMediaConnect(dataSpec.uri.getHost(), connectMs, sClock.now());
                        }
                    }

                    end(opening, failure);
                }
            }
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) throws IOException {
            int read = mDataSource.read(buffer, offset, readLength);
            TimedRequest opening = mOpening;

            if (opening != null && read > 0) {
                opening.bodyBytes += read;
            }

            return read;
        }

        @Nullable
        @Override
        public Uri getUri() {
            return mDataSource.getUri();
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return mDataSource.getResponseHeaders();
        }

        @Override
        public void close() throws IOException {
            TimedRequest opening = mOpening;
            mOpening = null;

            try {
                mDataSource.close();
            } finally {
                if (opening != null) {
                    endBody(opening);
                }
            }
        }

        /**
         * How long the name's lookup took, -1 for none made: no host, or a request through a proxy, which looks the name up itself (a
         * network whose own lookups fail or hang, the proxy's reason, would wait for one before every request). One that fails is the
         * request's to fail on its own.
         */
        private static long lookUp(Uri uri, String[] addressKind) {
            String host = uri.getHost();

            if (host == null || isProxied(uri)) {
                return -1;
            }

            long startMs = sClock.now();

            try {
                InetAddress[] addresses = InetAddress.getAllByName(host);
                addressKind[0] = addresses.length > 0 ? describeAddressKind(addresses[0]) : null;
            } catch (UnknownHostException | SecurityException e) {
                // The request fails on its own
            }

            return sClock.now() - startMs;
        }

        /**
         * Of the default engine's opening that timed out, where (see AdaptiveReadTimeout#getTimeoutPhase), e.g. ", timed out in its TLS
         * handshake": its rows said "connect and response 12083 ms" (YBVDMEDF #1-#2, 9SPH83NE), a connect that didn't answer and a
         * server that held its answer alike. Empty for none.
         */
        private static String describeTimeoutPhase(@Nullable IOException failure) {
            if (failure == null || !"timed out".equals(describeFailure(failure))) {
                return "";
            }

            String phase = AdaptiveReadTimeout.getTimeoutPhase(failure);

            return phase != null ? ", timed out in its " + phase : ", timed out waiting for its answer";
        }

        /**
         * The request goes through a proxy (e.g. the app's, see ProxyManager, or the system's): true when it can't be told
         */
        private static boolean isProxied(Uri uri) {
            try {
                ProxySelector selector = ProxySelector.getDefault();

                if (selector == null) {
                    return false;
                }

                for (Proxy proxy : selector.select(new URI(uri.toString()))) {
                    if (proxy.type() != Proxy.Type.DIRECT) {
                        return true;
                    }
                }

                return false;
            } catch (URISyntaxException | RuntimeException e) {
                return true;
            }
        }

        /**
         * A file or an asset isn't a request
         */
        private static boolean isNetwork(DataSpec dataSpec) {
            String scheme = dataSpec.uri.getScheme();

            return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        }
    }

    /**
     * @param url what it asks for, null for not known
     */
    @VisibleForTesting
    static TimedRequest addOpening(long madeMs, long headersMs, @Nullable String load, @Nullable String url) {
        return addOpening(madeMs, headersMs, load, url, null);
    }

    /**
     * @param networkHistory what its server's media network did before, e.g. "network failed 6 min ago" (see MediaNetworks), null for
     *                       nothing kept
     */
    static synchronized TimedRequest addOpening(long madeMs, long headersMs, @Nullable String load, @Nullable String url,
                                                @Nullable String networkHistory) {
        TimedRequest opening = new TimedRequest(madeMs, headersMs, load, url);
        opening.networkHistory = networkHistory;
        sOpenings.addLast(opening);

        if (sOpenings.size() > MAX_RESPONSES) {
            sOpenings.removeFirst();
        }

        return opening;
    }

    /**
     * A request of Cronet's ended (see CronetManager#setRequestFinishedListener in SharedModules), on its listener's thread: its
     * opening says where its time went, as OkHttp's connect rows do (WVE7ZKDD 11-24 01:57:39: both init chunks' openings took 5.08 s,
     * and nothing told the lookup from the connect or the server; NVHZS7YS: 0.47-0.72 s each). Told once the request ended, its body
     * read: an opening whose request still loads has none yet. The API's requests on the engine are none of the openings.
     */
    public static void onRequestFinished(RequestFinishedInfo info) {
        RequestFinishedInfo.Metrics metrics = info.getMetrics();
        String url = info.getUrl();

        if (metrics == null || url == null) {
            return;
        }

        UrlResponseInfo response = info.getResponseInfo();
        // A lookup made keeps its name's recency (see HostRecency), told when it was slow
        long dnsMs = metrics.getSocketReused() ? -1 : between(metrics.getDnsStart(), metrics.getDnsEnd());
        String recency = dnsMs >= 0 ? HostRecency.onLookup(Uri.parse(url).getHost()) : null;
        String timings = describeTimings(metrics, response != null ? response.getNegotiatedProtocol() : null,
                dnsMs >= HOST_RECENCY_DNS_MS ? recency : null);
        // A failed one: why, and whether it was QUIC's (see describeCronetFailure)
        String failure = info.getException() != null ? describeCronetFailure(info.getException()) : null;

        if (failure != null) {
            timings = timings != null ? timings + ", " + failure : failure;
        }

        // A new connection of its own, connected: counted against its server when it's several times the device's usual (see
        // #takeSlowConnectMs). Told once the request ended: its stream's next request takes it.
        long connectMs = metrics.getSocketReused() ? -1 : between(metrics.getConnectStart(), metrics.getConnectEnd());

        if (connectMs >= 0) {
            onMediaConnect(Uri.parse(url).getHost(), connectMs, sClock.now());
        }

        Date madeAt = metrics.getRequestStart();

        if (timings != null) {
            // Its metrics are dates: on the clock, as the openings are
            setTimings(url, madeAt != null ? sClock.now() - (sWallClock.now() - madeAt.getTime()) : -1, timings);
        }
    }

    /**
     * E.g. "DNS 2 ms, connect 70 ms (TLS 45 ms), h2, response 230 ms", "reused, h3, response 412 ms", "DNS 3 ms, connect" (one that
     * didn't connect). Cronet's connect has the TLS handshake in it. The response is from the request being sent to its answer's
     * headers: the server's wait and a round trip. Null for nothing known.
     *
     * @param protocol the one it agreed on with the server, e.g. h2, h3, http/1.1; "unknown" or empty when Cronet doesn't know it (see
     *                 UNKNOWN_PROTOCOL), null for none told
     */
    @VisibleForTesting
    @Nullable
    static String describeTimings(RequestFinishedInfo.Metrics metrics, @Nullable String protocol) {
        return describeTimings(metrics, protocol, null);
    }

    /**
     * @param hostRecency of its lookup, e.g. "host seen 2 h ago" (see HostRecency), null for none told
     */
    @VisibleForTesting
    @Nullable
    static String describeTimings(RequestFinishedInfo.Metrics metrics, @Nullable String protocol, @Nullable String hostRecency) {
        List<String> parts = new ArrayList<>(4);

        if (metrics.getSocketReused()) {
            parts.add("reused");
        } else {
            long dnsMs = between(metrics.getDnsStart(), metrics.getDnsEnd());

            if (dnsMs >= 0) {
                parts.add("DNS " + dnsMs + " ms");

                if (hostRecency != null) {
                    parts.add(hostRecency);
                }
            }

            if (metrics.getConnectStart() != null) {
                long connectMs = between(metrics.getConnectStart(), metrics.getConnectEnd());
                long tlsMs = between(metrics.getSslStart(), metrics.getSslEnd());

                // One that didn't connect: whether its TLS handshake began (ZCBK8EGT's openings said "timed out" only)
                parts.add(connectMs < 0 ? (metrics.getSslStart() != null ? "connect, TLS began" : "connect")
                        : tlsMs >= 0 ? "connect " + connectMs + " ms (TLS " + tlsMs + " ms)" : "connect " + connectMs + " ms");
            }
        }

        if (protocol != null) {
            parts.add(TextUtils.isEmpty(protocol) || "unknown".equals(protocol) ? UNKNOWN_PROTOCOL : protocol);
        }

        long responseMs = between(metrics.getSendingStart(), metrics.getResponseStart());

        if (responseMs >= 0) {
            parts.add("response " + responseMs + " ms");
        }

        return parts.isEmpty() ? null : TextUtils.join(", ", parts);
    }

    /**
     * Of a request of Cronet's that failed, e.g. "failed: refused", "failed: QUIC protocol error": a network that blocks QUIC fails
     * Cronet's QUIC requests and not the others' TCP ones, and its openings said only "timed out" (ZCBK8EGT, N3DNK9GZ #1-#3). Cronet
     * doesn't tell the address of a request that failed.
     */
    @VisibleForTesting
    static String describeCronetFailure(CronetException exception) {
        if (exception instanceof QuicException) {
            String connection = ConnectionErrors.describe(exception);
            return "failed: QUIC" + (connection != null ? " " + connection : " protocol error");
        }

        if (exception instanceof NetworkException) {
            String connection = ConnectionErrors.describe(exception);
            return "failed: " + (connection != null ? connection : "error " + ((NetworkException) exception).getErrorCode());
        }

        return "failed: " + exception.getClass().getSimpleName();
    }

    /**
     * Cronet's "unknown" or empty negotiated protocol (e.g. no ALPN, so HTTP/1.1): kept, not dropped. None of N888ND4C's 476 openings
     * told a protocol, 334 of them on a new connection, so whether HTTP/1.1 lost its connection after each SABR answer couldn't be told.
     */
    @VisibleForTesting
    static final String UNKNOWN_PROTOCOL = "protocol unknown";

    /**
     * -1 for one of them not known
     */
    private static long between(@Nullable Date from, @Nullable Date to) {
        return from != null && to != null ? Math.max(0, to.getTime() - from.getTime()) : -1;
    }

    /**
     * To the opening of the URL made nearest the time, that has none yet
     *
     * @param madeMs when the request was made, in the clock's time, -1 for not known: the oldest one then
     */
    @VisibleForTesting
    static synchronized void setTimings(String url, long madeMs, String timings) {
        TimedRequest match = null;

        for (TimedRequest opening : sOpenings) {
            if (opening.timings != null || !url.equals(opening.url)) {
                continue;
            }

            if (madeMs < 0) {
                match = opening;
                break;
            }

            long offMs = Math.abs(opening.startMs - madeMs);

            if (offMs <= MAX_OPENING_MATCH_MS && (match == null || offMs < Math.abs(match.startMs - madeMs))) {
                match = opening;
            }
        }

        if (match != null) {
            match.timings = timings;
        }
    }

    /**
     * @param failure why its answer didn't come, null for one that did
     */
    private static synchronized void end(TimedRequest request, @Nullable IOException failure) {
        request.endMs = sClock.now();
        request.failure = failure != null ? describeFailure(failure) : null;
    }

    private static synchronized void endBody(TimedRequest request) {
        if (request.bodyEndMs < 0) {
            request.bodyEndMs = sClock.now();
        }
    }

    private static synchronized void end(Connection connection) {
        connection.endMs = sClock.now();
    }

    private static synchronized void setCancelled(Connection connection) {
        connection.isCancelled = true;
    }

    private static synchronized void setHost(Connection connection, String host, @Nullable String networkHistory) {
        connection.host = host;
        connection.networkHistory = networkHistory;
    }

    private static synchronized void setProtocol(Connection connection, @Nullable Protocol protocol) {
        connection.protocol = protocol;
    }

    private static synchronized void startDns(Connection connection) {
        connection.isDnsStarted = true;
    }

    /**
     * @param recency when its name was looked up before (see HostRecency), told on a slow lookup's row; null for not known
     */
    private static synchronized void endDns(Connection connection, @Nullable String recency) {
        connection.dnsEndMs = sClock.now();
        connection.hostRecency = connection.dnsEndMs - connection.startMs >= HOST_RECENCY_DNS_MS ? recency : null;
    }

    private static synchronized void startAttempt(Connection connection, InetSocketAddress address) {
        connection.attempts.add(new Attempt(address, familyOf(address), sClock.now()));
    }

    /**
     * To the address going, when it's the only one: with several, which one's TCP connect won isn't told (OkHttp cancels the others
     * then, and may tell their end after)
     */
    private static synchronized void startTls(Connection connection, boolean isLongLimit) {
        Attempt going = null;

        for (Attempt attempt : connection.attempts) {
            if (attempt.endMs < 0) {
                if (going != null) {
                    return;
                }

                going = attempt;
            }
        }

        if (going != null) {
            going.tlsStartMs = sClock.now();
            going.isTlsLongLimit = isLongLimit;
        }
    }

    /**
     * Its call took a connection from the pool: it ends now, the addresses still going given up on (OkHttp cancels them)
     */
    private static synchronized void endPooled(Connection connection, @Nullable Protocol protocol) {
        long nowMs = sClock.now();
        connection.isPooled = true;
        connection.protocol = protocol;
        connection.endMs = nowMs;

        for (Attempt attempt : connection.attempts) {
            if (attempt.endMs < 0) {
                attempt.endMs = nowMs;
                attempt.failure = FAILURE_CANCELLED;
            }
        }
    }

    /**
     * Ends the last attempt going to the address. One that connected ends the others going: OkHttp cancels them, and may tell their
     * end only after this one's.
     *
     * @param failure why it didn't connect, e.g. "timed out", null for one that did
     */
    private static synchronized void endAttempt(Connection connection, InetSocketAddress address, @Nullable String failure) {
        long nowMs = sClock.now();

        for (int i = connection.attempts.size() - 1; i >= 0; i--) {
            Attempt attempt = connection.attempts.get(i);

            if (attempt.endMs < 0 && attempt.address.equals(address)) {
                attempt.endMs = nowMs;
                attempt.failure = failure;
                break;
            }
        }

        if (failure != null) {
            return;
        }

        for (Attempt attempt : connection.attempts) {
            if (attempt.endMs < 0) {
                attempt.endMs = nowMs;
                attempt.failure = FAILURE_CANCELLED;
            }
        }
    }

    /**
     * IPv4 or IPv6, "address" for one not resolved (e.g. behind a proxy), with its kind when it isn't a public one (see
     * describeAddressKind), e.g. "IPv4 loopback"
     */
    private static String familyOf(InetSocketAddress socketAddress) {
        InetAddress address = socketAddress.getAddress();
        String family = address instanceof Inet6Address ? "IPv6" : address instanceof Inet4Address ? "IPv4" : "address";
        String kind = address != null ? describeAddressKind(address) : null;

        return kind != null ? family + " " + kind : family;
    }

    /**
     * Of an address that isn't a public one, what it is, e.g. "loopback": a server's name looked up to it is the network's DNS answering
     * for the server (a filter's sinkhole), not the server refusing. N3DNK9GZ #6: redirector.googlevideo.com resolved to localhost, and
     * its requests were refused 5 times over 46 s; #1-#3, Cronet's openings refused in 4-24 ms, couldn't be told apart. Null for a
     * public one.
     */
    @Nullable
    static String describeAddressKind(InetAddress address) {
        if (address.isLoopbackAddress()) {
            return "loopback";
        }

        if (address.isAnyLocalAddress()) {
            return "unspecified";
        }

        if (address.isLinkLocalAddress()) {
            return "link-local";
        }

        // fc00::/7, IPv6's private range, isn't site-local to Java
        if (address.isSiteLocalAddress() || address instanceof Inet6Address && (address.getAddress()[0] & 0xfe) == 0xfc) {
            return "private";
        }

        return null;
    }

    /**
     * E.g. "timed out": the connect timeout (5 s, see OkHttpCommons) on an address that doesn't answer, or a response's read timeout.
     * Its causes too: an engine wraps it (e.g. Cronet's open in an OpenException).
     */
    private static String describeFailure(IOException ioe) {
        for (Throwable cause = ioe; cause != null && cause.getCause() != cause; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException) {
                return "timed out";
            }

            // The load was cancelled (e.g. by a seek): its thread was interrupted. Cronet's is a class of its own, not java.io's (EY23XNK9
            // 19:07:40, 19:07:54 and WVE7ZKDD 00:30:36: the openings a restore seek cancelled said "failed").
            if (cause instanceof InterruptedIOException || cause instanceof CronetDataSource.InterruptedIOException) {
                return FAILURE_CANCELLED;
            }

            if (cause instanceof NoRouteToHostException) {
                return "unreachable";
            }

            if (cause instanceof ConnectException) {
                return ConnectionErrors.describeConnect((ConnectException) cause);
            }

            // E.g. "Trust anchor for certification path not found": something else answered for the server
            if (cause instanceof SSLException) {
                return "TLS failed";
            }
        }

        String message = ioe.getMessage();

        // OkHttp closes the socket of an attempt it cancels ("Socket closed"), or stops one not started yet ("canceled"). Not a
        // handshake's "Connection closed by peer": the server ended that one.
        if ("canceled".equalsIgnoreCase(message)
                || ioe instanceof SocketException && ("Socket closed".equals(message) || "Socket is closed".equals(message))) {
            return FAILURE_CANCELLED;
        }

        return "failed";
    }

    /**
     * The ones between the times, cut to them, as stages of a start's buffering (in the clock's time). One still connecting is
     * what a stuck start waits for, so it's there too.
     */
    static synchronized List<VideoStart.Stage> take(long fromMs, long toMs) {
        List<VideoStart.Stage> result = new ArrayList<>();

        for (Connection connection : sConnections) {
            long startMs = Math.max(connection.startMs, fromMs);
            boolean isGoing = connection.endMs < 0;
            long endMs = isGoing ? toMs : Math.min(connection.endMs, toMs);

            if (endMs - startMs >= 1) {
                result.add(new VideoStart.Stage(VideoStarts.STAGE_CONNECT,
                        connection.describe(isGoing, FormatAttempts.getHostNumber(connection.host)), 1, startMs, endMs));
            }
        }

        addRequests(result, sResponses, VideoStarts.STAGE_RESPONSE, fromMs, toMs);
        addRequests(result, sOpenings, VideoStarts.STAGE_OPENING, fromMs, toMs);

        return result;
    }

    /**
     * The ones that waited long (see MIN_RESPONSE_MS), and the ones that failed: one cancelled isn't (e.g. a seek's), and says so when
     * it waited long
     */
    private static void addRequests(List<VideoStart.Stage> result, ArrayDeque<TimedRequest> requests, String name, long fromMs,
                                    long toMs) {
        for (TimedRequest request : requests) {
            // Made before, it's of the source before (e.g. the video before's)
            if (request.startMs < fromMs) {
                continue;
            }

            boolean isGoing = request.endMs < 0;
            long endMs = isGoing ? toMs : Math.min(request.endMs, toMs);
            boolean isFailed = !isGoing && request.failure != null && !FAILURE_CANCELLED.equals(request.failure);
            String held = describeHeldBody(request, toMs);

            if (endMs - request.startMs >= MIN_RESPONSE_MS || isFailed && endMs >= request.startMs || held != null) {
                // Of an opening: its server's number among the video's, as a connection's row has (CVA62TES, Z16EV9TS: Cronet's
                // "chunk, timed out" rows didn't say on which server). A response's connection has a row of its own. One that failed or
                // still waits names its server too, as the errors do: C07Y4AGE's starts at 02:14:01 and 06:17:52 hung 12 s on "server 1",
                // and nothing said which host, nor whether the hedge's went to the same one.
                String host = request.url != null ? Uri.parse(request.url).getHost() : null;
                String detail = describeRequest(request.load, FormatAttempts.getHostNumber(host), isFailed || isGoing ? host : null,
                        request.networkHistory, request.timings, isGoing, isGoing ? null : request.failure);
                result.add(new VideoStart.Stage(name, held == null ? detail : detail != null ? detail + ", " + held : held, 1,
                        request.startMs, held != null ? Math.min(request.bodyEndMs, toMs) : endMs));
            }
        }
    }

    /**
     * Of an opening answered at once whose body came slowly and small: the server held its answer back after its headers. E.g. "then
     * 6.8 s for 1 KB". R705SP2G lqzm0iXmk14: a SABR video init took 6.9 s for 1 KB, twice, and no row said where, its headers being under
     * MIN_RESPONSE_MS. Null for one that isn't (a media chunk's body is big, and as slow as the connection).
     */
    @Nullable
    private static String describeHeldBody(TimedRequest request, long toMs) {
        if (request.endMs < 0 || request.bodyEndMs < 0 || request.bodyEndMs > toMs || request.bodyBytes > HELD_BODY_MAX_BYTES) {
            return null;
        }

        long bodyMs = request.bodyEndMs - request.endMs;

        if (bodyMs < HELD_BODY_MS) {
            return null;
        }

        return String.format(Locale.US, "then %.1f s for %s", bodyMs / 1_000f, VideoStarts.formatBytes(request.bodyBytes));
    }

    /**
     * E.g. "audio init chunk", "audio init chunk, still going", "video chunk, timed out", "video chunk, cancelled", "still going" (its
     * load not known), "audio init chunk, DNS 2 ms, connect 70 ms (TLS 45 ms), h2, response 230 ms" (Cronet's), "video chunk, server 2,
     * timed out". Null for nothing known.
     *
     * @param hostNumber of its server among the video's (see FormatAttempts#getHostNumber), -1 for one not known
     * @param host its server's, after its number, e.g. "server 1 rr2---sn-p5qlsnd6.googlevideo.com"; null to leave it out. Not told
     *             without a number (not one of the video's servers).
     * @param networkHistory what its server's media network did before (see MediaNetworks), null for nothing kept
     * @param timings where its time went (see describeTimings), null for not known
     * @param failure why its answer didn't come, e.g. "timed out", null for one that came or waits
     */
    @Nullable
    private static String describeRequest(@Nullable String load, int hostNumber, @Nullable String host, @Nullable String networkHistory,
                                          @Nullable String timings, boolean isGoing, @Nullable String failure) {
        List<String> parts = new ArrayList<>(5);

        if (load != null) {
            parts.add(load);
        }

        if (hostNumber > 0) {
            parts.add("server " + hostNumber + (host != null ? " " + host : ""));
        }

        if (networkHistory != null) {
            parts.add(networkHistory);
        }

        if (timings != null) {
            parts.add(timings);
        }

        String state = isGoing ? VideoStarts.DETAIL_GOING : failure;

        if (state != null) {
            parts.add(state);
        }

        return parts.isEmpty() ? null : TextUtils.join(", ", parts);
    }

    /**
     * Which of the player's loads a request is of, e.g. "video init chunk", "audio chunk", "subtitle chunk", "manifest": told by its
     * loader's thread, which it's made on (see Loader#getCurrentLoadable). Null for a request made elsewhere (e.g. on a prefetch's
     * thread) or of another load (e.g. a progressive stream's, whose one request is all of it). Of the requests in flight too (see
     * LoadsInFlight).
     */
    @Nullable
    public static String describeLoad(@Nullable Loader.Loadable loadable) {
        // A side-loaded file (see SingleSampleMediaSource): the app's are the subtitles'
        if (loadable != null && SINGLE_SAMPLE_LOADABLE.equals(loadable.getClass().getName())) {
            return LOAD_SUBTITLE;
        }

        if (loadable instanceof Chunk) {
            Chunk chunk = (Chunk) loadable;
            String kind = chunk.type == C.DATA_TYPE_MEDIA_INITIALIZATION ? LOAD_INIT_CHUNK : LOAD_CHUNK;
            String track = trackOf(chunk.trackFormat);

            return track != null ? track + " " + kind : kind;
        }

        return loadable instanceof ParsingLoadable ? LOAD_MANIFEST : null;
    }

    /**
     * "video", "audio", "subtitle", null for one not known (e.g. a muxed stream's)
     */
    @Nullable
    private static String trackOf(@Nullable Format format) {
        if (format == null) {
            return null;
        }

        int trackType = MimeTypes.getTrackType(format.sampleMimeType);

        if (trackType == C.TRACK_TYPE_UNKNOWN) {
            trackType = MimeTypes.getTrackType(format.containerMimeType);
        }

        switch (trackType) {
            case C.TRACK_TYPE_VIDEO:
                return TRACK_VIDEO;
            case C.TRACK_TYPE_AUDIO:
                return "audio";
            case C.TRACK_TYPE_TEXT:
                return TRACK_SUBTITLE;
            default:
                return null;
        }
    }

    /**
     * Also for the error fixer's tests, in another package
     */
    @VisibleForTesting
    public static synchronized void resetForTesting() {
        sPreparedMs = -1;
        sMediaConnects.clear();
        sSlowNetworks.clear();
        sFirstMediaConnectMs = -1;
        sSlowConnect = null;
        sToldSlowConnect = null;
        sConnections.clear();
        sResponses.clear();
        sOpenings.clear();
        sWallClock = System::currentTimeMillis;
    }
}
