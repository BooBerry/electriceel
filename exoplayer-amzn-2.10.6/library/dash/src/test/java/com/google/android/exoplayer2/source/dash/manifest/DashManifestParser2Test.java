package com.google.android.exoplayer2.source.dash.manifest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.exoplayer2.C;
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/**
 * A video's period ends where its longest track does. Rounded down, its whole seconds (lengthSeconds) cut the last second off
 * (#43); rounded up, they're past the media (9lKpEOEbr0U: 1972 of 1971.792 s), where a video stopped at its length never got
 * ready over DASH, and the stall check reloaded it from 0:00
 */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class DashManifestParser2Test {
    @Test
    public void aVideoRoundedUpEndsWithItsMedia() {
        DashManifest manifest = new DashManifestParser2().parse(formatInfo("1972", false,
                format(1_971_719), format(1_971_792), format(1_971_741)));

        assertEquals(1_971_792, manifest.durationMs);
    }

    @Test
    public void aVideoRoundedDownIsntCutShort() {
        assertEquals(1_971_400, new DashManifestParser2().parse(formatInfo("1971", false, format(1_971_400))).durationMs);
    }

    @Test
    public void withoutFormatLengthsItsWholeSeconds() {
        assertEquals(1_972_000, new DashManifestParser2().parse(formatInfo("1972", false, format(0))).durationMs);
    }

    @Test
    public void aLiveStreamIsntGivenItsFormatsLength() {
        assertEquals(C.TIME_UNSET, new DashManifestParser2().parse(formatInfo("0", true, format(1_971_792))).durationMs);
    }

    /**
     * tF-P51YXjlU: its 1080p is upscaled by YouTube's servers, its 720p is real
     */
    @Test
    public void anUpscaledFormatIsMarked() {
        MediaItemFormatInfo formatInfo = formatInfo("60", false, video("248", 1920, 1080, true), video("247", 1280, 720, false));
        List<Representation> videos = new DashManifestParser2().parse(formatInfo).getPeriod(0).adaptationSets.get(0).representations;

        assertEquals("248", videos.get(0).format.id);
        assertTrue(videos.get(0).format.isSr);
        assertEquals("247", videos.get(1).format.id);
        assertFalse(videos.get(1).format.isSr);
    }

    private static MediaFormat video(String itag, int width, int height, boolean isSr) {
        MediaFormat format = mock(MediaFormat.class);
        when(format.getITag()).thenReturn(itag);
        when(format.getUrl()).thenReturn("https://rr1---sn-test.googlevideo.com/videoplayback?itag=" + itag);
        when(format.getMimeType()).thenReturn("video/webm; codecs=\"vp9\"");
        when(format.getWidth()).thenReturn(width);
        when(format.getHeight()).thenReturn(height);
        when(format.isSr()).thenReturn(isSr);
        when(format.getGlobalSegmentList()).thenReturn(null); // a mock's empty list is an OTF format's
        when(format.getSegmentUrlList()).thenReturn(null);

        return format;
    }

    private static MediaItemFormatInfo formatInfo(String lengthSeconds, boolean isLive, MediaFormat... formats) {
        MediaItemFormatInfo formatInfo = mock(MediaItemFormatInfo.class);
        when(formatInfo.getLengthSeconds()).thenReturn(lengthSeconds);
        when(formatInfo.isLive()).thenReturn(isLive);
        when(formatInfo.getVideoId()).thenReturn("9lKpEOEbr0U");
        when(formatInfo.getAdaptiveFormats()).thenReturn(Arrays.asList(formats));
        when(formatInfo.getMediaDurationMs()).thenAnswer(invocation ->
                MediaItemFormatInfo.getMediaDurationMs(formatInfo.getAdaptiveFormats(), formatInfo.getLengthSeconds()));

        return formatInfo;
    }

    /**
     * Its approxDurationMs only: not a format the manifest takes
     */
    private static MediaFormat format(int approxDurationMs) {
        MediaFormat format = mock(MediaFormat.class);
        when(format.getApproxDurationMs()).thenReturn(approxDurationMs);

        return format;
    }
}
