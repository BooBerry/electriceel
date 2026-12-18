package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.source.sabr.SabrLiveHeadProtocol;
import com.google.android.exoplayer2.source.sabr.parser.misc.Utils;
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.youtubeapi.videoinfo.SabrLiveHead;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * A live stream's head over SABR, for one whose formats have no URLs (see SabrLiveHead, SabrLiveHeadProtocol): on the app's OkHttp
 * client (its DNS and IPv6 settings), the connection closed once the live metadata is read
 */
public final class SabrLiveHeadFetcher implements SabrLiveHead.Source {
    private static final String TAG = SabrLiveHeadFetcher.class.getSimpleName();
    private static final MediaType PROTOBUF = MediaType.parse("application/x-protobuf");
    private static final int MAX_REDIRECTS = 2;

    public static void install() {
        SabrLiveHead.setSource(new SabrLiveHeadFetcher());
    }

    @Nullable
    @Override
    public SabrLiveHead fetch(String serverAbrStreamingUrl, String videoPlaybackUstreamerConfig, @Nullable String poToken,
                              MediaItemFormatInfo.ClientInfo clientInfo, SabrLiveHead.Format audio,
                              @Nullable SabrLiveHead.Format video, long timeoutMs) throws IOException {
        return fetch(serverAbrStreamingUrl, videoPlaybackUstreamerConfig, poToken, clientInfo, audio, video, timeoutMs, null);
    }

    /**
     * Each request tells the probe what it's at (its name's lookup, its connect, its TLS handshake, the wait for the answer…) and how
     * to stop it: the probe waits on another thread, and gives up at its limit whatever the request is stuck in (see
     * SabrLiveHead.Progress). The call's own timeout cancels it, which a name lookup that hangs doesn't hear: CVA62TES's 2.5 s try
     * came back after 21.1 s.
     */
    @Nullable
    @Override
    public SabrLiveHead fetch(String serverAbrStreamingUrl, String videoPlaybackUstreamerConfig, @Nullable String poToken,
                              MediaItemFormatInfo.ClientInfo clientInfo, SabrLiveHead.Format audio,
                              @Nullable SabrLiveHead.Format video, long timeoutMs, @Nullable SabrLiveHead.Progress progress)
            throws IOException {
        byte[] body = SabrLiveHeadProtocol.createRequestBody(videoPlaybackUstreamerConfig, poToken, clientInfo, audio, video);
        // The redirects within the same time: each request gets what's left of it
        long deadlineMs = SystemClock.elapsedRealtime() + timeoutMs;
        String url = serverAbrStreamingUrl;

        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            long leftMs = deadlineMs - SystemClock.elapsedRealtime();

            if (leftMs <= 0) {
                throw new InterruptedIOException("timeout, after " + i + " redirects");
            }

            if (progress != null && progress.isCancelled()) {
                throw new IOException("Canceled");
            }

            Request request = new Request.Builder()
                    .url(Utils.updateQuery(url, "rn", 0))
                    .header("User-Agent", DefaultHeaders.APP_USER_AGENT)
                    .header("Accept", "application/vnd.yt-ump")
                    .post(RequestBody.create(body, PROTOBUF))
                    .build();
            OkHttpClient.Builder builder = OkHttpManager.instance().getClient().newBuilder()
                    .callTimeout(leftMs, TimeUnit.MILLISECONDS);

            if (progress != null) {
                builder.eventListener(new ProgressListener(progress, request.url().host()));
            }

            Call call = builder.build().newCall(request);

            if (progress != null) {
                progress.setCancel(call::cancel);
            }

            try (Response response = call.execute()) {
                ResponseBody responseBody = response.body();

                if (!response.isSuccessful() || responseBody == null) {
                    Log.e(TAG, "Response %s", response.code());
                    throw new IOException("HTTP " + response.code());
                }

                SabrLiveHeadProtocol.Result result = SabrLiveHeadProtocol.readResponse(responseBody.byteStream());

                if (result.head != null || result.redirectUrl == null) {
                    return result.head;
                }

                url = result.redirectUrl;
            }
        }

        throw new IOException("redirected " + (MAX_REDIRECTS + 1) + " times");
    }

    /**
     * What a request is at, from its call's events (any of OkHttp's threads): the phase it entered last, with its server
     */
    @VisibleForTesting
    static final class ProgressListener extends EventListener {
        private final SabrLiveHead.Progress mProgress;
        private final String mHost;

        ProgressListener(SabrLiveHead.Progress progress, String host) {
            mProgress = progress;
            mHost = host;
            // Till its first event: e.g. waiting for a thread
            progress.at(null, host);
        }

        @Override
        public void dnsStart(@NonNull Call call, @NonNull String domainName) {
            mProgress.at(SabrLiveHead.Progress.PHASE_LOOKUP, mHost);
        }

        @Override
        public void connectStart(@NonNull Call call, @NonNull InetSocketAddress inetSocketAddress, @NonNull Proxy proxy) {
            mProgress.at(SabrLiveHead.Progress.PHASE_CONNECT, mHost);
        }

        @Override
        public void secureConnectStart(@NonNull Call call) {
            mProgress.at(SabrLiveHead.Progress.PHASE_TLS, mHost);
        }

        @Override
        public void requestHeadersStart(@NonNull Call call) {
            mProgress.at(SabrLiveHead.Progress.PHASE_REQUEST, mHost);
        }

        @Override
        public void requestBodyEnd(@NonNull Call call, long byteCount) {
            mProgress.at(SabrLiveHead.Progress.PHASE_RESPONSE, mHost);
        }

        @Override
        public void responseHeadersEnd(@NonNull Call call, @NonNull Response response) {
            mProgress.at(SabrLiveHead.Progress.PHASE_BODY, mHost);
        }
    }
}
