package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import com.google.android.exoplayer2.source.sabr.SabrAheadLog;
import com.google.android.exoplayer2.source.sabr.SabrAheadLog.Requests;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What a SABR video asked for beside the player's own requests (see SabrAheadLog), with its start and its stalls: how much of the line
 * and the CPU it took, and whether it came. ZD2DGF9V's slow start and V69CZSBF #1's stall had the cache warmer's threads and nothing
 * about what they did.
 */
final class AheadRequests {
    private static final float MB = 1_000_000f;

    private AheadRequests() {
    }

    /**
     * Each kind asked for between the times, from its first request to its last answer, cut to them, as stages of a start's buffering
     * (in the elapsed time), e.g. "24 asked, 18 answered in 640 ms each, 6 open, 37.7 MB (rr1---sn-a.googlevideo.com, …)"
     */
    static List<VideoStart.Stage> take(long fromMs, long toMs) {
        List<VideoStart.Stage> result = new ArrayList<>();
        addStage(result, VideoStarts.STAGE_CACHE_WARMER, SabrAheadLog.getWarmed(), fromMs, toMs);
        addStage(result, VideoStarts.STAGE_ASKED_AHEAD, SabrAheadLog.getPrefetched(), fromMs, toMs);

        return result;
    }

    private static void addStage(List<VideoStart.Stage> result, String name, Requests requests, long fromMs, long toMs) {
        long startMs = requests.getStartMs();

        if (startMs < fromMs || startMs > toMs) {
            return; // none, or another playback's
        }

        long endMs = requests.getOpenCount() > 0 ? toMs : Math.min(Math.max(requests.getLastMs(), startMs + 1), toMs);
        result.add(new VideoStart.Stage(name, describe(requests), 1, startMs, endMs));
    }

    private static String describe(Requests requests) {
        StringBuilder result = new StringBuilder(requests.getAskedCount() + " asked, " + requests.getAnsweredCount() + " answered");

        if (requests.getAverageMs() >= 0) {
            result.append(" in ").append(requests.getAverageMs()).append(" ms each");
        }

        if (requests.getOpenCount() > 0) {
            result.append(", ").append(requests.getOpenCount()).append(" open");
        }

        return result.append(String.format(Locale.US, ", %.1f MB (", requests.getBytes() / MB))
                .append(android.text.TextUtils.join(", ", requests.getHosts())).append(")").toString();
    }

    /**
     * With a stall: cacheWarmer and askedAhead, each {open, asked, answered, averageMs, bytes, sinceMs (since its first), lastAgoMs,
     * servers}. None for one that asked for nothing.
     */
    static void addDetails(PlayerFailure failure) {
        addDetail(failure, "cacheWarmer", SabrAheadLog.getWarmed());
        addDetail(failure, "askedAhead", SabrAheadLog.getPrefetched());
    }

    private static void addDetail(PlayerFailure failure, String name, Requests requests) {
        if (requests.getStartMs() >= 0) {
            failure.detail(name, toJson(requests));
        }
    }

    private static JSONObject toJson(Requests requests) {
        long nowMs = SystemClock.elapsedRealtime();

        try {
            return new JSONObject()
                    .put("open", requests.getOpenCount())
                    .put("asked", requests.getAskedCount())
                    .put("answered", requests.getAnsweredCount())
                    .put("averageMs", requests.getAverageMs() >= 0 ? requests.getAverageMs() : null)
                    .put("bytes", requests.getBytes())
                    .put("sinceMs", nowMs - requests.getStartMs())
                    .put("lastAgoMs", nowMs - requests.getLastMs())
                    .put("servers", new JSONArray(requests.getHosts()));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
