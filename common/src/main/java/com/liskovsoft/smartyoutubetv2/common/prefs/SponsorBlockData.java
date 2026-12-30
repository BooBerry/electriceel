package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Build.VERSION;
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SponsorBlockController.SegmentAction;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Each account has its own, except the alt server: the shared modules read it from GlobalPreferences
 */
public class SponsorBlockData implements ProfileChangeListener {
    public static final int ACTION_UNDEFINED = -1;
    public static final int ACTION_SKIP_ONLY = 0;
    public static final int ACTION_SKIP_WITH_TOAST = 1;
    public static final int ACTION_SHOW_DIALOG = 2;
    public static final int ACTION_DO_NOTHING = 3;
    /**
     * Skips, then a button goes back to where the skip began, for a few seconds (see SponsorBlockController#undoableSkip)
     */
    public static final int ACTION_SKIP_WITH_UNDO = 4;
    static final String SPONSOR_BLOCK_DATA = "content_block_data";
    @SuppressLint("StaticFieldLeak")
    private static SponsorBlockData sInstance;
    private final AppPrefs mAppPrefs;
    private boolean mIsSponsorBlockEnabled;
    private final Set<String> mColorCategories = new LinkedHashSet<>();
    private final Set<SegmentAction> mActions = new LinkedHashSet<>();
    private final Set<String> mExcludedChannels = new LinkedHashSet<>();
    private boolean mIsDontSkipSegmentAgainEnabled;
    private boolean mIsPaidContentNotificationEnabled;
    private long mIgnoredDurationMs;
    private Map<String, Integer> mSegmentLocalizedMapping;
    private Map<String, Integer> mSegmentColorMapping;
    private Set<String> mAllCategories;

    private SponsorBlockData(Context context) {
        mAppPrefs = AppPrefs.instance(context);
        initLocalizedMapping();
        initColorMapping();
        initAllCategories();
        // Before the values are read: an account picked in between, on another thread, would be missed
        mAppPrefs.addListener(this);
        restoreState();
    }

    public static SponsorBlockData instance(Context context) {
        if (sInstance == null) {
            sInstance = new SponsorBlockData(context.getApplicationContext());
        }

        return sInstance;
    }

    private void initLocalizedMapping() {
        mSegmentLocalizedMapping = new HashMap<>();
        mSegmentLocalizedMapping.put(SponsorSegment.CATEGORY_SPONSOR, R.string.content_block_sponsor);
        mSegmentLocalizedMapping.put(SponsorSegment.CATEGORY_INTRO, R.string.content_block_intro);
        mSegmentLocalizedMapping.put(SponsorSegment.CATEGORY_OUTRO, R.string.content_block_outro);
        mSegmentLocalizedMapping.put(SponsorSegment.CATEGORY_SELF_PROMO, R.string.content_block_self_promo);
        mSegmentLocalizedMapping.put(SponsorSegment.CATEGORY_INTERACTION, R.string.content_block_interaction);
        mSegmentLocalizedMapping.put(SponsorSegment.CATEGORY_MUSIC_OFF_TOPIC, R.string.content_block_music_off_topic);
        mSegmentLocalizedMapping.put(SponsorSegment.CATEGORY_PREVIEW_RECAP, R.string.content_block_preview_recap);
        mSegmentLocalizedMapping.put(SponsorSegment.CATEGORY_POI_HIGHLIGHT, R.string.content_block_highlight);
        mSegmentLocalizedMapping.put(SponsorSegment.CATEGORY_FILLER, R.string.content_block_filler);
        mSegmentLocalizedMapping.put(SponsorSegment.CATEGORY_HOOK, R.string.content_block_hook);
    }

    private void initColorMapping() {
        mSegmentColorMapping = new HashMap<>();
        mSegmentColorMapping.put(SponsorSegment.CATEGORY_SPONSOR, R.color.green);
        mSegmentColorMapping.put(SponsorSegment.CATEGORY_INTRO, R.color.cyan);
        mSegmentColorMapping.put(SponsorSegment.CATEGORY_OUTRO, R.color.blue);
        mSegmentColorMapping.put(SponsorSegment.CATEGORY_SELF_PROMO, R.color.yellow);
        mSegmentColorMapping.put(SponsorSegment.CATEGORY_INTERACTION, R.color.magenta);
        mSegmentColorMapping.put(SponsorSegment.CATEGORY_MUSIC_OFF_TOPIC, R.color.orange_peel);
        mSegmentColorMapping.put(SponsorSegment.CATEGORY_PREVIEW_RECAP, R.color.light_blue);
        mSegmentColorMapping.put(SponsorSegment.CATEGORY_POI_HIGHLIGHT, R.color.light_pink);
        mSegmentColorMapping.put(SponsorSegment.CATEGORY_FILLER, R.color.electric_violet);
        mSegmentColorMapping.put(SponsorSegment.CATEGORY_HOOK, R.color.sponsor_hook);
    }

    private void initAllCategories() {
        mAllCategories = new LinkedHashSet<>();
        mAllCategories.add(SponsorSegment.CATEGORY_SPONSOR);
        mAllCategories.add(SponsorSegment.CATEGORY_INTRO);
        mAllCategories.add(SponsorSegment.CATEGORY_OUTRO);
        mAllCategories.add(SponsorSegment.CATEGORY_INTERACTION);
        mAllCategories.add(SponsorSegment.CATEGORY_SELF_PROMO);
        mAllCategories.add(SponsorSegment.CATEGORY_MUSIC_OFF_TOPIC);
        mAllCategories.add(SponsorSegment.CATEGORY_PREVIEW_RECAP);
        mAllCategories.add(SponsorSegment.CATEGORY_HOOK);
        mAllCategories.add(SponsorSegment.CATEGORY_POI_HIGHLIGHT);
        mAllCategories.add(SponsorSegment.CATEGORY_FILLER);
    }

    public Integer getLocalizedRes(String segmentCategory) {
        return mSegmentLocalizedMapping.get(segmentCategory);
    }

    public Integer getColorRes(String segmentCategory) {
        return mSegmentColorMapping.get(segmentCategory);
    }

    public Set<String> getAllCategories() {
        return Collections.unmodifiableSet(mAllCategories);
    }

    /**
     * Of the categories this version knows only (see #getActions): a segment of another has no color here, and its seek bar markers
     * threw (SponsorBlockController#toSeekBarSegments), which left the video's segments unskipped
     */
    public Set<String> getEnabledCategories() {
        Set<String> enabledCategories = new HashSet<>();

        for (SegmentAction action : mActions) {
            if (action.actionType != ACTION_DO_NOTHING) {
                enabledCategories.add(action.segmentCategory);
            }
        }

        enabledCategories.addAll(mColorCategories);
        enabledCategories.retainAll(mAllCategories);

        return Collections.unmodifiableSet(enabledCategories);
    }

    public void enableColorMarker(String segmentCategory) {
        mColorCategories.add(segmentCategory);
        persistState();
    }

    public void disableColorMarker(String segmentCategory) {
        mColorCategories.remove(segmentCategory);
        persistState();
    }

    public boolean isColorMarkerEnabled(String segmentCategory) {
        return mColorCategories.contains(segmentCategory);
    }

    public boolean isColorMarkersEnabled() {
        return !mColorCategories.isEmpty();
    }

    public void excludeChannel(String channelId) {
        mExcludedChannels.add(channelId);
        persistState();
    }

    public void stopExcludingChannel(String channelId) {
        mExcludedChannels.remove(channelId);
        persistState();
    }

    public boolean isChannelExcluded(String channelId) {
        return mExcludedChannels.contains(channelId);
    }

    public void toggleExcludeChannel(String channelId) {
        if (channelId == null) {
            return;
        }

        if (isChannelExcluded(channelId)) {
            stopExcludingChannel(channelId);
        } else {
            excludeChannel(channelId);
        }
    }

    /**
     * Of the categories this version knows: the storage sync may bring another's from a newer version, which has no name or color
     * here, and the settings crashed showing it. Its action is kept, saved and synced back as it came.
     */
    public Set<SegmentAction> getActions() {
        Set<SegmentAction> result = new LinkedHashSet<>();

        for (SegmentAction action : mActions) {
            if (mAllCategories.contains(action.segmentCategory)) {
                result.add(action);
            }
        }

        return Collections.unmodifiableSet(result);
    }

    public int getAction(String segmentCategory) {
        for (SegmentAction action : mActions) {
            if (Helpers.equals(action.segmentCategory, segmentCategory)) {
                return action.actionType;
            }
        }

        return ACTION_UNDEFINED;
    }

    public void setAction(String segmentCategory, int actionType) {
        for (SegmentAction action : mActions) {
            if (Helpers.equals(action.segmentCategory, segmentCategory)) {
                action.actionType = actionType;
                break;
            }
        }

        persistState();
    }

    public boolean isSponsorBlockEnabled() {
        return mIsSponsorBlockEnabled;
    }

    public void setSponsorBlockEnabled(boolean enabled) {
        mIsSponsorBlockEnabled = enabled;
        persistState();
    }

    public boolean isActionsEnabled() {
        for (SegmentAction action : mActions) {
            if (action.actionType != ACTION_DO_NOTHING) {
                return true;
            }
        }

        return false;
    }

    public boolean isDontSkipSegmentAgainEnabled() {
        return mIsDontSkipSegmentAgainEnabled;
    }

    public void setDontSkipSegmentAgainEnabled(boolean enabled) {
        mIsDontSkipSegmentAgainEnabled = enabled;
        persistState();
    }

    public boolean isPaidContentNotificationEnabled() {
        return mIsPaidContentNotificationEnabled;
    }

    public void setPaidContentNotificationEnabled(boolean enabled) {
        mIsPaidContentNotificationEnabled = enabled;
        persistState();
    }

    public long getIgnoredDurationMs() {
        return mIgnoredDurationMs;
    }

    public void setIgnoredDurationMs(long durationMs) {
        mIgnoredDurationMs = durationMs;
        persistState();
    }

    public boolean isAltServerEnabled() {
        return GlobalPreferences.instance(mAppPrefs.getContext()).isContentBlockAltServerEnabled();
    }

    public void enableAltServer(boolean enabled) {
        GlobalPreferences.instance(mAppPrefs.getContext()).setContentBlockAltServerEnabled(enabled);
    }

    /**
     * One at a time: the first read may be off the main thread (Submit data), and the account may change during it
     */
    private synchronized void restoreState() {
        String data = mAppPrefs.getProfileData(SPONSOR_BLOCK_DATA);

        String[] split = Helpers.splitData(data);

        mIsSponsorBlockEnabled = Helpers.parseBoolean(split, 0, VERSION.SDK_INT > 19); // Android 4 may have memory problems
        // categories: index 2
        // don't skip segment
        // colorMarkers: index 4
        String actions = Helpers.parseStr(split, 6);
        String colorCategories = Helpers.parseStr(split, 7);
        mIsDontSkipSegmentAgainEnabled = Helpers.parseBoolean(split, 8, false);
        String excludedChannels = Helpers.parseStr(split, 9);
        mIsPaidContentNotificationEnabled = Helpers.parseBoolean(split, 10, false);
        mIgnoredDurationMs = Helpers.parseLong(split, 11, 5_000);

        if (colorCategories != null) {
            String[] categoriesArr = Helpers.splitArray(colorCategories);

            mColorCategories.clear();

            mColorCategories.addAll(Arrays.asList(categoriesArr));
        } else {
            mColorCategories.clear();

            mColorCategories.addAll(mAllCategories);
        }

        if (excludedChannels != null) {
            String[] channelsArr = Helpers.splitArray(excludedChannels);

            mExcludedChannels.clear();

            mExcludedChannels.addAll(Arrays.asList(channelsArr));
        } else {
            mExcludedChannels.clear();
        }

        // Another account's are left otherwise
        mActions.clear();

        if (actions != null) {
            String[] actionsArr = Helpers.splitArray(actions);

            for (String action : actionsArr) {
                SegmentAction segmentAction = SegmentAction.from(action);

                // Not "category,action" (e.g. a synced value edited by hand): the loop below threw on it, at the start of the app or as
                // the sync brought it
                if (segmentAction != null) {
                    mActions.add(segmentAction);
                }
            }
        }

        // Easy add new segments
        for (String segmentCategory : mAllCategories) {
            if (getAction(segmentCategory) == ACTION_UNDEFINED) {
                // Disable filler category by default
                // This category is very extreme and is recommended to be disabled by default because of that.
                // Hooks and greetings too: nothing was skipped as one before, and Bolli leaves them off by default as well.
                if (SponsorSegment.CATEGORY_FILLER.equals(segmentCategory) || SponsorSegment.CATEGORY_HOOK.equals(segmentCategory)) {
                    mActions.add(SegmentAction.from(segmentCategory, ACTION_DO_NOTHING));
                } else {
                    mActions.add(SegmentAction.from(segmentCategory, ACTION_SKIP_WITH_TOAST));
                }
            }
        }
    }

    private void persistState() {
        String colorCategories = Helpers.mergeArray(mColorCategories.toArray());
        String actions = Helpers.mergeArray(mActions.toArray());
        String excludedChannels = Helpers.mergeArray(mExcludedChannels.toArray());

        mAppPrefs.setProfileData(SPONSOR_BLOCK_DATA, Helpers.mergeData(
                mIsSponsorBlockEnabled, null, null, null,
                null, null, actions, colorCategories, mIsDontSkipSegmentAgainEnabled,
                excludedChannels, mIsPaidContentNotificationEnabled, mIgnoredDurationMs
        ));
    }

    /**
     * The account (or the per account switch) has changed, the values are the new account's
     */
    @Override
    public void onProfileChanged() {
        restoreState();
    }

    @Override
    public void onProfileDataSynced(Set<String> keys) {
        if (keys.contains(SPONSOR_BLOCK_DATA)) {
            onProfileChanged();
        }
    }

    /**
     * The next instance reads the saved values again
     */
    static void resetInstanceForTesting() {
        sInstance = null;
    }
}
