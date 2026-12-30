package com.liskovsoft.smartyoutubetv2.common.misc;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;

import java.util.List;

/**
 * When Home is loaded again as it's shown, which takes the user back to its top. The app opened on it (e.g. from the launcher): once it's
 * older than YouTube says it keeps ("responseContext.maxAgeSeconds", 20 min for the TV's Home). Gone back to from another screen of the
 * app: only after 3 hours, the user goes on from the card they left. The 20 min were for both, and a watch was enough at any age: Home
 * went back to its top after every video (#286).
 */
public final class HomeFreshness {
    /**
     * As long as YouTube keeps the TV's Home, for an answer that doesn't say
     */
    public static final long DEFAULT_MAX_AGE_MS = 20 * 60 * 1_000;
    /**
     * Gone back to from the player or another screen of the app, whatever YouTube says
     */
    public static final long IN_APP_MAX_AGE_MS = 3 * 60 * 60 * 1_000;

    private HomeFreshness() {
    }

    /**
     * @param loadTimeMs  when Home was loaded, -1 for none
     * @param maxAgeMs    how long YouTube says it keeps, 0 for an answer that doesn't say (see getMaxAgeMs)
     * @param isAppOpened the app was opened on it, not gone back to from another of its screens (see AppOpenTracker)
     */
    public static boolean isOutdated(long loadTimeMs, long maxAgeMs, boolean isAppOpened, long nowMs) {
        if (loadTimeMs == -1) {
            return false;
        }

        long keptMs = !isAppOpened ? IN_APP_MAX_AGE_MS : maxAgeMs > 0 ? maxAgeMs : DEFAULT_MAX_AGE_MS;

        return nowMs - loadTimeMs >= keptMs;
    }

    /**
     * How long YouTube says the rows keep: the first of them that says, 0 for none
     */
    public static long getMaxAgeMs(@Nullable List<MediaGroup> groups) {
        if (groups == null) {
            return 0;
        }

        for (MediaGroup group : groups) {
            long maxAgeMs = group != null ? group.getMaxAgeMs() : 0;

            if (maxAgeMs > 0) {
                return maxAgeMs;
            }
        }

        return 0;
    }
}
