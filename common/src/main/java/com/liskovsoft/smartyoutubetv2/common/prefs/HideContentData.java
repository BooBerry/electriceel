package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.annotation.SuppressLint;
import android.content.Context;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataChangeBase;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import java.util.Set;

/**
 * The content hidden in the sections (Shorts, watched, upcoming, mixes, non-gaming videos of Gaming) and the Shorts and watched
 * quick toggles.<br/>
 * Hidden streams moved to Streamed or Live (see AppPrefs.migrateHiddenStreams).<br/>
 * The Home categories checked before they could be marked stay here: they're hidden until their filter is set (see CategoryFilterData).<br/>
 * The ones in use stay in MediaServiceData: the shared modules hide the content by them.
 * This keeps a copy per account and puts the account's into MediaServiceData when the account changes (see LocaleData).
 */
public class HideContentData extends DataChangeBase implements ProfileChangeListener {
    static final String HIDE_CONTENT_DATA = "hide_content_data";
    @SuppressLint("StaticFieldLeak")
    private static HideContentData sInstance;
    private final AppPrefs mPrefs;

    private HideContentData(Context context) {
        mPrefs = AppPrefs.instance(context);

        // They were for all the accounts before: each account that has been used keeps them. Empty once that's done.
        if (mPrefs.getData(HIDE_CONTENT_DATA) == null) {
            mPrefs.setData(HIDE_CONTENT_DATA, getCurrentData());
        }

        mPrefs.migrateToProfileData(HIDE_CONTENT_DATA);

        // The values just copied from the ones for all the accounts may have them
        Set<String> migrated = mPrefs.migrateHiddenStreams();

        if (!migrated.isEmpty()) {
            mPrefs.onProfileDataSynced(migrated);
        }

        // Before the values are read: an account picked in between, on another thread, would be missed
        mPrefs.addListener(this);

        // E.g. copied from the profile the account shared since the last start (see AppPrefs.copySharedProfiles)
        restoreState();
    }

    public static HideContentData instance(Context context) {
        if (sInstance == null) {
            sInstance = new HideContentData(context.getApplicationContext());
        }

        return sInstance;
    }

    /**
     * The saved values without hidden streams in Subscriptions (see AppPrefs.migrateHiddenStreams)
     *
     * @return the new values or null when they weren't hidden
     */
    static String removeHiddenStreams(String data) {
        String[] split = Helpers.splitData(data);
        int hiddenContent = Helpers.parseInt(split, 0, MediaServiceData.CONTENT_HIDDEN_DEFAULT);

        if ((hiddenContent & MediaServiceData.CONTENT_STREAMS_SUBSCRIPTIONS) == 0) {
            return null;
        }

        split[0] = String.valueOf(hiddenContent & ~MediaServiceData.CONTENT_STREAMS_SUBSCRIPTIONS);

        return Helpers.mergeData((Object[]) split);
    }

    public void setContentHidden(int content, boolean hide) {
        MediaServiceData.instance().setContentHidden(content, hide);
        persistState();
    }

    public void setShortsQuickToggleEnabled(boolean enable) {
        MediaServiceData.instance().setShortsQuickToggleEnabled(enable);
        persistState();
    }

    public void setShortsQuickToggleHiding(boolean hide) {
        MediaServiceData.instance().setShortsQuickToggleHiding(hide);
        persistState();
    }

    public void setWatchedQuickToggleEnabled(boolean enable) {
        MediaServiceData.instance().setWatchedQuickToggleEnabled(enable);
        persistState();
    }

    public void setWatchedQuickToggleHiding(boolean hide) {
        MediaServiceData.instance().setWatchedQuickToggleHiding(hide);
        persistState();
    }

    /**
     * The account (or the per account switch) has changed: its hidden content and quick toggles are the ones in use now
     */
    @Override
    public void onProfileChanged() {
        restoreState();
        onDataChange();
    }

    @Override
    public void onProfileDataSynced(Set<String> keys) {
        if (keys.contains(HIDE_CONTENT_DATA)) {
            onProfileChanged();
        }
    }

    private void restoreState() {
        String[] split = Helpers.splitData(mPrefs.getProfileData(HIDE_CONTENT_DATA));
        int hiddenContent = Helpers.parseInt(split, 0, MediaServiceData.CONTENT_HIDDEN_DEFAULT);
        boolean isShortsQuickToggleEnabled = Helpers.parseBoolean(split, 1, false);
        boolean isShortsQuickToggleHiding = Helpers.parseBoolean(split, 2, false);
        boolean isWatchedQuickToggleEnabled = Helpers.parseBoolean(split, 3, false);
        boolean isWatchedQuickToggleHiding = Helpers.parseBoolean(split, 4, false);
        MediaServiceData data = MediaServiceData.instance();

        if (data.getHiddenContentInSettings() != hiddenContent) {
            data.setHiddenContentInSettings(hiddenContent);
        }

        if (data.isShortsQuickToggleEnabled() != isShortsQuickToggleEnabled) {
            data.setShortsQuickToggleEnabled(isShortsQuickToggleEnabled);
        }

        if (data.isShortsQuickToggleHiding() != isShortsQuickToggleHiding) {
            data.setShortsQuickToggleHiding(isShortsQuickToggleHiding);
        }

        if (data.isWatchedQuickToggleEnabled() != isWatchedQuickToggleEnabled) {
            data.setWatchedQuickToggleEnabled(isWatchedQuickToggleEnabled);
        }

        if (data.isWatchedQuickToggleHiding() != isWatchedQuickToggleHiding) {
            data.setWatchedQuickToggleHiding(isWatchedQuickToggleHiding);
        }
    }

    private void persistState() {
        mPrefs.setProfileData(HIDE_CONTENT_DATA, getCurrentData());
        onDataChange();
    }

    private static String getCurrentData() {
        MediaServiceData data = MediaServiceData.instance();

        return Helpers.mergeData(data.getHiddenContentInSettings(), data.isShortsQuickToggleEnabled(), data.isShortsQuickToggleHiding(),
                data.isWatchedQuickToggleEnabled(), data.isWatchedQuickToggleHiding());
    }

    /**
     * The next instance reads the saved values again. This one stops putting them in MediaServiceData, which the other tests use too.
     */
    static void resetInstanceForTesting() {
        if (sInstance != null) {
            sInstance.mPrefs.removeListener(sInstance);
        }

        sInstance = null;
    }
}
