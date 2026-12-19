package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.media.MediaCodecInfo.CodecCapabilities;
import android.media.MediaCodecInfo.CodecProfileLevel;
import android.media.MediaFormat;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo;
import com.google.android.exoplayer2.mediacodec.MediaCodecUtil;
import com.google.android.exoplayer2.util.MimeTypes;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.MediaCodecInfoBuilder;
import org.robolectric.shadows.MediaCodecInfoBuilder.CodecCapabilitiesBuilder;
import org.robolectric.shadows.ShadowMediaCodecList;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A decoder of the video's own type plays its size and not its frame rate. Dolby Vision's own decoders only: ExoPlayer 2.10's renderer
 * takes no HEVC one for it (see TrackSelectorUtil#isFrameRateBeyondDecoder)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FrameRateBeyondDecoderTest {
    private static final List<MediaCodecInfo> NONE = Collections.emptyList();

    /**
     * A 4K30 Dolby Vision decoder: an HEVC one of 4K60 doesn't play it for the renderer
     */
    @Test
    public void dolbyVision_beyondItsOwnDecoder() {
        assertTrue(TrackSelectorUtil.isFrameRateBeyondDecoder(dolbyVision(60), dolbyVisionDecoder(CodecProfileLevel.HEVCMainTierLevel5)));
    }

    @Test
    public void dolbyVision_withinItsOwnDecoder() {
        assertFalse(TrackSelectorUtil.isFrameRateBeyondDecoder(dolbyVision(60), dolbyVisionDecoder(CodecProfileLevel.HEVCMainTierLevel51)));
        assertFalse(TrackSelectorUtil.isFrameRateBeyondDecoder(dolbyVision(30), dolbyVisionDecoder(CodecProfileLevel.HEVCMainTierLevel5)));
    }

    /**
     * Read from the device's list: its 4K60 HEVC decoder doesn't count for a Dolby Vision video its own decoder plays at 4K30
     */
    @Test
    public void dolbyVision_deviceList_hevcNotCounted() throws Exception {
        clearDecoderCache();

        try {
            ShadowMediaCodecList.addCodec(dolbyVision4k30Decoder());
            ShadowMediaCodecList.addCodec(deviceDecoder("c2.vendor.hevc.decoder", MimeTypes.VIDEO_H265,
                    CodecProfileLevel.HEVCMainTierLevel51));

            assertTrue(TrackSelectorUtil.isFrameRateBeyondDecoder(dolbyVision(60)));
            assertFalse(TrackSelectorUtil.isFrameRateBeyondDecoder(dolbyVision(30)));
        } finally {
            ShadowMediaCodecList.reset();
            clearDecoderCache();
        }
    }

    /**
     * No decoder of its type declares the size: the height checks cover that
     */
    @Test
    public void dolbyVision_noDecoder() {
        assertFalse(TrackSelectorUtil.isFrameRateBeyondDecoder(dolbyVision(60), NONE));
    }

    @Test
    public void hevc_beyondItsDecoder() {
        Format hevc = Format.createVideoSampleFormat("1", MimeTypes.VIDEO_H265, null, Format.NO_VALUE, Format.NO_VALUE, 3840, 2160, 60f,
                null, null);

        assertTrue(TrackSelectorUtil.isFrameRateBeyondDecoder(hevc, decoder(MimeTypes.VIDEO_H265, CodecProfileLevel.HEVCMainTierLevel5)));
        assertFalse(TrackSelectorUtil.isFrameRateBeyondDecoder(hevc, decoder(MimeTypes.VIDEO_H265, CodecProfileLevel.HEVCMainTierLevel51)));
    }

    private static Format dolbyVision(float frameRate) {
        return Format.createVideoSampleFormat("1", MimeTypes.VIDEO_DOLBY_VISION, "dvhe.05.06", Format.NO_VALUE, Format.NO_VALUE, 3840,
                2160, frameRate, null, null);
    }

    /**
     * Its capabilities are of its HEVC base layer's levels, as a Dolby Vision decoder's: Main 5 plays 2160p at 30 fps, Main 5.1 at 60
     */
    private static List<MediaCodecInfo> dolbyVisionDecoder(int hevcLevel) {
        return decoder(MimeTypes.VIDEO_DOLBY_VISION, hevcLevel);
    }

    private static android.media.MediaCodecInfo deviceDecoder(String name, String mimeType, int hevcLevel) {
        return MediaCodecInfoBuilder.newBuilder()
                .setName(name)
                .setIsEncoder(false)
                .setCapabilities(capabilities(mimeType, hevcLevel))
                .build();
    }

    /**
     * Android has no level limits for Dolby Vision: its rate is declared, as a device's media_codecs.xml declares it. 2160p at about
     * 33 fps (blocks of 2x2 pixels here).
     */
    private static android.media.MediaCodecInfo dolbyVision4k30Decoder() {
        MediaFormat format = MediaFormat.createVideoFormat(MimeTypes.VIDEO_DOLBY_VISION, 3840, 2160);
        format.setString("blocks-per-second-range", "1-70000000");

        return MediaCodecInfoBuilder.newBuilder()
                .setName("c2.vendor.dolby-vision.decoder")
                .setIsEncoder(false)
                .setCapabilities(CodecCapabilitiesBuilder.newBuilder()
                        .setMediaFormat(format)
                        .setColorFormats(new int[] {CodecCapabilities.COLOR_FormatYUV420Flexible})
                        .build())
                .build();
    }

    private static void clearDecoderCache() throws Exception {
        Field cache = MediaCodecUtil.class.getDeclaredField("decoderInfosCache");
        cache.setAccessible(true);
        ((Map<?, ?>) cache.get(null)).clear();
    }

    private static CodecCapabilities capabilities(String mimeType, int hevcLevel) {
        CodecProfileLevel level = new CodecProfileLevel();
        level.profile = CodecProfileLevel.HEVCProfileMain;
        level.level = hevcLevel;

        return CodecCapabilitiesBuilder.newBuilder()
                .setMediaFormat(MediaFormat.createVideoFormat(mimeType, 3840, 2160))
                .setColorFormats(new int[] {CodecCapabilities.COLOR_FormatYUV420Flexible})
                .setProfileLevels(new CodecProfileLevel[] {level})
                .build();
    }

    private static List<MediaCodecInfo> decoder(String mimeType, int hevcLevel) {
        CodecProfileLevel level = new CodecProfileLevel();
        level.profile = CodecProfileLevel.HEVCProfileMain;
        level.level = hevcLevel;

        CodecCapabilities capabilities = CodecCapabilitiesBuilder.newBuilder()
                .setMediaFormat(MediaFormat.createVideoFormat(MimeTypes.VIDEO_H265, 3840, 2160))
                .setColorFormats(new int[] {CodecCapabilities.COLOR_FormatYUV420Flexible})
                .setProfileLevels(new CodecProfileLevel[] {level})
                .build();

        return Collections.singletonList(MediaCodecInfo.newInstance("c2.vendor.decoder", mimeType, mimeType, capabilities, false, false));
    }
}
