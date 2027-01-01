package com.liskovsoft.smartyoutubetv2.common.misc;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HdrBadgesTest {
    private static final MediaFormat VP9_SDR = format("313", "video/webm; codecs=\"vp9\"", "2160p");
    private static final MediaFormat VP9_HDR = format("337", "video/webm; codecs=\"vp09.02.51.10.01.09.16.09.00\"", "2160p60 HDR");
    private static final MediaFormat AV1_HDR = format("701", "video/mp4; codecs=\"av01.0.13M.10.0.110.09.16.09.0\"", "2160p60 HDR");

    @Test
    public void anHdrFormatTheDeviceDecodesAsHdr() {
        assertTrue(HdrBadges.isHdrPlayable(Arrays.asList(VP9_SDR, VP9_HDR), true, false));
        assertTrue(HdrBadges.isHdrPlayable(Arrays.asList(VP9_SDR, AV1_HDR), false, true));
    }

    /**
     * A Shield: no HDR decoder for either codec
     */
    @Test
    public void notWhereNoDecoderPlaysItAsHdr() {
        assertFalse(HdrBadges.isHdrPlayable(Arrays.asList(VP9_SDR, VP9_HDR, AV1_HDR), false, false));
        assertFalse(HdrBadges.isHdrPlayable(Arrays.asList(VP9_SDR, AV1_HDR), true, false));
    }

    @Test
    public void notForSdrOnly() {
        assertFalse(HdrBadges.isHdrPlayable(Collections.singletonList(VP9_SDR), true, true));
        assertFalse(HdrBadges.isHdrPlayable(null, true, true));
    }

    /**
     * Told by its label when its itag isn't one of the known HDR ones
     */
    @Test
    public void toldByTheLabelToo() {
        List<MediaFormat> formats = Collections.singletonList(format("999", "video/webm; codecs=\"vp09.02.51.10\"", "1440p HDR"));
        assertTrue(HdrBadges.isHdrPlayable(formats, true, true));
    }

    /**
     * Or by its codecs alone (PQ, HLG), as the player tells it
     */
    @Test
    public void toldByTheCodecsToo() {
        for (String codecs : new String[] {"vp09.02.51.10.01.09.16.09.00", "vp09.02.51.10.01.09.18.09.00"}) {
            List<MediaFormat> formats = Collections.singletonList(format("999", "video/webm; codecs=\"" + codecs + "\"", "1080p"));
            assertTrue(codecs, HdrBadges.isHdrPlayable(formats, true, false));
            assertFalse("no decoder", HdrBadges.isHdrPlayable(formats, false, true));
        }

        assertFalse(HdrBadges.isHdrPlayable(Arrays.asList(format("999", "video/webm; codecs=\"vp09.00.51.08.01.01.01.01.00\"", "1080p"),
                format("999", "video/webm", "1080p"), format("999", null, null)), true, true));
    }

    private static MediaFormat format(String itag, String mimeType, String qualityLabel) {
        return (MediaFormat) Proxy.newProxyInstance(MediaFormat.class.getClassLoader(), new Class<?>[]{MediaFormat.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getITag":
                            return itag;
                        case "getMimeType":
                            return mimeType;
                        case "getQualityLabel":
                            return qualityLabel;
                        default:
                            return method.getReturnType() == int.class ? 0 : method.getReturnType() == boolean.class ? false : null;
                    }
                });
    }
}
