package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.net.Uri;

import com.google.android.exoplayer2.upstream.Loader;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.cronet.CronetHostWarmUp;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.InitResends;

/**
 * Cronet's spare connection to a SABR stream's host, made beside a track's init request (see SabrSpareConnection, OkHttp's), where its
 * connections take one request at a time (see CronetHostWarmUp#isConnectionPerRequest): on HTTP/3 the tracks' requests share one, which
 * an answer cut short leaves open. FCCTD58Z: a VPN with no HTTP/3, 590-930 ms for each new connection. The init answers were cut at their
 * init segment and their connections dropped, and the first audio and video chunks of each of its 22 starts made new ones.
 */
final class CronetSpareConnection implements SabrInitRetryDataSource.SpareConnection {
    @Override
    public void open(Uri requestUri) {
        String host = requestUri.getHost();

        // Its server's own port only, as the warm-up asks for (a media server has no other)
        if (host == null || requestUri.getPort() > 0 || !"https".equalsIgnoreCase(requestUri.getScheme())
                || !CronetHostWarmUp.isConnectionPerRequest()) {
            return;
        }

        // On the load's thread, which names the load it's made beside
        InitResends.Note note = InitResends.onSpareConnection(Loader.getCurrentLoadable(), host);

        CronetHostWarmUp.openSpare(host, (httpCode, error) -> {
            if (error != null) {
                // The first media request makes its own connection, and meets the same
                String why = ConnectionErrors.describe(error);
                note.onEnded(RetrofitHelper.withHost(why != null ? why : error.getClass().getSimpleName(), host));
            } else {
                note.onEnded(RetrofitHelper.withHost(httpCode < 400 ? SabrSpareConnection.READY : "HTTP " + httpCode, host));
            }
        });
    }
}
