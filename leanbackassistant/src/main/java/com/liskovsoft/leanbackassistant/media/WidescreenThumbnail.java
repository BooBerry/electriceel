package com.liskovsoft.leanbackassistant.media;

import androidx.annotation.Nullable;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The programs of the home screen channels are published as 16:9 (see Playlist), but some sections give a video's 4:3 thumbnail
 * (e.g. sddefault.jpg, 640x480), whose black bars are part of the image: the launcher showed bars on every side.
 */
public final class WidescreenThumbnail {
    /**
     * The 4:3 ones: default, hqdefault, sddefault and 0, also of a thumbnail test (_custom_N), of a live stream (_live) and as webp
     */
    private static final Pattern FULLSCREEN_THUMBNAIL =
            Pattern.compile("^https?://[^/]*ytimg\\.com/vi(?:_webp)?/([^/?]+)/(?:default|hqdefault|sddefault|0)(?:_custom_\\d+)?(?:_live)?\\.(?:jpg|webp)(?:\\?.*)?$");
    /**
     * 16:9 and there for every video (hq720.jpg isn't for old ones), from the main host: a thumbnail test's (i9.ytimg.com) needs its
     * signature
     */
    private static final String WIDESCREEN_THUMBNAIL_URL = "https://i.ytimg.com/vi/%s/mqdefault.jpg";

    private WidescreenThumbnail() {
    }

    /**
     * @return the video's 16:9 thumbnail in place of a 4:3 one, any other url as it is
     */
    @Nullable
    public static String of(@Nullable String url) {
        if (url == null) {
            return null;
        }

        Matcher matcher = FULLSCREEN_THUMBNAIL.matcher(url);

        return matcher.matches() ? String.format(WIDESCREEN_THUMBNAIL_URL, matcher.group(1)) : url;
    }
}
