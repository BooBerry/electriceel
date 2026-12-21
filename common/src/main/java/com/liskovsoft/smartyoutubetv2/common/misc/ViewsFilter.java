package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.icu.text.CompactDecimalFormat;
import android.icu.text.CompactDecimalFormat.CompactStyle;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.locale.LocaleUtility;
import com.liskovsoft.smartyoutubetv2.common.prefs.ViewsData;
import com.liskovsoft.smartyoutubetv2.common.utils.CompactInfo;

/**
 * Hides videos with fewer or more views than the counts of the Hide content setting (see ViewsData).<br/>
 * The views come from the card (e.g. "1.2M views • 3 years ago"), as YouTube cuts them: "1.2M" counts as 1,200,000. Only English
 * counts are known, like in OldVideoFilter: a video without one (e.g. members only, another app language) is never hidden.
 * The cards that aren't regular videos are left out before (see VideoGroup).
 */
public class ViewsFilter {
    /**
     * @param sectionId the browse section the video is shown in (MediaGroup.TYPE_*)
     * @param info the second title of the card
     */
    public static boolean isHidden(Context context, int sectionId, CharSequence info) {
        // Not kept, like in OldVideoFilter: after ViewsData.resetInstanceForTesting a kept one would be stale
        ViewsData data = ViewsData.instance(context);

        // The setting first: the line is only read when it's on
        if (!data.isHidingEnabled(sectionId)) {
            return false;
        }

        long views = CompactInfo.getViewCount(info);

        return views != -1 && data.isOutside(views, 1);
    }

    /**
     * The section can be picked in the settings: the ones of Hide videos older than, but Shorts, Notifications and Kids, whose cards
     * have no views.
     */
    public static boolean isSupportedSection(int sectionId) {
        return OldVideoFilter.isSupportedSection(sectionId) && sectionId != MediaGroup.TYPE_SHORTS
                && sectionId != MediaGroup.TYPE_NOTIFICATIONS && sectionId != MediaGroup.TYPE_KIDS_HOME;
    }

    /**
     * @return the count as the cards show one, in the app's language: e.g. "1K" or "10M" in English
     */
    public static String getCountTitle(Context context, int views) {
        return CompactDecimalFormat.getInstance(LocaleUtility.getCurrentLocale(context), CompactStyle.SHORT).format(views);
    }
}
