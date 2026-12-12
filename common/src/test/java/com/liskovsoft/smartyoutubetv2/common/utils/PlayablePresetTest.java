package com.liskovsoft.smartyoutubetv2.common.utils;

import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem.VideoPreset;
import com.liskovsoft.smartyoutubetv2.common.misc.AppDataSourceManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * A saved preset the device can't play becomes the one it plays (see Utils#getPlayablePreset): a backup of a Google TV Streamer (AV1,
 * HDR) restored on a Shield (VP9 SDR) or on a device with VP9 HDR and no AV1
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayablePresetTest {
    private static final VideoPreset[] PRESETS = AppDataSourceManager.instance().getVideoPresets();
    /**
     * VP9 SDR only, to 4K
     */
    private static final Predicate<VideoPreset> SHIELD = preset -> !preset.isAV1Preset() && !preset.isHdrPreset();
    /**
     * VP9 SDR and HDR, no AV1
     */
    private static final Predicate<VideoPreset> VP9_HDR = preset -> !preset.isAV1Preset();
    /**
     * VP9 to 1080p, no AV1, no HDR
     */
    private static final Predicate<VideoPreset> FULL_HD = preset -> !preset.isAV1Preset() && !preset.isHdrPreset()
            && preset.getHeight() <= 1080;

    @Test
    public void av1OnAShieldIsVP9OfItsSize() {
        assertEquals("(4K) 2160p    60fps    vp9", playable("(4K) 2160p    60fps    av01", SHIELD));
        assertEquals("(2K) 1440p    30fps    vp9", playable("(2K) 1440p    30fps    av01", SHIELD));
    }

    @Test
    public void av1HdrOnAShieldIsVP9Sdr() {
        assertEquals("(4K) 2160p    60fps    vp9", playable("(4K) 2160p    60fps    av01+hdr", SHIELD));
    }

    @Test
    public void av1HdrIsVP9HdrWherePlayedInHdr() {
        assertEquals("(4K) 2160p    60fps    vp9+hdr", playable("(4K) 2160p    60fps    av01+hdr", VP9_HDR));
        assertEquals("(4K) 2160p    30fps    vp9", playable("(4K) 2160p    30fps    av01", VP9_HDR));
    }

    @Test
    public void vp9HdrOnAShieldIsVP9Sdr() {
        assertEquals("(4K) 2160p    60fps    vp9", playable("(4K) 2160p    60fps    vp9+hdr", SHIELD));
    }

    /**
     * None of its size: the largest below
     */
    @Test
    public void av1AboveTheDecoderIsTheLargestVP9Below() {
        assertEquals("1080p    60fps    vp9", playable("(4K) 2160p    60fps    av01", FULL_HD).trim());
    }

    @Test
    public void aSupportedOneStays() {
        assertNull(Utils.getPlayablePreset(preset("(4K) 2160p    60fps    vp9").format, PRESETS, SHIELD));
        assertNull(Utils.getPlayablePreset(preset("(4K) 2160p    60fps    av01").format, PRESETS, preset -> true));
        assertNull(Utils.getPlayablePreset(null, PRESETS, SHIELD));
    }

    /**
     * Not AV1 nor HDR: as it was, the player picks below it
     */
    @Test
    public void vp9AboveTheDecoderStays() {
        assertNull(Utils.getPlayablePreset(preset("(4K) 2160p    60fps    vp9").format, PRESETS, FULL_HD));
    }

    private static String playable(String name, Predicate<VideoPreset> isSupported) {
        FormatItem result = Utils.getPlayablePreset(preset(name).format, PRESETS, isSupported);

        for (VideoPreset preset : PRESETS) {
            if (preset.format == result) {
                return preset.name;
            }
        }

        return null;
    }

    private static VideoPreset preset(String name) {
        for (VideoPreset preset : PRESETS) {
            if (preset.name.trim().equals(name.trim())) {
                return preset;
            }
        }

        throw new IllegalArgumentException(name);
    }
}
