package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.os.Parcel;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * A video format upscaled by YouTube's servers (Format#isSr): its mark, and the format saved and read back
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UpscaledFormatTest {
    private static final String MARK = "AI-upscaled";

    @Before
    public void setUp() {
        TrackSelectorUtil.setUpscaledMark(MARK);
    }

    @After
    public void tearDown() {
        TrackSelectorUtil.setUpscaledMark(null);
    }

    @Test
    public void isSr_readsTheFormatFieldAndTheMpdIdSuffix() {
        assertTrue(TrackSelectorUtil.isSr(video("248", true)));
        assertTrue(TrackSelectorUtil.isSr(video("248-sr", false)));
        assertFalse(TrackSelectorUtil.isSr(video("248", false)));
        assertFalse(TrackSelectorUtil.isSr(null));
    }

    @Test
    public void mpdId_isOfTheSameITag() {
        assertTrue(TrackSelectorUtil.isSameITag(video("248-sr", false), video("248", false)));
        assertFalse(TrackSelectorUtil.isSameITag(video("248-sr", false), video("247", false)));
        assertTrue(TrackSelectorUtil.isHdrFormat(video("335-sr", false)));
        assertFalse(TrackSelectorUtil.isHdrFormat(video("248-sr", false)));
    }

    /**
     * In the formats dialog
     */
    @Test
    public void trackName_marksOnlyTheUpscaled() {
        assertTrue(TrackSelectorUtil.buildTrackNameShort(video("248", true)).toString().endsWith(", " + MARK));
        assertFalse(TrackSelectorUtil.buildTrackNameShort(video("248", false)).toString().contains(MARK));
    }

    /**
     * In the player: gone with the next format
     */
    @Test
    public void qualityLabel_marksOnlyTheUpscaled() {
        TrackInfoFormatter2 formatter = new TrackInfoFormatter2();

        formatter.setFormat(video("248", true));
        assertEquals("1080/30/VP9/" + MARK, formatter.getQualityLabel());

        formatter.setFormat(video("248", false));
        assertEquals("1080/30/VP9", formatter.getQualityLabel());
    }

    @Test
    public void isSr_survivesFormatCopies() {
        Format format = video("248", true);

        assertTrue(format.copyWithBitrate(150_000).isSr);
        assertTrue(format.copyWithLabel("label").isSr);
        assertTrue(format.copyWithMetadata(null).isSr);
        assertTrue(format.copyWithMaxInputSize(1_000).isSr);
    }

    /**
     * The format the player plays is made of the media's, which doesn't tell it, and the manifest's
     */
    @Test
    public void isSr_isTakenFromTheManifest() {
        assertTrue(video(null, false).copyWithManifestFormatInfo(video("248", true)).isSr);
        assertFalse(video(null, false).copyWithManifestFormatInfo(video("248", false)).isSr);
    }

    @Test
    public void isSr_survivesParcel() {
        Parcel parcel = Parcel.obtain();

        try {
            video("248", true).writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            assertTrue(Format.CREATOR.createFromParcel(parcel).isSr);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void upscaledCopy_isNotEqualToTheRealOne() {
        assertNotEquals(video("248", false), video("248", true));
        assertNotEquals(video("248", false).hashCode(), video("248", true).hashCode());
        assertNotEquals(item(video("248", false)), item(video("248", true)));
        assertEquals(item(video("248", true)), item(video("248", true)));
    }

    @Test
    public void spec_roundTrips() {
        String spec = item(video("248", true)).toString();
        ExoFormatItem restored = ExoFormatItem.from(spec);

        assertNotNull(restored);
        assertTrue(restored.getTrack().format.isSr);
        assertFalse(restored.getTrack().format.isVb);
        assertEquals("248", restored.getFormatId());
        assertEquals(1080, restored.getHeight());
        assertEquals(item(video("248", true)), restored);
    }

    /**
     * Older versions reject anything but the fields they know
     */
    @Test
    public void realSpec_keepsTheOldFieldCount() {
        assertEquals(11, item(video("248", false)).toString().split(",").length);
    }

    @Test
    public void legacySpec_isReal() {
        ExoFormatItem restored = ExoFormatItem.from("0,0,248,vp9,1920,1080,30.0,null,false,2000000,false");

        assertNotNull(restored);
        assertFalse(restored.getTrack().format.isSr);
    }

    private static ExoFormatItem item(Format format) {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = format;

        return ExoFormatItem.from(track);
    }

    private static Format video(String id, boolean isSr) {
        return Format.createVideoSampleFormat(id, MimeTypes.VIDEO_VP9, "vp9", 2_000_000, Format.NO_VALUE, 1920, 1080, 30, null, null,
                isSr);
    }
}
