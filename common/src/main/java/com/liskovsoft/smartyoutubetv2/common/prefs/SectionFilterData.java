package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.misc.OldVideoFilter;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A filter that shows, marks or hides its videos, each section as picked for it (e.g. CollaborationsData, WatchLaterData).<br/>
 * The label of a marked video has the colors of the AiSList marker (see AiSListFilterData.getMarkShade).<br/>
 * Each subclass is saved apart, under its own name (the class name, unless it gives one). Each account has its own values.
 */
public abstract class SectionFilterData extends DataSaverBase {
    // In the order of strength (see getMode())
    public static final int MODE_SHOW = 0;
    public static final int MODE_MARK = 1;
    public static final int MODE_HIDE = 2;
    /**
     * The sections of the subscription groups, all of them: their ids are hashes (see BrowseSection.isChannelGroup).
     * Not a section id (MediaGroup.TYPE_*), they're below it. Saved as a bit, as they are: don't change it.
     */
    public static final int SECTION_CHANNEL_GROUPS = 29;
    private static final int DEFAULT_MODE = MODE_MARK;
    // Storage layout. Don't change: the values are saved by index.
    private static final int MODE_INDEX = 0; // the mode of every section, saved before each one had its own (see HIDE_SECTIONS_INDEX)
    private static final int SECTIONS_INDEX = 1; // a bit per section, by the section id (MediaGroup.TYPE_*): marked or hidden, not shown
    private static final int MARK_COLOR_INDEX = 2;
    private static final int QUICK_TOGGLE_INDEX = 3;
    private static final int QUICK_TOGGLE_SHOWING_INDEX = 4; // saved the other way round: a value never set comes back as false
    /**
     * The first index a subclass saves values of its own at, up to OWN_VALUES_COUNT of them (e.g. MembersData)
     */
    protected static final int OWN_VALUES_INDEX = 5;
    private static final int OWN_VALUES_COUNT = 5;
    /**
     * A bit per section of SECTIONS_INDEX, the hidden ones: each section has its own mode. Until it's saved, the sections of
     * SECTIONS_INDEX have the mode of MODE_INDEX (none of them for Show).
     */
    private static final int HIDE_SECTIONS_INDEX = OWN_VALUES_INDEX + OWN_VALUES_COUNT;
    private static final int MAX_SECTION_ID = 30; // the bits of an int. Pinned items use hash ids: only the groups are filtered (SECTION_CHANNEL_GROUPS).
    private static final int ALL_SECTIONS = Integer.MAX_VALUE; // every section (bits 0-30), the ones added later too

    protected SectionFilterData(Context context) {
        this(context, null);
    }

    /**
     * @param dataKey the name the values are saved under, or null for the name of the class
     */
    protected SectionFilterData(Context context, String dataKey) {
        // Saved right away: a save still pending when the account changes is dropped
        super(context, true, true, dataKey);
    }

    /**
     * The saved values of a filter set to hide its videos in the one section, unless its mode was picked already
     *
     * @return the new values or null when the mode was picked
     */
    static String setToHideIn(String data, int sectionId) {
        String[] split = Helpers.splitData(data);

        if (isMode(Helpers.parseInt(split, MODE_INDEX, -1)) || Helpers.parseInt(split, HIDE_SECTIONS_INDEX, -1) != -1) {
            return null;
        }

        List<String> values = split != null ? new ArrayList<>(Arrays.asList(split)) : new ArrayList<>();

        while (values.size() <= SECTIONS_INDEX) {
            values.add(null);
        }

        values.set(MODE_INDEX, String.valueOf(MODE_HIDE));
        values.set(SECTIONS_INDEX, String.valueOf(1 << sectionId));

        return Helpers.mergeData(values.toArray());
    }

    /**
     * One of MODE_*, as picked for the section: Show where the filter never applies (see isFilteredSection).
     * Until one is picked, the default of every section (see getDefaultMode). Nothing is hidden from History: Hide marks there.
     */
    public int getMode(int sectionId) {
        if (!isSection(sectionId) || (getMarkedOrHiddenBits() & (1 << sectionId)) == 0) {
            return MODE_SHOW;
        }

        return (getHideBits() & (1 << sectionId)) != 0 && sectionId != MediaGroup.TYPE_HISTORY ? MODE_HIDE : MODE_MARK;
    }

    /**
     * Picked for the section, the others keep theirs. Ignored for a section the filter never applies to (see isFilteredSection).
     */
    public void setMode(int sectionId, int mode) {
        if (!isSection(sectionId) || !isMode(mode)) {
            return;
        }

        int bit = 1 << sectionId;
        int markedOrHidden = getMarkedOrHiddenBits();
        int hide = getHideBits();

        saveModes(mode == MODE_SHOW ? markedOrHidden & ~bit : markedOrHidden | bit, mode == MODE_HIDE ? hide | bit : hide & ~bit);
    }

    /**
     * The strongest mode of the sections (MODE_* are in that order): Hide when the filter hides in one of them, else Mark when it
     * marks in one, else Show
     */
    public int getMode() {
        int markedOrHidden = getMarkedOrHiddenBits() & getSectionBits();

        if (markedOrHidden == 0) {
            return MODE_SHOW;
        }

        return (markedOrHidden & getHideBits() & ~(1 << MediaGroup.TYPE_HISTORY)) != 0 ? MODE_HIDE : MODE_MARK;
    }

    /**
     * Every section has the mode now, the ones added later too (e.g. Show: the filter is off)
     */
    public void setMode(int mode) {
        if (!isMode(mode)) {
            return;
        }

        saveModes(mode == MODE_SHOW ? 0 : ALL_SECTIONS, mode == MODE_HIDE ? ALL_SECTIONS : 0);
    }

    /**
     * A mode was saved: picked in the settings, or set by the app (e.g. MembersData.onMembershipsRead). Not before: it's the default.
     */
    protected boolean isModePicked() {
        return isMode(getInt(MODE_INDEX, -1)) || isEachSectionSaved();
    }

    /**
     * The mode of every section until one is picked
     */
    protected int getDefaultMode() {
        return DEFAULT_MODE;
    }

    /**
     * A mode was picked, for a section or for all of them, and saved
     */
    protected void onModePicked() {
    }

    private static boolean isMode(int mode) {
        return mode == MODE_SHOW || mode == MODE_MARK || mode == MODE_HIDE;
    }

    /**
     * Each section has its mode saved (see HIDE_SECTIONS_INDEX)
     */
    private boolean isEachSectionSaved() {
        // A value never set is saved as "null" when a later one is set, and comes back as -1 (a real value has no bit 31)
        return getInt(HIDE_SECTIONS_INDEX, -1) != -1;
    }

    /**
     * The mode of every section, saved before each one had its own (see HIDE_SECTIONS_INDEX)
     */
    private int getModeOfAll() {
        // A value never set is saved as "null" when a later one is set, and comes back as -1
        int mode = getInt(MODE_INDEX, getDefaultMode());

        return isMode(mode) ? mode : getDefaultMode();
    }

    /**
     * A bit per section that isn't shown: marked or hidden
     */
    private int getMarkedOrHiddenBits() {
        // A value never set is saved as "null" when a later one is set, and comes back as -1 (a real value has no bit 31)
        int sections = getInt(SECTIONS_INDEX, ALL_SECTIONS);
        sections = sections == -1 ? ALL_SECTIONS : sections;

        return isEachSectionSaved() || getModeOfAll() != MODE_SHOW ? sections : 0;
    }

    /**
     * A bit per hidden section, of the ones that aren't shown (see getMarkedOrHiddenBits)
     */
    private int getHideBits() {
        int hide = getInt(HIDE_SECTIONS_INDEX, -1);

        if (hide != -1) {
            return hide;
        }

        return getModeOfAll() == MODE_HIDE ? ALL_SECTIONS : 0;
    }

    /**
     * Saved together: from now on, each section has its own mode
     */
    private void saveModes(int markedOrHidden, int hide) {
        setInt(HIDE_SECTIONS_INDEX, hide);
        setInt(SECTIONS_INDEX, markedOrHidden);
        onModePicked();
    }

    /**
     * A bit per section the filter applies to
     */
    private int getSectionBits() {
        int bits = 0;

        for (int sectionId = 0; sectionId <= MAX_SECTION_ID; sectionId++) {
            if (isFilteredSection(sectionId)) {
                bits |= 1 << sectionId;
            }
        }

        return bits;
    }

    /**
     * The sections a filter can apply to: the ones old videos are hidden from, and History, where its videos are only marked
     * (see isHidingEnabled)
     */
    public static boolean isSupportedSection(int sectionId) {
        return sectionId == MediaGroup.TYPE_HISTORY || OldVideoFilter.isSupportedSection(sectionId);
    }

    /**
     * The sections this filter can apply to, the ones its settings list: the supported ones, unless it never applies there
     */
    public boolean isFilteredSection(int sectionId) {
        return isSupportedSection(sectionId);
    }

    private boolean isSection(int sectionId) {
        return sectionId >= 0 && sectionId <= MAX_SECTION_ID && isFilteredSection(sectionId);
    }

    /**
     * ARGB color of the label or {@link AiSListFilterData#MARK_COLOR_OFF} (the card text color).
     * The card text color by default, unless the filter has another default (see getDefaultMarkColor).
     */
    public int getMarkColor() {
        // A value never set is saved as "null" when a later one is set, and comes back as -1 (not a color of the menu)
        int color = getInt(MARK_COLOR_INDEX, getDefaultMarkColor());

        return color == -1 ? getDefaultMarkColor() : color;
    }

    /**
     * The label color until one is picked
     */
    protected int getDefaultMarkColor() {
        return AiSListFilterData.MARK_COLOR_OFF;
    }

    public void setMarkColor(int color) {
        setInt(MARK_COLOR_INDEX, color);
    }

    /**
     * The button on the main screen that turns the hiding off and on (see QuickTogglePresenter)
     */
    public boolean isQuickToggleEnabled() {
        return getBoolean(QUICK_TOGGLE_INDEX);
    }

    public void setQuickToggleEnabled(boolean enable) {
        setBoolean(QUICK_TOGGLE_INDEX, enable);
    }

    /**
     * The quick toggle is on: the videos are hidden, as the filter is set (while it's enabled). Off, they're marked instead.
     */
    public boolean isQuickToggleHiding() {
        return !getBoolean(QUICK_TOGGLE_SHOWING_INDEX);
    }

    public void setQuickToggleHiding(boolean hide) {
        setBoolean(QUICK_TOGGLE_SHOWING_INDEX, !hide);
    }

    /**
     * The quick toggle is enabled and off: nothing is hidden, the videos are marked instead
     */
    public boolean isHidingPaused() {
        return isQuickToggleEnabled() && !isQuickToggleHiding();
    }

    /**
     * The filter's videos in the section are found now, to be marked or hidden
     */
    public boolean isEnabled(int sectionId) {
        return getMode(sectionId) != MODE_SHOW;
    }

    /**
     * The filter is set to hide its videos in the section, whether its quick toggle is on or not.
     * Nothing is hidden from History: the videos are marked there instead.
     */
    public boolean isSetToHide(int sectionId) {
        return getMode(sectionId) == MODE_HIDE;
    }

    /**
     * The videos are hidden from the section. They're marked instead while the quick toggle is off.
     */
    public boolean isHidingEnabled(int sectionId) {
        return isSetToHide(sectionId) && !isHidingPaused();
    }

    public boolean isMarkingEnabled(int sectionId) {
        return isEnabled(sectionId) && !isHidingEnabled(sectionId);
    }
}
