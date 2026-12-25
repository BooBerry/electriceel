package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * The direct URL of the same file as a SABR format's, for its edge to be asked to cache it (see SabrCacheWarmer)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SabrDirectUrlFetcherTest {
    private int mAsked;
    private List<MediaFormat> mAnswer = Arrays.asList(
            format("315", "7", "drc=1", "https://a/drc"), format("315", "6", null, "https://a/older"), format("315", "7", null, "https://a/315"),
            format("308", "7", null, "https://a/308"), format("401", "7", null, null));
    private final SabrDirectUrlFetcher mFetcher = new SabrDirectUrlFetcher("id", videoId -> {
        assertEquals("id", videoId);
        mAsked++;

        if (mAnswer == null) {
            throw new IllegalStateException("fromNullable result is null: timed out (www.youtube.com)");
        }

        return mAnswer;
    });

    @Test
    public void theUrlIsOfTheSameFile() {
        assertEquals("https://a/315", mFetcher.getUrl(315, 7, null));
        assertEquals("https://a/drc", mFetcher.getUrl(315, 7, "drc=1"));
        assertEquals("https://a/308", mFetcher.getUrl(308, 7, ""));
        assertNull(mFetcher.getUrl(308, 8, null));
        assertNull(mFetcher.getUrl(401, 7, null));
        assertEquals(1, mAsked);
    }

    @Test
    public void theInitSegmentEndsWithTheIndex() {
        assertEquals(-1, mFetcher.getInitBytes(315, 7, null)); // not asked for yet
        mFetcher.getUrl(315, 7, null);

        assertEquals(10_875, mFetcher.getInitBytes(315, 7, null));
        assertEquals(-1, mFetcher.getInitBytes(308, 7, null));
        assertEquals(-1, mFetcher.getInitBytes(315, 8, null));
    }

    @Test
    public void anotherAnswerIsAskedForForARefusedUrl() {
        mFetcher.onRefused(mFetcher.getUrl(315, 7, null));
        mAnswer = Collections.singletonList(format("315", "7", null, "https://b/315"));
        assertEquals("https://b/315", mFetcher.getUrl(315, 7, null));

        mFetcher.onRefused("https://a/315"); // the one before, by a request that took longer
        assertEquals("https://b/315", mFetcher.getUrl(315, 7, null));
        assertEquals(2, mAsked);

        mFetcher.onRefused("https://b/315");
        assertEquals("https://b/315", mFetcher.getUrl(315, 7, null));
        mFetcher.onRefused("https://b/315");
        assertNull(mFetcher.getUrl(315, 7, null));
        assertEquals(3, mAsked);
    }

    @Test
    public void aFailedRequestIsMadeTwiceMore() {
        mAnswer = null;

        for (int i = 0; i < 5; i++) {
            assertNull(mFetcher.getUrl(315, 7, null));
        }

        assertEquals(3, mAsked);
    }

    private static MediaFormat format(String itag, String lmt, String xtags, String url) {
        return (MediaFormat) Proxy.newProxyInstance(MediaFormat.class.getClassLoader(), new Class<?>[] {MediaFormat.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getITag": return itag;
                        case "getLmt": return lmt;
                        case "getXtags": return xtags;
                        case "getUrl": return url;
                        case "getIndex": return "308".equals(itag) ? null : "220-10874";
                        default: throw new UnsupportedOperationException(method.getName());
                    }
                });
    }
}
