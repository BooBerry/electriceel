package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;

/**
 * The chapters YouTube makes by itself for a video whose creator made none (see MediaItemMetadata.isAutoChapters): whether they show.
 * Off by default. The creator's chapters always show.<br/>
 * Each account has its own value. Kept apart from {@link PlayerTweaksData#VIDEO_PLAYER_TWEAKS_DATA}: SmartTube adds its values at the
 * end of that one.
 */
public class AutoChaptersData extends DataSaverBase {
    // Storage layout. Don't change: the values are saved by index.
    static final int SHOW_INDEX = 0;
    private static AutoChaptersData sInstance;

    private AutoChaptersData(Context context) {
        // Saved right away: a save still pending when the account changes is dropped
        super(context, true, true);
    }

    public static AutoChaptersData instance(Context context) {
        if (sInstance == null) {
            sInstance = new AutoChaptersData(context);
        }

        return sInstance;
    }

    public boolean isShowEnabled() {
        return getBoolean(SHOW_INDEX, false);
    }

    public void setShowEnabled(boolean show) {
        setBoolean(SHOW_INDEX, show);
    }

    /**
     * The next instance reads the saved values again
     */
    static void resetInstanceForTesting() {
        sInstance = null;
    }
}
