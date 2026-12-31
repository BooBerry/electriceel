package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.sharedutils.okhttp.LastLookups;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Of a failure whose server's name didn't resolve: whether the other names the app asked for lately did (see LastLookups). A DNS that
 * leaves YouTube out needs another DNS, one that gives nothing is the network's. 2G9BKN2J #1: told only by the submission having arrived.
 */
public final class NameLookups {
    /**
     * An older lookup doesn't tell how the network is now
     */
    private static final long RECENT_MS = 5 * 60 * 1_000;
    private static final int MAX_TOLD = 10;
    /**
     * The domains the app asks for by itself: a name of another may be the user's own server's (a proxy, a storage), told as other
     */
    private static final String[] KNOWN_DOMAINS = {"googlevideo.com", "youtube.com", "youtubei.googleapis.com", "ytimg.com", "ggpht.com",
            "googleusercontent.com", "google.com", "googleapis.com", "gstatic.com", "github.com", "githubusercontent.com", "ajay.app",
            "aisloplist.com"};
    private static final String HOST_OTHER = "other";

    private NameLookups() {
    }

    /**
     * lookups: each name's last lookup of the last 5 minutes, the newest first, the failed one's too, as {"host", "resolved", "agoMs"}.
     * Nothing for another error, nor when none is known (e.g. they were Cronet's).
     */
    public static void addDetails(PlayerFailure failure, @Nullable Throwable error) {
        if (ErrorMessages.isNoAddress(error) || ConnectionErrors.NO_ADDRESS.equals(ConnectionErrors.describe(error))) {
            JSONArray lookups = describe();

            if (lookups.length() > 0) {
                failure.detail("lookups", lookups);
            }
        }
    }

    private static JSONArray describe() {
        JSONArray result = new JSONArray();

        try {
            for (LastLookups.Lookup lookup : LastLookups.getWithin(RECENT_MS)) {
                if (result.length() >= MAX_TOLD) {
                    break;
                }

                JSONObject item = new JSONObject();
                item.put("host", describeHost(lookup.hostname));
                item.put("resolved", lookup.isResolved);
                item.put("agoMs", lookup.getAgoMs());
                result.put(item);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    @VisibleForTesting
    static String describeHost(String hostname) {
        String name = hostname.toLowerCase(Locale.ROOT);

        for (String domain : KNOWN_DOMAINS) {
            if (name.equals(domain) || name.endsWith("." + domain)) {
                return name;
            }
        }

        return HOST_OTHER;
    }
}
