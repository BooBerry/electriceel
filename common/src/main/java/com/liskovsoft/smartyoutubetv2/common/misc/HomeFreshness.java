package com.liskovsoft.smartyoutubetv2.common.misc;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;

import java.util.List;

/**
 * When Home is loaded again as it's shown, as YouTube's own app does: once it's older than YouTube says it keeps
 * ("responseContext.maxAgeSeconds", 20 min for the TV's Home), or once the account has changed something that changes its feed while
 * Home was away (a watch, a like, a subscription, a "Not interested", see ContentService#getLastChangeTimeMs). It was 3 hours,
 * whatever YouTube said, and Home was older than the official app's.
 */
public final class HomeFreshness {
    /**
     * As long as YouTube keeps the TV's Home, for an answer that doesn't say
     */
    public static final long DEFAULT_MAX_AGE_MS = 20 * 60 * 1_000;

    private HomeFreshness() {
    }

    /**
     * @param loadTimeMs when Home was loaded, -1 for none
     * @param maxAgeMs   how long YouTube says it keeps, 0 for an answer that doesn't say (see getMaxAgeMs)
     * @param isChanged  the account has changed something since it was loaded
     */
    public static boolean isOutdated(long loadTimeMs, long maxAgeMs, boolean isChanged, long nowMs) {
        if (loadTimeMs == -1) {
            return false;
        }

        if (isChanged) {
            return true;
        }

        return nowMs - loadTimeMs >= (maxAgeMs > 0 ? maxAgeMs : DEFAULT_MAX_AGE_MS);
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
