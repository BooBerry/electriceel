package com.liskovsoft.leanbackassistant.media;

import org.junit.Test;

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
}
