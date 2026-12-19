package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.media.MediaCodecInfo.CodecCapabilities;
import android.media.MediaCodecInfo.CodecProfileLevel;
import android.media.MediaFormat;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo;
import com.google.android.exoplayer2.util.MimeTypes;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.MediaCodecInfoBuilder.CodecCapabilitiesBuilder;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Dolby Vision plays on its HEVC base layer's decoders: most devices list no video/dolby-vision decoder, so their rate is checked
 * (see TrackSelectorUtil#isFrameRateBeyondDecoder)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FrameRateBeyondDecoderTest {
    private static final List<MediaCodecInfo> NONE = Collections.emptyList();

    @Test
    public void dolbyVision_beyondItsHevcDecoder() {
        assertTrue(TrackSelectorUtil.isFrameRateBeyondDecoder(dolbyVision(60), NONE, hevcLevel5()));
    }

    @Test
    public void dolbyVision_withinItsHevcDecoder() {
        assertFalse(TrackSelectorUtil.isFrameRateBeyondDecoder(dolbyVision(30), NONE, hevcLevel5()));
    }

    /**
     * No decoder of either type declares the size: the height checks cover that
     */
    @Test
    public void dolbyVision_noDecoder() {
        assertFalse(TrackSelectorUtil.isFrameRateBeyondDecoder(dolbyVision(60), NONE, NONE));
    }

    @Test
    public void hevc_beyondItsDecoder() {
        Format hevc = Format.createVideoSampleFormat("1", MimeTypes.VIDEO_H265, null, Format.NO_VALUE, Format.NO_VALUE, 3840, 2160, 60f,
                null, null);

        assertTrue(TrackSelectorUtil.isFrameRateBeyondDecoder(hevc, hevcLevel5(), null));
    }

    private static Format dolbyVision(float frameRate) {
        return Format.createVideoSampleFormat("1", MimeTypes.VIDEO_DOLBY_VISION, "dvhe.05.06", Format.NO_VALUE, Format.NO_VALUE, 3840,
                2160, frameRate, null, null);
    }

    /**
     * 2160p at 30 fps, not at 60 (HEVC Main 5, as Main 5.1 takes 60)
     */
    private static List<MediaCodecInfo> hevcLevel5() {
        CodecProfileLevel level = new CodecProfileLevel();
        level.profile = CodecProfileLevel.HEVCProfileMain;
        level.level = CodecProfileLevel.HEVCMainTierLevel5;

        CodecCapabilities capabilities = CodecCapabilitiesBuilder.newBuilder()
                .setMediaFormat(MediaFormat.createVideoFormat(MimeTypes.VIDEO_H265, 3840, 2160))
                .setColorFormats(new int[] {CodecCapabilities.COLOR_FormatYUV420Flexible})
                .setProfileLevels(new CodecProfileLevel[] {level})
                .build();

        return Collections.singletonList(MediaCodecInfo.newInstance("c2.vendor.hevc.decoder", MimeTypes.VIDEO_H265, MimeTypes.VIDEO_H265,
                capabilities, false, false));
    }
}
