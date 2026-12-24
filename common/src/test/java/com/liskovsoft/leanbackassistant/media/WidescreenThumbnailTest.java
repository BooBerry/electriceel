package com.liskovsoft.leanbackassistant.media;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * In common: leanbackassistant has no unit tests of its own, and common has it on its classpath
 */
public class WidescreenThumbnailTest {
    private static final String WIDESCREEN = "https://i.ytimg.com/vi/9bZkp7q19f0/mqdefault.jpg";

    @Test
    public void fullscreenThumbnailsAreWidescreen() {
        assertEquals(WIDESCREEN, WidescreenThumbnail.of("https://i.ytimg.com/vi/9bZkp7q19f0/sddefault.jpg"));
        assertEquals(WIDESCREEN, WidescreenThumbnail.of("https://i.ytimg.com/vi/9bZkp7q19f0/hqdefault.jpg?sqp=-oaymwEcCNACELwBSFXyq4qpAw4IARUAAIhCGAFwAcABBg==&rs=AOn4CLB"));
        assertEquals(WIDESCREEN, WidescreenThumbnail.of("https://i.ytimg.com/vi/9bZkp7q19f0/default.jpg"));
        assertEquals(WIDESCREEN, WidescreenThumbnail.of("https://i.ytimg.com/vi/9bZkp7q19f0/0.jpg"));
        assertEquals(WIDESCREEN, WidescreenThumbnail.of("http://i1.ytimg.com/vi/9bZkp7q19f0/hqdefault.jpg"));
    }

    /**
     * A thumbnail test's, a live stream's and the webp ones are 4:3 too. A test's host (i9) wants its signature: the main host's is used.
     */
    @Test
    public void fullscreenVariantsAreWidescreen() {
        assertEquals(WIDESCREEN, WidescreenThumbnail.of("https://i9.ytimg.com/vi/9bZkp7q19f0/hqdefault_custom_2.jpg?sqp=CMSq&rs=AOn4"));
        assertEquals(WIDESCREEN, WidescreenThumbnail.of("https://i.ytimg.com/vi/9bZkp7q19f0/sddefault_custom_1.jpg"));
        assertEquals(WIDESCREEN, WidescreenThumbnail.of("https://i.ytimg.com/vi/9bZkp7q19f0/hqdefault_live.jpg"));
        assertEquals(WIDESCREEN, WidescreenThumbnail.of("https://i.ytimg.com/vi_webp/9bZkp7q19f0/sddefault.webp"));
    }

    @Test
    public void widescreenThumbnailsStay() {
        String[] urls = {
                "https://i.ytimg.com/vi/9bZkp7q19f0/mqdefault.jpg",
                "https://i.ytimg.com/vi/9bZkp7q19f0/hq720.jpg?sqp=-oaymwE&rs=AOn4",
                "https://i.ytimg.com/vi/9bZkp7q19f0/maxresdefault.jpg",
                "https://i.ytimg.com/vi/9bZkp7q19f0/mqdefault_live.jpg",
                "https://i.ytimg.com/vi/9bZkp7q19f0/oardefault.jpg", // a short's, vertical
        };

        for (String url : urls) {
            assertEquals(url, WidescreenThumbnail.of(url));
        }
    }

    @Test
    public void otherImagesStay() {
        String avatar = "https://yt3.ggpht.com/ytc/AIdro_abc=s176-c-k-c0x00ffffff-no-rj";

        assertEquals(avatar, WidescreenThumbnail.of(avatar));
        assertEquals("https://example.com/vi/9bZkp7q19f0/sddefault.jpg", WidescreenThumbnail.of("https://example.com/vi/9bZkp7q19f0/sddefault.jpg"));
        assertNull(WidescreenThumbnail.of(null));
    }

    /**
     * yuliskov/SmartTube#6694: a 4K launcher stretched the tiles' 320x180 mqdefault. Each video gets its hq720 (1280x720) when it's
     * there, the thumbnail it had otherwise.
     */
    @Test
    public void aVideoGetsItsHq720WhenItsThere() {
        FakeCheck check = new FakeCheck("https://i.ytimg.com/vi/there/hq720.jpg");

        List<String> result = WidescreenThumbnail.ofHighRes(Arrays.asList(
                "https://i.ytimg.com/vi/there/sddefault.jpg",
                "https://i.ytimg.com/vi/missing/sddefault.jpg"), check);

        assertEquals(Arrays.asList(
                "https://i.ytimg.com/vi/there/hq720.jpg",
                "https://i.ytimg.com/vi/missing/mqdefault.jpg"), result);
    }

    /**
     * The 4:3 ones, mqdefault and a test's or a live stream's hq720 are asked of, all at once: a missing hq720 answers with a grey
     * picture
     */
    @Test
    public void theHq720sAreAskedOfAllAtOnce() {
        FakeCheck check = new FakeCheck();

        List<String> result = WidescreenThumbnail.ofHighRes(Arrays.asList(
                "https://i.ytimg.com/vi/a/mqdefault.jpg",
                "https://i.ytimg.com/vi/b/hqdefault.jpg?sqp=-oaymwEVCOADEI4CSFDyq4qpAwcVAACIQhgB&rs=AOn4",
                "https://i9.ytimg.com/vi/c/hq720_custom_2.jpg?sqp=CKj_o9kG&rs=AOn4",
                "https://i.ytimg.com/vi/d/hq720_live.jpg",
                "https://i.ytimg.com/vi_webp/e/sddefault.webp"), check);

        assertEquals(1, check.mCalls);
        assertEquals(new HashSet<>(Arrays.asList(
                "https://i.ytimg.com/vi/a/hq720.jpg",
                "https://i.ytimg.com/vi/b/hq720.jpg",
                "https://i.ytimg.com/vi/c/hq720.jpg",
                "https://i.ytimg.com/vi/d/hq720.jpg",
                "https://i.ytimg.com/vi/e/hq720.jpg")), check.mAsked);
        // None there: each as #of has it
        assertEquals(Arrays.asList(
                "https://i.ytimg.com/vi/a/mqdefault.jpg",
                "https://i.ytimg.com/vi/b/mqdefault.jpg",
                "https://i9.ytimg.com/vi/c/hq720_custom_2.jpg?sqp=CKj_o9kG&rs=AOn4",
                "https://i.ytimg.com/vi/d/hq720_live.jpg",
                "https://i.ytimg.com/vi/e/mqdefault.jpg"), result);
    }

    /**
     * YouTube gave the video's own hq720, signed at 640x360: it's there, unsigned at 1280x720, with no request
     */
    @Test
    public void aGivenHq720IsTakenUnsignedWithNoCheck() {
        FakeCheck check = new FakeCheck();

        List<String> result = WidescreenThumbnail.ofHighRes(Arrays.asList(
                "https://i.ytimg.com/vi/a/hq720.jpg?sqp=-oaymwEVCIAFEOgCSFDyq4qpAwcVAACIQhgB&rs=AOn4",
                "https://i.ytimg.com/vi_webp/b/hq720.webp"), check);

        assertEquals(Arrays.asList("https://i.ytimg.com/vi/a/hq720.jpg", "https://i.ytimg.com/vi/b/hq720.jpg"), result);
        assertEquals(0, check.mCalls);
    }

    /**
     * The same video given as hq720 and as sddefault: the sddefault one is asked of, and missing keeps its own
     */
    @Test
    public void aGivenHq720DoesntAnswerForAnotherTileOfTheVideo() {
        FakeCheck check = new FakeCheck();

        List<String> result = WidescreenThumbnail.ofHighRes(Arrays.asList(
                "https://i.ytimg.com/vi/a/hq720.jpg?sqp=x",
                "https://i.ytimg.com/vi/a/sddefault.jpg"), check);

        assertEquals(Arrays.asList("https://i.ytimg.com/vi/a/hq720.jpg", "https://i.ytimg.com/vi/a/mqdefault.jpg"), result);
        assertEquals(Collections.singleton("https://i.ytimg.com/vi/a/hq720.jpg"), check.mAsked);
    }

    /**
     * A short's (vertical), a frame's, maxresdefault, an avatar, another host's and none stay as they are, and aren't asked of
     */
    @Test
    public void otherImagesStayWithNoCheck() {
        FakeCheck check = new FakeCheck();
        List<String> urls = Arrays.asList(
                "https://i.ytimg.com/vi/a/oardefault.jpg?sqp=x",
                "https://i.ytimg.com/vi/a/sd2.jpg?sqp=x",
                "https://i.ytimg.com/vi/a/frame0.jpg",
                "https://i.ytimg.com/vi/a/maxresdefault.jpg",
                "https://yt3.ggpht.com/ytc/AIdro_abc=s176-c-k-c0x00ffffff-no-rj",
                "https://example.com/vi/a/sddefault.jpg",
                null);

        assertEquals(urls, WidescreenThumbnail.ofHighRes(urls, check));
        assertEquals(0, check.mCalls);
        assertEquals(Collections.emptyList(), WidescreenThumbnail.ofHighRes(Collections.emptyList(), check));
        assertEquals(0, check.mCalls);
    }

    private static final class FakeCheck implements WidescreenThumbnail.Check {
        private final Set<String> mThere;
        final Set<String> mAsked = new HashSet<>();
        int mCalls;

        FakeCheck(String... there) {
            mThere = new HashSet<>(Arrays.asList(there));
        }

        @Override
        public Set<String> existing(Set<String> urls) {
            mCalls++;
            mAsked.addAll(urls);
            Set<String> result = new HashSet<>(urls);
            result.retainAll(mThere);
            return result;
        }
    }
}
