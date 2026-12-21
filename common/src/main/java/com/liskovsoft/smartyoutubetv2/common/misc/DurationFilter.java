package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.prefs.DurationData;

/**
 * Hides videos shorter or longer than the durations of the Hide content setting (see DurationData).<br/>
 * The duration is the one on the card (see Video.getDurationMs). A video without one (e.g. a card with another badge, a stream that
 * ended after more than a thousand hours) is never hidden. The cards that aren't regular videos are left out before (see VideoGroup).
 */
public class DurationFilter {
    private static final long MINUTE_MS = 60_000;
    private static final int MINUTES_IN_HOUR = 60;

    /**
     * @param sectionId the browse section the video is shown in (MediaGroup.TYPE_*)
     * @param durationMs the duration of the video, 0 or less when it isn't known
     */
    public static boolean isHidden(Context context, int sectionId, long durationMs) {
        // Not kept, like in OldVideoFilter: after DurationData.resetInstanceForTesting a kept one would be stale
        DurationData data = DurationData.instance(context);

        return durationMs > 0 && data.isHidingEnabled(sectionId) && data.isOutside(durationMs, MINUTE_MS);
    }

    /**
     * The section can be picked in the settings: the ones of Hide videos older than, but Shorts and Notifications, whose cards have
     * no duration.
     */
    public static boolean isSupportedSection(int sectionId) {
        return OldVideoFilter.isSupportedSection(sectionId) && sectionId != MediaGroup.TYPE_SHORTS
                && sectionId != MediaGroup.TYPE_NOTIFICATIONS;
    }

    /**
     * @return e.g. "4 minutes" or "1 hour"
     */
    public static String getDurationTitle(Context context, int minutes) {
        if (minutes % MINUTES_IN_HOUR == 0) {
            int hours = minutes / MINUTES_IN_HOUR;
            return context.getResources().getQuantityString(R.plurals.hours, hours, String.valueOf(hours));
        }

        return context.getResources().getQuantityString(R.plurals.minutes, minutes, String.valueOf(minutes));
    }
}
