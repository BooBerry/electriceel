package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoQuality;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

/**
 * Auto: codec preference. Without an AV1 decoder (a Shield) AV1 isn't among the choices: two, not three.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AutoCodecOrderCategoryTest {
    private final Context mContext = RuntimeEnvironment.getApplication();

    @After
    public void tearDown() {
        PlayerData.instance(mContext).setAutoCodecOrder(AutoQuality.ORDER_AV1_VP9_AVC);
        PlayerData.instance(mContext).setAutoHdrCodecOrder(AutoQuality.HDR_ORDER_SAME);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * Greyed out while Auto isn't the preset chosen: each choice requires the presets' Auto
     */
    @Test
    public void requiresTheAutoPreset() {
        OptionCategory presets = AppDialogUtil.createVideoPresetsCategory(mContext);
        OptionCategory category = AppDialogUtil.createAutoCodecOrderCategory(mContext, false);

        AppDialogUtil.requireAutoPreset(presets, category);

        OptionItem auto = null;
        for (OptionItem preset : presets.options) {
            if ("Automatic".contentEquals(preset.getTitle())) {
                auto = preset;
            }
        }
        for (OptionItem option : category.options) {
            assertEquals(1, option.getRequired().length);
            assertSame(auto, option.getRequired()[0]);
        }
    }

    @Test
    public void withAV1_threeChoices() {
        OptionCategory category = AppDialogUtil.createAutoCodecOrderCategory(mContext, true);

        assertEquals(Arrays.asList("AV1, VP9, AVC", "VP9, AV1, AVC", "AVC, VP9, AV1"), titles(category));
        assertEquals(Arrays.asList("AV1, VP9, AVC"), selected(category));
    }

    /**
     * The default, AV1 first, is VP9 first there
     */
    @Test
    public void withoutAV1_VP9OrAVC() {
        OptionCategory category = AppDialogUtil.createAutoCodecOrderCategory(mContext, false);

        assertEquals(Arrays.asList("VP9, AVC", "AVC, VP9"), titles(category));
        assertEquals(Arrays.asList("VP9, AVC"), selected(category));
    }

    @Test
    public void withoutAV1_AVCFirstPicked() {
        OptionCategory category = AppDialogUtil.createAutoCodecOrderCategory(mContext, false);
        category.options.get(1).onSelect(true);

        assertEquals(AutoQuality.ORDER_AVC_FIRST, PlayerData.instance(mContext).getAutoCodecOrder());
        assertEquals(Arrays.asList("AVC, VP9"), selected(AppDialogUtil.createAutoCodecOrderCategory(mContext, false)));
    }

    @Test
    public void hdr_VP9FirstPicked_theOthersStay() {
        OptionCategory category = AppDialogUtil.createAutoHdrCodecOrderCategory(mContext);
        assertEquals(Arrays.asList("Same as other videos", "AV1, VP9", "VP9, AV1"), titles(category));
        assertEquals(Arrays.asList("Same as other videos"), selected(category));

        category.options.get(2).onSelect(true);

        assertEquals(Arrays.asList("VP9, AV1"), selected(AppDialogUtil.createAutoHdrCodecOrderCategory(mContext)));
        assertEquals(AutoQuality.ORDER_AV1_VP9_AVC, PlayerData.instance(mContext).getAutoCodecOrder());
    }

    private static List<String> titles(OptionCategory category) {
        List<String> result = new ArrayList<>();

        for (OptionItem item : category.options) {
            result.add(item.getTitle().toString());
        }

        return result;
    }

    private static List<String> selected(OptionCategory category) {
        List<String> result = new ArrayList<>();

        for (OptionItem item : category.options) {
            if (item.isSelected()) {
                result.add(item.getTitle().toString());
            }
        }

        return result;
    }
}
