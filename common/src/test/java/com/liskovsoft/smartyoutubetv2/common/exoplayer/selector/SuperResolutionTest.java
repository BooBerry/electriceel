package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.metadata.Metadata;
import com.google.android.exoplayer2.source.sabr.parser.models.SabrFormatMetadata;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * YouTube's AI upscale of a lower resolution: its xtags hold sr=1 (see TrackSelectorUtil#isSuperResolution)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SuperResolutionTest {
    // Base64 of the protobuf of key/value pairs: sr=1
    private static final String SR = "CgcKAnNyEgEx";

    @Test
    public void xTags_base64() {
        assertTrue(TrackSelectorUtil.isSuperResolution(SR));
        // acont=original, sr=1
        assertTrue(TrackSelectorUtil.isSuperResolution("ChEKBWFjb250EghvcmlnaW5hbAoHCgJzchIBMQ=="));
        // drc=1
        assertFalse(TrackSelectorUtil.isSuperResolution("CggKA2RyYxIBMQ=="));
    }

    @Test
    public void xTags_base64UrlSafe() {
        // sr=1, k=?>?
        assertTrue(TrackSelectorUtil.isSuperResolution("CgcKAnNyEgExCggKAWsSAz8-Pw=="));
    }

    @Test
    public void xTags_ofAStreamUrl() {
        assertTrue(TrackSelectorUtil.isSuperResolution("sr%3D1"));
        assertTrue(TrackSelectorUtil.isSuperResolution("acont=original:sr=1"));
        assertFalse(TrackSelectorUtil.isSuperResolution("sr=0"));
    }

    @Test
    public void xTags_noneOrUnreadable() {
        assertFalse(TrackSelectorUtil.isSuperResolution((String) null));
        assertFalse(TrackSelectorUtil.isSuperResolution(""));
        assertFalse(TrackSelectorUtil.isSuperResolution("not base64 !"));
        // Truncated
        assertFalse(TrackSelectorUtil.isSuperResolution("CgcKAnNy"));
    }

    @Test
    public void format_markedAI() {
        Format format = video(1920, 1080, SR);

        assertTrue(TrackSelectorUtil.isSuperResolution(format));
        assertTrue(TrackSelectorUtil.buildTrackNameShort(format).toString().contains(TrackSelectorUtil.SUPER_RESOLUTION_MARK));
        assertFalse(TrackSelectorUtil.isSuperResolution(video(1920, 1080, null)));
    }

    /**
     * Of the same size, Automatic takes the real one
     */
    @Test
    public void auto_realOverUpscaled() {
        MediaTrack real = track(video(1920, 1080, null));
        MediaTrack upscaled = track(video(1920, 1080, SR));

        assertTrue(AutoQuality.compare(real, upscaled, false, AutoQuality.ORDER_AV1_VP9_AVC, AutoQuality.HDR_ORDER_SAME) > 0);
        assertTrue(AutoQuality.compare(upscaled, real, false, AutoQuality.ORDER_AV1_VP9_AVC, AutoQuality.HDR_ORDER_SAME) < 0);
        // A larger upscale still wins: only a tie of size is broken
        assertTrue(AutoQuality.compare(track(video(3840, 2160, SR)), real, false, AutoQuality.ORDER_AV1_VP9_AVC, AutoQuality.HDR_ORDER_SAME) > 0);
    }

    private static Format video(int width, int height, String xTags) {
        Format format = Format.createVideoSampleFormat("137", MimeTypes.VIDEO_VP9, "vp9", 4_000_000, Format.NO_VALUE, width, height,
                30f, null, null);

        return xTags != null ? format.copyWithMetadata(new Metadata(new SabrFormatMetadata(xTags, null))) : format;
    }

    private static MediaTrack track(Format format) {
        MediaTrack track = MediaTrack.forRendererIndex(0);
        track.format = format;
        return track;
    }
}
