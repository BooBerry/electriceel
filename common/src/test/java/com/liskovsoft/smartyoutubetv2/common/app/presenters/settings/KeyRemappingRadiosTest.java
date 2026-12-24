package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.text.TextUtils;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Key remapping: the rows that can't be on together are radio rows, one checked unchecks the others on the screen too, and a row
 * sets its own setting only. They were switches that turned the others off unseen, and one still shown on, unchecked, turned off the
 * one that was (SmartTube #6693).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class KeyRemappingRadiosTest {
    private static final String VOLUME_UP_DOWN = "DPAD UP/DOWN -> Volume Up/Down";
    private static final String SPEED_UP_DOWN = "DPAD UP/DOWN -> Speed Up/Down";
    private static final String VOLUME_LEFT_RIGHT = "DPAD RIGHT/LEFT -> Volume Up/Down";

    @Before
    public void setUp() {
        reset();
    }

    @After
    public void tearDown() {
        reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void rowsOfOneSetting_uncheckEachOther() {
        assertRadio("Next/Previous -> Fast Forward/Rewind", "Next/Previous -> Speed Up/Down");
        assertRadio("Fast Forward/Rewind -> Speed Toggle", "Fast Forward/Rewind -> Next/Previous", "Fast Forward/Rewind -> Speed Up/Down");
        assertRadio("Page Up/Down -> Like/Dislike", "Page Up/Down -> Next/Previous", "Page Up/Down -> Speed Up/Down",
                "Page Up/Down -> Speed Down/Up");
        assertRadio("Channel Up/Down -> Search", "Channel Up/Down -> Volume Up/Down", "Channel Up/Down -> Next/Previous",
                "Channel Up/Down -> Like/Dislike", "Channel Up/Down -> Speed Up/Down", "Channel Up/Down -> Speed Toggle",
                "Channel Up/Down -> Video format Up/Down");
    }

    /**
     * What up and down do: the volume or the speed, or skipping. Left and right the same, with the volume. Shorts and videos are
     * skipped with up and down or with left and right, and up skips to the previous video or to the next chapter (see
     * PlayerTweaksData#setQuickSkipShortsEnabled). Skipping Shorts and videos go together.
     */
    @Test
    public void rowsOfOneKey_uncheckTheOnesTheyCantBeOnWith() {
        String shortsUpDown = str(R.string.player_quick_shorts_skip_alt);
        String videosUpDown = str(R.string.player_quick_skip_videos_alt);
        String chaptersUp = str(R.string.player_quick_skip_chapters);
        String shortsLeftRight = str(R.string.player_quick_shorts_skip);
        String videosLeftRight = str(R.string.player_quick_skip_videos);

        assertRadio(VOLUME_UP_DOWN, SPEED_UP_DOWN, shortsUpDown, videosUpDown, chaptersUp);
        assertRadio(SPEED_UP_DOWN, VOLUME_UP_DOWN, shortsUpDown, videosUpDown, chaptersUp);
        assertRadio(shortsUpDown, VOLUME_UP_DOWN, SPEED_UP_DOWN, shortsLeftRight);
        assertRadio(videosUpDown, VOLUME_UP_DOWN, SPEED_UP_DOWN, videosLeftRight, chaptersUp);
        assertRadio(chaptersUp, VOLUME_UP_DOWN, SPEED_UP_DOWN, videosUpDown);
        assertRadio(VOLUME_LEFT_RIGHT, shortsLeftRight, videosLeftRight);
        assertRadio(shortsLeftRight, VOLUME_LEFT_RIGHT, shortsUpDown);
        assertRadio(videosLeftRight, VOLUME_LEFT_RIGHT, videosUpDown);
        assertNull(row("Play/Pause -> OK").getRadio());
        assertNull(row("S -> Speed Toggle").getRadio());
    }

    /**
     * Its radio rows are unchecked as it's checked: the other skipping row isn't one of them, and stays on. The volume's row turned
     * both skipping rows off as it was unchecked.
     */
    @Test
    public void aSkipRowChecked_turnsOffTheVolume_notTheOtherSkipRow() {
        getTweaks().setQuickSkipVideosEnabled(true);

        check(str(R.string.player_quick_shorts_skip));

        assertTrue(getTweaks().isQuickSkipShortsEnabled());
        assertTrue("Left on", getTweaks().isQuickSkipVideosEnabled());
        assertFalse(getGeneral().isRemapDpadLeftToVolumeEnabled());

        check(VOLUME_LEFT_RIGHT);

        assertTrue(getGeneral().isRemapDpadLeftToVolumeEnabled());
        assertFalse(getTweaks().isQuickSkipShortsEnabled());
        assertFalse(getTweaks().isQuickSkipVideosEnabled());
    }

    @Test
    public void theVolumeUpDownChecked_turnsOffTheSkipping_andASkipRowTurnsItOff() {
        getTweaks().setQuickSkipShortsAltEnabled(true);
        getTweaks().setQuickSkipChaptersEnabled(true);

        check(VOLUME_UP_DOWN);

        assertEquals(GeneralData.ACTION_VOLUME_UP_DOWN, getGeneral().getDpadUpDownAction());
        assertFalse(getTweaks().isQuickSkipShortsAltEnabled());
        assertFalse(getTweaks().isQuickSkipChaptersEnabled());

        check(str(R.string.player_quick_skip_videos_alt));

        assertEquals(GeneralData.ACTION_UNDEFINED, getGeneral().getDpadUpDownAction());
        assertTrue(getTweaks().isQuickSkipVideosAltEnabled());
        assertFalse("Left as it was", getTweaks().isQuickSkipShortsAltEnabled());
    }

    /**
     * A row turned off sets its own setting only: off already, the others it can't be on with stay as they are
     */
    @Test
    public void aRowTurnedOff_leavesTheOthers() {
        getGeneral().setDpadUpDownAction(GeneralData.ACTION_SPEED_UP_DOWN);
        getTweaks().setQuickSkipVideosEnabled(true);

        row(str(R.string.player_quick_shorts_skip_alt)).onSelect(false);
        row(VOLUME_LEFT_RIGHT).onSelect(false);

        assertEquals(GeneralData.ACTION_SPEED_UP_DOWN, getGeneral().getDpadUpDownAction());
        assertTrue(getTweaks().isQuickSkipVideosEnabled());
    }

    /**
     * A value checked replaces the one of its setting, and the value checked, unchecked, turns the setting off
     */
    @Test
    public void aValueChecked_replacesTheOneOfItsSetting() {
        getGeneral().setPageUpDownAction(GeneralData.ACTION_LIKE_DISLIKE);

        check("Page Up/Down -> Next/Previous");

        assertEquals(GeneralData.ACTION_NEXT_PREVIOUS, getGeneral().getPageUpDownAction());

        row("Page Up/Down -> Next/Previous").onSelect(false);

        assertEquals(GeneralData.ACTION_UNDEFINED, getGeneral().getPageUpDownAction());
    }

    /**
     * As the dialog checks a row: its radio rows unchecked first, then it (see ModernDialogPageView#toggle, AppPreferenceManager)
     */
    private static void check(String title) {
        OptionItem row = row(title);

        for (OptionItem other : row.getRadio()) {
            other.onSelect(false);
        }

        row.onSelect(true);
    }

    private static void assertRadio(String title, String... others) {
        OptionItem[] radio = row(title).getRadio();
        Set<String> titles = new HashSet<>();

        for (OptionItem item : radio) {
            titles.add(String.valueOf(item.getTitle()));
        }

        assertEquals(title, new HashSet<>(Arrays.asList(others)), titles);
        assertEquals(title, others.length, radio.length);
    }

    /**
     * The row of the panel, as it's built now
     */
    private static OptionItem row(String title) {
        List<OptionCategory> categories = SettingsPanel.collect(rows -> GeneralSettingsPresenter.instance(getContext()).appendKeyRemappingRows(rows));

        for (OptionCategory category : categories) {
            for (OptionItem item : category.options) {
                if (TextUtils.equals(title, item.getTitle())) {
                    return item;
                }
            }
        }

        throw new AssertionError("No row " + title);
    }

    private static void reset() {
        getTweaks().setQuickSkipShortsAltEnabled(false);
        getTweaks().setQuickSkipVideosAltEnabled(false);
        getTweaks().setQuickSkipChaptersEnabled(false);
        getTweaks().setQuickSkipShortsEnabled(false);
        getTweaks().setQuickSkipVideosEnabled(false);
        getGeneral().setRemapDpadLeftToVolumeEnabled(false);
        getGeneral().setDpadUpDownAction(GeneralData.ACTION_UNDEFINED);
        getGeneral().setPageUpDownAction(GeneralData.ACTION_UNDEFINED);
    }

    private static String str(int resId) {
        return getContext().getString(resId);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }

    private static PlayerTweaksData getTweaks() {
        return PlayerTweaksData.instance(getContext());
    }

    private static GeneralData getGeneral() {
        return GeneralData.instance(getContext());
    }
}
