package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

/**
 * The subtitle files loaded and refused since the app started: the player's and the second subtitles' (see SecondSubtitles), YouTube's
 * translations of a video's captions (their URL asks for one with tlang) apart from the video's own. Told with each subtitle failure
 * (see #addDetails): YouTube refused translations with HTTP 429 on some networks (#214) and served them on others, and a failure alone
 * didn't tell whether any had worked there, nor since when none had.
 */
public final class SubtitleLoads {
    // The language YouTube translates the file into (see TranslatedCaptionTrack#getBaseUrl)
    private static final String PARAM_TRANSLATED = "tlang";
    // The caption track's own language
    private static final String PARAM_LANGUAGE = "lang";
    // E.g. asr: automatic captions
    private static final String PARAM_KIND = "kind";
    private static int sTranslatedLoaded;
    private static int sTranslatedRefused;
    private static int sOwnLoaded;
    private static int sOwnRefused;
    // When a translation last loaded, in the clock's time, -1 for none
    private static long sTranslatedLoadedMs = -1;
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;

    private SubtitleLoads() {
    }

    /**
     * A subtitle file came
     */
    public static synchronized void onLoaded(boolean isTranslated) {
        if (isTranslated) {
            sTranslatedLoaded++;
            sTranslatedLoadedMs = sClock.now();
        } else {
            sOwnLoaded++;
        }
    }

    /**
     * The server answered a subtitle file's request with an error (e.g. HTTP 429): each request, the player's retries too
     */
    public static synchronized void onRefused(boolean isTranslated) {
        if (isTranslated) {
            sTranslatedRefused++;
        } else {
            sOwnRefused++;
        }
    }

    /**
     * The counts so far, on a subtitle failure: translatedLoaded and translatedRefused, ownLoaded and ownRefused, and how long ago a
     * translation last loaded (translatedLoadedAgoMs, -1 for none since the app started)
     */
    public static synchronized void addDetails(PlayerFailure failure) {
        failure.detail("translatedLoaded", sTranslatedLoaded)
                .detail("translatedRefused", sTranslatedRefused)
                .detail("ownLoaded", sOwnLoaded)
                .detail("ownRefused", sOwnRefused)
                .detail("translatedLoadedAgoMs", sTranslatedLoadedMs >= 0 ? Math.max(0, sClock.now() - sTranslatedLoadedMs) : -1);
    }

    /**
     * A file of YouTube's translation of a video's captions
     */
    public static boolean isTranslated(@Nullable Uri uri) {
        return getParameter(uri, PARAM_TRANSLATED) != null;
    }

    public static boolean isTranslated(@Nullable String url) {
        return url != null && isTranslated(Uri.parse(url));
    }

    /**
     * Of a subtitle file's URL, the captions' language, "asr" after it for automatic captions, and the language YouTube translates them
     * into: e.g. "en asr to sk", "de asr", "sk". Only the language codes, nothing else of the query. Null when the URL tells no language.
     */
    @Nullable
    public static String describe(@Nullable Uri uri) {
        String language = getParameter(uri, PARAM_LANGUAGE);
        String translated = getParameter(uri, PARAM_TRANSLATED);

        if (language == null && translated == null) {
            return null;
        }

        StringBuilder result = new StringBuilder(language != null ? language : "unknown");

        if ("asr".equals(getParameter(uri, PARAM_KIND))) {
            result.append(" asr");
        }

        if (translated != null) {
            result.append(" to ").append(translated);
        }

        return result.toString();
    }

    @Nullable
    public static String describe(@Nullable String url) {
        return url != null ? describe(Uri.parse(url)) : null;
    }

    @Nullable
    private static String getParameter(@Nullable Uri uri, String name) {
        if (uri == null || !uri.isHierarchical()) {
            return null;
        }

        try {
            String value = uri.getQueryParameter(name);
            return value != null && !value.isEmpty() ? value : null;
        } catch (UnsupportedOperationException e) {
            return null;
        }
    }

    @VisibleForTesting
    static synchronized void resetForTesting(@Nullable VideoStarts.Clock clock) {
        sTranslatedLoaded = 0;
        sTranslatedRefused = 0;
        sOwnLoaded = 0;
        sOwnRefused = 0;
        sTranslatedLoadedMs = -1;
        sClock = clock != null ? clock : SystemClock::elapsedRealtime;
    }
}
