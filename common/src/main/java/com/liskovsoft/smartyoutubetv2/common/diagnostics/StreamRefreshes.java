package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.helpers.Helpers;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * A SABR video's streams fetched again while it plays, before they expire (see VideoLoaderController#refreshStreams): when, with which
 * client, why, and how it went, told in the failures of the video that follow it (see #addDetails). 3YX0TGGG #3: WEB_EMBED refused with
 * media_serving_enforcement_id_error 5h55m after its formats were fetched, about when the refresh due 5 min before their expiry would
 * have run, and nothing told whether it had run, nor whether the player had played on with the streams it fetched.
 */
public final class StreamRefreshes {
    /**
     * A failure this long after the refresh at most tells it
     */
    @VisibleForTesting
    static final long TOLD_MS = 10 * 60_000;
    /**
     * Why: due before the streams expire while it plays, played again after a pause close to their expiry, or the server asking for a
     * poToken they began without
     */
    public static final String TRIGGER_EXPIRY = "expiry";
    public static final String TRIGGER_RESUME = "resume";
    public static final String TRIGGER_POTOKEN = "poToken";
    /**
     * How it went: the player plays on with the streams fetched again, they came for another client (the player can't play on with
     * those), they couldn't be fetched, or the player refused them
     */
    public static final String OUTCOME_PLAYED_ON = "played on";
    public static final String OUTCOME_OTHER_CLIENT = "another client";
    public static final String OUTCOME_NOT_FETCHED = "not fetched";
    public static final String OUTCOME_REFUSED = "player refused";
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    @Nullable
    private static Refresh sLast;

    private static final class Refresh {
        final String videoId;
        @Nullable
        final String client;
        final String trigger;
        final long startMs;
        long endMs = -1;
        @Nullable
        String outcome;

        Refresh(String videoId, @Nullable String client, String trigger, long startMs) {
            this.videoId = videoId;
            this.client = client;
            this.trigger = trigger;
            this.startMs = startMs;
        }
    }

    private StreamRefreshes() {
    }

    /**
     * Its streams are fetched again (see VideoLoaderController#refreshStreams)
     *
     * @param trigger TRIGGER_EXPIRY, TRIGGER_RESUME or TRIGGER_POTOKEN
     */
    public static synchronized void onStart(String videoId, @Nullable String client, String trigger) {
        sLast = new Refresh(videoId, client, trigger, sClock.now());
    }

    /**
     * How the refresh of the video went (one of the OUTCOME_ ones), with what failed after it when there's more to say, e.g. "another
     * client, WEB"
     */
    public static synchronized void onEnd(String videoId, String outcome) {
        Refresh last = sLast;

        if (last != null && last.videoId.equals(videoId) && last.endMs < 0) {
            last.endMs = sClock.now();
            last.outcome = outcome;
        }
    }

    /**
     * A failure of the video: its refresh of the last TOLD_MS, as streamsRefresh: {agoMs (since it began), client, trigger, ms (how
     * long it took; null while it goes on), outcome (null while it goes on)}
     */
    public static synchronized void addDetails(PlayerFailure failure, @Nullable String videoId) {
        Refresh last = sLast;
        long now = sClock.now();

        if (last == null || !Helpers.equals(last.videoId, videoId) || now - last.startMs > TOLD_MS) {
            return;
        }

        try {
            JSONObject refresh = new JSONObject();
            refresh.put("agoMs", Math.max(0, now - last.startMs));
            refresh.put("client", last.client != null ? last.client : JSONObject.NULL);
            refresh.put("trigger", last.trigger);
            refresh.put("ms", last.endMs >= 0 ? last.endMs - last.startMs : JSONObject.NULL);
            refresh.put("outcome", last.outcome != null ? last.outcome : JSONObject.NULL);
            failure.detail("streamsRefresh", refresh);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    @VisibleForTesting
    static synchronized void resetForTesting() {
        sLast = null;
        sClock = SystemClock::elapsedRealtime;
    }
}
