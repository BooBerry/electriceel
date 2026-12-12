package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;

/**
 * The top right corner clocks of the player (the clock and the ending time, see PlayerData.isGlobalClockEnabled): whether they show
 * and hide with the controls, and the date under the clock. Off by default: always on the screen. Each video starts with it, the clocks button turns it on or off
 * for that video (see PlayerUIController).<br/>
 * Each account has its own value. Kept apart from {@link PlayerData#VIDEO_PLAYER_DATA}: SmartTube adds its values at the end of that one.
 */
public class PlayerClockData extends DataSaverBase {
    // Storage layout. Don't change: the values are saved by index.
    static final int AUTO_HIDE_INDEX = 0;
    static final int DATE_INDEX = 1;
    private static PlayerClockData sInstance;

    private PlayerClockData(Context context) {
        // Saved right away: a save still pending when the account changes is dropped
        super(context, true, true);
    }

    public static PlayerClockData instance(Context context) {
        if (sInstance == null) {
            sInstance = new PlayerClockData(context);
        }

        return sInstance;
    }

    public boolean isAutoHideEnabled() {
        return getBoolean(AUTO_HIDE_INDEX, false);
    }

    public void setAutoHideEnabled(boolean enable) {
        setBoolean(AUTO_HIDE_INDEX, enable);
    }

    /**
     * The date ("Sat Dec 12") under the clock of the corner (see PlayerData.isGlobalClockEnabled), off by default
     */
    public boolean isDateEnabled() {
        return getBoolean(DATE_INDEX, false);
    }

    public void setDateEnabled(boolean enable) {
        setBoolean(DATE_INDEX, enable);
    }

    /**
     * The next instance reads the saved values again
     */
    static void resetInstanceForTesting() {
        sInstance = null;
    }
}
