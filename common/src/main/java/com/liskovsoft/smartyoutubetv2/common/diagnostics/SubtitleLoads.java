package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.Locale;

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
    /**
     * YouTube refuses the network's translations from this many requests of them answered with HTTP 429, none loaded, till this long
     * after the last (see #isTranslationsRefused)
     */
    private static final int TRANSLATIONS_REFUSED = 3;
    private static final long TRANSLATIONS_REFUSED_MS = 60 * 60_000;
    private static final int CODE_TOO_MANY_REQUESTS = 429;
    private static int sTranslatedLoaded;
    private static int sTranslatedRefused;
    // Of those refused, the ones with HTTP 429, and when the last was, in the clock's time
    private static int sTranslatedLimited;
    private static long sTranslatedLimitedMs;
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
     * As #onRefused(boolean), with the answer's HTTP code
     */
    public static synchronized void onRefused(boolean isTranslated, int code) {
        onRefused(isTranslated);

        if (isTranslated && code == CODE_TOO_MANY_REQUESTS) {
            sTranslatedLimited++;
            sTranslatedLimitedMs = sClock.now();
        }
    }

    /**
     * YouTube refused every translation asked for since the app started, the last within the hour: a video's start doesn't ask for one
     * then, only the user's pick does. 7R315NP4: not one loaded in four days, two asked for and refused at each start, and the network
     * was asked to sign in or prove it's no bot later on.
     */
    public static synchronized boolean isTranslationsRefused() {
        return sTranslatedLoaded == 0 && sTranslatedLimited >= TRANSLATIONS_REFUSED
                && sClock.now() - sTranslatedLimitedMs < TRANSLATIONS_REFUSED_MS;
    }

    /**
     * When a translation last loaded, elapsed realtime (see #sClock), -1 for none since the app started: refusals before it weren't
     * the network's for good (see ErrorFixerController#isTranslationsRefusedOften)
     */
    public static synchronized long getTranslatedLoadedMs() {
        return sTranslatedLoadedMs;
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

    /**
     * For the stats overlay (see DebugInfoManager#appendSubtitles): a subtitle file's languages by name, "autogenerated" after the
     * captions' for automatic ones, and its format, e.g. "English autogenerated to Slovak (vtt)". Without the format when it isn't known,
     * null when the URL tells no language. The failure records keep the codes (see #describe).
     *
     * @param mimeType the file's, e.g. text/vtt
     */
    @Nullable
    public static String describeFile(@Nullable Uri uri, @Nullable String mimeType) {
        String language = getParameter(uri, PARAM_LANGUAGE);
        String translated = getParameter(uri, PARAM_TRANSLATED);

        if (language == null && translated == null) {
            return null;
        }

        StringBuilder result = new StringBuilder(language != null ? describeLanguage(language) : "Unknown");

        if ("asr".equals(getParameter(uri, PARAM_KIND))) {
            result.append(" autogenerated");
        }

        if (translated != null) {
            result.append(" to ").append(describeLanguage(translated));
        }

        String format = describeFormat(mimeType);

        if (format != null) {
            result.append(" (").append(format).append(")");
        }

        return result.toString();
    }

    /**
     * A language's name in English, e.g. English of en, Arabic of ar, Portuguese (Brazil) of pt-BR: the code itself when it names none
     */
    @VisibleForTesting
    static String describeLanguage(String code) {
        String name = Locale.forLanguageTag(code.replace('_', '-')).getDisplayName(Locale.ENGLISH);

        return name != null && !name.isEmpty() ? name : code;
    }

    @Nullable
    public static String describeFile(@Nullable String url, @Nullable String mimeType) {
        return url != null ? describeFile(Uri.parse(url), mimeType) : null;
    }

    /**
     * A subtitle format's short name: vtt of text/vtt, ttml of application/ttml+xml, subrip of application/x-subrip. Null when not known.
     */
    @VisibleForTesting
    @Nullable
    static String describeFormat(@Nullable String mimeType) {
        if (mimeType == null) {
            return null;
        }

        String name = mimeType.substring(mimeType.lastIndexOf('/') + 1);

        if (name.startsWith("x-")) {
            name = name.substring(2);
        }

        if (name.endsWith("+xml")) {
            name = name.substring(0, name.length() - 4);
        }

        return name.isEmpty() ? null : name;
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
        sTranslatedLimited = 0;
        sTranslatedLimitedMs = 0;
        sClock = clock != null ? clock : SystemClock::elapsedRealtime;
    }
}
