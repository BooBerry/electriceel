package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.media.MediaCodecInfo.CodecCapabilities;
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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A video type the device has no decoder for is left out, even with every format unlocked (see TrackSelectorUtil#hasNoDecoder).
 * HYWXH932 #1-#3: an AV1 720p30 preset on a box with no video/av01 failed at decoder init 9 times.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class NoDecoderTest {
    private static final MediaCodecInfo ALLWINNER_AVC = decoder("OMX.allwinner.video.decoder.avc", MimeTypes.VIDEO_H264);
    private static final MediaCodecInfo ALLWINNER_VP9 = decoder("OMX.allwinner.video.decoder.vp9", MimeTypes.VIDEO_VP9);

    @Test
    public void av1OnABoxWithNone_hasNoDecoder() {
        assertTrue(TrackSelectorUtil.hasNoDecoder(Collections.emptyList(), Collections.singletonList(ALLWINNER_AVC)));
    }

    @Test
    public void vp9WithItsDecoder_isKept() {
        assertFalse(TrackSelectorUtil.hasNoDecoder(Collections.singletonList(ALLWINNER_VP9), Collections.singletonList(ALLWINNER_AVC)));
    }

    /**
     * No AVC decoder listed either: the list says nothing (e.g. a test's), nothing's left out
     */
    @Test
    public void anEmptyList_saysNothing() {
        assertFalse(TrackSelectorUtil.hasNoDecoder(Collections.emptyList(), Collections.emptyList()));
        assertFalse(TrackSelectorUtil.hasNoDecoder(null, Collections.singletonList(ALLWINNER_AVC)));
    }

    @Test
    public void audioAndDolbyVision_areNotChecked() {
        assertFalse(TrackSelectorUtil.hasNoDecoder(Format.createAudioSampleFormat("251", MimeTypes.AUDIO_OPUS, "opus", 160_000,
                Format.NO_VALUE, 2, 48_000, null, null, 0, "en")));
        assertFalse(TrackSelectorUtil.hasNoDecoder(Format.createVideoSampleFormat("dv", MimeTypes.VIDEO_DOLBY_VISION, "dvhe.05.06",
                8_000_000, Format.NO_VALUE, 3840, 2160, 24, null, null)));
    }

    private static MediaCodecInfo decoder(String name, String mimeType) {
        CodecCapabilities capabilities = CodecCapabilitiesBuilder.newBuilder()
                .setMediaFormat(MediaFormat.createVideoFormat(mimeType, 3840, 2160))
                .setColorFormats(new int[] {CodecCapabilities.COLOR_FormatYUV420Flexible})
                .build();

        return MediaCodecInfo.newInstance(name, mimeType, mimeType, capabilities, false, false);
    }
}
