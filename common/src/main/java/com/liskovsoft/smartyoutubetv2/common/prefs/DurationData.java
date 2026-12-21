package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

/**
 * Hides videos shorter or longer than the chosen durations (minutes) from the chosen sections (see DurationFilter)
 */
public class DurationData extends RangeFilterData {
    // 4 and 20 as YouTube's search filters. The longer ones are for the streams that ended.
    private static final int[] SHORTER_MINUTES = {1, 2, 4, 10};
    private static final int[] LONGER_MINUTES = {20, 30, 60, 120, 180};
    private static DurationData sInstance;

    private DurationData(Context context) {
        super(context, SHORTER_MINUTES, LONGER_MINUTES);
    }

    public static DurationData instance(Context context) {
        if (sInstance == null) {
            sInstance = new DurationData(context);
        }

        return sInstance;
    }

    /**
     * The next instance reads the saved values again
     */
    static void resetInstanceForTesting() {
        sInstance = null;
    }
}
