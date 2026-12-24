package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import androidx.annotation.VisibleForTesting;

import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.videoinfo.V2.WebStoryboardLookup;
import com.liskovsoft.youtubeapi.videoinfo.V2.WebStoryboardLookup.Lookup;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * The lookups of videos' larger seek previews (see WebStoryboardLookup), each kept with the play it was made for (see
 * Plays#onLargePreviews): a refusal or a failure showed only as blurrier previews, and nothing told how often. The ones that worked
 * too: without them, how often isn't known.
 */
final class LargePreviews {
    private LargePreviews() {
    }

    /**
     * Each lookup made from now on is kept with its play (see VideoStarts#init)
     */
    static void init() {
        WebStoryboardLookup.setListener(lookup -> {
            // Made into text here, on the lookup's thread: the main thread only keeps it
            JSONObject json = toJson(lookup);
            boolean isFailure = isFailure(lookup);
            Utils.post(() -> Plays.onLargePreviews(lookup.videoId, json, isFailure));
        });
    }

    /**
     * The previews stay as they are for it, though there may be larger ones
     */
    @VisibleForTesting
    static boolean isFailure(Lookup lookup) {
        return !WebStoryboardLookup.RESULT_OK.equals(lookup.result) && !WebStoryboardLookup.RESULT_NONE.equals(lookup.result);
    }

    /**
     * {"ts", "ms", "result", "frames", "error"}: no ms when it wasn't asked. Without its video's id: the play's is.
     */
    @VisibleForTesting
    static JSONObject toJson(Lookup lookup) {
        JSONObject result = new JSONObject();

        try {
            result.put("ts", lookup.ts);

            if (lookup.ms >= 0) {
                result.put("ms", lookup.ms);
            }

            result.put("result", lookup.result);

            if (lookup.frames != null) {
                result.put("frames", lookup.frames);
            }

            // E.g. "timed out (www.youtube.com)": the request's URL is in its message (see RetrofitHelper#getResponse)
            String error = Scrubber.scrub(lookup.reason != null ? lookup.reason : ErrorMessages.describe(lookup.error));

            if (error != null) {
                result.put("error", error);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }
}
