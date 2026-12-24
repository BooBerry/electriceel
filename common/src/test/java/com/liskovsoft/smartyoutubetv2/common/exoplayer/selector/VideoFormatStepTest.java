package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * Channel Up/Down as Video format up/down (#161): the next higher or lower resolution in the codec that plays (see VideoFormatStep).
 * The ids are YouTube's itags: 330-337 are VP9 HDR.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VideoFormatStepTest {
    private static final String AVC = "avc1.640028";
    private static final String VP9 = "vp9";
    private static final String VP9_HDR = "vp9.2";

    private final FormatItem mVp9_2160_30 = video("313", VP9, 3840, 2160, 30);
    private final FormatItem mVp9_1440_30 = video("271", VP9, 2560, 1440, 30);
    private final FormatItem mVp9_1080_30 = video("248", VP9, 1920, 1080, 30);
    private final FormatItem mVp9_720_30 = video("247", VP9, 1280, 720, 30);
    private final FormatItem mAvc_1080_30 = video("137", AVC, 1920, 1080, 30);
    private final FormatItem mAvc_720_30 = video("136", AVC, 1280, 720, 30);

    @Test
    public void up_nextHigherResolution() {
        assertSame(mVp9_1440_30, VideoFormatStep.pick(formats(), mVp9_1080_30, true));
        assertSame(mVp9_2160_30, VideoFormatStep.pick(formats(), mVp9_1440_30, true));
    }

    @Test
    public void down_nextLowerResolution() {
        assertSame(mVp9_720_30, VideoFormatStep.pick(formats(), mVp9_1080_30, false));
        assertSame(mAvc_720_30, VideoFormatStep.pick(formats(), mAvc_1080_30, false));
    }

    /**
     * AVC's highest here is 1080p: no step to VP9's 1440p
     */
    @Test
    public void keepsCodec_noneHigher() {
        assertSame(mAvc_1080_30, VideoFormatStep.pick(formats(), mAvc_720_30, true));
        assertNull(VideoFormatStep.pick(formats(), mAvc_1080_30, true));
        assertNull(VideoFormatStep.pick(formats(), mVp9_720_30, false));
        assertNull(VideoFormatStep.pick(formats(), mVp9_2160_30, true));
        assertEquals("avc", VideoFormatStep.getCodec(mAvc_1080_30));
    }

    /**
     * At the resolution: the frame rate nearest the one playing
     */
    @Test
    public void keepsFrameRate() {
        FormatItem playing60 = video("303", VP9, 1920, 1080, 60);
        FormatItem next30 = video("271", VP9, 2560, 1440, 30);
        FormatItem next60 = video("308", VP9, 2560, 1440, 60);
        List<FormatItem> formats = Arrays.asList(next30, next60, playing60, mVp9_1080_30);

        assertSame(next60, VideoFormatStep.pick(formats, playing60, true));
        assertSame(next30, VideoFormatStep.pick(formats, mVp9_1080_30, true));
    }

    /**
     * At the resolution: HDR or not as the format playing, before the frame rate
     */
    @Test
    public void keepsHdr() {
        FormatItem sdr = video("308", VP9, 2560, 1440, 60);
        FormatItem hdr = video("336", VP9_HDR, 2560, 1440, 60);
        FormatItem sdr30 = video("271", VP9, 2560, 1440, 30);
        FormatItem playingSdr = video("303", VP9, 1920, 1080, 60);
        FormatItem playingHdr = video("335", VP9_HDR, 1920, 1080, 60);
        List<FormatItem> formats = Arrays.asList(hdr, sdr, sdr30, playingHdr, playingSdr);

        assertSame(sdr, VideoFormatStep.pick(formats, playingSdr, true));
        assertSame(hdr, VideoFormatStep.pick(formats, playingHdr, true));
    }

    /**
     * At the resolution: a real format before one upscaled by YouTube's servers. The only one there: a step up takes it.
     */
    @Test
    public void realBeforeUpscaled() {
        FormatItem upscaled1080 = upscaled("248", VP9, 1920, 1080, 30);

        assertSame(mVp9_1080_30, VideoFormatStep.pick(Arrays.asList(upscaled1080, mVp9_1080_30, mVp9_720_30), mVp9_720_30, true));
        assertSame(mVp9_1080_30, VideoFormatStep.pick(Arrays.asList(mVp9_1080_30, upscaled1080, mVp9_720_30), mVp9_720_30, true));
        assertSame(upscaled1080, VideoFormatStep.pick(Arrays.asList(upscaled1080, mVp9_720_30), mVp9_720_30, true));
    }

    /**
     * A Short's 1080x1920 is 1080p: its next is 1440x2560, not a 720p's 1280 long side
     */
    @Test
    public void verticalVideo_byQuality() {
        FormatItem short720 = video("247", VP9, 720, 1280, 30);
        FormatItem short1080 = video("248", VP9, 1080, 1920, 30);
        FormatItem short1440 = video("271", VP9, 1440, 2560, 30);
        List<FormatItem> formats = Arrays.asList(short1440, short1080, short720);

        assertSame(short1440, VideoFormatStep.pick(formats, short1080, true));
        assertSame(short720, VideoFormatStep.pick(formats, short1080, false));
    }

    /**
     * No video plays (the dialog's "disabled", e.g. audio only): nothing to step from
     */
    @Test
    public void noVideo_none() {
        FormatItem noVideo = ExoFormatItem.from(MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO));

        assertNull(VideoFormatStep.pick(formats(), noVideo, true));
        assertNull(VideoFormatStep.pick(formats(), null, false));
        assertNull(VideoFormatStep.pick(null, mVp9_1080_30, true));
        assertNull(VideoFormatStep.getCodec(noVideo));
    }

    /**
     * As the formats dialog lists them: "disabled" first, the highest next
     */
    private List<FormatItem> formats() {
        FormatItem noVideo = ExoFormatItem.from(MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO));

        return Arrays.asList(noVideo, mVp9_2160_30, mVp9_1440_30, mAvc_1080_30, mVp9_1080_30, mAvc_720_30, mVp9_720_30);
    }

    private static FormatItem video(String id, String codecs, int width, int height, float frameRate) {
        return video(id, codecs, width, height, frameRate, false);
    }

    private static FormatItem upscaled(String id, String codecs, int width, int height, float frameRate) {
        return video(id, codecs, width, height, frameRate, true);
    }

    private static FormatItem video(String id, String codecs, int width, int height, float frameRate, boolean isSr) {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        String mimeType = codecs.startsWith("avc") ? MimeTypes.VIDEO_H264 : MimeTypes.VIDEO_VP9;
        track.format = Format.createVideoSampleFormat(id, mimeType, codecs, 2_000_000, Format.NO_VALUE, width, height, frameRate, null, null,
                isSr);

        return ExoFormatItem.from(track);
    }
}
