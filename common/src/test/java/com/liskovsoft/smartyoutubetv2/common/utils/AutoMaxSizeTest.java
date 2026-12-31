package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DeviceCapabilities;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoQuality;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Auto: max resolution. The display's by default; 4K, 1440p or 1080p for a box whose display modes stop below the TV's.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AutoMaxSizeTest {
    private final Context mContext = RuntimeEnvironment.getApplication();

    @After
    public void tearDown() {
        PlayerData.instance(mContext).setAutoMaxSize(AutoQuality.MAX_SIZE_DISPLAY);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void theDisplaysByDefault() {
        OptionCategory category = AppDialogUtil.createAutoMaxSizeCategory(mContext);

        assertEquals(Arrays.asList("Display", "4K", "1440p", "1080p"), titles(category));
        assertEquals(Arrays.asList("Display"), selected(category));
        assertEquals(DeviceCapabilities.getLargestModeSize(mContext), AutoQuality.getMaxSize(mContext));
    }

    @Test
    public void fourKPicked_fourKPlayed_saved() {
        AppDialogUtil.createAutoMaxSizeCategory(mContext).options.get(1).onSelect(true);

        assertEquals(3840, AutoQuality.getMaxSize(mContext));

        ShadowLooper.shadowMainLooper().idle(); // saved
        PlayerData.instance(mContext).onProfileChanged(); // restored

        assertEquals(3840, PlayerData.instance(mContext).getAutoMaxSize());
        assertEquals(Arrays.asList("4K"), selected(AppDialogUtil.createAutoMaxSizeCategory(mContext)));
    }

    /**
     * A field of its own, not an index of the player's string (SmartTube adds its own at its end)
     */
    @Test
    public void notInThePlayersString() {
        PlayerData data = PlayerData.instance(mContext);
        data.setAutoMaxSize(3840);
        data.setAutoCodecOrder(data.getAutoCodecOrder()); // the player's string saved too
        ShadowLooper.shadowMainLooper().idle();

        String shared = AppPrefs.instance(mContext).getProfileData("video_player_data");

        assertTrue(shared, Helpers.splitData(shared).length <= 68);
    }

    /**
     * Each account's own, so copied with the others: from None when signing in, or from another account
     */
    @Test
    public void aSettingOfTheAccount() throws Exception {
        java.lang.reflect.Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);

        assertTrue(Arrays.asList((String[]) keys.get(null)).contains("auto_max_size_data"));
    }

    @Test
    public void tenEightyPicked() {
        AppDialogUtil.createAutoMaxSizeCategory(mContext).options.get(3).onSelect(true);

        assertEquals(1920, AutoQuality.getMaxSize(mContext));
    }

    /**
     * Greyed out, as the codec preference, while Auto isn't the preset chosen
     */
    @Test
    public void requiresTheAutoPreset() {
        OptionCategory presets = AppDialogUtil.createVideoPresetsCategory(mContext);
        OptionCategory codecs = AppDialogUtil.createAutoCodecOrderCategory(mContext);
        OptionCategory category = AppDialogUtil.createAutoMaxSizeCategory(mContext);

        AppDialogUtil.requireAutoPreset(presets, codecs, category);

        OptionItem auto = presets.options.get(presets.options.get(0).isNote() ? 2 : 1); // under Default, as in the audio formats
        assertEquals("Automatic", auto.getTitle().toString());
        assertEquals("Default", presets.options.get(presets.options.indexOf(auto) - 1).getTitle().toString());
        assertTrue(auto.getDescription().toString().startsWith("The best quality"));
        for (OptionItem option : category.options) {
            assertSame(auto, option.getRequired()[0]);
        }
        assertSame(auto, codecs.options.get(0).getRequired()[0]);
    }

    private static List<String> titles(OptionCategory category) {
        List<String> result = new ArrayList<>();
        for (OptionItem option : category.options) {
            result.add(option.getTitle().toString());
        }
        return result;
    }

    private static List<String> selected(OptionCategory category) {
        List<String> result = new ArrayList<>();
        for (OptionItem option : category.options) {
            if (option.isSelected()) {
                result.add(option.getTitle().toString());
            }
        }
        return result;
    }
}
