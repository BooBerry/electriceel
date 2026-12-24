package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.net.Uri;

import com.liskovsoft.smartyoutubetv2.common.diagnostics.InitResends;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;

/**
 * The spare connection made beside a SABR init request (see SabrSpareConnection). 4PPT8PRE: each start's first media requests opened a
 * new connection, 84-340 ms through its VPN, the init requests' own dropped with their answers cut short.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SabrSpareConnectionTest {
    private static final Uri INIT = Uri.parse("https://rr1---sn-test.googlevideo.com/videoplayback?id=SECRETID&sig=SECRETSIG&rn=1");
    private static final String HOST = "rr1---sn-test.googlevideo.com";
    /**
     * The requests its client was asked: no network is reached (see #client)
     */
    private final List<Request> mAsked = Collections.synchronizedList(new ArrayList<>());

    @Before
    public void setUp() {
        InitResends.resetForTesting();
    }

    @After
    public void tearDown() {
        InitResends.resetForTesting();
    }

    /**
     * The init request's server, none of its path or query (the video's id, its signatures)
     */
    @Test
    public void itAsksTheInitRequestsServerForNothing() {
        assertEquals("https://" + HOST + "/generate_204", SabrSpareConnection.toUrl(INIT).toString());
        assertEquals("https://" + HOST + ":8443/generate_204",
                SabrSpareConnection.toUrl(Uri.parse("https://" + HOST + ":8443/videoplayback?id=SECRETID")).toString());
        assertNull(SabrSpareConnection.toUrl(Uri.parse("http://" + HOST + "/videoplayback")));
        assertNull(SabrSpareConnection.toUrl(Uri.parse("videoplayback")));
    }

    @Test
    public void aConnectionMadeIsToldReadyWithItsHost() throws Exception {
        new SabrSpareConnection(() -> client(chain -> answer(chain, 204))).open(INIT);

        assertEquals(Collections.singletonList("spare connection: ready (" + HOST + ")"), awaitRows());
        assertEquals(1, mAsked.size());
        Request asked = mAsked.get(0);
        assertEquals("HEAD", asked.method());
        assertEquals("https://" + HOST + "/generate_204", asked.url().toString());
    }

    /**
     * How it failed names its host (see .claude/rules/network-error-hostnames.md), as the first media request's own failure will
     */
    @Test
    public void oneThatFailsTellsWhyWithItsHost() throws Exception {
        new SabrSpareConnection(() -> client(chain -> {
            throw new SocketTimeoutException("timeout");
        })).open(INIT);

        assertEquals(Collections.singletonList("spare connection: timed out (" + HOST + ")"), awaitRows());
    }

    @Test
    public void oneTheServerRefusesTellsItsCodeWithItsHost() throws Exception {
        new SabrSpareConnection(() -> client(chain -> answer(chain, 404))).open(INIT);

        assertEquals(Collections.singletonList("spare connection: HTTP 404 (" + HOST + ")"), awaitRows());
    }

    /**
     * Nothing to connect to, nothing told
     */
    @Test
    public void aRequestThatIsntHttpsGetsNone() {
        new SabrSpareConnection(() -> client(chain -> answer(chain, 204))).open(Uri.parse("http://" + HOST + "/videoplayback"));

        assertEquals(Collections.emptyList(), InitResends.getRowsForTesting());
        assertEquals(0, mAsked.size());
    }

    /**
     * Answers by itself: its interceptor is asked before any connection is made
     */
    private OkHttpClient client(Interceptor answer) {
        return new OkHttpClient.Builder().addInterceptor(chain -> {
            mAsked.add(chain.request());
            return answer.intercept(chain);
        }).build();
    }

    private static Response answer(Interceptor.Chain chain, int code) {
        return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("").build();
    }

    /**
     * Its rows once the connection's answer was told, on the client's thread: only a failing test waits the time out
     */
    private static List<String> awaitRows() throws InterruptedException {
        long deadlineNs = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        List<String> rows = InitResends.getRowsForTesting();

        while ((rows.isEmpty() || rows.get(0).endsWith("still going")) && System.nanoTime() < deadlineNs) {
            Thread.sleep(10);
            rows = InitResends.getRowsForTesting();
        }

        return rows;
    }
}
