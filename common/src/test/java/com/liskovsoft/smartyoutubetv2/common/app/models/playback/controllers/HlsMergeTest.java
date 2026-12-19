package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The HLS merge adds the Premium formats: not when the DASH ones carry YouTube's own already (see VideoLoaderController#isHlsMergeWanted)
 */
public class HlsMergeTest {
    @Test
    public void merged_withoutNativePremium() {
        assertTrue(VideoLoaderController.isHlsMergeWanted(true, true, true, formats("248", "137")));
        assertTrue(VideoLoaderController.isHlsMergeWanted(true, true, true, null));
    }

    @Test
    public void skipped_withNativePremium() {
        assertFalse(VideoLoaderController.isHlsMergeWanted(true, true, true, formats("248", "356")));
        assertFalse(VideoLoaderController.isHlsMergeWanted(true, true, true, formats("712-drc")));
    }

    @Test
    public void skipped_asBefore() {
        assertFalse(VideoLoaderController.isHlsMergeWanted(false, true, true, formats("248")));
        assertFalse(VideoLoaderController.isHlsMergeWanted(true, false, true, formats("248")));
        assertFalse(VideoLoaderController.isHlsMergeWanted(true, true, false, formats("248")));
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
