package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;

/**
 * YouTube's "Most replayed" graph over the seek bar of the player (see SeekBarHeatmap): whether it shows. On by default.<br/>
 * Each account has its own value. Kept apart from {@link PlayerTweaksData#VIDEO_PLAYER_TWEAKS_DATA}: SmartTube adds its values at the
 * end of that one.
 */
public class MostReplayedData extends DataSaverBase {
    // Storage layout. Don't change: the values are saved by index.
    static final int SHOW_INDEX = 0;
    private static MostReplayedData sInstance;

    private MostReplayedData(Context context) {
        // Saved right away: a save still pending when the account changes is dropped
        super(context, true, true);
    }

    public static MostReplayedData instance(Context context) {
        if (sInstance == null) {
            sInstance = new MostReplayedData(context);
        }

        return sInstance;
    }

    public boolean isShowEnabled() {
        return getBoolean(SHOW_INDEX, true);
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
