package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;

/**
 * The dubs YouTube makes by itself (AI): whether they're kept from playing for the audio language, the video's original audio instead
 * (see TrackSelectorManager#filterByLanguage). Off by default. The creator's own dubs always play.<br/>
 * Each account has its own value. Kept apart from {@link PlayerData#VIDEO_PLAYER_DATA}: SmartTube adds its values at the end of that
 * one.
 */
public class AutoDubsData extends DataSaverBase {
    // Storage layout. Don't change: the values are saved by index.
    static final int PREVENT_INDEX = 0;
    private static AutoDubsData sInstance;

    private AutoDubsData(Context context) {
        // Saved right away: a save still pending when the account changes is dropped
        super(context, true, true);
    }

    public static AutoDubsData instance(Context context) {
        if (sInstance == null) {
            sInstance = new AutoDubsData(context);
        }

        return sInstance;
    }

    public boolean isPreventEnabled() {
        return getBoolean(PREVENT_INDEX, false);
    }

    public void setPreventEnabled(boolean prevent) {
        setBoolean(PREVENT_INDEX, prevent);
    }

    /**
     * The next instance reads the saved values again
     */
    static void resetInstanceForTesting() {
        sInstance = null;
    }
}
