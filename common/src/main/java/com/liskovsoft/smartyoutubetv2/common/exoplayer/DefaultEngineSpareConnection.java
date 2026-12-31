package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.upstream.Loader;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.InitResends;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/**
 * The default engine's spare connection to a SABR stream's host, made beside a track's init request (see SabrSpareConnection, OkHttp's):
 * a request for nothing (see PATH), read to its end and not disconnected, so its connection stays in the pool HttpURLConnection keeps,
 * where the track's first media request finds it. The init answer is cut at its init segment, and a connection whose answer isn't read
 * to its end is dropped: every first chunk on this engine opened a new connection, ~0.2 s each start (12PSY2W4: 26 of 26 recorded
 * openings connected anew, 159-303 ms, H83C8Z9R: 39 of 41, MENRB3VA: 27 of 32). With the media requests' own TLS sockets (see
 * ExoMediaSourceFactory#getMediaSslSocketFactory): the pool keeps a connection for the requests of the same ones only.
 */
final class DefaultEngineSpareConnection implements SabrInitRetryDataSource.SpareConnection {
    /**
     * Answered with 204 and no body by Google's media servers (see SabrSpareConnection)
     */
    private static final String PATH = "/generate_204";
    @VisibleForTesting
    static final String READY = "ready";
    private static final ExecutorService sExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "DefaultEngineSpare");
        thread.setDaemon(true);
        return thread;
    });
    @Nullable
    private final SSLSocketFactory mSslSocketFactory;

    /**
     * @param sslSocketFactory the media requests' TLS sockets, null for the default ones
     */
    DefaultEngineSpareConnection(@Nullable SSLSocketFactory sslSocketFactory) {
        mSslSocketFactory = sslSocketFactory;
    }

    /**
     * Its pool gives the idle connection to the first asked. The engine doesn't tell when the init request has its own: it's waited for
     * for a set time.
     */
    @Override
    public boolean isAfterOwn() {
        return true;
    }

    @Override
    public void open(Uri requestUri) {
        String url = toUrl(requestUri);
        String host = requestUri.getHost();

        if (url == null || host == null) {
            return;
        }

        // On the load's thread, which names the load it's made beside
        InitResends.Note note = InitResends.onSpareConnection(Loader.getCurrentLoadable(), host);

        sExecutor.execute(() -> {
            try {
                HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();

                if (mSslSocketFactory != null && connection instanceof HttpsURLConnection) {
                    ((HttpsURLConnection) connection).setSSLSocketFactory(mSslSocketFactory);
                }

                connection.setConnectTimeout((int) OkHttpManager.getConnectTimeoutMs());
                connection.setReadTimeout((int) OkHttpManager.getConnectTimeoutMs());
                connection.setRequestMethod("HEAD");
                int code = connection.getResponseCode();
                // Read to its end (it has no body) and closed, not disconnected: the connection goes back to the pool
                drain(code < 400 ? connection.getInputStream() : connection.getErrorStream());
                note.onEnded(RetrofitHelper.withHost(code < 400 ? READY : "HTTP " + code, host));
            } catch (IOException | RuntimeException e) {
                // The first media request makes its own connection, and meets the same
                String why = ConnectionErrors.describe(e);
                note.onEnded(RetrofitHelper.withHost(why != null ? why : e.getClass().getSimpleName(), host));
            }
        });
    }

    private static void drain(@Nullable InputStream stream) throws IOException {
        if (stream == null) {
            return;
        }

        try {
            byte[] buffer = new byte[1024];

            while (stream.read(buffer) != -1) {
                // Nothing is expected: read to its end
            }
        } finally {
            stream.close();
        }
    }

    /**
     * The request for nothing on the init request's server: its host and port, none of its path or query. Null for one that isn't
     * HTTPS, or has no host.
     */
    @Nullable
    @VisibleForTesting
    static String toUrl(Uri requestUri) {
        String host = requestUri.getHost();

        if (host == null || !"https".equalsIgnoreCase(requestUri.getScheme())) {
            return null;
        }

        return "https://" + host + (requestUri.getPort() > 0 ? ":" + requestUri.getPort() : "") + PATH;
    }
}
