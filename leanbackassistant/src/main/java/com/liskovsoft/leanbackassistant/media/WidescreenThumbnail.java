package com.liskovsoft.leanbackassistant.media;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
    /**
     * A video's thumbnail that a sharper 16:9 one can take the place of (see #ofHighRes): the 4:3 ones (see FULLSCREEN_THUMBNAIL),
     * mqdefault (320x180) and hq720, also of a thumbnail test (_custom_N), of a live stream (_live) and as webp
     */
    private static final Pattern VIDEO_THUMBNAIL =
            Pattern.compile("^https?://[^/]*ytimg\\.com/vi(?:_webp)?/([^/?]+)/(default|hqdefault|sddefault|0|mqdefault|hq720)(_custom_\\d+)?(_live)?\\.(?:jpg|webp)(?:\\?.*)?$");
    private static final String HIGH_RES_NAME = "hq720";
    /**
     * 16:9 at 1280x720, unsigned, from the main host. Not there for every video: none for a 240p one (jNQXAC9IVRw).
     */
    private static final String HIGH_RES_THUMBNAIL_URL = "https://i.ytimg.com/vi/%s/" + HIGH_RES_NAME + ".jpg";

    /**
     * Which images are there (see ThumbnailCheck)
     */
    public interface Check {
        /**
         * @return of the urls, the ones that are there
         */
        @WorkerThread
        Set<String> existing(Set<String> urls);
    }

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

    /**
     * For the programs of the home screen channels: the video's hq720 (1280x720) in place of a smaller thumbnail, else as #of.
     * A 4K launcher draws a tile about 1000 px wide, and stretched mqdefault (320x180) three times over: yuliskov/SmartTube#6694,
     * every tile blurry but Recommended's, whose videos come with hq720 at 640x360. The videos of Subscriptions and of a channel come
     * with sddefault (640x480), which #of makes mqdefault.
     * <p>
     * The hq720s are asked of the check first, all at once, as a missing one answers HTTP 404 with a grey picture, which the launcher
     * would show. Not when the url is the video's hq720 already: YouTube gave it, signed and smaller.
     *
     * @return of each url, the video's hq720, else as #of. Any other url as it is.
     */
    @WorkerThread
    public static List<String> ofHighRes(List<String> urls, Check check) {
        int size = urls.size();
        String[] highRes = new String[size];
        boolean[] isGiven = new boolean[size];
        Set<String> toCheck = new HashSet<>();

        for (int i = 0; i < size; i++) {
            String url = urls.get(i);
            Matcher matcher = url != null ? VIDEO_THUMBNAIL.matcher(url) : null;

            if (matcher == null || !matcher.matches()) {
                continue;
            }

            highRes[i] = String.format(HIGH_RES_THUMBNAIL_URL, matcher.group(1));
            isGiven[i] = HIGH_RES_NAME.equals(matcher.group(2)) && matcher.group(3) == null && matcher.group(4) == null;

            if (!isGiven[i]) {
                toCheck.add(highRes[i]);
            }
        }

        Set<String> existing = toCheck.isEmpty() ? Collections.emptySet() : check.existing(toCheck);
        List<String> result = new ArrayList<>(size);

        for (int i = 0; i < size; i++) {
            boolean isThere = highRes[i] != null && (isGiven[i] || existing.contains(highRes[i]));
            result.add(isThere ? highRes[i] : of(urls.get(i)));
        }

        return result;
    }
}
