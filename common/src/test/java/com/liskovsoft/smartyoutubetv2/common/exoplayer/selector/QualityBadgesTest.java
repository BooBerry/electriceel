package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.util.MimeTypes;
import com.google.android.exoplayer2.video.ColorInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.Collections;

/**
 * The badges of the tracks played, in the Modern skin's player under the title and info
 */
@RunWith(RobolectricTestRunner.class)
public class QualityBadgesTest {
    @Test
    public void theBadgesAreResolutionHdrFpsVideoCodecAudioCodec() {
        assertEquals(Arrays.asList("4K", "HDR", "60 FPS", "VP9", "OPUS"),
                QualityBadges.of(video("337", MimeTypes.VIDEO_VP9, "vp9.2", 3840, 2160, 60f), audio(MimeTypes.AUDIO_OPUS, "opus")));
        assertEquals(Arrays.asList("1080p", "30 FPS", "AVC", "MP4A"),
                QualityBadges.of(video("137", MimeTypes.VIDEO_H264, "avc1.640028", 1920, 1080, 30f), audio(MimeTypes.AUDIO_AAC, "mp4a.40.2")));
    }

    @Test
    public void theResolutionIsNamedAsInTheQualityList() {
        assertEquals("8K", QualityBadges.resolution(video(7680, 4320)));
        assertEquals("4K", QualityBadges.resolution(video(3840, 2160)));
        assertEquals("1440p", QualityBadges.resolution(video(2560, 1440)));
        assertEquals("1080p", QualityBadges.resolution(video(1920, 1080)));
        assertEquals("720p", QualityBadges.resolution(video(1280, 720)));
        assertEquals("480p", QualityBadges.resolution(video(854, 480)));
        assertEquals("144p", QualityBadges.resolution(video(256, 144)));
        assertEquals("a wide video by its width", "4K", QualityBadges.resolution(video(3840, 1600)));
        assertEquals("1080p", QualityBadges.resolution(video(1920, 800)));
        assertEquals("a vertical one by its short side", "1080p", QualityBadges.resolution(video(1080, 1920)));
        assertEquals("720p", QualityBadges.resolution(video(720, 1280)));
        assertEquals("4K", QualityBadges.resolution(video(2160, 3840)));
        assertEquals("1080p", TrackSelectorUtil.getResolutionLabel(video(1080, 1920)));
        assertEquals("(4K) 2160p", TrackSelectorUtil.getResolutionLabel(video(3840, 2160)));
        assertNull("no size told", QualityBadges.resolution(video(Format.NO_VALUE, Format.NO_VALUE)));
    }

    @Test
    public void theFrameRateIsGrouped() {
        assertFps("24 FPS", 23.976f, 23f, 24f);
        assertFps("25 FPS", 25f, 24.975f);
        assertFps("30 FPS", 29.97f, 29f, 30f);
        assertFps("48 FPS", 47.952f, 47f, 48f);
        assertFps("50 FPS", 50f, 49.95f);
        assertFps("60 FPS", 59.94f, 59f, 60f, 60.04f);
        assertFps("another rate as it rounds", 15f);
        assertNull("none told", QualityBadges.fps(video(1920, 1080, Format.NO_VALUE)));
        assertNull(QualityBadges.fps(video(1920, 1080, 0)));
    }

    @Test
    public void theVideoCodecIsVp9Av1OrAvc() {
        assertEquals("VP9", QualityBadges.videoCodec(video(null, MimeTypes.VIDEO_VP9, "vp9", 1920, 1080, 30f)));
        assertEquals("VP9", QualityBadges.videoCodec(video(null, MimeTypes.VIDEO_VP9, "vp09.02.51.10.01.09.16.09.00", 1920, 1080, 30f)));
        assertEquals("AV1", QualityBadges.videoCodec(video(null, MimeTypes.VIDEO_AV1, "av01.0.08M.08", 1920, 1080, 30f)));
        assertEquals("AVC", QualityBadges.videoCodec(video(null, MimeTypes.VIDEO_H264, "avc1.640028", 1920, 1080, 30f)));
        assertEquals("of the codecs, the type a container's", "AV1", QualityBadges.videoCodec(video(null, MimeTypes.VIDEO_MP4, "av01.0.08M.08", 1920, 1080, 30f)));
        assertEquals("of the codecs, no type", "VP9", QualityBadges.videoCodec(video(null, null, "vp9", 1920, 1080, 30f)));
        assertEquals("of the type, no codecs", "AV1", QualityBadges.videoCodec(video(null, MimeTypes.VIDEO_AV1, null, 1920, 1080, 30f)));
        assertNull("another codec", QualityBadges.videoCodec(video(null, MimeTypes.VIDEO_H265, "hev1.1.6.L93.B0", 1920, 1080, 30f)));
        assertNull("none told", QualityBadges.videoCodec(video(null, null, null, 1920, 1080, 30f)));
    }

    @Test
    public void theAudioCodecIsOpusOrMp4a() {
        assertEquals("OPUS", QualityBadges.audioCodec(audio(MimeTypes.AUDIO_OPUS, "opus")));
        assertEquals("MP4A", QualityBadges.audioCodec(audio(MimeTypes.AUDIO_AAC, "mp4a.40.2")));
        assertEquals("MP4A", QualityBadges.audioCodec(audio(MimeTypes.AUDIO_AAC, "mp4a.40.5")));
        assertEquals("Dolby: its own name", "EC-3", QualityBadges.audioCodec(audio(MimeTypes.AUDIO_E_AC3, "ec-3")));
        assertEquals("EC-3", QualityBadges.audioCodec(audio(MimeTypes.AUDIO_E_AC3_JOC, "ec+3")));
        assertEquals("AC-3", QualityBadges.audioCodec(audio(MimeTypes.AUDIO_AC3, "ac-3")));
        assertEquals("of the codecs, the type a container's", "OPUS", QualityBadges.audioCodec(audio(MimeTypes.AUDIO_WEBM, "opus")));
        assertEquals("of the codecs, no type", "MP4A", QualityBadges.audioCodec(audio(null, "mp4a.40.2")));
        assertEquals("of the type, no codecs", "OPUS", QualityBadges.audioCodec(audio(MimeTypes.AUDIO_OPUS, null)));
        assertNull("another codec", QualityBadges.audioCodec(audio(MimeTypes.AUDIO_VORBIS, "vorbis")));
        assertNull("none told", QualityBadges.audioCodec(audio(null, null)));
    }

    @Test
    public void hdrIsYouTubesHdrFormatsOrAStreamOfPqOrHlg() {
        assertTrue("VP9.2", QualityBadges.isHdr(video("337", MimeTypes.VIDEO_VP9, "vp9.2", 3840, 2160, 60f)));
        assertTrue("AV1", QualityBadges.isHdr(video("701", MimeTypes.VIDEO_AV1, "av01.0.13M.10.0.110.09.16.09.0", 3840, 2160, 60f)));
        assertTrue("its codecs, no id", QualityBadges.isHdr(video(null, MimeTypes.VIDEO_VP9, "vp9.2", 3840, 2160, 60f)));
        assertTrue("PQ", QualityBadges.isHdr(video(C.COLOR_TRANSFER_ST2084)));
        assertTrue("HLG", QualityBadges.isHdr(video(C.COLOR_TRANSFER_HLG)));

        // An HLS variant's id is its place in the list: what the selection asks too
        for (String codecs : new String[] {"vp09.02.51.10.01.09.16.09.00", "vp09.02.51.10.01.09.18.09.00,mp4a.40.2", ".,vp09.02.51.10.01.09.16.09.00",
                "av01.0.13M.10.0.110.09.16.09.0"}) {
            assertTrue(codecs, TrackSelectorUtil.isHdrFormat(video("0", null, codecs, 3840, 2160, 60f)));
            assertTrue(codecs, TrackSelectorUtil.isHdrFormat("0", codecs));
        }

        for (String codecs : new String[] {"vp09.00.51.08.01.01.01.01.00", "vp09.02.51.10", "av01.0.13M.08.0.110.01.01.01.0", "avc1.640028", "", ".", "..,"}) {
            assertTrue(codecs, !TrackSelectorUtil.isHdrFormat("0", codecs));
        }

        assertTrue(TrackSelectorUtil.isHdrFormat(video(C.COLOR_TRANSFER_ST2084)));
        assertTrue("SDR", !QualityBadges.isHdr(video("313", MimeTypes.VIDEO_VP9, "vp9", 3840, 2160, 30f)));
        assertTrue(!QualityBadges.isHdr(video(C.COLOR_TRANSFER_SDR)));
        assertTrue("no color told", !QualityBadges.isHdr(video(null, MimeTypes.VIDEO_H264, "avc1.640028", 1920, 1080, 30f)));
        assertEquals("no badge of an SDR video", Arrays.asList("1080p", "30 FPS", "AVC"),
                QualityBadges.of(video("137", MimeTypes.VIDEO_H264, "avc1.640028", 1920, 1080, 30f), null));
    }

    @Test
    public void aTrackNotPlayedHasNoBadges() {
        assertEquals("audio only", Collections.singletonList("OPUS"), QualityBadges.of(null, audio(MimeTypes.AUDIO_OPUS, "opus")));
        assertEquals("no audio", Arrays.asList("720p", "30 FPS", "AVC"),
                QualityBadges.of(video("136", MimeTypes.VIDEO_H264, "avc1.4d401f", 1280, 720, 30f), null));
        assertTrue(QualityBadges.of(null, null).isEmpty());
        assertEquals("what isn't told left out", Collections.singletonList("1080p"),
                QualityBadges.of(video(null, null, null, 1920, 1080, Format.NO_VALUE), audio(null, null)));
    }

    private static void assertFps(String expected, float... rates) {
        for (float rate : rates) {
            String badge = QualityBadges.fps(video(1920, 1080, rate));
            assertEquals(rate + " fps", expected.startsWith("another") ? Math.round(rate) + " FPS" : expected, badge);
        }
    }

    private static Format video(int width, int height) {
        return video(width, height, 30f);
    }

    private static Format video(int width, int height, float frameRate) {
        return video(null, MimeTypes.VIDEO_H264, "avc1.640028", width, height, frameRate);
    }

    private static Format video(String id, String mimeType, String codecs, int width, int height, float frameRate) {
        return Format.createVideoSampleFormat(id, mimeType, codecs, Format.NO_VALUE, Format.NO_VALUE, width, height, frameRate, null, null);
    }

    private static Format video(int colorTransfer) {
        return Format.createVideoSampleFormat(null, MimeTypes.VIDEO_VP9, "vp09.02.51.10", Format.NO_VALUE, Format.NO_VALUE, 3840, 2160, 60f,
                null, 0, 1f, null, Format.NO_VALUE, new ColorInfo(C.COLOR_SPACE_BT2020, C.COLOR_RANGE_LIMITED, colorTransfer, null), null);
    }

    private static Format audio(String mimeType, String codecs) {
        return Format.createAudioSampleFormat(null, mimeType, codecs, Format.NO_VALUE, Format.NO_VALUE, 2, 48_000, null, null, 0, null);
    }
}
