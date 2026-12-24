package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.liskovsoft.youtubeapi.videoinfo.SabrLiveHead;

import org.junit.Test;

import java.net.InetSocketAddress;
import java.net.Proxy;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * CVA62TES: a SABR head try limited to 2.5 s came back after 21.1 s, and its stage said only that it timed out. Each request tells
 * the probe what it's at, with its server, so the try the probe gives up on says what it waited in (see
 * SabrLiveHeadFetcher.ProgressListener, SabrLiveHead.Progress).
 */
public class SabrLiveHeadFetcherTest {
    private static final String HOST = "rr5---sn-4g5e6nzl.googlevideo.com";
    private final Request mRequest = new Request.Builder().url("https://" + HOST + "/videoplayback?id=secret&rn=0").build();
    private final Call mCall = new OkHttpClient().newCall(mRequest);

    @Test
    public void aRequestThatHasntBegunTellsItsServerOnly() {
        SabrLiveHead.Progress progress = new SabrLiveHead.Progress();

        new SabrLiveHeadFetcher.ProgressListener(progress, HOST);

        assertEquals(" (" + HOST + ")", progress.describe());
        assertEquals(HOST, progress.getHost());
    }

    @Test
    public void aRequestTellsWhatItIsAtAsItGoes() {
        SabrLiveHead.Progress progress = new SabrLiveHead.Progress();
        SabrLiveHeadFetcher.ProgressListener listener = new SabrLiveHeadFetcher.ProgressListener(progress, HOST);

        listener.dnsStart(mCall, HOST);
        assertPhase(SabrLiveHead.Progress.PHASE_LOOKUP, progress);

        listener.connectStart(mCall, InetSocketAddress.createUnresolved(HOST, 443), Proxy.NO_PROXY);
        assertPhase(SabrLiveHead.Progress.PHASE_CONNECT, progress);

        listener.secureConnectStart(mCall);
        assertPhase(SabrLiveHead.Progress.PHASE_TLS, progress);

        listener.requestHeadersStart(mCall);
        assertPhase(SabrLiveHead.Progress.PHASE_REQUEST, progress);

        listener.requestBodyEnd(mCall, 512);
        assertPhase(SabrLiveHead.Progress.PHASE_RESPONSE, progress);

        listener.responseHeadersEnd(mCall, new Response.Builder().request(mRequest).protocol(Protocol.HTTP_2).code(200).message("OK").build());
        assertPhase(SabrLiveHead.Progress.PHASE_BODY, progress);
    }

    /**
     * The host, never the URL's query (see .claude/rules/network-error-hostnames.md)
     */
    @Test
    public void whatItTellsHasNothingOfTheQuery() {
        SabrLiveHead.Progress progress = new SabrLiveHead.Progress();
        SabrLiveHeadFetcher.ProgressListener listener = new SabrLiveHeadFetcher.ProgressListener(progress, mRequest.url().host());

        listener.dnsStart(mCall, HOST);

        assertTrue(progress.describe(), !progress.describe().contains("secret") && !progress.describe().contains("videoplayback"));
    }

    /**
     * E.g. ", in lookup 3 ms (rr5---sn-4g5e6nzl.googlevideo.com)"
     */
    private static void assertPhase(String phase, SabrLiveHead.Progress progress) {
        String described = progress.describe();

        assertTrue(described, described.matches(", in " + phase + " \\d+ ms \\(" + HOST.replace(".", "\\.") + "\\)"));
    }
}
