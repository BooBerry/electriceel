package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.util.MimeTypes;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Premium (high bitrate) formats: the HLS one merged in, and YouTube's own in DASH and SABR (see TrackSelectorUtil#isHighBitrateFormat)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HighBitrateFormatTest {
    @Test
    public void hlsMergedIn() {
        assertTrue(TrackSelectorUtil.isHighBitrateFormat(video("15", null)));
    }

    @Test
    public void nativePremiumITags() {
        assertTrue(TrackSelectorUtil.isHighBitrateFormat(video("356", null)));
        assertTrue(TrackSelectorUtil.isHighBitrateFormat(video("712", null)));
        assertTrue(TrackSelectorUtil.isHighBitrateFormat(video("356-drc", null)));
    }

    @Test
    public void sabrPremiumLabel() {
        assertTrue(TrackSelectorUtil.isHighBitrateFormat(video("999", "1080p Premium")));
    }

    @Test
    public void regular() {
        assertFalse(TrackSelectorUtil.isHighBitrateFormat(video("248", "1080p")));
        assertFalse(TrackSelectorUtil.isHighBitrateFormat(null));
        assertFalse(TrackSelectorUtil.isHighBitrateITag(null));
    }

    private static Format video(String id, String label) {
        Format format = Format.createVideoSampleFormat(id, MimeTypes.VIDEO_VP9, null, Format.NO_VALUE, Format.NO_VALUE, 1920, 1080, 30f,
                null, null);

        return label != null ? format.copyWithLabel(label) : format;
    }
}
