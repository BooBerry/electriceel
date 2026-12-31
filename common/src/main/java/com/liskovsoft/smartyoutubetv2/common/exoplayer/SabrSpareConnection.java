package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.upstream.Loader;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Connections;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.InitResends;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.EventListener;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;

/**
 * A spare connection to a SABR stream's host, made beside a track's init request with OkHttp: a request for nothing (see PATH), whose
 * connection stays in the pool the player's requests take theirs from (see ExoMediaSourceFactory#buildOkHttpDataSourceFactory, which
 * shares it). The init answer is cut at its init segment, an HTTP/1.1 connection whose answer isn't read to its end is dropped, and
 * the track's first media request, made the moment the init chunk ends, opened a new one: 84-340 ms a track on 4PPT8PRE's VPN, 83-86 ms
 * on PQY6RA3A's, a median 48 ms for the video's in 32 of 56 starts on a LAN (2026-11-12, where the audio's answer was short enough to
 * be read out in OkHttp's 100 ms and its connection kept). Made while the init request goes on, it's there when the init chunk ends;
 * one made at the cut would be no sooner than the request's own.<br/>
 * Only for OkHttp (see SabrInitRetryDataSource#wrap): Cronet keeps its own pool (see CronetSpareConnection). Without the player's
 * listener (see Connections#LISTENER), so it's no connect of a load's, and the first media request that takes it is told as "reused".
 * Its own row of the start says how it went (see InitResends#onSpareConnection), and how long it took to connect counts toward the
 * device's usual connect (see ConnectTimer).
 */
final class SabrSpareConnection implements SabrInitRetryDataSource.SpareConnection {
    /**
     * Answered with 204 and no body by Google's media servers (see CronetHostWarmUp)
     */
    private static final String PATH = "/generate_204";
    @VisibleForTesting
    static final String READY = "ready";

    interface Clients {
        /**
         * The client whose pool the player's requests share
         */
        OkHttpClient get();
    }

    /**
     * How long the connection took to connect, from its first address tried, as the player's own are counted (see
     * Connections#onSpareConnect). A listener of one call's.
     */
    private static final class ConnectTimer extends EventListener {
        private long mStartMs = -1;

        @Override
        public synchronized void connectStart(@NonNull Call call, @NonNull InetSocketAddress inetSocketAddress, @NonNull Proxy proxy) {
            if (mStartMs < 0) {
                mStartMs = SystemClock.elapsedRealtime();
            }
        }

        @Override
        public synchronized void connectEnd(@NonNull Call call, @NonNull InetSocketAddress inetSocketAddress, @NonNull Proxy proxy,
                                            @Nullable Protocol protocol) {
            if (mStartMs >= 0) {
                Connections.onSpareConnect(call.request().url().host(), SystemClock.elapsedRealtime() - mStartMs);
                mStartMs = -1;
            }
        }
    }

    private final Clients mClients;

    SabrSpareConnection() {
        // Connected in the order the player's requests connect in (see ExoMediaSourceFactory#keepAddressOrder): the first media request
        // takes this connection, and with "IPv4 first" it would otherwise go over the IPv6 one OkHttp's fast fallback tried first
        this(() -> ExoMediaSourceFactory.keepAddressOrder(OkHttpManager.instance().getClient().newBuilder())
                .eventListenerFactory(call -> new ConnectTimer()).build());
    }

    @VisibleForTesting
    SabrSpareConnection(Clients clients) {
        mClients = clients;
    }

    /**
     * Its requests take their connection from the one pool, the first asked the idle one
     */
    @Override
    public boolean isAfterOwn() {
        return true;
    }

    @Override
    public void open(Uri requestUri) {
        HttpUrl url = toUrl(requestUri);

        if (url == null) {
            return;
        }

        String host = url.host();
        // On the load's thread, which names the load it's made beside
        InitResends.Note note = InitResends.onSpareConnection(Loader.getCurrentLoadable(), host);

        mClients.get().newCall(new Request.Builder().url(url).head().build()).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                // The first media request makes its own connection, and meets the same
                String why = ConnectionErrors.describe(e);
                note.onEnded(RetrofitHelper.withHost(why != null ? why : e.getClass().getSimpleName(), host));
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                int code = response.code();
                // Closed read to its end (it has no body): the connection goes back to the pool
                response.close();
                note.onEnded(RetrofitHelper.withHost(code < 400 ? READY : "HTTP " + code, host));
            }
        });
    }

    /**
     * The request for nothing on the init request's server: its host and port, none of its path or query. Null for one that isn't
     * HTTPS, or has no host.
     */
    @Nullable
    @VisibleForTesting
    static HttpUrl toUrl(Uri requestUri) {
        String host = requestUri.getHost();

        if (host == null || !"https".equalsIgnoreCase(requestUri.getScheme())) {
            return null;
        }

        HttpUrl.Builder builder = new HttpUrl.Builder().scheme("https").host(host).encodedPath(PATH);

        if (requestUri.getPort() > 0) {
            builder.port(requestUri.getPort());
        }

        return builder.build();
    }
}
