package com.liskovsoft.smartyoutubetv2.common.utils;

import android.net.Uri;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrStreamError;
import com.google.android.exoplayer2.upstream.HttpDataSource;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.googlecommon.common.helpers.NoAnswerException;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.rx.RxHelper;

import java.io.IOException;

import okhttp3.HttpUrl;

/**
 * What the user is told of an error: why, and the host of the server it came from when it's known, e.g. "HTTP 429
 * (www.youtube.com)", "timed out (www.youtube.com)", "TLS failed (www.google.com)". Shared in a report it says which server failed;
 * seen on the screen, the user may know their network or proxy blocks it (N888ND4C: www.google.com failed TLS for days while YouTube
 * played; electriceel#157: a proxy refused YouTube's /next, and the end of each video waited for it for good, saying nothing).
 */
public final class ErrorMessages {
    private static final String NULL_RESULT_REASON = RxHelper.NULL_RESULT + ": ";
    private static final String MULTI_NULL_RESULT = "fromMultiNullable result is null";

    private ErrorMessages() {
    }

    /**
     * Null for none. An error of the app's own (not a request's) is its message, as before.
     */
    @Nullable
    public static String describe(@Nullable Throwable error) {
        if (error == null) {
            return null;
        }

        String message = error.getMessage();
        // A source that gave nothing, and why (see RxHelper#NULL_RESULT)
        String reason = getNullResultReason(message);

        if (reason != null) {
            return reason;
        }

        // Its message is why and from where (see RetrofitHelper#takeNoAnswerReason)
        if (error instanceof NoAnswerException) {
            return message;
        }

        // The player's request, which knows its URL: googlevideo's media servers
        String player = describePlayerRequest(error);

        if (player != null) {
            return player;
        }

        String connection = ConnectionErrors.describeWithHost(error);

        if (connection != null) {
            return connection;
        }

        SabrStreamError sabrError = find(error, SabrStreamError.class);

        // E.g. "SABR server requested a player response reload (rr3---sn-4g5e6nzl.googlevideo.com)"
        if (sabrError != null) {
            String text = sabrError.getMessage() != null ? sabrError.getMessage() : sabrError.getClass().getSimpleName();
            return RetrofitHelper.withHost(text, sabrError.getHost());
        }

        Throwable cause = error.getCause();

        // The network's, not one ConnectionErrors names (e.g. a ProtocolException), carried with its request's URL
        if (cause instanceof IOException) {
            return RetrofitHelper.withHost(textOf(cause), ConnectionErrors.hostOf(error));
        }

        return message != null ? message : error.getClass().getSimpleName();
    }

    /**
     * A source gave nothing (see RxHelper#NULL_RESULT), and no request of it failed: e.g. a section with nothing in it. One whose
     * request failed (an HTTP error, a refused connection) says why, and isn't empty.
     */
    public static boolean isEmptyResult(@Nullable Throwable error) {
        String message = error != null ? error.getMessage() : null;

        return RxHelper.NULL_RESULT.equals(message) || MULTI_NULL_RESULT.equals(message);
    }

    /**
     * A source gave nothing (see RxHelper#NULL_RESULT), with or without why
     */
    public static boolean isNullResult(@Nullable Throwable error) {
        String message = error != null ? error.getMessage() : null;

        return message != null && (message.startsWith(RxHelper.NULL_RESULT) || message.startsWith(MULTI_NULL_RESULT));
    }

    /**
     * The lookup of a server's name gave no address ("name not resolved (www.youtube.com)"): the DNS's failure, or there's no network
     */
    public static boolean isNoAddress(@Nullable Throwable error) {
        String reason = describe(error);

        return reason != null && reason.startsWith(ConnectionErrors.NO_ADDRESS);
    }

    /**
     * Of a request to the URL that failed: the server's HTTP code or the connection's failure, and its host, e.g. "HTTP 404
     * (raw.githubusercontent.com)"
     *
     * @param httpCode the server's answer, -1 or 0 when none came
     */
    public static String describe(@Nullable Throwable error, @Nullable String url, int httpCode) {
        return describeOfHost(error, hostOf(url), httpCode);
    }

    /**
     * As #describe(Throwable, String, int), where the server is known to be another than the URL's: a redirect led to it
     */
    public static String describeOfHost(@Nullable Throwable error, @Nullable String host, int httpCode) {
        // Whose certificate answered, when it isn't the server's (see ConnectionErrors#describeForPerson)
        String connection = ConnectionErrors.describeForPerson(error);

        if (connection != null) {
            return RetrofitHelper.withHost(connection, host);
        }

        if (httpCode >= 400) {
            return RetrofitHelper.withHost("HTTP " + httpCode, host);
        }

        // The network's, not one ConnectionErrors names (e.g. a proxy that closed the connection): the exception that carries it has the
        // URL the request began at, another server's after a redirect
        Throwable cause = error != null && error.getCause() instanceof IOException ? error.getCause() : error;
        String described = cause != null ? textOf(cause) : (httpCode > 0 ? "HTTP " + httpCode : "no answer");

        // Some name it already, e.g. an apk's range refused: "HTTP 429 (release-assets.githubusercontent.com)"
        return host != null && described.endsWith("(" + host + ")") ? described : RetrofitHelper.withHost(described, host);
    }

    /**
     * A request's network failure with its URL, as OkHttpManager's (see ConnectionErrors#hostOf): what the user is told names the host,
     * e.g. "timed out (electriceel-data.cygnusx-1.org)". Not its query (keys, ids).
     */
    public static IOException withRequest(IOException error, HttpUrl url) {
        return new IOException(error + ", request to " + url.newBuilder().query(null).fragment(null).build(), error);
    }

    /**
     * E.g. "www.youtube.com", null for none
     */
    @Nullable
    public static String hostOf(@Nullable String url) {
        if (url == null) {
            return null;
        }

        try {
            String host = Uri.parse(url).getHost();
            return host != null && !host.isEmpty() ? host : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private static String getNullResultReason(@Nullable String message) {
        if (message == null) {
            return null;
        }

        String multiPrefix = MULTI_NULL_RESULT + ": ";

        if (message.startsWith(NULL_RESULT_REASON)) {
            return message.substring(NULL_RESULT_REASON.length());
        }

        return message.startsWith(multiPrefix) ? message.substring(multiPrefix.length()) : null;
    }

    /**
     * The player's request failed (see HttpDataSource#HttpDataSourceException): the server's HTTP code ("HTTP 403
     * (rr3---sn-4g5e6nzl.googlevideo.com)") or the connection's failure, with the host of its URL. "Response code: 403" didn't say
     * which server, and "Unable to connect to" gave the whole URL, signatures and all.
     */
    @Nullable
    private static String describePlayerRequest(Throwable error) {
        HttpDataSource.HttpDataSourceException request = find(error, HttpDataSource.HttpDataSourceException.class);

        if (request == null) {
            return null;
        }

        String host = request.dataSpec != null && request.dataSpec.uri != null ? request.dataSpec.uri.getHost() : null;

        if (request instanceof HttpDataSource.InvalidResponseCodeException) {
            return RetrofitHelper.withHost("HTTP " + ((HttpDataSource.InvalidResponseCodeException) request).responseCode, host);
        }

        String connection = ConnectionErrors.describeForPerson(request);

        if (connection != null) {
            return RetrofitHelper.withHost(connection, host);
        }

        Throwable cause = request.getCause();
        // Its own message when nothing caused it, e.g. "Invalid content type: text/html" (a captive portal's page): one with its URL
        // ("Unable to connect to") has a cause
        String text = cause != null ? textOf(cause)
                : request.getMessage() != null ? request.getMessage() : request.getClass().getSimpleName();

        return RetrofitHelper.withHost(text, host);
    }

    /**
     * E.g. "ProtocolException: unexpected end of stream": its class, then its message when it has one
     */
    private static String textOf(Throwable error) {
        String message = error.getMessage();

        return message != null ? error.getClass().getSimpleName() + ": " + message : error.getClass().getSimpleName();
    }

    @Nullable
    private static <T extends Throwable> T find(Throwable error, Class<T> type) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }

            if (cause.getCause() == cause) {
                break;
            }
        }

        return null;
    }
}
