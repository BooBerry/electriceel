package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.net.Uri;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SubtitleLoadsTest {
    // A timedtext URL as the formats give it, its signature and key cut short
    private static final String ASR_EN = "https://www.youtube.com/api/timedtext?v=h_eoe--f5Jk&ei=x&caps=asr&opi=1&xoaf=4&hl=en"
            + "&ip=0.0.0.0&ipbits=0&expire=1797574779&sparams=ip,ipbits,expire,v,ei,caps,opi,xoaf&signature=AB.CD&key=yt8&kind=asr"
            + "&lang=en&fmt=vtt";
    private final AtomicLong mNow = new AtomicLong(100_000);

    @Before
    public void setUp() {
        SubtitleLoads.resetForTesting(mNow::get);
    }

    @After
    public void tearDown() {
        SubtitleLoads.resetForTesting(null);
    }

    /**
     * The languages only: the captions', asr for automatic ones, and the translation's. Nothing else of the query (#214).
     */
    @Test
    public void describesTheLanguagesOnly() {
        assertEquals("en asr to sk", SubtitleLoads.describe(ASR_EN + "&tlang=sk"));
        assertEquals("en asr", SubtitleLoads.describe(ASR_EN));
        assertEquals("sk", SubtitleLoads.describe("https://www.youtube.com/api/timedtext?v=x&lang=sk&name=&fmt=vtt"));
        assertEquals("unknown to cs", SubtitleLoads.describe("https://www.youtube.com/api/timedtext?v=x&tlang=cs"));
    }

    @Test
    public void describesNothingOfAnotherUrl() {
        assertNull(SubtitleLoads.describe("https://rr3---sn-4g5e6nzl.googlevideo.com/videoplayback?itag=251"));
        assertNull(SubtitleLoads.describe((String) null));
        assertNull(SubtitleLoads.describe((Uri) null));
        assertNull(SubtitleLoads.describe(Uri.parse("mailto:someone@example.com")));
    }

    @Test
    public void aTranslationAsksForALanguage() {
        assertTrue(SubtitleLoads.isTranslated(ASR_EN + "&tlang=sk"));
        assertTrue(SubtitleLoads.isTranslated(Uri.parse(ASR_EN + "&tlang=cs")));
        assertFalse(SubtitleLoads.isTranslated(ASR_EN));
        assertFalse(SubtitleLoads.isTranslated(ASR_EN + "&tlang="));
        assertFalse(SubtitleLoads.isTranslated((String) null));
        assertFalse(SubtitleLoads.isTranslated((Uri) null));
    }

    /**
     * Whether translations worked on this network before the failure, and when the last one did
     */
    @Test
    public void aFailureTellsTheLoadsBeforeIt() {
        SubtitleLoads.onLoaded(false);
        mNow.set(130_000);
        SubtitleLoads.onLoaded(true);
        SubtitleLoads.onRefused(true);
        SubtitleLoads.onRefused(true);
        SubtitleLoads.onRefused(false);
        mNow.set(205_000);

        PlayerFailure failure = failure();
        SubtitleLoads.addDetails(failure);

        assertEquals(1, failure.getDetail("translatedLoaded"));
        assertEquals(2, failure.getDetail("translatedRefused"));
        assertEquals(1, failure.getDetail("ownLoaded"));
        assertEquals(1, failure.getDetail("ownRefused"));
        assertEquals(75_000L, failure.getDetail("translatedLoadedAgoMs"));
    }

    @Test
    public void noTranslationLoadedIsMinusOne() {
        SubtitleLoads.onRefused(true);

        PlayerFailure failure = failure();
        SubtitleLoads.addDetails(failure);

        assertEquals(0, failure.getDetail("translatedLoaded"));
        assertEquals(1, failure.getDetail("translatedRefused"));
        assertEquals(-1L, failure.getDetail("translatedLoadedAgoMs"));
    }

    /**
     * A subtitle failure's format is the file's languages, as an audio or video one's is its format
     */
    @Test
    public void aTextFailureTellsItsSubtitles() throws Exception {
        PlayerFailure failure = failure().http(429, PlayerFailure.TRACK_TEXT, "youtube.com", null, "en asr to sk");

        JSONObject http = failure.toJson(0, "1", 1, 0).getJSONObject("http");

        assertEquals(429, http.getInt("code"));
        assertEquals("text", http.getString("track"));
        assertEquals("youtube.com", http.getString("host"));
        assertEquals("en asr to sk", http.getString("format"));
    }

    @Test
    public void anotherTrackIgnoresTheSubtitles() throws Exception {
        PlayerFailure failure = failure().http(403, PlayerFailure.TRACK_AUDIO, "googlevideo.com", null, "en asr to sk");

        assertFalse(failure.toJson(0, "1", 1, 0).getJSONObject("http").has("format"));
    }

    private static PlayerFailure failure() {
        return PlayerFailure.createOfApp(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR);
    }
}
