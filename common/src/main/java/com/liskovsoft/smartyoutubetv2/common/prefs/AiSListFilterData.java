package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;

/**
 * Where to hide AI videos: the videos of the channels listed by AiSList, and the videos YouTube labels as made with AI
 * (see AiLabelManager). Also how channels are reported to AiSList.<br/>
 * Each list has its own set of sections. Everything is off by default. Each account has its own.
 */
public class AiSListFilterData extends DataSaverBase {
    public static final int LIST_BLOCKLIST = 0;
    public static final int LIST_WARNLIST = 1;
    // YouTube's "made with AI" label: told by the video, not by its channel. Not AiSList's, set like its lists.
    public static final int LIST_YOUTUBE_LABEL = 2;
    public static final int LIST_COUNT = 3;
    public static final int SECTION_HOME = 0;
    public static final int SECTION_SEARCH = 1;
    public static final int SECTION_SUBSCRIPTIONS = 2;
    public static final int SECTION_SUGGESTIONS = 3;
    // Mark only: a video is never hidden from these (see isMarkOnly)
    public static final int SECTION_CHANNELS = 4;
    public static final int SECTION_HISTORY = 5;
    public static final int SECTION_PLAYLISTS = 6;
    public static final int SECTION_WATCH_LATER = 7;
    public static final int SECTION_CHANNEL_GROUPS = 8; // the sidebar sections of the subscription groups
    public static final int SECTION_COUNT = 9;
    // Storage layout. Don't change: the values are saved by index.
    private static final int FIRST_SECTION_COUNT = 5; // sections 0-4 of both lists
    private static final int MORE_SECTION_COUNT = 3; // sections 5-7 of both lists
    private static final int MARK_INDEX = 2 * FIRST_SECTION_COUNT; // the blocklist (was one switch for both lists)
    private static final int MARK_COLOR_INDEX = MARK_INDEX + 1;
    private static final int MORE_SECTIONS_INDEX = MARK_COLOR_INDEX + 1; // sections 5-7 of both lists
    private static final int EVERYTHING_INDEX = MORE_SECTIONS_INDEX + 2 * MORE_SECTION_COUNT; // one per list
    private static final int WARNLIST_MARK_COLOR_INDEX = EVERYTHING_INDEX + 2; // the blocklist uses MARK_COLOR_INDEX
    private static final int WARNLIST_MARK_INDEX = WARNLIST_MARK_COLOR_INDEX + 1; // the blocklist uses MARK_INDEX
    private static final int MARK_MODE_INDEX = WARNLIST_MARK_INDEX + 1; // one per list, replaces the mark switches
    private static final int REPORT_AS_INDEX = MARK_MODE_INDEX + 2;
    private static final int BLOCK_ON_REPORT_INDEX = REPORT_AS_INDEX + 1;
    private static final int QUICK_TOGGLE_INDEX = BLOCK_ON_REPORT_INDEX + 1; // one for every list
    private static final int QUICK_TOGGLE_SHOWING_INDEX = QUICK_TOGGLE_INDEX + 1; // saved the other way round: a value never set comes back as false
    private static final int CHANNEL_GROUPS_INDEX = QUICK_TOGGLE_SHOWING_INDEX + 1; // section 8 of both lists
    // YouTube's label came after the layout of the two lists: its values are together, at the end
    private static final int LABEL_SECTION_COUNT = 9; // sections 0-8
    private static final int LABEL_SECTIONS_INDEX = CHANNEL_GROUPS_INDEX + 2;
    private static final int LABEL_EVERYTHING_INDEX = LABEL_SECTIONS_INDEX + LABEL_SECTION_COUNT;
    private static final int LABEL_MARK_MODE_INDEX = LABEL_EVERYTHING_INDEX + 1;
    private static final int LABEL_MARK_COLOR_INDEX = LABEL_MARK_MODE_INDEX + 1;
    private static final int LABEL_NOTICE_INDEX = LABEL_MARK_COLOR_INDEX + 1;
    public static final int MARK_MODE_OFF = 0; // hide, mark only sections are left alone
    public static final int MARK_MODE_MARK_ONLY_SECTIONS = 1; // hide, mark in the mark only sections
    public static final int MARK_MODE_ALL = 2; // mark everywhere, never hide
    public static final int REPORT_AS_ANONYMOUS = 0;
    public static final int REPORT_AS_ACCOUNT_NAME = 1; // the name of the selected YouTube account
    public static final int MARK_COLOR_OFF = 0; // the marker uses the card text color
    public static final int MARK_COLOR_RED = 0xFFFF0000;
    public static final int MARK_COLOR_ORANGE = 0xFFFF9800;
    public static final int MARK_COLOR_YELLOW = 0xFFFFEB3B;
    public static final int MARK_COLOR_GREEN = 0xFF4CAF50;
    public static final int MARK_COLOR_BLUE = 0xFF2196F3;
    public static final int MARK_COLOR_PURPLE = 0xFF9C27B0;
    /**
     * Saved color (the key, don't change) -> shade on an unselected (dark) card, shade on the selected (light) card.<br/>
     * Each shade has at least 4.5:1 contrast on its card in the default theme (teal #004B53 / white #FFFFFF),
     * except the red: it's fire engine red #CE2029 on both cards (1.8:1 on teal, 5.4:1 on white).
     */
    private static final int[][] MARK_SHADES = {
            {MARK_COLOR_RED, 0xFFCE2029, 0xFFCE2029}, // fire engine red
            {MARK_COLOR_ORANGE, 0xFFFFA000, 0xFFB85C00},
            {MARK_COLOR_YELLOW, 0xFFD1AE00, 0xFF8A7300},
            {MARK_COLOR_GREEN, 0xFF2BCA30, 0xFF1D8720},
            {MARK_COLOR_BLUE, 0xFF69B7F7, 0xFF0B78D0},
            {MARK_COLOR_PURPLE, 0xFFD69CF6, 0xFFA742D6}
    };
    private static AiSListFilterData sInstance;

    private AiSListFilterData(Context context) {
        // Saved right away: a save still pending when the account changes is dropped
        super(context, true, true);
    }

    public static AiSListFilterData instance(Context context) {
        if (sInstance == null) {
            sInstance = new AiSListFilterData(context);
        }

        return sInstance;
    }

    /**
     * The list applies to the section (its own switch or Everything)
     */
    public boolean isHideEnabled(int list, int section) {
        return isEverythingEnabled(list) || isSectionChecked(list, section);
    }

    /**
     * The section's own switch, regardless of Everything
     */
    public boolean isSectionChecked(int list, int section) {
        return getBoolean(getIndex(list, section));
    }

    public void setHideEnabled(int list, int section, boolean enable) {
        setBoolean(getIndex(list, section), enable);
    }

    /**
     * The list applies to every section
     */
    public boolean isEverythingEnabled(int list) {
        return getBoolean(getEverythingIndex(list));
    }

    public void setEverythingEnabled(int list, boolean enable) {
        setBoolean(getEverythingIndex(list), enable);
    }

    /**
     * The list is on somewhere: Everything or the switch of a section
     */
    public boolean isUsed(int list) {
        if (isEverythingEnabled(list)) {
            return true;
        }

        for (int section = 0; section < SECTION_COUNT; section++) {
            if (isSectionChecked(list, section)) {
                return true;
            }
        }

        return false;
    }

    /**
     * The player says a video is labelled by YouTube as made with AI when it starts, in a toast (see SuggestionsController),
     * while YouTube's AI label is on somewhere (see {@link #isUsed}). Off until turned on.
     */
    public boolean isLabelNoticeEnabled() {
        return getBoolean(LABEL_NOTICE_INDEX);
    }

    public void setLabelNoticeEnabled(boolean enable) {
        setBoolean(LABEL_NOTICE_INDEX, enable);
    }

    /**
     * Where listed videos get a label: {@link #MARK_MODE_OFF}, {@link #MARK_MODE_MARK_ONLY_SECTIONS} or {@link #MARK_MODE_ALL}
     */
    public int getMarkMode(int list) {
        // Until set, AiSList's lists follow the old switch: on meant mark everywhere
        int defaultMode = list != LIST_YOUTUBE_LABEL && isOldMarkEnabled(list) ? MARK_MODE_ALL : MARK_MODE_OFF;
        // A value never set is saved as "null" when a later one is set, and comes back as -1
        int mode = getInt(getMarkModeIndex(list), defaultMode);

        return mode == MARK_MODE_OFF || mode == MARK_MODE_MARK_ONLY_SECTIONS || mode == MARK_MODE_ALL ? mode : defaultMode;
    }

    public void setMarkMode(int list, int mode) {
        setInt(getMarkModeIndex(list), mode);
    }

    private boolean isOldMarkEnabled(int list) {
        if (list == LIST_WARNLIST) {
            // Until set, followed the old switch that was shared by both lists
            return getBoolean(WARNLIST_MARK_INDEX, getBoolean(MARK_INDEX));
        }

        return getBoolean(MARK_INDEX);
    }

    /**
     * Who a reported channel is credited to: {@link #REPORT_AS_ANONYMOUS} or {@link #REPORT_AS_ACCOUNT_NAME}
     */
    public int getReportAs() {
        // A value never set is saved as "null" when a later one is set, and comes back as -1
        return getInt(REPORT_AS_INDEX, REPORT_AS_ANONYMOUS) == REPORT_AS_ACCOUNT_NAME ? REPORT_AS_ACCOUNT_NAME : REPORT_AS_ANONYMOUS;
    }

    public void setReportAs(int reportAs) {
        setInt(REPORT_AS_INDEX, reportAs);
    }

    /**
     * A channel AiSList took the report of is blocked too (see BlockedChannelData)
     */
    public boolean isBlockOnReportEnabled() {
        return getBoolean(BLOCK_ON_REPORT_INDEX);
    }

    public void setBlockOnReportEnabled(boolean enable) {
        setBoolean(BLOCK_ON_REPORT_INDEX, enable);
    }

    /**
     * The button on the main screen that turns the hiding of every list off and on (see QuickTogglePresenter)
     */
    public boolean isQuickToggleEnabled() {
        return getBoolean(QUICK_TOGGLE_INDEX);
    }

    public void setQuickToggleEnabled(boolean enable) {
        setBoolean(QUICK_TOGGLE_INDEX, enable);
    }

    /**
     * The quick toggle is on: the listed videos are hidden, as the lists are set (while it's enabled).
     * Off, they're marked instead where they'd be hidden (see AiSListManager).
     */
    public boolean isQuickToggleHiding() {
        return !getBoolean(QUICK_TOGGLE_SHOWING_INDEX);
    }

    public void setQuickToggleHiding(boolean hide) {
        setBoolean(QUICK_TOGGLE_SHOWING_INDEX, !hide);
    }

    /**
     * The quick toggle is enabled and off: nothing is hidden, the listed videos are marked instead
     */
    public boolean isHidingPaused() {
        return isQuickToggleEnabled() && !isQuickToggleHiding();
    }

    /**
     * A list is set to hide its videos from a section, whether the quick toggle is on or not
     */
    public boolean isSetToHide() {
        return isSetToHide(LIST_BLOCKLIST) || isSetToHide(LIST_WARNLIST) || isSetToHide(LIST_YOUTUBE_LABEL);
    }

    /**
     * The list is set to hide its videos from a section, whether the quick toggle is on or not
     */
    public boolean isSetToHide(int list) {
        if (getMarkMode(list) == MARK_MODE_ALL) {
            return false;
        }

        if (isEverythingEnabled(list)) {
            return true;
        }

        for (int section = 0; section < SECTION_COUNT; section++) {
            if (!isMarkOnly(section) && isSectionChecked(list, section)) {
                return true;
            }
        }

        return false;
    }

    /**
     * ARGB color of the "AI" marker for the list or {@link #MARK_COLOR_OFF}
     */
    public int getMarkColor(int list) {
        // A value never set is saved as "null" when a later one is set, and comes back as -1 (not a color of the menu)
        int color = getInt(getMarkColorIndex(list), MARK_COLOR_OFF);

        return color == -1 ? MARK_COLOR_OFF : color;
    }

    public void setMarkColor(int list, int color) {
        setInt(getMarkColorIndex(list), color);
    }

    /**
     * The shade of a saved marker color that reads well on the card
     * @param selected the card is selected (light background)
     */
    public static int getMarkShade(int color, boolean selected) {
        for (int[] shades : MARK_SHADES) {
            if (shades[0] == color) {
                return selected ? shades[2] : shades[1];
            }
        }

        return color;
    }

    private static int getMarkColorIndex(int list) {
        switch (list) {
            case LIST_WARNLIST:
                return WARNLIST_MARK_COLOR_INDEX;
            case LIST_YOUTUBE_LABEL:
                return LABEL_MARK_COLOR_INDEX;
            default:
                return MARK_COLOR_INDEX;
        }
    }

    private static int getMarkModeIndex(int list) {
        return list == LIST_YOUTUBE_LABEL ? LABEL_MARK_MODE_INDEX : MARK_MODE_INDEX + list;
    }

    private static int getEverythingIndex(int list) {
        return list == LIST_YOUTUBE_LABEL ? LABEL_EVERYTHING_INDEX : EVERYTHING_INDEX + list;
    }

    /**
     * Listed videos in these sections are only marked (in the mark mode), never hidden
     */
    public static boolean isMarkOnly(int section) {
        return section == SECTION_CHANNELS || section >= FIRST_SECTION_COUNT;
    }

    private static int getIndex(int list, int section) {
        if (list == LIST_YOUTUBE_LABEL) {
            return LABEL_SECTIONS_INDEX + section;
        }

        if (section < FIRST_SECTION_COUNT) {
            return list * FIRST_SECTION_COUNT + section;
        }

        if (section == SECTION_CHANNEL_GROUPS) {
            return CHANNEL_GROUPS_INDEX + list;
        }

        return MORE_SECTIONS_INDEX + list * MORE_SECTION_COUNT + section - FIRST_SECTION_COUNT;
    }

    /**
     * The next instance reads the saved values again
     */
    static void resetInstanceForTesting() {
        sInstance = null;
    }
}
