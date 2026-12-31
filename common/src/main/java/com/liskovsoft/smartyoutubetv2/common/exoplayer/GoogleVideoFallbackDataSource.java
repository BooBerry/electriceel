package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.google.android.exoplayer2.source.sabr.ValidatedNetwork;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource.HttpDataSourceException;
import com.google.android.exoplayer2.upstream.HttpDataSource.InvalidContentTypeException;
import com.google.android.exoplayer2.upstream.HttpDataSource.InvalidResponseCodeException;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.liskovsoft.sharedutils.mylogger.Log;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Asks a googlevideo host that doesn't answer on the hosts the YouTube app falls back to (see GoogleVideoFallback). For the DASH
 * requests: the SABR ones move with their manifest (see SabrCdnSelector), and the redirector can't take their POSTs.
 */
final class GoogleVideoFallbackDataSource implements DataSource {
    private static final String TAG = GoogleVideoFallbackDataSource.class.getSimpleName();
    private final DataSource mUpstream;
    private final GoogleVideoFallback mFallback = new GoogleVideoFallback();
    /**
     * Made for a request asked for again (see HedgedDataSource.HedgeFactory): its first request goes one host further on than a
     * fresh source's would (see GoogleVideoFallback#resolveNext), not to the one the first request waits on
     */
    private boolean mIsHedge;
    /**
     * Of one made for a request asked for again: the hosts its other tries wait on (see GoogleVideoFallback#resolveBeside), null when not
     * known
     */
    @Nullable
    private final List<String> mWaitedHosts;
    /**
     * Its media all exists: a server that answers HTTP 404 hasn't got it, and another may (see #isNotFound)
     */
    private final boolean mIsVod;
    /**
     * Read by the sources made beside it, on their request's thread
     */
    @Nullable
    private volatile String mRequestedUrl;
    private boolean mIsGet;

    private GoogleVideoFallbackDataSource(DataSource upstream, boolean isHedge, @Nullable List<String> waitedHosts, boolean isVod) {
        mUpstream = upstream;
        mIsHedge = isHedge;
        mWaitedHosts = waitedHosts;
        mIsVod = isVod;
    }

    static DataSource.Factory wrap(DataSource.Factory factory) {
        return new Factory(factory, false);
    }

    /**
     * Of a video's formats, not a live stream's: a server without the media is left too (see #isNotFound)
     */
    static DataSource.Factory wrapVod(DataSource.Factory factory) {
        return new Factory(factory, true);
    }

    /**
     * Its sources, and the ones a request asked for again opens on (see HedgedDataSource#createHedge)
     */
    private static final class Factory implements HedgedDataSource.HedgeFactory {
        private final DataSource.Factory mUpstream;
        private final boolean mIsVod;

        Factory(DataSource.Factory upstream, boolean isVod) {
            mUpstream = upstream;
            mIsVod = isVod;
        }

        @Override
        public DataSource createDataSource() {
            return new GoogleVideoFallbackDataSource(mUpstream.createDataSource(), false, null, mIsVod);
        }

        @Override
        public DataSource createHedgeDataSource() {
            return new GoogleVideoFallbackDataSource(mUpstream.createDataSource(), true, null, mIsVod);
        }

        @Override
        public DataSource createHedgeDataSource(List<DataSource> opening) {
            List<String> waitedHosts = new ArrayList<>(opening.size());

            for (DataSource source : opening) {
                String url = source instanceof GoogleVideoFallbackDataSource
                        ? ((GoogleVideoFallbackDataSource) source).mRequestedUrl : null;
                String host = GoogleVideoHosts.getHost(url);

                if (host != null) {
                    waitedHosts.add(host);
                }
            }

            return new GoogleVideoFallbackDataSource(mUpstream.createDataSource(), true, waitedHosts, mIsVod);
        }
    }

    @Override
    public void addTransferListener(TransferListener transferListener) {
        mUpstream.addTransferListener(transferListener);
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        String url = dataSpec.uri.toString();
        mIsGet = dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET;
        String requestedUrl = !mIsHedge ? mFallback.resolve(url, mIsGet)
                : mWaitedHosts != null ? mFallback.resolveBeside(url, mIsGet, mWaitedHosts) : mFallback.resolveNext(url, mIsGet);
        mRequestedUrl = requestedUrl;
        // Its next requests of the same media stay on that host (see GoogleVideoFallback#resolve)
        mIsHedge = false;
        DataSpec requested = requestedUrl.equals(url) ? dataSpec : dataSpec.withUri(Uri.parse(requestedUrl));

        try {
            long result = mUpstream.open(requested);
            Uri answeredUri = mUpstream.getUri();
            mFallback.onSuccess(answeredUri != null ? answeredUri.toString() : null);
            return result;
        } catch (IOException e) {
            if (isRedirectorRefusal(e, requestedUrl)) {
                // No server answered, as the player's policy, the fixes and the user are told it
                IOException error = new HttpDataSourceException("The redirector named no media server: HTTP 403",
                        new NoRouteToHostException("HTTP 403"), requested, HttpDataSourceException.TYPE_OPEN);
                onError(error, true);
                throw error;
            }

            onError(e, true);

            if (isNotFound(e) && !mFallback.isEveryHostTried()) {
                // Asked again at once, of the next host: a 404 is the track's end to the player's policy (see
                // DashDefaultLoadErrorHandlingPolicy), and it's this server's only
                throw new HttpDataSourceException("HTTP 404", requested, HttpDataSourceException.TYPE_OPEN);
            }

            throw e;
        }
    }

    @Override
    public int read(byte[] buffer, int offset, int readLength) throws IOException {
        try {
            return mUpstream.read(buffer, offset, readLength);
        } catch (IOException e) {
            onError(e, false);
            throw e;
        }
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
        mUpstream.close();
    }

    /**
     * The server has no such media, where it exists: E4BHS0RP #14-#26, one server answered HTTP 404 for a video to the URLs of four
     * clients, each given up for it in turn, while another gave the other track at 12-15 Mbps.
     */
    private boolean isNotFound(IOException error) {
        return mIsVod && error instanceof InvalidResponseCodeException && ((InvalidResponseCodeException) error).responseCode == 404;
    }

    /**
     * The redirector itself refused the URL (HTTP 403, an HTML page of about 3 KB): it has no server to send it to, which says nothing of
     * the client. 1PN0ZWJH #3-#5, CYF8RXR1 #3, #4, DQ2EXGR6 #5-#7, HY7WB9M2 #18-#20: the video's own servers had timed out, and the
     * client was left, or the user's pick of it undone, for this answer. Not a video server's 403 (no body, text/plain), which the
     * redirector may have sent the request to: that one is the client's.
     */
    @VisibleForTesting
    static boolean isRedirectorRefusal(IOException error, String requestedUrl) {
        if (!(error instanceof InvalidResponseCodeException) || ((InvalidResponseCodeException) error).responseCode != 403) {
            return false;
        }

        InvalidResponseCodeException refusal = (InvalidResponseCodeException) error;
        String answeredUrl = refusal.answeredUri != null ? refusal.answeredUri.toString() : requestedUrl;

        if (!GoogleVideoHosts.isRedirector(answeredUrl)) {
            return false;
        }

        for (Map.Entry<String, List<String>> header : refusal.headerFields.entrySet()) {
            if ("Content-Type".equalsIgnoreCase(header.getKey()) && header.getValue() != null && !header.getValue().isEmpty()) {
                return header.getValue().get(0).startsWith("text/html");
            }
        }

        return false;
    }

    private void onError(IOException error, boolean isOpen) {
        String requestedUrl = mRequestedUrl;

        if (requestedUrl == null || Thread.currentThread().isInterrupted() || !isNotFound(error) && !isHostFailure(error, isOpen)) {
            return;
        }

        if (!ValidatedNetwork.isAvailable()) {
            // Offline: the failure says nothing about the host, don't leave it or mark its network failed
            Log.w(TAG, "No validated network, keeping the media host");
            return;
        }

        if (isNotFound(error)) {
            // New formats' streams don't start there again
            Uri answeredUri = ((InvalidResponseCodeException) error).answeredUri;
            GoogleVideoHosts.markNetworkAvoided(answeredUri != null ? answeredUri.toString() : requestedUrl);
        }

        // A timeout, or the server's own failure (see isServerError, isNotFound): left at once
        String nextUrl = mFallback.onHostFailure(requestedUrl, hasCause(error, SocketTimeoutException.class) || isServerError(error)
                || isNotFound(error), mIsGet);

        if (nextUrl != null) {
            Log.w(TAG, "Media host %s didn't answer, the next request goes to %s", Uri.parse(requestedUrl).getHost(),
                    Uri.parse(nextUrl).getHost());
        }
    }

    /**
     * No answer from the host: no connection (refused, no route, unknown host, timed out), or none in the read timeout. Or its own
     * failure to serve the request, an HTTP 5xx (see isServerError). Not another answer it gave (e.g. a 403: every host refuses the
     * same URL), nor a load cancelled (the loader interrupts its thread).
     */
    @VisibleForTesting
    static boolean isHostFailure(IOException error, boolean isOpen) {
        if (isServerError(error)) {
            return true;
        }

        if (!(error instanceof HttpDataSourceException)
                || error instanceof InvalidResponseCodeException
                || error instanceof InvalidContentTypeException) {
            return false;
        }

        if (hasCause(error, SocketTimeoutException.class)) {
            return true;
        }

        return isOpen && !hasCause(error, InterruptedIOException.class);
    }

    /**
     * The server answered it couldn't serve the request (HTTP 5xx, e.g. 503): the node failed to get the media, and another one may
     * have it. Q8RKTFP7 #2-#4: a video's audio answered 503 after 7.8 s, the same server was asked again, the same, and it played from
     * the redirector's server once two more requests had timed out; JAWT8HYC #4: a 503 on a video segment, then three timeouts of
     * 12, 22 and 33 s on the server that gave it.
     */
    private static boolean isServerError(IOException error) {
        if (!(error instanceof InvalidResponseCodeException)) {
            return false;
        }

        int code = ((InvalidResponseCodeException) error).responseCode;

        return code >= 500 && code < 600;
    }

    private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }

        return false;
    }
}
