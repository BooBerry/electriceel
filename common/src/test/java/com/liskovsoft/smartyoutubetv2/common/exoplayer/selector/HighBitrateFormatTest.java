package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.util.MimeTypes;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The 1080p Premium formats' diamond (see TrackSelectorUtil#isHighBitrateFormat). The labels and codecs of the native ones, 356 and 721,
 * are those yt-dlp listed for users with Premium.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HighBitrateFormatTest {
    private static final String VP9 = "vp9";
    private static final String AV1 = "av01.0.09M.08";
    private static final String AVC = "avc1.640028";

    @Test
    public void nativePremiumItags_areMarkedWithoutTheirLabel() {
        assertMarked(video("356", VP9, 30, null));
        assertMarked(video("721", AV1, 60, null));
        assertMarked(video("712", AV1, 30, null));
        assertMarked(video("356-drc", VP9, 30, null));
        assertFalse(TrackSelectorUtil.isHighBitrateITag(null));
    }

    @Test
    public void premiumLabel_isMarkedOnAnyItag() {
        assertMarked(video("356", VP9, 30, "1080p Premium"));
        assertMarked(video("721", AV1, 60, "1080p60 Premium"));
        // Not known by its itag
        assertMarked(video("9999", VP9, 30, "1080p Premium"));
        assertMarked(video(null, VP9, 30, "1080p Premium"));
    }

    @Test
    public void hlsVariant15_isStillMarked() {
        assertMarked(video("15", "vp09.00.40.08", 30, null));
    }

    @Test
    public void ordinaryFormats_areNotMarked() {
        assertNotMarked(video("137", AVC, 30, "1080p"));
        assertNotMarked(video("248", VP9, 30, "1080p"));
        assertNotMarked(video("399", AV1, 30, "1080p"));
        assertNotMarked(video("299", AVC, 60, "1080p60"));
        assertNotMarked(video("303", VP9, 60, "1080p60"));
        assertNotMarked(video("399", AV1, 60, "1080p60"));
        assertNotMarked(video("335", "vp09.02.41.10", 60, "1080p60 HDR"));
        // Other variants of the HLS playlist, and itags with an id of the marked ones in them
        assertNotMarked(video("14", AVC, 30, null));
        assertNotMarked(video("151", AVC, 30, null));
        assertNotMarked(video("1356", VP9, 30, null));
    }

    @Test
    public void formatWithoutIdAndLabel_isNotMarked() {
        assertNotMarked(video(null, VP9, 30, null)); // a preset's
        assertFalse(TrackSelectorUtil.isHighBitrateFormat(null));
        assertEquals("", TrackSelectorUtil.buildHighBitrateMark(null));
    }

    private static void assertMarked(Format format) {
        assertTrue(TrackSelectorUtil.isHighBitrateFormat(format));
        assertEquals(TrackSelectorUtil.HIGH_BITRATE_MARK, TrackSelectorUtil.buildHighBitrateMark(format));
        // The formats dialog's and the player's
        assertTrue(TrackSelectorUtil.buildTrackNameShort(format).toString().endsWith(TrackSelectorUtil.HIGH_BITRATE_MARK));
        assertTrue(getPlayerLabel(format).contains(TrackSelectorUtil.HIGH_BITRATE_MARK));
    }

    private static void assertNotMarked(Format format) {
        assertFalse(TrackSelectorUtil.isHighBitrateFormat(format));
        assertEquals("", TrackSelectorUtil.buildHighBitrateMark(format));
        assertFalse(TrackSelectorUtil.buildTrackNameShort(format).toString().contains(TrackSelectorUtil.HIGH_BITRATE_MARK));
        assertFalse(getPlayerLabel(format).contains(TrackSelectorUtil.HIGH_BITRATE_MARK));
    }

    private static String getPlayerLabel(Format format) {
        TrackInfoFormatter2 formatter = new TrackInfoFormatter2();
        formatter.setFormat(format);

        return formatter.getQualityLabel();
    }

    private static Format video(String id, String codecs, float frameRate, String label) {
        Format format = Format.createVideoSampleFormat(id, MimeTypes.getMediaMimeType(codecs), codecs, 2_434_000, Format.NO_VALUE,
                1920, 1080, frameRate, null, null);

        return label != null ? format.copyWithLabel(label) : format;
    }
}
