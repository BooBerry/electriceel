package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.util.Pair;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.TrackGroup;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.trackselection.TrackSelection.Definition;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

/**
 * The formats YouTube's servers upscaled from a lower resolution (Format#isSr) are left to the user's pick: a real format plays before
 * them, whatever its size and codec. The groups are as the manifest parsers make them: MP4 (AV1, AVC), then WebM (VP9), the highest
 * first.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UpscaledSelectionTest {
    private static final String AV1 = "av01.0.08M.08";
    private static final String AVC = "avc1.4D401F";
    private static final String VP9 = "vp9";
    // tF-P51YXjlU's, really 720p
    private static final Format AV1_1080_SR = upscaled("399", AV1, 1_523_000, 1920, 1080);
    private static final Format VP9_1080_SR = upscaled("248", VP9, 1_980_000, 1920, 1080);
    private static final Format AVC_720 = real("136", AVC, 1_323_000, 1280, 720);
    private static final Format AV1_720 = real("398", AV1, 763_000, 1280, 720);
    private static final Format VP9_720 = real("247", VP9, 1_154_000, 1280, 720);
    private static final Format AVC_480 = real("135", AVC, 361_000, 854, 480);
    private static final Format VP9_480 = real("244", VP9, 562_000, 854, 480);
    private static final TrackGroupArray REAL_720P = groups(new Format[]{AV1_1080_SR, AVC_720, AV1_720, AVC_480},
            new Format[]{VP9_1080_SR, VP9_720, VP9_480});

    private TrackSelectorManager mManager;
    private boolean mSavedUnlocked;

    @Before
    public void setUp() {
        mManager = new TrackSelectorManager(RuntimeEnvironment.getApplication());
        // The test device has no VP9 or AV1 decoder
        PlayerTweaksData tweaksData = PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
        mSavedUnlocked = tweaksData.isAllFormatsUnlocked();
        tweaksData.setAllFormatsUnlocked(true);
    }

    @After
    public void tearDown() {
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setAllFormatsUnlocked(mSavedUnlocked);
    }

    /**
     * The device's default formats: the upscaled 1080p played before
     */
    @Test
    public void theReal720pBeforeTheUpscaled1080p() {
        assertSame(VP9_720, select(FormatItem.VIDEO_4K_VP9_60, REAL_720P));
        assertSame(VP9_720, select(FormatItem.VIDEO_FHD_VP9_60, REAL_720P));
        assertSame(AVC_720, select(FormatItem.VIDEO_FHD_AVC_60, REAL_720P));
        assertSame(AV1_720, select(ExoFormatItem.fromVideoSpec("1920,1080,60,av01", false), REAL_720P));
    }

    /**
     * The only VP9 is upscaled: a real format of another codec
     */
    @Test
    public void aRealFormatOfAnotherCodecBeforeTheUpscaledOne() {
        assertSame(AVC_720, select(FormatItem.VIDEO_4K_VP9_60,
                groups(new Format[]{AV1_1080_SR, AVC_720}, new Format[]{VP9_1080_SR})));
    }

    @Test
    public void presetsTakeTheRealFormat() {
        assertSame(VP9_720, select(preset("3840,2160,60,vp9"), REAL_720P));
        assertSame(VP9_720, select(preset("1920,1080,30,vp9"), REAL_720P));
        assertSame(AVC_720, select(preset("1920,1080,30,avc"), REAL_720P));
        assertSame(AV1_720, select(preset("1920,1080,30,av01"), REAL_720P));
        assertSame(VP9_720, select(preset("1280,720,30,vp9"), REAL_720P));
        assertSame(VP9_480, select(preset("854,480,30,vp9"), REAL_720P));
    }

    /**
     * onGdcH0vW50: every format from 480p up is upscaled
     */
    @Test
    public void theReal360pBeforeTheUpscaledSizesAbove() {
        Format vp9_480 = upscaled("244", VP9, 173_000, 854, 480);
        Format avc_360 = real("134", AVC, 123_000, 640, 360);
        Format vp9_360 = real("243", VP9, 251_000, 640, 360);
        TrackGroupArray groups = groups(new Format[]{AV1_1080_SR, avc_360}, new Format[]{VP9_1080_SR, vp9_480, vp9_360});

        assertSame(vp9_360, select(FormatItem.VIDEO_4K_VP9_60, groups));
        assertSame(vp9_360, select(preset("1920,1080,30,vp9"), groups));
    }

    @Test
    public void whenAllAreUpscaledTheBestInBoundsPlays() {
        Format av1_720 = upscaled("398", AV1, 879_000, 1280, 720);
        Format vp9_720 = upscaled("247", VP9, 1_073_000, 1280, 720);
        TrackGroupArray groups = groups(new Format[]{AV1_1080_SR, av1_720}, new Format[]{VP9_1080_SR, vp9_720});

        assertSame(VP9_1080_SR, select(FormatItem.VIDEO_4K_VP9_60, groups));
        assertSame(VP9_1080_SR, select(preset("1920,1080,30,vp9"), groups));
        assertSame(vp9_720, select(preset("1280,720,30,vp9"), groups));
        assertSame(av1_720, select(preset("1280,720,30,av01"), groups));
    }

    /**
     * A real format out of the preset's range (its frame rate) doesn't hide the upscaled ones in it. None in range: a real one plays.
     */
    @Test
    public void outOfTheWantedRangeSomethingPlays() {
        Format real60 = video("302", VP9, 2_000_000, 1280, 720, 60, false);
        Format upscaled60 = video("303", VP9, 3_000_000, 1920, 1080, 60, true);

        assertSame(VP9_1080_SR, select(preset("1920,1080,30,vp9"), groups(new Format[]{VP9_1080_SR, real60})));
        assertSame(real60, select(preset("1920,1080,30,vp9"), groups(new Format[]{upscaled60, real60})));
        assertSame(upscaled60, select(preset("1920,1080,30,vp9"), groups(new Format[]{upscaled60})));
    }

    /**
     * Picked in the formats dialog: in the player that plays, and read back from the settings for the video's next open
     */
    @Test
    public void thePickIsRespected() {
        for (Format format : new Format[]{VP9_1080_SR, AV1_1080_SR, VP9_720, AVC_720, VP9_480}) {
            assertSame(format, select(pick(format), REAL_720P));
            assertSame(format, select(savedPick(format), REAL_720P));
        }
    }

    /**
     * The real and the upscaled format of one itag, in both orders, the bitrates the same too
     */
    @Test
    public void thePickIsRespectedAmongFormatsOfOneITag() {
        for (int bitrate : new int[]{1_980_000, 2_500_000}) {
            Format real = real("248", VP9, bitrate, 1920, 1080);

            for (Format[] formats : new Format[][]{{real, VP9_1080_SR, VP9_720}, {VP9_1080_SR, real, VP9_720}}) {
                TrackGroupArray groups = groups(formats);

                assertSame(real, select(FormatItem.VIDEO_4K_VP9_60, groups));
                assertSame(real, select(preset("1920,1080,30,vp9"), groups));
                assertSame(real, select(pick(real), groups));
                assertSame(real, select(savedPick(real), groups));
                assertSame(VP9_1080_SR, select(pick(VP9_1080_SR), groups));
                assertSame(VP9_1080_SR, select(savedPick(VP9_1080_SR), groups));
            }
        }
    }

    /**
     * A real 1080p picked on another video isn't a pick of this one's upscaled 1080p, though they share the itag
     */
    @Test
    public void aRealPickOfAnotherVideoTakesTheRealFormat() {
        assertSame(VP9_720, select(savedPick(real("248", VP9, 2_500_000, 1920, 1080)), REAL_720P));
    }

    /**
     * An upscaled 1080p picked on another video: this one's real 1080p
     */
    @Test
    public void anUpscaledPickOfAnotherVideoTakesTheRealFormatOfItsSize() {
        Format real = real("248", VP9, 2_500_000, 1920, 1080);

        assertSame(real, select(savedPick(VP9_1080_SR), groups(new Format[]{AVC_720}, new Format[]{real, VP9_720})));
    }

    @Test
    public void mergedSource_keepsBothOfOneSize() {
        mManager.setMergedSource(true);
        Format real = real("248", VP9, 1_980_000, 1920, 1080);

        assertSame(real, select(FormatItem.VIDEO_4K_VP9_60, groups(new Format[]{VP9_1080_SR, real})));
        assertEquals(3, mManager.getVideoTracks().size()); // auto + both
    }

    private Format select(FormatItem origin, TrackGroupArray groups) {
        mManager.invalidate();
        mManager.selectTrack(origin.getTrack());
        Pair<Definition, MediaTrack> selection = mManager.onSelectVideoTrack(groups, DefaultTrackSelector.Parameters.DEFAULT);

        assertNotNull(selection);
        return selection.second.format;
    }

    private static FormatItem preset(String spec) {
        return ExoFormatItem.fromVideoSpec(spec, true);
    }

    private static FormatItem pick(Format format) {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = format;

        return ExoFormatItem.from(track);
    }

    /**
     * As the settings keep it: without its bitrate
     */
    private static FormatItem savedPick(Format format) {
        return ExoFormatItem.from(pick(format).toString());
    }

    private static TrackGroupArray groups(Format[]... groups) {
        TrackGroup[] trackGroups = new TrackGroup[groups.length];

        for (int i = 0; i < groups.length; i++) {
            trackGroups[i] = new TrackGroup(groups[i]);
        }

        return new TrackGroupArray(trackGroups);
    }

    private static Format real(String id, String codecs, int bitrate, int width, int height) {
        return video(id, codecs, bitrate, width, height, 30, false);
    }

    private static Format upscaled(String id, String codecs, int bitrate, int width, int height) {
        return video(id, codecs, bitrate, width, height, 30, true);
    }

    private static Format video(String id, String codecs, int bitrate, int width, int height, float frameRate, boolean isSr) {
        String mimeType = VP9.equals(codecs) ? MimeTypes.VIDEO_VP9 : AVC.equals(codecs) ? MimeTypes.VIDEO_H264 : MimeTypes.VIDEO_AV1;

        return Format.createVideoSampleFormat(id, mimeType, codecs, bitrate, Format.NO_VALUE, width, height, frameRate, null, null, isSr);
    }
}
