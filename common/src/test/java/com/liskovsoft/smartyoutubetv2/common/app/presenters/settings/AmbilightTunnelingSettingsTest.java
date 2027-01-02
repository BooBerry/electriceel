package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.text.TextUtils;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarServiceTesting;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.TunnelingFallback;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TunneledKinds;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The Ambilight fix (Fix options) and Tunneled video playback (Video) aren't on together: while one is on, the other is
 * greyed out, with a note at the end of its list that says which to turn off, and where. They used to turn each other off unseen
 * (SmartTube #6693).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AmbilightTunnelingSettingsTest {
    @Before
    public void setUp() {
        reset();
    }

    /**
     * The panels made the sidebar: dropped, or it writes its sidebar into the profiles of the tests run after this one (as
     * SettingsTogglesTest)
     */
    @After
    public void tearDown() {
        reset();
        SidebarServiceTesting.reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void tunnelingOn_greysOutTheAmbilightFix_withTheNoteLast() {
        getTweaks().setTunneledPlaybackEnabled(true);

        List<OptionItem> fixes = fixes();
        OptionItem ambilightFix = find(fixes, R.string.ambilight_ratio_fix);

        assertFalse("Greyed out", ambilightFix.isEnabled());
        assertNote(fixes, getContext().getString(R.string.setting_needs_other_off, getContext().getString(R.string.tunneled_video_playback),
                path(R.string.settings_video, R.string.settings_tunneling), getContext().getString(R.string.ambilight_ratio_fix)));
        assertTrue("Tunneled video playback isn't greyed out", find(tunneling(), R.string.tunneled_video_playback).isEnabled());
    }

    @Test
    public void ambilightFixOn_greysOutTunneling_withTheNoteLast() {
        getTweaks().setTextureViewEnabled(true);

        List<OptionItem> options = tunneling();
        OptionItem tunneling = find(options, R.string.tunneled_video_playback);

        assertFalse("Greyed out", tunneling.isEnabled());
        assertNote(options, getContext().getString(R.string.setting_needs_other_off, getContext().getString(R.string.ambilight_ratio_fix),
                path(R.string.settings_general, R.string.settings_fix_options), getContext().getString(R.string.tunneled_video_playback)));
        assertTrue("The Ambilight fix isn't greyed out", find(fixes(), R.string.ambilight_ratio_fix).isEnabled());
    }

    @Test
    public void bothOff_neitherGreyedOut_noNote() {
        List<OptionItem> fixes = fixes();
        List<OptionItem> tunneling = tunneling();

        assertTrue(find(fixes, R.string.ambilight_ratio_fix).isEnabled());
        assertTrue(find(tunneling, R.string.tunneled_video_playback).isEnabled());
        assertFalse("No note in Fix options", last(fixes).isNote());
        assertFalse("No note in Video", last(tunneling).isNote());
    }

    /**
     * Both on, from before they were kept apart: neither is greyed out, either can be turned off
     */
    @Test
    public void bothOn_neitherGreyedOut() {
        getTweaks().setTunneledPlaybackEnabled(true);
        getTweaks().setTextureViewEnabled(true);

        assertTrue(find(fixes(), R.string.ambilight_ratio_fix).isEnabled());
        assertTrue(find(tunneling(), R.string.tunneled_video_playback).isEnabled());
    }

    /**
     * Turned on, neither turns the other off, as they used to unseen: the one that's on greys out the other instead
     */
    @Test
    public void eitherTurnedOn_leavesTheOtherOn() {
        getTweaks().setTunneledPlaybackEnabled(true);
        find(fixes(), R.string.ambilight_ratio_fix).onSelect(true);

        assertTrue(getTweaks().isTextureViewEnabled());
        assertTrue("Tunneled video playback left on", getTweaks().isTunneledPlaybackEnabled());

        reset();
        getTweaks().setTextureViewEnabled(true);
        find(tunneling(), R.string.tunneled_video_playback).onSelect(true);

        assertTrue(getTweaks().isTunneledPlaybackEnabled());
        assertTrue("The Ambilight fix left on", getTweaks().isTextureViewEnabled());
    }

    /**
     * The kinds of videos it's for (see TunneledKinds): all at first, greyed out while it's off
     */
    @Test
    public void kindsOfVideos() {
        List<OptionItem> options = tunneling();

        assertTrue(options.get(1).isLabel());
        assertEquals(2 + TunneledKinds.KINDS.length, options.size());

        for (int i = 0; i < TunneledKinds.KINDS.length; i++) {
            OptionItem item = options.get(2 + i);
            assertTrue(item.isSelected());
            assertEquals(getContext().getString(R.string.tunneled_video_playback), String.valueOf(item.getRequired()[0].getTitle()));

            item.onSelect(false);

            for (int kind : TunneledKinds.KINDS) {
                assertEquals(kind != TunneledKinds.KINDS[i], getTweaks().isTunneled(kind));
            }

            item.onSelect(true);
            assertTrue(getTweaks().isTunneled(TunneledKinds.KINDS[i]));
        }
    }

    /**
     * In one place only
     */
    @Test
    public void notInDeveloperOptions() {
        for (OptionItem item : options(rows -> PlayerSettingsPresenter.instance(getContext()).appendDeveloperRows(rows))) {
            assertFalse(TextUtils.equals(getContext().getString(R.string.tunneled_video_playback), item.getTitle()));
        }
    }

    private static void assertNote(List<OptionItem> options, String expected) {
        OptionItem note = last(options);

        assertTrue("A note, last in the list", note.isNote());
        assertEquals(expected, String.valueOf(note.getTitle()));
    }

    /**
     * Where the card is: Player > the cards
     */
    private static String path(int... cardIds) {
        StringBuilder path = new StringBuilder(getContext().getString(R.string.settings_player));

        for (int cardId : cardIds) {
            path.append(" > ").append(getContext().getString(cardId));
        }

        return path.toString();
    }

    private static List<OptionItem> fixes() {
        return options(rows -> PlayerSettingsPresenter.instance(getContext()).appendFixesRows(rows));
    }

    private static List<OptionItem> tunneling() {
        for (OptionCategory category : SettingsPanel.collect(rows -> PlayerSettingsPresenter.instance(getContext()).appendVideoRows(rows))) {
            if (TextUtils.equals(getContext().getString(R.string.settings_tunneling), category.title)) {
                return category.options;
            }
        }

        throw new AssertionError("Not in Video");
    }

    private static List<OptionItem> options(SettingsPanel panel) {
        List<OptionCategory> categories = SettingsPanel.collect(panel);
        assertEquals(1, categories.size());

        return categories.get(0).options;
    }

    private static OptionItem find(List<OptionItem> options, int titleId) {
        String title = getContext().getString(titleId);

        for (OptionItem item : options) {
            if (TextUtils.equals(title, item.getTitle())) {
                return item;
            }
        }

        throw new AssertionError("No row " + title);
    }

    private static OptionItem last(List<OptionItem> options) {
        return options.get(options.size() - 1);
    }

    private static void reset() {
        getTweaks().setTunneledPlaybackEnabled(false);
        getTweaks().setTextureViewEnabled(false);
        TunnelingFallback.reset(getContext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }

    private static PlayerTweaksData getTweaks() {
        return PlayerTweaksData.instance(getContext());
    }
}
