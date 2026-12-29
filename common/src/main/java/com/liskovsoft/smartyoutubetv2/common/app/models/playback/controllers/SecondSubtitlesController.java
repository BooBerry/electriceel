package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.text.Subtitle;
import com.google.android.exoplayer2.text.SubtitleDecoderException;
import com.google.android.exoplayer2.util.Util;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.querystringparser.UrlQueryString;
import com.liskovsoft.sharedutils.querystringparser.UrlQueryStringFactory;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SubtitleLoads;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SecondSubtitles;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SubtitleAligner;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.SecondSubtitlesData;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataChangeBase.OnDataChange;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import io.reactivex.disposables.Disposable;

/**
 * Second subtitles, in another language, shown under the subtitles the player shows (see SecondSubtitles, SecondSubtitlesData):
 * the video's own captions in that language, or YouTube's translation of the first subtitles into it. Not on live streams.
 */
public class SecondSubtitlesController extends BasePlayerController implements OnDataChange {
    private static final String TAG = SecondSubtitlesController.class.getSimpleName();
    private static final String TYPE_ASR = "asr"; // automatic speech recognition
    // YouTube translates a caption track's file into the language of this parameter (see TranslatedCaptionTrack)
    private static final String PARAM_TRANSLATED = "tlang";
    // The caption track's own language
    private static final String PARAM_LANGUAGE = "lang";
    // E.g. " (auto-generated)" after the language of automatic captions
    private static final Pattern AUTO_PATTERN = Pattern.compile(" \\(.*\\)$");
    // After the name of automatic captions and translations (see TranslatedCaptionTrack#TRANSLATE_MARKER)
    private static final String MARKER = "*";
    private SecondSubtitlesData mData;
    private String mVideoId;
    // Of mVideoId, as the player has them
    @Nullable
    private List<MediaSubtitle> mSubtitles;
    private boolean mIsLive;
    // Of mVideoId's formats: sent with the request, as the player's (see SecondSubtitles#load)
    @Nullable
    private String mVisitorCookie;
    // The subtitles the player shows, as their track names them (see Format#language), null when not known
    @Nullable
    private String mFirstLanguage;
    // Of the second subtitles shown or loading: the first's language and theirs. Null for none.
    @Nullable
    private String mKey;
    // Of mKey, null till loaded
    @Nullable
    private Subtitle mLoaded;
    // Of mLoaded, its file's languages and format, e.g. English to Slovak (vtt) (see SubtitleLoads#describeFile): for the stats overlay
    @Nullable
    private String mLoadedDescription;
    private Disposable mLoadAction;

    /**
     * A language the second subtitles can be shown in
     */
    public static final class Language {
        /**
         * YouTube's code, e.g. "de"
         */
        @NonNull
        public final String code;
        /**
         * As YouTube names it, e.g. "German"
         */
        @NonNull
        public final String name;

        Language(@NonNull String code, @NonNull String name) {
            this.code = code;
            this.name = name;
        }
    }

    /**
     * What the second subtitles are loaded from
     */
    @VisibleForTesting
    static final class Source {
        final String url;
        final String mimeType;
        /**
         * The first's file too, to put these in step with it: a translation of it (see SubtitleAligner#align), or the video's own
         * captions under a caption track (see SubtitleAligner#shift). Null otherwise.
         */
        @Nullable
        final String firstUrl;
        @Nullable
        final String firstMimeType;
        /**
         * The first are automatic captions, whose WebVTT cues roll (see SubtitleAligner#align)
         */
        final boolean isFirstRolling;
        /**
         * The video's own captions: shifted into step with the first when they're off by one time, not paired by sentences
         */
        final boolean isOwn;

        Source(String url, String mimeType) {
            this(url, mimeType, null);
        }

        Source(String url, String mimeType, @Nullable MediaSubtitle firstOfTranslation) {
            this(url, mimeType, firstOfTranslation, false);
        }

        Source(String url, String mimeType, @Nullable MediaSubtitle first, boolean isOwn) {
            this.url = url;
            this.mimeType = mimeType;
            this.firstUrl = first != null ? first.getBaseUrl() : null;
            this.firstMimeType = first != null ? first.getMimeType() : null;
            this.isFirstRolling = first != null && TYPE_ASR.equals(first.getType()) && !isTranslation(first);
            this.isOwn = isOwn;
        }
    }

    @Override
    public void onInit() {
        mData = SecondSubtitlesData.instance(getContext());
        mData.setOnChange(this);
    }

    /**
     * Call before the player opens the video, after the subtitles another client was asked for are in (see
     * SubtitlesLookupController#onFormatInfo)
     */
    public void onFormatInfo(Video video, MediaItemFormatInfo formatInfo) {
        if (!Helpers.equals(mVideoId, video.videoId)) {
            reset(video.videoId);
        }

        mSubtitles = formatInfo.getSubtitles();
        mIsLive = formatInfo.isLive();
        mVisitorCookie = formatInfo.getVisitorCookie();
        update(false);
    }

    @Override
    public void onNewVideo(Video item) {
        // Another video: the second subtitles of the one before aren't shown under its subtitles
        if (item == null || !Helpers.equals(item.videoId, mVideoId)) {
            reset(null);
        }
    }

    @Override
    public void onTrackChanged(FormatItem track) {
        // Not a metadata track (e.g. emsg), taken for a subtitle one (see ExoFormatItem#getType): it has no language
        if (track != null && track.getType() == FormatItem.TYPE_SUBTITLE && track.getLanguage() != null) {
            mFirstLanguage = track.getLanguage();
            update(false);
        }
    }

    @Override
    public void onEngineInitialized() {
        // A new player view
        apply();
    }

    @Override
    public void onDataChange() {
        // Picked again after they failed to load: loaded again
        update(true);
    }

    /**
     * The languages the video's second subtitles can be in, by name
     */
    public List<Language> getLanguages() {
        return listLanguages(mSubtitles);
    }

    /**
     * The second subtitles shown, for the stats overlay (see DebugInfoManager#appendSubtitles): their file's languages and format, e.g.
     * English to Slovak (vtt). Null while none show (off, loading or failed).
     */
    @Nullable
    public String getShownSubtitles() {
        return mLoaded != null ? mLoadedDescription : null;
    }

    private void reset(@Nullable String videoId) {
        RxHelper.disposeActions(mLoadAction);
        mVideoId = videoId;
        mSubtitles = null;
        mIsLive = false;
        mVisitorCookie = null;
        mFirstLanguage = null;
        mKey = null;
        mLoaded = null;
        apply();
    }

    /**
     * @param retry second subtitles that failed to load are loaded again
     */
    private void update(boolean retry) {
        String language = mData != null ? mData.getLanguage() : null;
        Source source = mIsLive ? null : findSource(mSubtitles, mFirstLanguage, language);

        // The video's loaded again (e.g. the error fixer's reload): the second subtitles are the same, with other URLs
        String key = mFirstLanguage + "|" + language;
        // YouTube refuses the network's translations for now: not asked for till the user picks them again. The ones shown stay.
        boolean isRefused = source != null && !retry && !key.equals(mKey) && SubtitleLoads.isTranslated(source.url)
                && SubtitleLoads.isTranslationsRefused();

        if (isRefused) {
            Log.d(TAG, "%s: YouTube refuses the translations for now, the second subtitles aren't asked for", mVideoId);
        }

        // Refused, the ones of other first subtitles don't stay under these, nor come in later
        if (source == null || isRefused) {
            if (mKey != null) {
                RxHelper.disposeActions(mLoadAction);
                mKey = null;
                mLoaded = null;
                apply();
            }

            return;
        }

        if (key.equals(mKey) && (mLoaded != null || RxHelper.isAnyActionRunning(mLoadAction) || !retry)) {
            return;
        }

        RxHelper.disposeActions(mLoadAction);

        // Not under other first subtitles than theirs
        if (!key.equals(mKey) && mLoaded != null) {
            mLoaded = null;
            apply();
        }

        mKey = key;
        String videoId = mVideoId;
        String visitorCookie = mVisitorCookie;
        Context context = getContext();
        // E.g. English to Slovak (vtt), for the stats overlay (see #getShownSubtitles)
        String description = SubtitleLoads.describeFile(source.url, source.mimeType);

        mLoadAction = RxHelper.fromCallable(() -> load(context, source, visitorCookie))
                .subscribe(subtitle -> {
                    Log.d(TAG, "%s: %s second subtitle events", videoId, subtitle.getEventTimeCount());
                    mLoaded = subtitle;
                    mLoadedDescription = description;
                    apply();
                }, error -> {
                    // E.g. "HTTP 429 (www.youtube.com)": YouTube's rate limit of translated subtitles
                    String reason = ErrorMessages.describe(error);
                    Log.e(TAG, "%s: can't load the second subtitles: %s", videoId, reason);

                    if (context != null) {
                        createFailure(context, videoId, source.url, error).record();
                        MessageHelpers.showMessage(context, context.getString(R.string.second_subtitles_failed, reason));
                    }
                });
    }

    /**
     * For the player failure log, as the player's subtitle failures are (see ExoPlayerController#onHttpError): the second subtitles'
     * file is loaded apart from the player, and its failures were only told to the user (#214: "Can't load the second subtitle: HTTP
     * 429 (www.youtube.com)", and nothing in the report). They stay off for the video till they're picked again.
     *
     * @param url the second subtitles' file's (see Source#url)
     */
    @VisibleForTesting
    static PlayerFailure createFailure(Context context, @Nullable String videoId, @Nullable String url, Throwable error) {
        PlayerFailure failure = PlayerFailure.create(context, PlayerFailure.KIND_TRACK_LOAD_ERROR)
                .videoId(videoId)
                .source(FormatAttempts.getClient(), FormatAttempts.getProtocol())
                .detail("secondSubtitles", true);
        SecondSubtitles.HttpError http = findHttpError(error);
        // E.g. "en asr to sk": which subtitles, and whether they were YouTube's translation
        String subtitles = SubtitleLoads.describe(url);

        if (http != null) {
            failure.http(http.code, PlayerFailure.TRACK_TEXT, PlayerFailure.describeHost(http.host), null, subtitles);
        } else {
            // E.g. "timed out (www.youtube.com)", or a file that isn't subtitles
            failure.error(error).detail("subtitles", subtitles);
        }

        FormatAttempts.addFormatsAge(failure);
        SubtitleLoads.addDetails(failure);

        return failure.action("second_subtitles_off");
    }

    @Nullable
    private static SecondSubtitles.HttpError findHttpError(@Nullable Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SecondSubtitles.HttpError) {
                return (SecondSubtitles.HttpError) cause;
            }
        }

        return null;
    }

    /**
     * The second subtitles, a translation put in step with the first, or the video's own shifted into step when they're off by one
     * time (see SubtitleAligner). Ones that can't be, or whose first can't be loaded, as they came. Over the player's network engine
     * (see SecondSubtitles#load).
     *
     * @param context null for OkHttp's
     */
    private static Subtitle load(@Nullable Context context, Source source, @Nullable String visitorCookie)
            throws IOException, SubtitleDecoderException {
        Subtitle second = SecondSubtitles.load(context, source.url, source.mimeType, visitorCookie);

        if (source.firstUrl == null || source.firstMimeType == null) {
            return second;
        }

        try {
            Subtitle first = SecondSubtitles.load(context, source.firstUrl, source.firstMimeType, visitorCookie);
            Subtitle inStep = source.isOwn ? SubtitleAligner.shift(first, second, source.isFirstRolling)
                    : SubtitleAligner.align(first, second, source.isFirstRolling);

            if (inStep != null) {
                return inStep;
            }

            Log.d(TAG, source.isOwn ? "The video's own second subtitles aren't off from the first by one time: shown as they came"
                    : "The translation can't be put in step with the first subtitles: shown as it came");
        } catch (IOException | SubtitleDecoderException e) {
            Log.e(TAG, "Can't load the first subtitles to put the second in step with them: %s", ErrorMessages.describe(e));
        }

        return second;
    }

    private void apply() {
        PlaybackView player = getPlayer();

        if (player != null) {
            player.setSecondSubtitles(mLoaded);
        }
    }

    /**
     * Where the second subtitles in the language are loaded from, null for none
     *
     * @param firstLanguage the subtitles the player shows, as their track names them (see Format#language)
     * @param language YouTube's code of the second subtitles' language, null when off
     */
    @VisibleForTesting
    @Nullable
    static Source findSource(@Nullable List<MediaSubtitle> subtitles, @Nullable String firstLanguage, @Nullable String language) {
        if (subtitles == null || firstLanguage == null || language == null) {
            return null;
        }

        MediaSubtitle first = findFirst(subtitles, firstLanguage);

        // Shown already
        if (first == null || first.getBaseUrl() == null || isSameLanguage(first.getLanguageCode(), language)) {
            return null;
        }

        // The video's own in that language: written by people, not translated. Shifted into step with a first caption track when
        // they're off by one time (measured under people's captions only, see SubtitleAligner#shift).
        for (MediaSubtitle subtitle : subtitles) {
            if (subtitle != first && subtitle.getBaseUrl() != null && !isTranslation(subtitle) && !TYPE_ASR.equals(subtitle.getType())
                    && language.equalsIgnoreCase(subtitle.getLanguageCode())) {
                boolean isCaptionTrack = !TYPE_ASR.equals(first.getType()) && !isTranslation(first);
                return new Source(subtitle.getBaseUrl(), subtitle.getMimeType(), isCaptionTrack ? first : null, true);
            }
        }

        // The first's translation: its times, put in step with its lines (see SubtitleAligner)
        if (first.isTranslatable()) {
            String url = translate(first.getBaseUrl(), language);
            // The original under its translation: as it was made, not a translation
            return new Source(url, first.getMimeType(), url.contains(PARAM_TRANSLATED + "=") ? first : null);
        }

        // Any other in that language, e.g. the translation of the automatic captions
        for (MediaSubtitle subtitle : subtitles) {
            if (subtitle != first && subtitle.getBaseUrl() != null && language.equalsIgnoreCase(subtitle.getLanguageCode())) {
                // Put in step only with the first it's a translation of: one of the automatic captions has other sentences
                return new Source(subtitle.getBaseUrl(), subtitle.getMimeType(), isTranslationOf(subtitle, first) ? first : null);
            }
        }

        return null;
    }

    /**
     * The languages of the subtitles, each once, by name: the translations' and those of the video's own captions. A translation's
     * name is the language's alone (e.g. "German"), a caption track's may say more (e.g. "English (United Kingdom)"). Automatic
     * captions only for a language none of the others is in: an auto-dubbed video has them for each dub (e.g. de-DE beside the
     * translation's de, both "German").
     */
    @VisibleForTesting
    static List<Language> listLanguages(@Nullable List<MediaSubtitle> subtitles) {
        if (subtitles == null) {
            return Collections.emptyList();
        }

        Map<String, Language> languages = new LinkedHashMap<>();
        List<MediaSubtitle> automatic = new ArrayList<>();

        for (MediaSubtitle subtitle : subtitles) {
            if (TYPE_ASR.equals(subtitle.getType()) && !isTranslation(subtitle)) {
                automatic.add(subtitle);
            } else {
                addLanguage(languages, subtitle);
            }
        }

        for (MediaSubtitle subtitle : automatic) {
            String code = subtitle.getLanguageCode();

            if (code != null && !containsMainLanguage(languages, code)) {
                addLanguage(languages, subtitle);
            }
        }

        List<Language> result = new ArrayList<>(languages.values());
        Collator collator = Collator.getInstance();
        Collections.sort(result, (language1, language2) -> collator.compare(language1.name, language2.name));

        return result;
    }

    /**
     * A translation's name over a caption track's
     */
    private static void addLanguage(Map<String, Language> languages, MediaSubtitle subtitle) {
        String code = subtitle.getLanguageCode();
        String name = getName(subtitle);

        if (TextUtils.isEmpty(code) || TextUtils.isEmpty(name)) {
            return;
        }

        String key = code.toLowerCase(Locale.ROOT);

        if (!languages.containsKey(key) || isTranslation(subtitle)) {
            languages.put(key, new Language(code, name));
        }
    }

    private static boolean containsMainLanguage(Map<String, Language> languages, String code) {
        for (Language language : languages.values()) {
            if (mainLanguageOf(language.code).equals(mainLanguageOf(code))) {
                return true;
            }
        }

        return false;
    }

    /**
     * E.g. "de" of "de-DE"
     */
    private static String mainLanguageOf(String code) {
        return code.replace('_', '-').toLowerCase(Locale.ROOT).split("-")[0];
    }

    /**
     * The one the player shows: its track has its name (see YouTubeMPDBuilder, SabrManifestParser)
     */
    @Nullable
    private static MediaSubtitle findFirst(List<MediaSubtitle> subtitles, String firstLanguage) {
        for (MediaSubtitle subtitle : subtitles) {
            String name = subtitle.getName() != null ? subtitle.getName() : subtitle.getLanguageCode();

            if (firstLanguage.equals(Util.normalizeLanguageCode(name))) {
                return subtitle;
            }
        }

        return null;
    }

    /**
     * The track's file translated into the language. Not into its own language: that's a mess (see
     * TranslatedCaptionTrack#getBaseUrl), it's the file itself.
     */
    private static String translate(String url, String language) {
        UrlQueryString query = UrlQueryStringFactory.parse(url);
        String ownLanguage = query.get(PARAM_LANGUAGE);
        query.remove(PARAM_TRANSLATED);

        if (!isSameLanguage(ownLanguage, language)) {
            query.set(PARAM_TRANSLATED, language);
        }

        return query.toString();
    }

    /**
     * A translation of the first's file (see TranslatedCaptionTrack#getBaseUrl)
     */
    private static boolean isTranslationOf(MediaSubtitle subtitle, MediaSubtitle first) {
        String url = subtitle.getBaseUrl();
        String firstUrl = first.getBaseUrl();
        return url != null && firstUrl != null && url.startsWith(firstUrl + "&" + PARAM_TRANSLATED + "=");
    }

    private static boolean isTranslation(MediaSubtitle subtitle) {
        String url = subtitle.getBaseUrl();
        return url != null && url.contains(PARAM_TRANSLATED + "=");
    }

    /**
     * The language without the marker of automatic captions and translations, or " (auto-generated)"
     */
    @Nullable
    private static String getName(MediaSubtitle subtitle) {
        String name = subtitle.getName();

        if (name == null) {
            return null;
        }

        if (name.endsWith(MARKER)) {
            name = name.substring(0, name.length() - MARKER.length());
        }

        if (TYPE_ASR.equals(subtitle.getType()) && !isTranslation(subtitle)) {
            name = AUTO_PATTERN.matcher(name).replaceFirst("");
        }

        return name.trim();
    }

    /**
     * E.g. "en" and "en-GB" are, "zh-Hans" and "zh-Hant" aren't
     */
    @VisibleForTesting
    static boolean isSameLanguage(@Nullable String language1, @Nullable String language2) {
        if (language1 == null || language2 == null) {
            return false;
        }

        String tag1 = language1.replace('_', '-').toLowerCase(Locale.ROOT);
        String tag2 = language2.replace('_', '-').toLowerCase(Locale.ROOT);

        if (tag1.equals(tag2)) {
            return true;
        }

        String main1 = mainLanguageOf(tag1);
        String main2 = mainLanguageOf(tag2);

        return main1.equals(main2) && (tag1.equals(main1) || tag2.equals(main2));
    }
}
