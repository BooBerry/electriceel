package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.googlecommon.common.helpers.NextExchanges;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.regex.Matcher;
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
     * Of a failed answer's body, at most: its text, an HTML page's without its markup. A body like one before it in the play keeps
     * this much (see shortBody).
     */
    static final int MAX_BODY_CHARS = 200;
    /**
     * Of a body the first of its kind in the play, at most: the whole of a page in place of the answer. PEXG2QKG's "Sorry... automated
     * queries" page (1103 B) was cut at its 200th character, after "See Google Help for more": the rest might have said why.
     */
    static final int MAX_WHOLE_BODY_CHARS = 3_000;
    /**
     * Pages of one playlist walk come back to back, each asked when the one before answered: one farther from the last is another's
     */
    static final long WALK_GAP_MS = 60_000;
    /**
     * Walks kept to tell which one began before a request (see putWalk): one lasts seconds, a request at most its timeouts
     */
    private static final int MAX_WALKS = 3;
    private static final Pattern HTML_LINKS = Pattern.compile("(?is)<a\\b[^>]*?\\bhref\\s*=\\s*([\"'])(.*?)\\1[^>]*>");
    private static final Pattern HTML_SCRIPTS = Pattern.compile("(?is)<(script|style)\\b.*?</\\1\\s*>");
    private static final Pattern HTML_TAGS = Pattern.compile("(?s)<[^>]*>");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    /**
     * The last /next that ended, of a play or of none: a browse row's (a pinned playlist's metadata, see the service's
     * YouTubeMediaItemService#getMetadataObserve) isn't kept with any play, and its browse error said only "empty answer
     * (www.youtube.com)" (7EKQMRRX #1). See BrowseErrors.
     */
    @Nullable
    private static volatile Request sLast;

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
        /**
         * It failed on its connection (e.g. timed out, refused): no answer came from the server at all
         */
        boolean isConnectionFailure;
        /**
         * Its text, the whole of it up to MAX_WHOLE_BODY_CHARS (see bodyText)
         */
        @Nullable
        String body;
        /**
         * Of the last playlist walk begun before it (see onPlaylistWalkPage): the pages the walk asked for, -1 for none since the app
         * started
         */
        int walkPages = -1;
        /**
         * From that walk's last page to its beginning: 0 when the walk was still going
         */
        long sinceWalkMs = -1;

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

    /**
     * The first suggestions row's pages asked one after another to find the playing video in its playlist (see
     * SuggestionsController#focusAndContinueIfNeeded): up to 21 /next back to back. PEXG2QKG 2026-12-12: none of its 18 metadata
     * /next was refused before its first walk (18 pages in 14 s), 4 of the 14 after it were. Each time in ms since the epoch, as a
     * request's ts.
     */
    private static final class Walk {
        final long firstTs;
        long lastTs;
        int pages;

        Walk(long firstTs) {
            this.firstTs = firstTs;
            this.lastTs = firstTs;
        }
    }

    /**
     * The last walks, the newest last
     */
    private static final ArrayDeque<Walk> sWalks = new ArrayDeque<>();
    @VisibleForTesting
    static VideoStarts.Clock sWallClock = System::currentTimeMillis;

    private NextRequests() {
    }

    /**
     * A playlist walk asks for a page of the first suggestions row (see Walk)
     *
     * @param isFirst its first page: another walk begins
     */
    public static void onPlaylistWalkPage(boolean isFirst) {
        long nowTs = sWallClock.now();

        synchronized (sWalks) {
            Walk walk = sWalks.peekLast();

            if (isFirst || walk == null || nowTs - walk.lastTs > WALK_GAP_MS) {
                walk = new Walk(nowTs);
                sWalks.addLast(walk);

                if (sWalks.size() > MAX_WALKS) {
                    sWalks.removeFirst();
                }
            }

            walk.lastTs = nowTs;
            walk.pages++;
        }
    }

    /**
     * Each /next made from now on is kept with its play (see VideoStarts#init)
     */
    static void init() {
        NextExchanges.setListener(exchange -> {
            // Made into text here, on the request's thread: the main thread only keeps it
            Request request = from(exchange);
            sLast = request;
            Utils.post(() -> Plays.onNextRequest(request));
        });
    }

    /**
     * The last /next that ended (see sLast), null for none
     */
    @Nullable
    static Request getLast() {
        return sLast;
    }

    /**
     * The last /next that ended failed on its connection within withinMs before now: why, with its host (e.g. "timed out
     * (www.youtube.com)"), null for none. With a video server's own connection failures, the whole connection is down, not the server
     * (see ErrorFixerController#tellServerUnreachable). XDTX0R74 #1-#9: 15 min of googlevideo connect timeouts, every /next to
     * www.youtube.com timing out with them, told "can't be reached … YouTube itself answers".
     */
    @Nullable
    public static String describeConnectionFailureWithin(long withinMs) {
        Request last = sLast;

        if (last == null || !last.isConnectionFailure || last.error == null) {
            return null;
        }

        long endedAt = last.ts + Math.max(0, last.ms);

        return sWallClock.now() - endedAt <= withinMs ? last.error : null;
    }

    @VisibleForTesting
    static void setLastForTesting(@Nullable Request request) {
        sLast = request;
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
            request.isConnectionFailure = RESULT_FAILED.equals(request.result) && ConnectionErrors.describe(exchange.getError()) != null;
        }

        request.body = bodyText(exchange.getErrorBody(), exchange.getContentType());
        putWalk(request);

        return request;
    }

    /**
     * The last playlist walk begun before the request: its pages, and how long before the request its last page was
     */
    @VisibleForTesting
    static void putWalk(Request request) {
        synchronized (sWalks) {
            for (Iterator<Walk> it = sWalks.descendingIterator(); it.hasNext(); ) {
                Walk walk = it.next();

                if (walk.firstTs <= request.ts) {
                    request.walkPages = walk.pages;
                    request.sinceWalkMs = Math.max(0, request.ts - walk.lastTs);
                    return;
                }
            }
        }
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
     * Its text, up to MAX_WHOLE_BODY_CHARS: an HTML page's without its markup, its links' targets in brackets without their queries,
     * its spaces made one. E.g. the server's error ({"error": {"code": 403, "message": …}}), or a page in place of the answer. Taken
     * out before it's cut, so that no address is left in part. Null for none.
     */
    @VisibleForTesting
    @Nullable
    static String bodyText(@Nullable String body, @Nullable String contentType) {
        if (body == null) {
            return null;
        }

        String text = body;

        if ((contentType != null && contentType.contains("html")) || text.trim().startsWith("<")) {
            text = HTML_TAGS.matcher(withLinkTargets(HTML_SCRIPTS.matcher(text).replaceAll(" "))).replaceAll(" ")
                    .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&amp;", "&");
        }

        text = Scrubber.scrub(SPACES.matcher(text).replaceAll(" ").trim());

        if (text == null || text.isEmpty()) {
            return null;
        }

        return cut(text, MAX_WHOLE_BODY_CHARS);
    }

    /**
     * Its first MAX_BODY_CHARS characters: a body like one before it in the play is kept so (see Plays#toJson(NextLog))
     */
    static String shortBody(String body) {
        return cut(body, MAX_BODY_CHARS);
    }

    private static String cut(String text, int maxChars) {
        return text.length() > maxChars ? text.substring(0, maxChars) + "…" : text;
    }

    /**
     * Each link's target before its text, e.g. "See [https://support.google.com/websearch/answer/86640] Google Help": a page's help
     * link may say why it came. Without its query, which may carry the request's URL with its key, or the user's address.
     */
    private static String withLinkTargets(String html) {
        Matcher matcher = HTML_LINKS.matcher(html);
        StringBuffer result = new StringBuffer();

        while (matcher.find()) {
            String target = matcher.group(2).replace("&amp;", "&");
            int queryAt = indexOfAny(target, '?', '#');
            target = (queryAt >= 0 ? target.substring(0, queryAt) : target).trim();
            matcher.appendReplacement(result, Matcher.quoteReplacement(target.isEmpty() ? " " : " [" + target + "] "));
        }

        matcher.appendTail(result);

        return result.toString();
    }

    private static int indexOfAny(String text, char first, char second) {
        int firstAt = text.indexOf(first);
        int secondAt = text.indexOf(second);

        return firstAt < 0 ? secondAt : secondAt < 0 ? firstAt : Math.min(firstAt, secondAt);
    }

    /**
     * {"ts", "purpose", "result", "ms", "code", "error", "protocol", "contentType", "bytes", "reused", "dnsMs", "connectMs", "tlsMs",
     * "waitMs", "headersMs", "bodyMs", "unauthorizedMs", "tokenMs", "tokenMade", "body", "walkPages", "sinceWalkMs"}: what isn't known
     * left out
     *
     * @param isWholeBody its body whole, else its start only (see shortBody)
     */
    static JSONObject toJson(Request request, boolean isWholeBody) throws JSONException {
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
            item.put("body", isWholeBody ? request.body : shortBody(request.body));
        }

        if (request.walkPages > 0) {
            item.put("walkPages", request.walkPages);
            item.put("sinceWalkMs", request.sinceWalkMs);
        }

        return item;
    }

    private static void putTime(JSONObject item, String name, long value) throws JSONException {
        if (value >= 0) {
            item.put(name, value);
        }
    }

    @VisibleForTesting
    static void resetForTesting() {
        synchronized (sWalks) {
            sWalks.clear();
        }

        sLast = null;
        sWallClock = System::currentTimeMillis;
    }
}
