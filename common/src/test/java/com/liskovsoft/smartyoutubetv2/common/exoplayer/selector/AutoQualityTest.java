package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import com.google.android.exoplayer2.Format;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AutoQualityTest {
    private static final MediaTrack AV1_4K60 = track("401", "av01.0.13M.08", 3840, 2160, 60, 20_000_000);
    private static final MediaTrack AV1_4K30 = track("401", "av01.0.12M.08", 3840, 2160, 30, 12_000_000);
    private static final MediaTrack VP9_4K60 = track("315", "vp09.00.51.08", 3840, 2160, 60, 25_000_000);
    private static final MediaTrack VP9_4K30 = track("313", "vp09.00.51.08", 3840, 2160, 30, 18_000_000);
    private static final MediaTrack VP9_4K60_HDR = track("337", "vp09.02.51.10.01.09.16.09.00", 3840, 2160, 60, 30_000_000);
    private static final MediaTrack VP9_1440P60 = track("308", "vp09.00.50.08", 2560, 1440, 60, 13_000_000);
    private static final MediaTrack AVC_1080P60 = track("299", "avc1.64002a", 1920, 1080, 60, 6_000_000);
    private static final MediaTrack VP9_1080P60 = track("303", "vp09.00.41.08", 1920, 1080, 60, 4_000_000);

    @Test
    public void theBiggestThenTheFrameRate() {
        assertSame(VP9_4K60, pick(Arrays.asList(VP9_1440P60, VP9_4K30, VP9_4K60), -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
        // 60 fps over the codec preferred
        assertSame(VP9_4K60, pick(Arrays.asList(VP9_4K60, track("400", "av01.0.12M.08", 3840, 2160, 30, 10_000_000)), -1, false,
                AutoQuality.ORDER_AV1_VP9_AVC));
    }

    @Test
    public void theCodecPreferredOfTheSameSizeAndFrameRate() {
        List<MediaTrack> tracks = Arrays.asList(VP9_4K60, AV1_4K60);
        assertSame(AV1_4K60, pick(tracks, -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
        assertSame(VP9_4K60, pick(tracks, -1, false, AutoQuality.ORDER_VP9_AV1_AVC));

        List<MediaTrack> fhd = Arrays.asList(VP9_1080P60, AVC_1080P60);
        assertSame(AVC_1080P60, pick(fhd, -1, false, AutoQuality.ORDER_AVC_FIRST));
        assertSame(VP9_1080P60, pick(fhd, -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
    }

    @Test
    public void hdrOnAnHdrDisplayOnly() {
        List<MediaTrack> tracks = Arrays.asList(VP9_4K60, VP9_4K60_HDR);
        assertSame(VP9_4K60_HDR, pick(tracks, -1, true, AutoQuality.ORDER_AV1_VP9_AVC));
        assertSame(VP9_4K60, pick(tracks, -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
    }

    /**
     * AV1 for all but HDR, in VP9 (e.g. a Homatics Box R 4K Plus): on an SDR display, or in a box that plays no HDR (a Shield, its HDR
     * formats left out before), the order of the others
     */
    @Test
    public void hdrInACodecOfItsOwn() {
        MediaTrack av1Hdr = track("701", "av01.0.13M.10.0.110.09.16.09.0", 3840, 2160, 60, 20_000_000);
        List<MediaTrack> hdr = Arrays.asList(av1Hdr, VP9_4K60_HDR, AV1_4K60, VP9_4K60);
        List<MediaTrack> sdr = Arrays.asList(AV1_4K60, VP9_4K60);
        int av1 = AutoQuality.ORDER_AV1_VP9_AVC;
        int vp9 = AutoQuality.ORDER_VP9_AV1_AVC;

        assertSame(VP9_4K60_HDR, AutoQuality.pick(hdr, -1, true, av1, vp9));
        assertSame(AV1_4K60, AutoQuality.pick(sdr, -1, true, av1, vp9));
        assertSame(AV1_4K60, AutoQuality.pick(hdr, -1, false, av1, vp9));
        assertSame(av1Hdr, AutoQuality.pick(hdr, -1, true, vp9, av1));
        assertSame(av1Hdr, AutoQuality.pick(hdr, -1, true, av1, AutoQuality.HDR_ORDER_SAME));
        assertSame(VP9_4K60_HDR, AutoQuality.pick(hdr, -1, true, vp9, AutoQuality.HDR_ORDER_SAME));
        // No VP9 HDR: HDR still
        assertSame(av1Hdr, AutoQuality.pick(Arrays.asList(av1Hdr, AV1_4K60, VP9_4K60), -1, true, av1, vp9));
    }

    @Test
    public void theHigherBitrateOfTheSameCodec() {
        MediaTrack lower = track("303", "vp09.00.41.08", 1920, 1080, 60, 3_000_000);
        assertSame(VP9_1080P60, pick(Arrays.asList(lower, VP9_1080P60), -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
    }

    @Test
    public void noBiggerThanTheDisplayTheSmallestWhenNoneFits() {
        assertSame(VP9_1080P60, pick(Arrays.asList(VP9_4K60, VP9_1440P60, VP9_1080P60), 1920, false, AutoQuality.ORDER_AV1_VP9_AVC));
        assertSame(VP9_1440P60, pick(Arrays.asList(VP9_4K60, VP9_1440P60), 1280, false, AutoQuality.ORDER_AV1_VP9_AVC));
        assertNull(pick(Collections.<MediaTrack>emptyList(), -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
    }

    /**
     * None fits: the best of the smallest size, in either order of the tracks
     */
    @Test
    public void theBestOfTheSmallestWhenNoneFits() {
        MediaTrack upscale30 = track("313-sr", "vp09.00.51.08", 3840, 2160, 30, 18_000_000);
        MediaTrack bigger = track("571", "av01.0.17M.08", 7680, 4320, 60, 60_000_000);

        assertSame(VP9_4K60, pick(Arrays.asList(upscale30, bigger, VP9_4K60), 1920, false, AutoQuality.ORDER_AV1_VP9_AVC));
        assertSame(VP9_4K60, pick(Arrays.asList(VP9_4K60, bigger, upscale30), 1920, false, AutoQuality.ORDER_AV1_VP9_AVC));
    }

    @Test
    public void thePresetIsToldAndSurvivesItsSave() {
        assertTrue(AutoQuality.isAuto(FormatItem.VIDEO_AUTO_QUALITY));
        assertTrue(FormatItem.VIDEO_AUTO_QUALITY.isPreset());
        ExoFormatItem restored = ExoFormatItem.from(FormatItem.VIDEO_AUTO_QUALITY.toString());
        assertTrue(AutoQuality.isAuto(restored));
        assertTrue(FormatItem.VIDEO_AUTO_QUALITY.equals(restored));
        assertFalse(AutoQuality.isAuto(FormatItem.VIDEO_4K_VP9_60));
    }

    /**
     * No size known of any: one of them, not none (none left the video without a track: sound over a black screen)
     */
    @Test
    public void oneOfUnknownSizeRatherThanNone() {
        MediaTrack unsized = track("999", "vp09.00.51.08", Format.NO_VALUE, Format.NO_VALUE, 30, 5_000_000);
        assertSame(unsized, pick(Collections.singletonList(unsized), -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
        // A known size first
        assertSame(VP9_1080P60, pick(Arrays.asList(unsized, VP9_1080P60), -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
    }

    /**
     * No VP9 format added (the high-bitrate HLS ones) is picked over it: they aren't loaded then
     */
    @Test
    public void av1Certain_atTheTopSizeAndFrameRate() {
        assertTrue(isAv1Certain(Arrays.asList(VP9_4K60, AV1_4K60, VP9_1440P60), -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
        // Above the display's: left out
        assertTrue(isAv1Certain(Arrays.asList(VP9_4K60, VP9_1080P60, track("399", "av01.0.09M.08", 1920, 1080, 60, 3_000_000)), 1920,
                false, AutoQuality.ORDER_AV1_VP9_AVC));
    }

    @Test
    public void av1NotCertain_anotherCodecFirst() {
        List<MediaTrack> tracks = Arrays.asList(VP9_4K60, AV1_4K60);
        assertFalse(isAv1Certain(tracks, -1, false, AutoQuality.ORDER_VP9_AV1_AVC));
        assertFalse(isAv1Certain(tracks, -1, false, AutoQuality.ORDER_AVC_FIRST));
        // The only one of the DASH formats: an HLS one is over it still
        assertFalse(isAv1Certain(Collections.singletonList(AV1_4K60), -1, false, AutoQuality.ORDER_AVC_FIRST));
    }

    @Test
    public void av1NotCertain_smallerSlowerOrNone() {
        assertFalse(isAv1Certain(Arrays.asList(VP9_4K60, track("400", "av01.0.12M.08", 2560, 1440, 60, 10_000_000)), -1, false,
                AutoQuality.ORDER_AV1_VP9_AVC));
        assertFalse(isAv1Certain(Arrays.asList(AV1_4K30, VP9_1440P60), -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
        assertFalse(isAv1Certain(Collections.singletonList(VP9_4K60), -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
        assertFalse(isAv1Certain(Collections.<MediaTrack>emptyList(), -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
        assertFalse(isAv1Certain(null, -1, false, AutoQuality.ORDER_AV1_VP9_AVC));
        // None fits the display
        assertFalse(isAv1Certain(Collections.singletonList(AV1_4K60), 1920, false, AutoQuality.ORDER_AV1_VP9_AVC));
    }

    @Test
    public void av1NotCertain_upscaled() {
        assertFalse(isAv1Certain(Collections.singletonList(track("401-sr", "av01.0.13M.08", 3840, 2160, 60, 20_000_000)), -1, false,
                AutoQuality.ORDER_AV1_VP9_AVC));
    }

    @Test
    public void av1Certain_hdr() {
        MediaTrack av1Hdr = track("701", "av01.0.13M.10.0.110.09.16.09.0", 3840, 2160, 60, 25_000_000);
        List<MediaTrack> tracks = Arrays.asList(AV1_4K60, VP9_4K60, VP9_4K60_HDR, av1Hdr);
        int order = AutoQuality.ORDER_AV1_VP9_AVC;

        assertTrue(AutoQuality.isAv1Certain(tracks, -1, true, order, AutoQuality.HDR_ORDER_SAME));
        // VP9 for HDR: on an HDR display only
        assertFalse(AutoQuality.isAv1Certain(tracks, -1, true, order, AutoQuality.ORDER_VP9_AV1_AVC));
        assertTrue(AutoQuality.isAv1Certain(tracks, -1, false, order, AutoQuality.ORDER_VP9_AV1_AVC));
        // AV1 in SDR only, VP9 in HDR
        assertFalse(AutoQuality.isAv1Certain(Arrays.asList(AV1_4K60, VP9_4K60_HDR), -1, true, order, AutoQuality.HDR_ORDER_SAME));
    }

    private static boolean isAv1Certain(List<MediaTrack> tracks, int maxSize, boolean isHdrDisplay, int order) {
        return AutoQuality.isAv1Certain(tracks, maxSize, isHdrDisplay, order, AutoQuality.HDR_ORDER_SAME);
    }

    private static MediaTrack pick(List<MediaTrack> tracks, int maxSize, boolean isHdrDisplay, int order) {
        return AutoQuality.pick(tracks, maxSize, isHdrDisplay, order, AutoQuality.HDR_ORDER_SAME);
    }

    private static MediaTrack track(String id, String codecs, int width, int height, float fps, int bitrate) {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = Format.createVideoSampleFormat(id, null, codecs, bitrate, Format.NO_VALUE, width, height, fps, null, null);
        return track;
    }
}
