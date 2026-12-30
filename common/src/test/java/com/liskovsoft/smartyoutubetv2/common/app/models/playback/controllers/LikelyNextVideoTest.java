package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * The format the next video's beginning is fetched ahead in (see VideoLoaderController#warmNext)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LikelyNextVideoTest {
    private final FormatItem m1440p = ExoFormatItem.fromVideoSpec("2560,1440,60,vp9", false);
    private final FormatItem m1080p = ExoFormatItem.fromVideoSpec("1920,1080,60,vp9", false);
    private final List<FormatItem> mFormats = Arrays.asList(m1440p, m1080p);

    @Test
    public void auto_asItPlaysNow() {
        assertSame(m1440p, VideoLoaderController.getLikelyVideo(FormatItem.VIDEO_AUTO_QUALITY, m1440p, mFormats));
        assertNull(VideoLoaderController.getLikelyVideo(FormatItem.VIDEO_AUTO_QUALITY, null, mFormats));
    }

    @Test
    public void aPreset_itself() {
        assertSame(m1440p, VideoLoaderController.getLikelyVideo(m1440p, m1440p, mFormats));
        assertSame(m1440p, VideoLoaderController.getLikelyVideo(m1440p, null, mFormats));
    }

    @Test
    public void lowered_asItPlaysNow() {
        assertSame(m1080p, VideoLoaderController.getLikelyVideo(m1440p, m1080p, mFormats));
    }
}
