package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import androidx.annotation.VisibleForTesting;

import com.liskovsoft.leanbackassistant.search.VideoContentProvider;
import com.liskovsoft.smartyoutubetv2.common.prefs.SearchData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

/**
 * "Disable search history" for the searches the system asks the app for (its global search, e.g. the voice search of the remote). They're
 * made as the selected account, so the results are its own, and YouTube keeps them in its search history: cleared after them, as the app's
 * own search does when it's closed (see SearchPresenter#disposeActions).
 */
public final class GlobalSearchHistory {
    /**
     * One clear for several searches: the system can ask again and again as the user types or speaks
     */
    @VisibleForTesting
    static final long CLEAR_DELAY_MS = 5_000;

    private GlobalSearchHistory() {
    }

    /**
     * Called when the app starts: the system can search with nothing else of it running
     */
    public static void init(Context context) {
        VideoContentProvider.setOnSearched(
                createOnSearched(context.getApplicationContext(), () -> MediaServiceManager.instance().clearSearchHistory()));
    }

    /**
     * @return runs after each search, on any thread
     */
    @VisibleForTesting
    static Runnable createOnSearched(Context context, Runnable clearHistory) {
        // On the main thread: the settings are the account's by then, and changed there
        Runnable clearIfDisabled = () -> {
            if (SearchData.instance(context).isSearchHistoryDisabled()) {
                clearHistory.run();
            }
        };

        return () -> Utils.postDelayed(clearIfDisabled, CLEAR_DELAY_MS);
    }
}
