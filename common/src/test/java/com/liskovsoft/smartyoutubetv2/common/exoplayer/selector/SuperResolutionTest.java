package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertTrue;

/**
 * Automatic with YouTube's AI upscale of a lower resolution (see TrackSelectorUtil#isSr)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SuperResolutionTest {
    /**
     * Of the same size, Automatic takes the real one
     */
    @Test
    public void auto_realOverUpscaled() {
        MediaTrack real = track(video(1920, 1080, false));
        MediaTrack upscaled = track(video(1920, 1080, true));

        assertTrue(AutoQuality.compare(real, upscaled, false, AutoQuality.ORDER_AV1_VP9_AVC, AutoQuality.HDR_ORDER_SAME) > 0);
        assertTrue(AutoQuality.compare(upscaled, real, false, AutoQuality.ORDER_AV1_VP9_AVC, AutoQuality.HDR_ORDER_SAME) < 0);
        // A larger upscale still wins: only a tie of size is broken
        assertTrue(AutoQuality.compare(track(video(3840, 2160, true)), real, false, AutoQuality.ORDER_AV1_VP9_AVC, AutoQuality.HDR_ORDER_SAME) > 0);
    }

    private static Format video(int width, int height, boolean isSr) {
        return Format.createVideoSampleFormat(isSr ? "137-sr" : "137", MimeTypes.VIDEO_VP9, "vp9", 4_000_000, Format.NO_VALUE, width, height,
                30f, null, null);
    }

    private static MediaTrack track(Format format) {
        MediaTrack track = MediaTrack.forRendererIndex(0);
        track.format = format;
        return track;
    }
}
