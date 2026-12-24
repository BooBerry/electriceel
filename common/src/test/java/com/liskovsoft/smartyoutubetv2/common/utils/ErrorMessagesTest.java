package com.liskovsoft.smartyoutubetv2.common.utils;

import android.net.Uri;

import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrBackoffError;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource;
import com.liskovsoft.googlecommon.common.helpers.NoAnswerException;
import com.liskovsoft.sharedutils.rx.RxHelper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Collections;

import javax.net.ssl.SSLHandshakeException;

import okhttp3.HttpUrl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * What the user is told of an error names the host of the server it came from: messages that said "fromNullable result is null",
 * "Response code: 403" or "Couldn't submit the data: HTTP 503" said nothing of which server, and a proxy refusing one host (electriceel#157:
 * YouTube's /next; N888ND4C: www.google.com) looked like the app's fault
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ErrorMessagesTest {
    private static final String GOOGLEVIDEO = "rr3---sn-4g5e6nzl.googlevideo.com";

    /**
     * A source whose request YouTube refused says it after RxHelper#NULL_RESULT (see RetrofitHelper#takeFailureReason): shown alone,
     * and not an empty result
     */
    @Test
    public void aSourceWhoseRequestWasRefusedSaysWhyAndFromWhere() {
        IllegalStateException error = new IllegalStateException(RxHelper.NULL_RESULT + ": HTTP 429 (www.youtube.com)");

        assertEquals("HTTP 429 (www.youtube.com)", ErrorMessages.describe(error));
        assertTrue(ErrorMessages.isNullResult(error));
        assertFalse("its request failed", ErrorMessages.isEmptyResult(error));
    }

    /**
     * Nothing failed: the result was empty (e.g. a section with nothing in it), as before
     */
    @Test
    public void anEmptyResultIsStillOne() {
        IllegalStateException empty = new IllegalStateException(RxHelper.NULL_RESULT);

        assertTrue(ErrorMessages.isEmptyResult(empty));
        assertTrue(ErrorMessages.isNullResult(empty));
        assertFalse(ErrorMessages.isNullResult(new IllegalStateException("offline")));
    }

    /**
     * The network's failures, as RetrofitHelper and OkHttpManager throw them (with their request's URL): ConnectionErrors' words and
     * the host
     */
    @Test
    public void aNetworkFailureIsItsConnectionsWordsAndTheHost() {
        assertEquals("timed out (www.youtube.com)", ErrorMessages.describe(new IllegalStateException(
                "java.net.SocketTimeoutException: timeout, request to https://www.youtube.com/youtubei/v1/browse",
                new SocketTimeoutException("timeout"))));
        assertEquals("TLS failed (www.google.com)", ErrorMessages.describe(new IllegalStateException(
                "Interrupted OkHttp request to https://www.google.com/js/th/botguard.js", new SSLHandshakeException("trust anchor"))));
        assertEquals("refused (www.youtube.com)", ErrorMessages.describe(new NoAnswerException("refused (www.youtube.com)")));
    }

    /**
     * The player's request: "Response code: 403" named no server, "Unable to connect to" the whole URL, signatures and all
     */
    @Test
    public void thePlayersRequestIsTheCodeOrTheConnectionAndTheMediaServer() {
        DataSpec dataSpec = new DataSpec(Uri.parse("https://" + GOOGLEVIDEO + "/videoplayback?sig=secret&expire=1"));
        HttpDataSource.InvalidResponseCodeException refused =
                new HttpDataSource.InvalidResponseCodeException(403, "Forbidden", Collections.emptyMap(), dataSpec);
        HttpDataSource.HttpDataSourceException timedOut = new HttpDataSource.HttpDataSourceException(
                "Unable to connect to " + dataSpec.uri, new SocketTimeoutException("timeout"), dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN);

        assertEquals("HTTP 403 (" + GOOGLEVIDEO + ")", ErrorMessages.describe(ExoPlaybackException.createForSource(refused)));
        assertEquals("timed out (" + GOOGLEVIDEO + ")", ErrorMessages.describe(timedOut));
    }

    /**
     * SABR's server asked for it: the message, and which media server
     */
    @Test
    public void aSabrServersAskNamesTheServer() {
        SabrBackoffError backoff = new SabrBackoffError(20_000);

        assertEquals("Server asked to back off for 20000 ms", ErrorMessages.describe(backoff));

        backoff.setHost(GOOGLEVIDEO);

        assertEquals("Server asked to back off for 20000 ms (" + GOOGLEVIDEO + ")",
                ErrorMessages.describe(ExoPlaybackException.createForSource(new IOException(backoff))));
    }

    /**
     * A try of a URL (the update's manifest or apk): the server's code or the connection's failure, and its host
     */
    @Test
    public void aTryOfAUrlIsItsCodeOrFailureAndItsHost() {
        assertEquals("HTTP 404 (raw.githubusercontent.com)",
                ErrorMessages.describe(null, "https://raw.githubusercontent.com/a/manifest.json", 404));
        assertEquals("name not resolved (github.com)",
                ErrorMessages.describe(new UnknownHostException("github.com"), "https://github.com/a/app.apk", -1));
    }

    /**
     * A request's network failure carries its URL without the query (see ErrorMessages#withRequest)
     */
    @Test
    public void aRequestsFailureCarriesItsUrlWithoutTheQuery() {
        IOException error = ErrorMessages.withRequest(new SocketTimeoutException("timeout"),
                HttpUrl.get("https://electriceel-data.cygnusx-1.org/v1/submissions?key=secret"));

        assertFalse(error.getMessage(), error.getMessage().contains("secret"));
        assertEquals("timed out (electriceel-data.cygnusx-1.org)", ErrorMessages.describe(error));
    }

    /**
     * An error of the app's own is its message, as before
     */
    @Test
    public void anAppsOwnErrorIsItsMessage() {
        assertNull(ErrorMessages.describe(null));
        assertEquals("ErrorResponse: Maximum playlist size exceeded (www.youtube.com)",
                ErrorMessages.describe(new IllegalStateException("ErrorResponse: Maximum playlist size exceeded (www.youtube.com)")));
        assertEquals("NullPointerException", ErrorMessages.describe(new NullPointerException()));
    }
}
