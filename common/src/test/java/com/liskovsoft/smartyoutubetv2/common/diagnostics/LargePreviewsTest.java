package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import com.liskovsoft.youtubeapi.videoinfo.V2.WebStoryboardLookup;
import com.liskovsoft.youtubeapi.videoinfo.V2.WebStoryboardLookup.Lookup;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.net.SocketTimeoutException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LargePreviewsTest {
    private static final long TS = 1_798_000_000_000L;

    @Test
    public void oneThatWorked() throws Exception {
        Lookup lookup = new Lookup("video", TS, 249, WebStoryboardLookup.RESULT_OK, "320x180", null, null);
        JSONObject json = LargePreviews.toJson(lookup);

        assertEquals(TS, json.getLong("ts"));
        assertEquals(249, json.getLong("ms"));
        assertEquals("ok", json.getString("result"));
        assertEquals("320x180", json.getString("frames"));
        assertFalse(json.has("error"));
        assertFalse("the play has it", json.toString().contains("video"));
        assertFalse(LargePreviews.isFailure(lookup));
    }

    /**
     * Its server is named
     */
    @Test
    public void oneWhoseRequestFailed() throws Exception {
        SocketTimeoutException timeout = new SocketTimeoutException("timeout, request to https://www.youtube.com/youtubei/v1/player");
        Lookup lookup = new Lookup("video", TS, 20_000, WebStoryboardLookup.RESULT_FAILED, null, null, new IllegalStateException(timeout));

        assertEquals("timed out (www.youtube.com)", LargePreviews.toJson(lookup).getString("error"));
        assertTrue(LargePreviews.isFailure(lookup));
    }

    @Test
    public void refusedAndPausedOnes() throws Exception {
        Lookup refused = new Lookup("video", TS, 190, WebStoryboardLookup.RESULT_REFUSED, null, "HTTP 429 (www.youtube.com)", null);
        Lookup paused = new Lookup("video", TS, -1, WebStoryboardLookup.RESULT_PAUSED, null, null, null);

        assertEquals("HTTP 429 (www.youtube.com)", LargePreviews.toJson(refused).getString("error"));
        assertTrue(LargePreviews.isFailure(refused));
        assertFalse(LargePreviews.toJson(paused).has("ms"));
        assertTrue(LargePreviews.isFailure(paused));
        assertFalse("there are none to have", LargePreviews.isFailure(
                new Lookup("video", TS, 147, WebStoryboardLookup.RESULT_NONE, null, "LOGIN_REQUIRED: Sign in to confirm your age", null)));
    }
}
