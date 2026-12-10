package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.googlecommon.common.helpers.NextExchanges;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.regex.Pattern;

/**
 * YouTube's /next requests (a video's metadata, its comments, its suggestions' continuations, its info cards), each as it went (see
 * NextExchanges), kept with the play they were made for (see Plays#onNextRequest). NBFFQG45 2026-12-10 08:28-08:31: every /next got
 * HTTP 403 after 8-9.7 s while /player answered at once, and the comments panel said there were none; the report had "HTTP 403
 * (www.youtube.com)" of the metadata only, and couldn't say whether the server held the requests, whether a new token was made for
 * them first, nor what the answers said.
 */
public final class NextRequests {
    /**
     * The server answered 2xx
     */
    public static final String RESULT_OK = "ok";
    /**
     * The server answered with an error: see code and body
     */
    public static final String RESULT_HTTP_ERROR = "http_error";
    /**
     * No answer: see error
     */
    public static final String RESULT_FAILED = "failed";
    /**
     * Dropped before its answer: its load was disposed (another video, the player closed, the panel closed)
     */
    public static final String RESULT_CANCELLED = "cancelled";
    /**
     * Of a failed answer's body, at most: its text, an HTML page's without its markup
     */
    static final int MAX_BODY_CHARS = 200;
    private static final Pattern HTML_SCRIPTS = Pattern.compile("(?is)<(script|style)\\b.*?</\\1\\s*>");
    private static final Pattern HTML_TAGS = Pattern.compile("(?s)<[^>]*>");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    /**
     * One /next: each time in ms, -1 for none or not known
     */
    static final class Request {
        /**
         * When it began, ms since the epoch
         */
        final long ts;
        /**
         * One of the NextExchanges.PURPOSE_ constants
         */
        final String purpose;
        /**
         * The video it's of, null for a continuation's (comments, suggestions). Not written: the play's is.
         */
        @Nullable
        final String videoId;
        final String result;
        long ms = -1;
        int code = -1;
        @Nullable
        String error;
        @Nullable
        String protocol;
        @Nullable
        String contentType;
        long bytes = -1;
        @Nullable
        Boolean reused;
        long dnsMs = -1;
        long connectMs = -1;
        long tlsMs = -1;
        long waitMs = -1;
        long headersMs = -1;
        long bodyMs = -1;
        long unauthorizedMs = -1;
        long tokenMs = -1;
        boolean tokenMade;
        @Nullable
        String body;

        Request(long ts, String purpose, @Nullable String videoId, String result) {
            this.ts = ts;
            this.purpose = purpose;
            this.videoId = videoId;
            this.result = result;
        }

        boolean isFailure() {
            return RESULT_HTTP_ERROR.equals(result) || RESULT_FAILED.equals(result);
        }
    }

    private NextRequests() {
    }

    /**
     * Each /next made from now on is kept with its play (see VideoStarts#init)
     */
    static void init() {
        NextExchanges.setListener(exchange -> {
            // Made into text here, on the request's thread: the main thread only keeps it
            Request request = from(exchange);
            Utils.post(() -> Plays.onNextRequest(request));
        });
    }

    @VisibleForTesting
    static Request from(NextExchanges.Exchange exchange) {
        Request request = new Request(exchange.getTs(), exchange.getPurpose(), exchange.getVideoId(), resultOf(exchange));
        request.ms = exchange.getMs();
        request.code = exchange.getCode();
        request.protocol = exchange.getProtocol();
        request.contentType = exchange.getContentType();
        request.bytes = exchange.getBytes();
        request.reused = exchange.isReused();
        request.dnsMs = exchange.getDnsMs();
        request.connectMs = exchange.getConnectMs();
        request.tlsMs = exchange.getTlsMs();
        request.waitMs = exchange.getWaitMs();
        request.headersMs = exchange.getHeadersMs();
        request.bodyMs = exchange.getBodyMs();
        request.unauthorizedMs = exchange.getUnauthorizedMs();
        request.tokenMs = exchange.getTokenMs();
        request.tokenMade = exchange.isTokenMade();

        // E.g. "timed out (www.youtube.com)": the request's URL is in its message (see RetrofitHelper#getResponse)
        if (RESULT_FAILED.equals(request.result) || (RESULT_CANCELLED.equals(request.result) && exchange.getError() != null)) {
            request.error = Scrubber.scrub(ErrorMessages.describe(exchange.getError()));
        }

        request.body = bodyText(exchange.getErrorBody(), exchange.getContentType());

        return request;
    }

    private static String resultOf(NextExchanges.Exchange exchange) {
        if (exchange.isCancelled()) {
            return RESULT_CANCELLED;
        }

        int code = exchange.getCode();

        if (code >= 200 && code < 300) {
            return RESULT_OK;
        }

        return code > 0 ? RESULT_HTTP_ERROR : RESULT_FAILED;
    }

    /**
     * Its first MAX_BODY_CHARS chars of text, an HTML page's without its markup, its spaces made one: e.g. the server's error
     * ({"error": {"code": 403, "message": …}}), or a page in place of the answer. Null for none.
     */
    @VisibleForTesting
    @Nullable
    static String bodyText(@Nullable String body, @Nullable String contentType) {
        if (body == null) {
            return null;
        }

        String text = body;

        if ((contentType != null && contentType.contains("html")) || text.trim().startsWith("<")) {
            text = HTML_TAGS.matcher(HTML_SCRIPTS.matcher(text).replaceAll(" ")).replaceAll(" ")
                    .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&amp;", "&");
        }

        text = SPACES.matcher(text).replaceAll(" ").trim();

        if (text.isEmpty()) {
            return null;
        }

        if (text.length() > MAX_BODY_CHARS) {
            text = text.substring(0, MAX_BODY_CHARS) + "…";
        }

        return Scrubber.scrub(text);
    }

    /**
     * {"ts", "purpose", "result", "ms", "code", "error", "protocol", "contentType", "bytes", "reused", "dnsMs", "connectMs", "tlsMs",
     * "waitMs", "headersMs", "bodyMs", "unauthorizedMs", "tokenMs", "tokenMade", "body"}: what isn't known left out
     */
    static JSONObject toJson(Request request) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("ts", request.ts);
        item.put("purpose", request.purpose);
        item.put("result", request.result);
        putTime(item, "ms", request.ms);

        if (request.code > 0) {
            item.put("code", request.code);
        }

        if (request.error != null) {
            item.put("error", request.error);
        }

        if (request.protocol != null) {
            item.put("protocol", request.protocol);
        }

        if (request.contentType != null) {
            item.put("contentType", request.contentType);
        }

        putTime(item, "bytes", request.bytes);

        if (request.reused != null) {
            item.put("reused", request.reused.booleanValue());
        }

        putTime(item, "dnsMs", request.dnsMs);
        putTime(item, "connectMs", request.connectMs);
        putTime(item, "tlsMs", request.tlsMs);
        putTime(item, "waitMs", request.waitMs);
        putTime(item, "headersMs", request.headersMs);
        putTime(item, "bodyMs", request.bodyMs);

        if (request.unauthorizedMs >= 0) {
            item.put("unauthorizedMs", request.unauthorizedMs);
            putTime(item, "tokenMs", request.tokenMs);
            item.put("tokenMade", request.tokenMade);
        }

        if (request.body != null) {
            item.put("body", request.body);
        }

        return item;
    }

    private static void putTime(JSONObject item, String name, long value) throws JSONException {
        if (value >= 0) {
            item.put(name, value);
        }
    }
}
