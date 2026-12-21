package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

/**
 * Hides videos with fewer or more views than the chosen counts from the chosen sections (see ViewsFilter)
 */
public class ViewsData extends RangeFilterData {
    private static final int[] FEWER_VIEWS = {100, 500, 1_000, 10_000, 100_000};
    private static final int[] MORE_VIEWS = {1_000_000, 10_000_000, 100_000_000};
    private static ViewsData sInstance;

    private ViewsData(Context context) {
        super(context, FEWER_VIEWS, MORE_VIEWS);
    }

    public static ViewsData instance(Context context) {
        if (sInstance == null) {
            sInstance = new ViewsData(context);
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
