package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;

/**
 * The language of the second subtitles, shown under the first (see SecondSubtitlesController). Off by default.<br/>
 * Each account has its own value.
 */
public class SecondSubtitlesData extends DataSaverBase {
    // Storage layout. Don't change: the values are saved by index.
    private static final int LANGUAGE_INDEX = 0;
    private static final int NAME_INDEX = 1;
    private static SecondSubtitlesData sInstance;

    private SecondSubtitlesData(Context context) {
        // Saved right away: a save still pending when the account changes is dropped
        super(context, true, true);
    }

    public static SecondSubtitlesData instance(Context context) {
        if (sInstance == null) {
            sInstance = new SecondSubtitlesData(context);
        }

        return sInstance;
    }

    /**
     * YouTube's code of the language, e.g. "de" or "zh-Hans", null when off
     */
    @Nullable
    public String getLanguage() {
        String language = getString(LANGUAGE_INDEX, null);
        return TextUtils.isEmpty(language) ? null : language;
    }

    /**
     * The language's name as YouTube listed it, e.g. "German": shown for it on a video that doesn't have it. Null when off.
     */
    @Nullable
    public String getName() {
        return getLanguage() != null ? getString(NAME_INDEX, null) : null;
    }

    /**
     * @param language null for off
     */
    public void setLanguage(@Nullable String language, @Nullable String name) {
        // The language first: each set tells the listeners (see SecondSubtitlesController#onDataChange)
        setString(LANGUAGE_INDEX, language != null ? language : "");
        setString(NAME_INDEX, language != null && name != null ? name : "");
    }

    /**
     * The next instance reads the saved values again
     */
    static void resetInstanceForTesting() {
        sInstance = null;
    }
}
