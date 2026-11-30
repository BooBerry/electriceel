package com.liskovsoft.smartyoutubetv2.common.settingssearch;

import android.content.Context;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The texts searched in the settings, the latest first, as the search history of the videos: each account has its own. A text is
 * kept once, at the place of its latest search (case doesn't matter), and the oldest go past {@link #MAX_SIZE}.
 */
public final class SettingsSearchHistory {
    private static final String SETTINGS_SEARCH_HISTORY = "settings_search_history";
    private static final int MAX_SIZE = 10;
    /**
     * Between the texts kept (see Helpers.mergeList): a text can't have it
     */
    private static final String DELIM = "%AR%";
    private final AppPrefs mAppPrefs;

    private SettingsSearchHistory(Context context) {
        mAppPrefs = AppPrefs.instance(context);
    }

    public static SettingsSearchHistory instance(Context context) {
        return new SettingsSearchHistory(context.getApplicationContext());
    }

    /**
     * @return the latest first
     */
    public List<String> get() {
        String[] texts = Helpers.splitArray(mAppPrefs.getProfileData(SETTINGS_SEARCH_HISTORY));

        return texts != null ? new ArrayList<>(Arrays.asList(texts)) : new ArrayList<>();
    }

    public void add(String text) {
        String searched = text != null ? text.replace(DELIM, " ").trim() : "";

        if (searched.isEmpty()) {
            return;
        }

        List<String> history = get();
        String key = searched.toLowerCase(Locale.ROOT);

        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i).toLowerCase(Locale.ROOT).equals(key)) {
                history.remove(i);
            }
        }

        history.add(0, searched);

        while (history.size() > MAX_SIZE) {
            history.remove(history.size() - 1);
        }

        mAppPrefs.setProfileData(SETTINGS_SEARCH_HISTORY, Helpers.mergeList(history));
    }

    public void clear() {
        mAppPrefs.setProfileData(SETTINGS_SEARCH_HISTORY, "");
    }
}
