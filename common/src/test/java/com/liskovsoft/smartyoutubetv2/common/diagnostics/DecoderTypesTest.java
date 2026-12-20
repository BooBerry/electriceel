package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * MJVAAQGF #2, #4: an AVC track was configured on OMX.MS.VP9.Decoder, and nothing flagged it
 */
public class DecoderTypesTest {
    @After
    public void tearDown() {
        DecoderTypes.setForTesting(null);
    }

    @Test
    public void aDecoderOfAnotherTypeIsFlagged() {
        Map<String, String[]> types = new HashMap<>();
        types.put("OMX.MS.VP9.Decoder", new String[]{"video/x-vnd.on2.vp9"});
        types.put("OMX.MS.AVC.Decoder", new String[]{"video/avc"});
        DecoderTypes.setForTesting(types);

        assertEquals("video/avc", DecoderTypes.getWrongType("OMX.MS.VP9.Decoder", "video/avc"));
        assertNull(DecoderTypes.getWrongType("OMX.MS.AVC.Decoder", "video/avc"));
        assertNull(DecoderTypes.getWrongType("OMX.MS.VP9.Decoder", "video/x-vnd.on2.vp9"));
        // Not in the list, or Dolby Vision on an HEVC decoder: can't be told
        assertNull(DecoderTypes.getWrongType("c2.unknown.decoder", "video/avc"));
        assertNull(DecoderTypes.getWrongType("OMX.MS.AVC.Decoder", "video/dolby-vision"));
    }
}
