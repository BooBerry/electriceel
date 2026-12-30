package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.google.android.exoplayer2.Format;
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The HLS merge adds the Premium formats: not when the DASH ones carry YouTube's own already (see VideoLoaderController#isHlsMergeWanted)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HlsMergeTest {
    @Test
    public void merged_withoutNativePremium() {
        assertTrue(VideoLoaderController.isHlsMergeWanted(true, true, true, formats("248", "137")));
        assertTrue(VideoLoaderController.isHlsMergeWanted(true, true, true, null));
    }

    @Test
    public void skipped_withNativePremium() {
        assertFalse(VideoLoaderController.isHlsMergeWanted(true, true, true, Arrays.asList(playable("248"), playable("356"))));
        assertFalse(VideoLoaderController.isHlsMergeWanted(true, true, true, Arrays.asList(playable("712-drc"))));
    }

    /**
     * E.g. AV1 on a box without its decoder (none here has one): the HLS Premium is the only one it plays
     */
    @Test
    public void merged_whenTheNativePremiumDoesntPlay() {
        MediaFormat av1 = format("721", "video/mp4; codecs=\"av01.0.09M.08\"", 1920, 1080, "60", false);

        assertTrue(VideoLoaderController.isHlsMergeWanted(true, true, true, Arrays.asList(playable("299"), av1)));
        assertFalse(VideoLoaderController.isHlsMergeWanted(true, true, true, Arrays.asList(av1, playable("356"))));
    }

    /**
     * With a codec that plays here
     */
    private static MediaFormat playable(String iTag) {
        return format(iTag, "video/mp4; codecs=\"avc1.64002a\"", 1920, 1080, "60", false);
    }

    @Test
    public void skipped_asBefore() {
        assertFalse(VideoLoaderController.isHlsMergeWanted(false, true, true, formats("248")));
        assertFalse(VideoLoaderController.isHlsMergeWanted(true, false, true, formats("248")));
        assertFalse(VideoLoaderController.isHlsMergeWanted(true, true, false, formats("248")));
    }

    /**
     * What the Auto preset is asked about (see AutoQuality#isAv1Certain): the video formats, with all it compares
     */
    @Test
    public void theVideoFormatsAsTracks() {
        List<MediaTrack> tracks = VideoLoaderController.getPlayableVideoTracks(Arrays.asList(
                format("140", "audio/mp4; codecs=\"mp4a.40.2\"", 0, 0, null, false),
                format("299", "video/mp4; codecs=\"avc1.64002a\"", 1920, 1080, "60", true)));

        assertEquals(1, tracks.size());
        Format format = tracks.get(0).format;
        assertEquals("299", format.id);
        assertEquals("avc1.64002a", format.codecs);
        assertEquals(1920, format.width);
        assertEquals(1080, format.height);
        assertEquals(60, format.frameRate, 0);
        assertEquals(1_000_000, format.bitrate);
        assertTrue(format.isSr);
        assertTrue(VideoLoaderController.getPlayableVideoTracks(null).isEmpty());
    }

    @Test
    public void aFormatThatSaysNoCodec() {
        List<MediaTrack> tracks = VideoLoaderController.getPlayableVideoTracks(
                Arrays.asList(null, format("22", null, 0, 0, null, false), format("22", "video/mp4", 1280, 720, null, false)));

        assertEquals(1, tracks.size());
        assertNull(tracks.get(0).format.codecs);
    }

    private static MediaFormat format(String iTag, String mimeType, int width, int height, String fps, boolean isSr) {
        return (MediaFormat) Proxy.newProxyInstance(MediaFormat.class.getClassLoader(), new Class<?>[] {MediaFormat.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getITag":
                            return iTag;
                        case "getMimeType":
                            return mimeType;
                        case "getWidth":
                            return width;
                        case "getHeight":
                            return height;
                        case "getFps":
                            return fps;
                        case "getBitrate":
                            return "1000000";
                        case "isSr":
                            return isSr;
                        default:
                            return null;
                    }
                });
    }

    private static List<MediaFormat> formats(String... iTags) {
        MediaFormat[] result = new MediaFormat[iTags.length];

        for (int i = 0; i < iTags.length; i++) {
            String iTag = iTags[i];
            result[i] = (MediaFormat) Proxy.newProxyInstance(MediaFormat.class.getClassLoader(), new Class<?>[] {MediaFormat.class},
                    (proxy, method, args) -> "getITag".equals(method.getName()) ? iTag : null);
        }

        return Arrays.asList(result);
    }
}
