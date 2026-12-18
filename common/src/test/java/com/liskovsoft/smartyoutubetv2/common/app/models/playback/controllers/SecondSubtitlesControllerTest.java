package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.google.android.exoplayer2.util.Util;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.sharedutils.querystringparser.UrlQueryString;
import com.liskovsoft.sharedutils.querystringparser.UrlQueryStringFactory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SecondSubtitlesController.Language;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SecondSubtitlesController.Source;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SecondSubtitles;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.json.JSONObject;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Which file the second subtitles come from, and the languages they can be in. The subtitles are as YouTube's player response lists
 * them (see CaptionTrack, TranslatedCaptionTrack): a track's name ends with "*" for automatic captions and translations.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SecondSubtitlesControllerTest {
    private static final String BASE = "https://www.youtube.com/api/timedtext?v=dQw4w9WgXcQ&caps=asr&xoaf=5&expire=1765000000";
    private static final String VTT = "text/vtt";
    private static final Subtitle ENGLISH_AUTO = new Subtitle(BASE + "&kind=asr&lang=en&fmt=vtt", "en", "English (auto-generated)*",
            "asr", true);
    private static final Subtitle SPANISH = new Subtitle(BASE + "&lang=es&name=&fmt=vtt", "es", "Spanish", null, true);
    private static final Subtitle GERMAN = translation(ENGLISH_AUTO, "de", "German");
    private static final Subtitle ENGLISH = translation(ENGLISH_AUTO, "en", "English");
    private static final Subtitle FRENCH = translation(ENGLISH_AUTO, "fr", "French");
    private static final List<MediaSubtitle> SUBTITLES = Arrays.asList(ENGLISH_AUTO, SPANISH, ENGLISH, FRENCH, GERMAN);
    private int mSavedEngine;

    // FIX: Cronet can't load under Robolectric (a failure created reads the engine, see Utils.getEffectiveNetworkEngine)
    @Before
    public void useOkHttp() {
        PlayerTweaksData tweaks = PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
        mSavedEngine = tweaks.getPlayerDataSource();
        tweaks.setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
    }

    @After
    public void restoreEngine() {
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(mSavedEngine);
    }

    /**
     * Refused, it's recorded as the player's subtitle failures are: the server's code and domain, and which subtitles, here YouTube's
     * translation (#214: only a toast told "HTTP 429 (www.youtube.com)")
     */
    @Test
    public void aRefusedFile_isRecorded() throws Exception {
        PlayerFailure failure = SecondSubtitlesController.createFailure(RuntimeEnvironment.getApplication(), "dQw4w9WgXcQ",
                GERMAN.getBaseUrl(), new SecondSubtitles.HttpError(429, "www.youtube.com"));

        JSONObject http = failure.getHttp();
        assertNotNull(http);
        assertEquals(429, http.getInt("code"));
        assertEquals(PlayerFailure.TRACK_TEXT, http.getString("track"));
        assertEquals("youtube.com", http.getString("host"));
        assertEquals("en asr to de", http.getString("format"));
        assertEquals(PlayerFailure.KIND_TRACK_LOAD_ERROR, failure.getKind());
        assertEquals(true, failure.getDetail("secondSubtitles"));
        assertNotNull(failure.getDetail("translatedRefused"));
        assertNotNull(failure.getDetail("translatedLoadedAgoMs"));
        assertEquals(Arrays.asList("second_subtitles_off"), failure.getActions());
    }

    /**
     * Not the server's answer (e.g. a timeout): the error as it was, naming the server, and which subtitles
     */
    @Test
    public void aFailedRequest_isRecordedWithItsError() {
        PlayerFailure failure = SecondSubtitlesController.createFailure(RuntimeEnvironment.getApplication(), "dQw4w9WgXcQ",
                SPANISH.getBaseUrl(), new IOException("timed out (www.youtube.com)"));

        assertNull(failure.getHttp());
        assertEquals("es", failure.getDetail("subtitles"));
        assertEquals(true, failure.getDetail("secondSubtitles"));
    }

    /**
     * The message the user is shown stays as it was, the server named (see ErrorMessages)
     */
    @Test
    public void aRefusal_namesItsServer() {
        assertEquals("HTTP 429 (www.youtube.com)", new SecondSubtitles.HttpError(429, "www.youtube.com").getMessage());
    }

    @Test
    public void translation_ofTheFirst() {
        Source source = SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(ENGLISH_AUTO), "de");

        assertNotNull(source);
        UrlQueryString query = UrlQueryStringFactory.parse(source.url);
        assertEquals("de", query.get("tlang"));
        assertEquals("en", query.get("lang"));
        assertEquals("asr", query.get("kind"));
        assertEquals(VTT, source.mimeType);
    }

    /**
     * A translation is put in step with the first (see SubtitleAligner): the first's file is loaded too
     */
    @Test
    public void aTranslation_isAlignedWithTheFirst() {
        Source source = SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(ENGLISH_AUTO), "de");

        assertNotNull(source);
        assertEquals(ENGLISH_AUTO.getBaseUrl(), source.firstUrl);
        assertEquals(VTT, source.firstMimeType);
        // Automatic captions roll
        assertTrue(source.isFirstRolling);

        Source underSpanish = SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(SPANISH), "de");
        assertNotNull(underSpanish);
        assertEquals(SPANISH.getBaseUrl(), underSpanish.firstUrl);
        assertFalse(underSpanish.isFirstRolling);
    }

    /**
     * The video's own captions under automatic captions, and the original under its translation, are timed as made: shown as they
     * come
     */
    @Test
    public void notATranslation_isntAligned() {
        assertNull(SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(ENGLISH_AUTO), "es").firstUrl);
        assertNull(SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(GERMAN), "en").firstUrl);
    }

    /**
     * The video's own captions under a caption track: shifted into step with it when they're off by one time (see
     * SubtitleAligner#shift), not paired by sentences
     */
    @Test
    public void theVideosOwn_underACaptionTrack_shiftedIntoStep() {
        Subtitle english = new Subtitle(BASE + "&lang=en&name=&fmt=vtt", "en", "English", null, true);
        Source source = SecondSubtitlesController.findSource(Arrays.asList(english, SPANISH), firstLanguageOf(english), "es");

        assertNotNull(source);
        assertEquals(SPANISH.getBaseUrl(), source.url);
        assertEquals(english.getBaseUrl(), source.firstUrl);
        assertTrue(source.isOwn);
        assertFalse(source.isFirstRolling);
        assertTrue(SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(ENGLISH_AUTO), "es").isOwn);
        assertFalse(SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(ENGLISH_AUTO), "de").isOwn);
    }

    @Test
    public void theVideosOwn_overATranslation() {
        Source source = SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(ENGLISH_AUTO), "es");

        assertNotNull(source);
        assertEquals(SPANISH.getBaseUrl(), source.url);
    }

    @Test
    public void theFirstsLanguage_hasNone() {
        assertNull(SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(ENGLISH_AUTO), "en"));
        assertNull(SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(ENGLISH_AUTO), "en-GB"));
        assertNull(SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(GERMAN), "de"));
    }

    /**
     * The original under its translation: the file the translation is made of
     */
    @Test
    public void underATranslation_theOriginal() {
        Source source = SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(GERMAN), "en");

        assertNotNull(source);
        UrlQueryString query = UrlQueryStringFactory.parse(source.url);
        assertNull(query.get("tlang"));
        assertEquals("en", query.get("lang"));
    }

    @Test
    public void underATranslation_anotherTranslationOfTheOriginal() {
        Source source = SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(GERMAN), "fr");

        assertNotNull(source);
        UrlQueryString query = UrlQueryStringFactory.parse(source.url);
        assertEquals("fr", query.get("tlang"));
        assertEquals("en", query.get("lang"));
    }

    @Test
    public void underTheVideosOwn_itsTranslation() {
        Source source = SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(SPANISH), "de");

        assertNotNull(source);
        UrlQueryString query = UrlQueryStringFactory.parse(source.url);
        assertEquals("de", query.get("tlang"));
        assertEquals("es", query.get("lang"));
    }

    @Test
    public void aFirstThatCantBeTranslated_takesAListedOne() {
        Subtitle korean = new Subtitle(BASE + "&lang=ko&fmt=vtt", "ko", "Korean", null, false);
        List<MediaSubtitle> subtitles = Arrays.asList(korean, ENGLISH_AUTO);

        Source source = SecondSubtitlesController.findSource(subtitles, firstLanguageOf(korean), "en");

        assertNotNull(source);
        assertEquals(ENGLISH_AUTO.getBaseUrl(), source.url);
        assertNull(SecondSubtitlesController.findSource(subtitles, firstLanguageOf(korean), "de"));
    }

    @Test
    public void off_unknownFirst_orNoSubtitles_haveNone() {
        assertNull(SecondSubtitlesController.findSource(SUBTITLES, firstLanguageOf(ENGLISH_AUTO), null));
        assertNull(SecondSubtitlesController.findSource(SUBTITLES, null, "de"));
        assertNull(SecondSubtitlesController.findSource(SUBTITLES, Util.normalizeLanguageCode("Italian"), "de"));
        assertNull(SecondSubtitlesController.findSource(null, firstLanguageOf(ENGLISH_AUTO), "de"));
    }

    @Test
    public void languages_eachOnce_byName() {
        List<Language> languages = SecondSubtitlesController.listLanguages(SUBTITLES);

        assertEquals(Arrays.asList("English", "French", "German", "Spanish"), namesOf(languages));
        assertEquals(Arrays.asList("en", "fr", "de", "es"), codesOf(languages));
    }

    /**
     * An auto-dubbed video's automatic captions of a dub: not a second German beside the translation's
     */
    @Test
    public void languages_leaveOutTheAutomaticCaptionsOfALanguageListed() {
        Subtitle dub = new Subtitle(BASE + "&kind=asr&lang=de-DE&variant=timing-optimized&fmt=vtt", "de-DE", "German (auto-generated)*",
                "asr", true);
        List<MediaSubtitle> subtitles = new ArrayList<>(SUBTITLES);
        subtitles.add(dub);

        assertEquals(Arrays.asList("English", "French", "German", "Spanish"), namesOf(SecondSubtitlesController.listLanguages(subtitles)));
    }

    @Test
    public void languages_withoutTranslations_areTheTracks() {
        Subtitle korean = new Subtitle(BASE + "&lang=ko&fmt=vtt", "ko", "Korean", null, false);
        List<Language> languages = SecondSubtitlesController.listLanguages(Arrays.asList(korean, ENGLISH_AUTO));

        assertEquals(Arrays.asList("English", "Korean"), namesOf(languages));
        assertTrue(SecondSubtitlesController.listLanguages(null).isEmpty());
    }

    @Test
    public void sameLanguage() {
        assertTrue(SecondSubtitlesController.isSameLanguage("en", "EN"));
        assertTrue(SecondSubtitlesController.isSameLanguage("en", "en-GB"));
        assertTrue(SecondSubtitlesController.isSameLanguage("pt_BR", "pt-br"));
        assertFalse(SecondSubtitlesController.isSameLanguage("zh-Hans", "zh-Hant"));
        assertFalse(SecondSubtitlesController.isSameLanguage("en", "de"));
        assertFalse(SecondSubtitlesController.isSameLanguage(null, "de"));
    }

    /**
     * As the player's track names it (see Format#language)
     */
    private static String firstLanguageOf(Subtitle subtitle) {
        return Util.normalizeLanguageCode(subtitle.getName());
    }

    private static Subtitle translation(Subtitle origin, String languageCode, String languageName) {
        String url = languageCode.equals(origin.getLanguageCode()) ? origin.getBaseUrl() : origin.getBaseUrl() + "&tlang=" + languageCode;
        return new Subtitle(url, languageCode, languageName + "*", origin.getType(), origin.isTranslatable());
    }

    private static List<String> namesOf(List<Language> languages) {
        List<String> names = new ArrayList<>();

        for (Language language : languages) {
            names.add(language.name);
        }

        return names;
    }

    private static List<String> codesOf(List<Language> languages) {
        List<String> codes = new ArrayList<>();

        for (Language language : languages) {
            codes.add(language.code);
        }

        return codes;
    }

    private static final class Subtitle implements MediaSubtitle {
        private final String mUrl;
        private final String mLanguageCode;
        private final String mName;
        private final String mType;
        private final boolean mIsTranslatable;

        private Subtitle(String url, String languageCode, String name, String type, boolean isTranslatable) {
            mUrl = url;
            mLanguageCode = languageCode;
            mName = name;
            mType = type;
            mIsTranslatable = isTranslatable;
        }

        @Override
        public String getBaseUrl() {
            return mUrl;
        }

        @Override
        public boolean isTranslatable() {
            return mIsTranslatable;
        }

        @Override
        public String getLanguageCode() {
            return mLanguageCode;
        }

        @Override
        public String getVssId() {
            return "a." + mLanguageCode;
        }

        @Override
        public String getName() {
            return mName;
        }

        @Override
        public String getMimeType() {
            return VTT;
        }

        @Override
        public String getCodecs() {
            return "wvtt";
        }

        @Override
        public String getType() {
            return mType;
        }
    }
}
