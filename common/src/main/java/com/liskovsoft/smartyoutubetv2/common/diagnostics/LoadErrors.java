package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.BrokenResponseError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrStreamError;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource.HttpDataSourceException;
import com.google.android.exoplayer2.upstream.HttpDataSource.InvalidResponseCodeException;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.CrawlCutException;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The player's loads that failed (see AnalyticsListener#onLoadError), whatever its engine. Shown in a start's buffering (see
 * VideoStarts): a failed load and the player's wait before it tried again had no row (S4PGCB6X: 4.4 s with none between the init chunks
 * and the first server backoff). Asked whether it's the connection that fails (see ErrorFixerController#runLongBufferingAction): another
 * client streams from the same servers. Told and read on the main thread.
 */
public final class LoadErrors {
    /**
     * The last ones: a start only needs the ones since it was prepared
     */
    static final int MAX_ERRORS = 8;
    /**
     * The longest a refused answer's header value is kept (see #describeRefusal)
     */
    private static final int MAX_REFUSAL_VALUE = 60;
    private static final ArrayDeque<LoadError> sErrors = new ArrayDeque<>();
    /**
     * Of the last one (see #getHost)
     */
    @Nullable
    private static WeakReference<IOException> sLastError;
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    /**
     * When the player was first prepared with a source of the video it has, in the clock's time, -1 for not yet: one failed before is
     * of the video before's source. Not when it was prepared again with the same video (see #onPrepare).
     */
    private static long sPreparedMs = -1;
    /**
     * Of the source the player was last prepared with, null for none or one not known
     */
    @Nullable
    private static String sVideoId;
    /**
     * When the video last played (see #onPlay), in the clock's time, -1 for not yet
     */
    private static long sPlayedMs = -1;

    private static final class LoadError {
        final long startMs;
        final long endMs;
        @Nullable
        final String load;
        final String error;
        final boolean isConnection;
        /**
         * What the user is told of it, with its server's host, e.g. "timed out (rr1---sn-a.googlevideo.com)" (see ErrorMessages#describe)
         */
        @Nullable
        String told;
        /**
         * Of the server its request went to, whatever it failed on (see #serverOf), null when not known
         */
        @Nullable
        String host;
        /**
         * Of a request refused with HTTP 401 or 403: what its answer said beside its code (see #describeRefusal), null for none
         */
        @Nullable
        String refusal;

        LoadError(long startMs, long endMs, @Nullable String load, String error, boolean isConnection) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.load = load;
            this.error = error;
            this.isConnection = isConnection;
        }
    }

    private LoadErrors() {
    }

    /**
     * A load failed, in the clock's time. The player tries it again, a while later, or gives up with an error of its own.
     *
     * @param dataType of the load, e.g. C#DATA_TYPE_MEDIA_INITIALIZATION
     * @param trackType of the load, e.g. C#TRACK_TYPE_AUDIO
     */
    public static synchronized void onLoadError(long startMs, long endMs, int dataType, int trackType, IOException error) {
        onLoadError(startMs, endMs, dataType, trackType, error, null);
    }

    /**
     * @param uri of the load's last request, for an error that doesn't name its server: the extractor's EOFException on a body cut
     *            short, four in a row of an outage and none with its host (2VZF9GV7 #2). Null when not known.
     */
    public static synchronized void onLoadError(long startMs, long endMs, int dataType, int trackType, IOException error,
                                                @Nullable Uri uri) {
        LoadError loadError = new LoadError(startMs, endMs, describeLoad(dataType, trackType), describeError(error), isConnectionError(error));
        loadError.told = loadError.isConnection ? ErrorMessages.describe(error) : null;
        String host = serverOf(error);
        host = host != null ? host : hostOf(loadError.told);
        loadError.host = host != null || uri == null ? host : uri.getHost();
        sLastError = new WeakReference<>(error);
        loadError.refusal = describeRefusal(error);
        sErrors.addLast(loadError);

        if (sErrors.size() > MAX_ERRORS) {
            sErrors.removeFirst();
        }
    }

    /**
     * The player was prepared with a source of a video not known: another one's
     */
    public static synchronized void onPrepare() {
        onPrepare(null);
    }

    /**
     * The player was prepared with a source of the video. The same one again (a reload, the engine restarted, e.g. by the error fixer
     * after a stall) goes on with the loads that failed before it: they're the same video's, on the same connection, and a hang right
     * after the reload had none of its own to go by (see #hasConnectionErrorWithin).
     *
     * @param videoId null when not known: another video's
     */
    public static synchronized void onPrepare(@Nullable String videoId) {
        if (videoId == null || !videoId.equals(sVideoId)) {
            sPreparedMs = sClock.now();
        }

        sVideoId = videoId;
    }

    /**
     * The player plays (see ErrorFixerController#onPlay): a failure of its source after it tells the loads that failed since (see
     * #describeSincePlay)
     */
    public static synchronized void onPlay() {
        sPlayedMs = sClock.now();
    }

    /**
     * For a failure of the player's source, and a stall (see FormatAttempts#addStallDetails): each try of a load that failed since the
     * video last played, or since it was prepared when it hasn't, oldest first, as {load, error, ms (how long the try took), endAgoMs
     * (how long before now it ended), host (its server's, when known), server (that host's number among the video's, when it has one)}.
     * ExoPlayer tries a load again after a while: each try is one. R71TW3F4 #1-#13: a read that timed out every 40 s, 13 times, and
     * nothing told which load hung nor how its tries went. Z16EV9TS #2, #3: eight segment openings timed out in TLS at 8.0 s each, and
     * the stalls' records had neither the errors nor their servers. Null for none. On the player's thread.
     */
    @Nullable
    public static synchronized JSONArray describeSincePlay() {
        long sinceMs = Math.max(sPlayedMs, sPreparedMs);
        long now = sClock.now();
        JSONArray result = new JSONArray();

        try {
            for (LoadError error : sErrors) {
                if (error.endMs < sinceMs) {
                    continue;
                }

                JSONObject item = new JSONObject();
                item.put("load", error.load != null ? error.load : JSONObject.NULL);
                item.put("error", error.error);
                item.put("ms", Math.max(0, error.endMs - error.startMs));
                item.put("endAgoMs", Math.max(0, now - error.endMs));

                if (error.refusal != null) {
                    item.put("refusal", error.refusal);
                }

                if (error.host != null) {
                    int server = FormatAttempts.getHostNumber(error.host);
                    item.put("host", error.host);

                    if (server > 0) {
                        item.put("server", server);
                    }
                }

                result.put(item);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result.length() > 0 ? result : null;
    }

    /**
     * A load of the video the player has failed on its connection this recently: it didn't connect, its name didn't resolve, or its
     * answer didn't come
     */
    public static synchronized boolean hasConnectionErrorWithin(long windowMs) {
        long sinceMs = Math.max(sClock.now() - windowMs, sPreparedMs);

        for (LoadError error : sErrors) {
            if (error.isConnection && error.endMs >= sinceMs) {
                return true;
            }
        }

        return false;
    }

    /**
     * Of the player's error, the server of the load it's of, when that load's was the last to fail: the player gives up with the same
     * error. Null for another, or a server not known.
     */
    @Nullable
    public static synchronized String getHost(@Nullable Throwable error) {
        IOException lastError = sLastError != null ? sLastError.get() : null;

        if (lastError == null || sErrors.isEmpty()) {
            return null;
        }

        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause == lastError) {
                return sErrors.getLast().host;
            }

            if (cause.getCause() == cause) {
                break;
            }
        }

        return null;
    }

    /**
     * The servers whose loads failed for that reason this recently, e.g. ConnectionErrors#NO_ADDRESS: how many, told by host (see
     * LoadError#told). Over the reloads too, not only the source's last one: a reload's host is the one that failed after the last.
     *
     * @param why as ConnectionErrors#describe gives it
     */
    public static synchronized int countHostsFailedWithin(String why, long windowMs) {
        long sinceMs = sClock.now() - windowMs;
        Set<String> hosts = new HashSet<>();

        for (LoadError error : sErrors) {
            String host = error.endMs >= sinceMs && why.equals(error.error) ? hostOf(error.told) : null;

            if (host != null) {
                hosts.add(host);
            }
        }

        return hosts.size();
    }

    /**
     * Of what the user is told of a load's failure, e.g. "name not resolved (rr1---sn-a.googlevideo.com)": its host, null for none
     */
    @Nullable
    private static String hostOf(@Nullable String told) {
        int open = told != null && told.endsWith(")") ? told.lastIndexOf('(') : -1;

        return open >= 0 ? told.substring(open + 1, told.length() - 1) : null;
    }

    /**
     * Of a load's failure, the host of the server its request went to: the request's own (see HttpDataSourceException#dataSpec), or
     * the one a SABR server's message or broken response was told with (see SabrStreamError#getHost, BrokenResponseError#getHost). Null
     * for neither. Never the query: the host alone.
     */
    @Nullable
    private static String serverOf(@Nullable Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpDataSourceException) {
                DataSpec dataSpec = ((HttpDataSourceException) cause).dataSpec;

                if (dataSpec != null && dataSpec.uri != null && dataSpec.uri.getHost() != null) {
                    return dataSpec.uri.getHost();
                }
            }

            if (cause instanceof SabrStreamError && ((SabrStreamError) cause).getHost() != null) {
                return ((SabrStreamError) cause).getHost();
            }

            if (cause instanceof BrokenResponseError && ((BrokenResponseError) cause).getHost() != null) {
                return ((BrokenResponseError) cause).getHost();
            }

            if (cause.getCause() == cause) {
                break;
            }
        }

        return null;
    }

    /**
     * Of the last load of the video that failed on its connection this recently, what the user is told: why, and its server's host, e.g.
     * "timed out (rr1---sn-a.googlevideo.com)". Null for none.
     */
    @Nullable
    public static synchronized String describeLastConnectionError(long windowMs) {
        long sinceMs = Math.max(sClock.now() - windowMs, sPreparedMs);
        String result = null;

        for (LoadError error : sErrors) {
            if (error.isConnection && error.endMs >= sinceMs && error.told != null) {
                result = error.told;
            }
        }

        return result;
    }

    /**
     * The ones that ended between the times, cut to them, as stages of a start's buffering (in the clock's time): e.g. "video chunk,
     * timed out". One that failed at once is a moment.
     */
    static synchronized List<VideoStart.Stage> take(long fromMs, long toMs) {
        List<VideoStart.Stage> result = new ArrayList<>();

        for (LoadError error : sErrors) {
            if (error.endMs < fromMs || error.endMs > toMs) {
                continue;
            }

            String detail = error.load != null ? error.load + ", " + error.error : error.error;
            result.add(new VideoStart.Stage(VideoStarts.STAGE_LOAD_ERROR, detail, 1, Math.max(error.startMs, fromMs), error.endMs));
        }

        return result;
    }

    /**
     * The connection to the server failed, or the answer on it didn't come: the network's or the server's, not what was asked for. Its
     * causes too: the player wraps it (e.g. in an HttpDataSourceException, SABR's in an IllegalStateException). See ConnectionErrors,
     * which the client attempts of a fetch are told by too. Not a response ended for crawling (see CrawlCutDataSource): it answered,
     * slowly, and a stall after it is the slow line's, not an outage (see ErrorFixerController#isConnectionTooSlow).
     */
    public static boolean isConnectionError(@Nullable Throwable error) {
        return ConnectionErrors.isConnectionError(error) && getCrawlCut(error) == null;
    }

    /**
     * The response ended for crawling among it and its causes (see CrawlCutDataSource), null for none
     */
    @Nullable
    private static CrawlCutException getCrawlCut(@Nullable Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof CrawlCutException) {
                return (CrawlCutException) cause;
            }

            if (cause.getCause() == cause) {
                break;
            }
        }

        return null;
    }

    /**
     * E.g. "timed out", "response code 403", "crawled at 240 kbps (host)" (see CrawlCutDataSource), else the name of its last cause,
     * e.g. "SabrReloadPlayerError"
     */
    @VisibleForTesting
    static String describeError(Throwable error) {
        // E.g. "crawled at 240 kbps (rr3---sn-test.googlevideo.com)"
        CrawlCutException crawlCut = getCrawlCut(error);

        if (crawlCut != null) {
            return String.valueOf(crawlCut.getMessage());
        }

        Throwable last = error;

        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof InvalidResponseCodeException) {
                return "response code " + ((InvalidResponseCodeException) cause).responseCode;
            }

            last = cause;

            if (cause.getCause() == cause) {
                break;
            }
        }

        String connection = ConnectionErrors.describe(error);

        return connection != null ? connection : last.getClass().getSimpleName();
    }

    /**
     * Of a request refused with HTTP 401 or 403, what its answer said beside its code: its status text and the headers the server
     * added (its x- ones), with their values cut at MAX_REFUSAL_VALUE, e.g. "Forbidden; content-type text/plain; x-content-type-options
     * nosniff". G0FRXNDH #1-#16: TV, VISIONOS and TV_SAMSUNG were refused at once (18-39 ms) for two videos, and nothing kept told why
     * TV_DOWNGRADED alone played them. Not the body: the engines don't keep it. Null for another error.
     */
    @VisibleForTesting
    @Nullable
    static String describeRefusal(@Nullable Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof InvalidResponseCodeException) {
                InvalidResponseCodeException refused = (InvalidResponseCodeException) cause;

                if (refused.responseCode != 401 && refused.responseCode != 403) {
                    return null;
                }

                List<String> parts = new ArrayList<>();

                if (refused.responseMessage != null && !refused.responseMessage.isEmpty()) {
                    parts.add(refused.responseMessage);
                }

                if (refused.headerFields != null) {
                    for (Map.Entry<String, List<String>> header : refused.headerFields.entrySet()) {
                        String name = header.getKey() != null ? header.getKey().toLowerCase(Locale.ROOT) : null;

                        if (name == null || !(name.startsWith("x-") || name.equals("content-type") || name.equals("content-length"))) {
                            continue;
                        }

                        List<String> values = header.getValue();
                        String value = values != null && !values.isEmpty() ? String.valueOf(values.get(0)) : "";
                        parts.add(name + " " + (value.length() > MAX_REFUSAL_VALUE ? value.substring(0, MAX_REFUSAL_VALUE) + "…" : value));
                    }
                }

                if (parts.isEmpty()) {
                    return null;
                }

                StringBuilder result = new StringBuilder();

                for (String part : parts) {
                    result.append(result.length() > 0 ? "; " : "").append(part);
                }

                return result.toString();
            }

            if (cause.getCause() == cause) {
                break;
            }
        }

        return null;
    }

    /**
     * E.g. "video init chunk", "audio chunk", "manifest" (see Connections#describeLoad), null for one not known
     */
    @Nullable
    private static String describeLoad(int dataType, int trackType) {
        String kind;

        switch (dataType) {
            case C.DATA_TYPE_MEDIA_INITIALIZATION:
                kind = Connections.LOAD_INIT_CHUNK;
                break;
            case C.DATA_TYPE_MEDIA:
                kind = Connections.LOAD_CHUNK;
                break;
            case C.DATA_TYPE_MANIFEST:
                return Connections.LOAD_MANIFEST;
            default:
                return null;
        }

        String track;

        switch (trackType) {
            case C.TRACK_TYPE_VIDEO:
                track = "video";
                break;
            case C.TRACK_TYPE_AUDIO:
                track = "audio";
                break;
            case C.TRACK_TYPE_TEXT:
                track = "subtitle";
                break;
            default:
                track = null;
                break;
        }

        return track != null ? track + " " + kind : kind;
    }

    /**
     * For the error fixer's tests, in another package
     */
    @VisibleForTesting
    public static void resetForTesting() {
        resetForTesting(null);
    }

    @VisibleForTesting
    static synchronized void resetForTesting(@Nullable VideoStarts.Clock clock) {
        sErrors.clear();
        sLastError = null;
        sPreparedMs = -1;
        sPlayedMs = -1;
        sVideoId = null;
        sClock = clock != null ? clock : SystemClock::elapsedRealtime;
    }
}
