package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;

/**
 * A filter of the Hide content setting that hides the videos below its lower value or above its upper one, in the chosen sections
 * (see DurationData, ViewsData). Each value is off (0) or one of its choices. The choices of the two sides don't meet, so the two
 * together never hide every video.<br/>
 * The quick toggle on the main screen turns the filter off and on and keeps both values, as the Shorts one does.<br/>
 * Each account has its own values.
 */
public abstract class RangeFilterData extends DataSaverBase {
    // Storage layout. Don't change: the values are saved by index.
    private static final int LOWER_INDEX = 0;
    private static final int UPPER_INDEX = 1;
    private static final int QUICK_TOGGLE_INDEX = 2;
    private static final int QUICK_TOGGLE_SHOWING_INDEX = 3; // saved the other way round: a value never set comes back as false
    // A bit per section, by the section id (MediaGroup.TYPE_*), the subscription groups as one (SectionFilterData.SECTION_CHANNEL_GROUPS)
    private static final int SECTIONS_INDEX = 4;
    private static final int MAX_SECTION_ID = 30; // the bits of an int. Pinned items use hash ids, they're never filtered.
    // The feeds: Home, Subscriptions and the subscription groups, which are subscriptions too (as OldVideosData's)
    private static final int DEFAULT_SECTIONS = (1 << MediaGroup.TYPE_HOME) | (1 << MediaGroup.TYPE_SUBSCRIPTIONS)
            | (1 << SectionFilterData.SECTION_CHANNEL_GROUPS);
    private final int[] mLowerChoices;
    private final int[] mUpperChoices;

    /**
     * @param lowerChoices the values the lower side can have, ascending
     * @param upperChoices the values the upper side can have, ascending, all above the lower ones
     */
    protected RangeFilterData(Context context, int[] lowerChoices, int[] upperChoices) {
        // Saved right away: a save still pending when the account changes is dropped
        super(context, true, true);
        mLowerChoices = lowerChoices;
        mUpperChoices = upperChoices;
    }

    public int[] getLowerChoices() {
        return mLowerChoices.clone();
    }

    public int[] getUpperChoices() {
        return mUpperChoices.clone();
    }

    /**
     * @return one of the lower choices, or 0 when that side is off
     */
    public int getLower() {
        return getChoice(LOWER_INDEX, mLowerChoices);
    }

    /**
     * @param value one of the lower choices, or 0 to turn that side off
     */
    public void setLower(int value) {
        setInt(LOWER_INDEX, value);
    }

    /**
     * @return one of the upper choices, or 0 when that side is off
     */
    public int getUpper() {
        return getChoice(UPPER_INDEX, mUpperChoices);
    }

    /**
     * @param value one of the upper choices, or 0 to turn that side off
     */
    public void setUpper(int value) {
        setInt(UPPER_INDEX, value);
    }

    /**
     * A side is on: the filter hides something where it applies
     */
    public boolean isSet() {
        return getLower() > 0 || getUpper() > 0;
    }

    /**
     * The value is below the lower one or above the upper one. A value equal to one is kept.
     * @param unit what one of the values is in the unit of the value (e.g. a minute in ms), 1 for the same unit
     */
    public boolean isOutside(long value, long unit) {
        long lower = getLower() * unit;
        long upper = getUpper() * unit;

        return (lower > 0 && value < lower) || (upper > 0 && value > upper);
    }

    /**
     * The button on the main screen that turns the filter off and on
     */
    public boolean isQuickToggleEnabled() {
        return getBoolean(QUICK_TOGGLE_INDEX);
    }

    public void setQuickToggleEnabled(boolean enable) {
        setBoolean(QUICK_TOGGLE_INDEX, enable);
    }

    /**
     * The quick toggle is on: the videos are hidden, as the filter is set (while it's enabled)
     */
    public boolean isQuickToggleHiding() {
        return !getBoolean(QUICK_TOGGLE_SHOWING_INDEX);
    }

    public void setQuickToggleHiding(boolean hide) {
        setBoolean(QUICK_TOGGLE_SHOWING_INDEX, !hide);
    }

    /**
     * The filter applies to the section, whether it's on or not. Home, Subscriptions and the subscription groups by default.
     */
    public boolean isSectionEnabled(int sectionId) {
        return isSection(sectionId) && (getSections() & (1 << sectionId)) != 0;
    }

    public void setSectionEnabled(int sectionId, boolean enable) {
        if (!isSection(sectionId)) {
            return;
        }

        int sections = getSections();
        setInt(SECTIONS_INDEX, enable ? sections | (1 << sectionId) : sections & ~(1 << sectionId));
    }

    /**
     * Videos of the section outside the values are hidden now: a side is on, and the quick toggle (if enabled) is on
     */
    public boolean isHidingEnabled(int sectionId) {
        return isSet() && isSectionEnabled(sectionId) && (!isQuickToggleEnabled() || isQuickToggleHiding());
    }

    private int getChoice(int index, int[] choices) {
        // A value never set is saved as "null" when a later one is set, and comes back as -1. One that isn't a choice (e.g. synced
        // from another version) turns the side off.
        int value = getInt(index, 0);

        for (int choice : choices) {
            if (choice == value) {
                return value;
            }
        }

        return 0;
    }

    private int getSections() {
        // A value never set is saved as "null" when a later one is set, and comes back as -1 (a real value has no bit 31)
        int sections = getInt(SECTIONS_INDEX, DEFAULT_SECTIONS);

        return sections == -1 ? DEFAULT_SECTIONS : sections;
    }

    private static boolean isSection(int sectionId) {
        return sectionId >= 0 && sectionId <= MAX_SECTION_ID;
    }
}
