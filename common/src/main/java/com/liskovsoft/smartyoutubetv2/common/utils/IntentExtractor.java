package com.liskovsoft.smartyoutubetv2.common.utils;

import android.app.SearchManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;

import androidx.annotation.Nullable;

import com.liskovsoft.leanbackassistant.media.CardProgress;
import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.leanbackassistant.utils.AppUtil;
import com.liskovsoft.sharedutils.helpers.GlobalConstants;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.querystringparser.UrlQueryString;
import com.liskovsoft.sharedutils.querystringparser.UrlQueryStringFactory;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class IntentExtractor {
    public static final String INCOGNITO_INTENT = "INCOGNITO_INTENT";
    public static final String ADD_TO_QUEUE_INTENT = "add_to_queue";
    private static final String TAG = IntentExtractor.class.getSimpleName();
    /**
     * Browser: https://www.youtube.com/results?search_query=twice<br/>
     * Amazon: youtube://search?query=linkin+park&isVoice=true
     */
    private static final String[] SEARCH_KEYS = {"search_query", "query", "q"};
    /**
     * The Google app's search action. Like MEDIA_PLAY_FROM_SEARCH and SEARCH, it carries its text in SearchManager.QUERY, no link.
     */
    private static final String GMS_SEARCH_ACTION = "com.google.android.gms.actions.SEARCH_ACTION";
    private static final String VIDEO_ID_KEY = "v";
    private static final String VIDEO_TIME_KEY = "t";
    private static final String VIDEO_ID_LIST_KEY = "video_ids";
    /**
     * https://youtube.com/channel/BLABLA/video
     */
    private static final String CHANNEL_KEY = "channel";
    private static final String USER_KEY = "user";
    private static final String CHANNEL_ALT_KEY = "c";
    private static final String USER_URL = "/user/";
    private static final String SUBSCRIPTIONS_URL = "https://www.youtube.com/tv#/zylon-surface?c=FEsubscriptions"; // last 'resume' param isn't parsed by intent and should be removed
    private static final String HISTORY_URL = "https://www.youtube.com/tv#/zylon-surface?c=FEmy_youtube"; // last 'resume' param isn't parsed by intent and should be removed
    private static final String RECOMMENDED_URL = "https://www.youtube.com/tv#/zylon-surface?c=default"; // last 'resume' param isn't parsed by intent and should be removed
    private static final String MY_VIDEOS_URL = "https://www.youtube.com/tv#/zylon-surface?c=FEmy_videos"; // last 'resume' param isn't parsed by intent and should be removed
    private static final String PLAYLIST_KEY = "list";
    private static final String VND_SCHEME = "vnd.youtube"; // vnd.youtube://8kKDjRmHp0g or vnd.youtube:8kKDjRmHp0g (see extractUri)
    private static final String ACTIVATE_PATH_SEGMENT = "activate";
    private static final String GOOGLE_ACCOUNTS_HOST = "accounts.google.com";
    private static final String DEVICE_PATH_SEGMENT = "device"; // https://accounts.google.com/device?user_code=<code>
    private static final Pattern timePattern = Pattern.compile("(\\d+)([A-Za-z]{0,2})");
    private static final Pattern voiceQueryPattern = Pattern.compile(":\\{\"query\":\"([^\"]*)\"");

    /**
     * Another app's intent may have an extra of a class only that app has. Android 12 and older read all the extras at once, so asking for
     * any of them ended the app (BadParcelableException); 13 reads each one as it's asked for. Android 11 and 12 ask by themselves too, as
     * the activity the intent opened starts another one. The intent goes on without its extras then, with its action and link. To be called
     * before anything reads them.
     */
    public static void dropUnreadableExtras(@Nullable Intent intent) {
        if (intent == null) {
            return;
        }

        try {
            intent.hasExtra("");
        } catch (RuntimeException e) {
            Log.e(TAG, "Unreadable extras: %s", e.getMessage());
            intent.replaceExtras((Bundle) null);
        }
    }

    public static String extractVideoId(Intent intent) {
        if (isEmptyIntent(intent)) {
            return null;
        }

        Uri uri = extractUri(intent);

        if (extractVoiceQuery(uri) != null || isSignInUri(uri)) {
            return null;
        }

        // Don't Uri directly or you might get UnsupportedOperationException on some urls.
        UrlQueryString parser = parseQuery(uri);

        if (parser == null) {
            return null;
        }

        String videoId = parser.get(VIDEO_ID_KEY);

        if (videoId == null) {
            // https://youtube.com/watch_videos?video_ids=xdq_sYfmN6c,xdq_sYfmN6c
            String idList = parser.get(VIDEO_ID_LIST_KEY);

            if (idList != null) {
                // temp solution: use one video from the list
                videoId = idList.split(",")[0];
            } else if (VND_SCHEME.equals(uri.getScheme())) {
                videoId = uri.getHost();
            } else {
                // Suppose that link type is https://youtu.be/lBeMDqcWTG8
                videoId = uri.getLastPathSegment();
            }
        }

        if (!isValid(videoId)) {
            return null;
        }

        return videoId;
    }

    /**
     * Browser: https://www.youtube.com/results?search_query=twice<br/>
     * Amazon: youtube://search?query=linkin+park&isVoice=true<br/>
     * Text, no link: MEDIA_PLAY_FROM_SEARCH or SEARCH with a query (Assistant, or forwarded by the bridge)
     */
    public static String extractSearchText(Intent intent) {
        String textQuery = extractTextQuery(intent);

        if (textQuery != null) {
            return textQuery;
        }

        if (isEmptyIntent(intent)) {
            return null;
        }

        String voiceQuery = extractVoiceQuery(extractUri(intent));

        if (voiceQuery != null) {
            return voiceQuery;
        }

        // Don't Uri directly or you might get UnsupportedOperationException on some urls.
        UrlQueryString parser;
        try {
            parser = UrlQueryStringFactory.parse(extractUri(intent));
        } catch (IllegalArgumentException e) {
            // URLDecoder: Illegal hex characters in escape (%) pattern : % T
            e.printStackTrace();
            return null;
        }

        for (String searchKey : SEARCH_KEYS) {
            String searchText = parser.get(searchKey);

            if (searchText != null) {
                return searchText;
            }
        }

        return null;
    }

    /**
     * A search sent as text, with no link: MEDIA_PLAY_FROM_SEARCH (play something matching it), SEARCH, or the Google app's search
     * action. Null for any other intent, and for an empty query: MEDIA_PLAY_FROM_SEARCH's "play anything", which just opens the app.
     */
    @Nullable
    private static String extractTextQuery(Intent intent) {
        if (intent == null) {
            return null;
        }

        String action = intent.getAction();

        if (!MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH.equals(action) && !Intent.ACTION_SEARCH.equals(action)
                && !GMS_SEARCH_ACTION.equals(action)) {
            return null;
        }

        String query = intent.getStringExtra(SearchManager.QUERY);

        return query != null && !query.trim().isEmpty() ? query.trim() : null;
    }

    /**
     * Data: https://www.youtube.com/channel/UCtDjOV5nk982w35AIdVDuNw
     */
    public static String extractChannelId(Intent intent) {
        if (isEmptyIntent(intent) || isATVChannelUrl(intent)) {
            return null;
        }

        // https://youtube.com/channel/BLABLA/video
        // Don't Uri directly or you might get UnsupportedOperationException on some urls.
        Uri url = extractUri(intent);
        UrlQueryString parser = parseQuery(url);

        if (parser == null) {
            return null;
        }

        // https://youtube.com/channel/UCIy_mMwdwbC6GkRSm6gqo6Q
        String channelId = parser.get(CHANNEL_KEY);

        if (channelId == null) {
            // https://www.youtube.com/c/IngaMezerya
            channelId = parser.get(CHANNEL_ALT_KEY);

            if (channelId == null) {
                // https://youtube.com/user/RVLucius
                channelId = parser.get(USER_KEY);
            }

            if (channelId != null) {
                channelId = "@" + channelId; // add the prefix to quickly distinguish later
            }
        }

        if (channelId == null) {
            // https://www.youtube.com/@IngaMezerya or https://youtu.be/builditbasement
            String lastPathSegment = url.getLastPathSegment();

            // NOTE: can't distinguish a share video link (https://youtu.be/LpNVf8sczqU) from a non-prefix channel link (https://youtu.be/builditbasement)

            if (Helpers.startsWith(lastPathSegment, "@")) {
                channelId = lastPathSegment;
            } else if (!isValid(lastPathSegment) && parser.get(VIDEO_ID_KEY) == null) {
                // A tab of the channel: https://www.youtube.com/@LofiGirl/live, .../videos, .../streams. Not a video of it
                // (https://www.youtube.com/@LofiGirl/shorts/<video id>), which the video's processor opens.
                channelId = findHandleSegment(url);
            }
        }

        return channelId;
    }

    @Nullable
    private static String findHandleSegment(Uri url) {
        List<String> segments = url.getPathSegments();

        if (segments == null) {
            return null;
        }

        for (String segment : segments) {
            if (segment != null && segment.length() > 1 && segment.startsWith("@")) {
                return segment;
            }
        }

        return null;
    }

    /**
     * Data: https://www.youtube.com/playlist?list=RDCLAK5uy_mk6AmqcHgCRhyJuYsQz5CCVdCF4SRGivs
     */
    public static String extractPlaylistId(Intent intent) {
        if (isEmptyIntent(intent)) {
            return null;
        }

        UrlQueryString parser = parseQuery(extractUri(intent));

        return parser != null ? parser.get(PLAYLIST_KEY) : null;
    }

    /**
     * FIX: the link's parameters, null when they can't be decoded. Text that is no link is decoded as a query, and a % in it that
     * isn't an escape (shared text like "100% true") threw IllegalArgumentException (URLDecoder: Illegal hex characters in escape
     * (%) pattern). Only the search's and the channel's processors stood it (see SplashPresenter): the playlist's one, next,
     * crashed the app as it started.
     */
    @Nullable
    private static UrlQueryString parseQuery(@Nullable Uri uri) {
        try {
            return UrlQueryStringFactory.parse(uri);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * A page to sign in a device with its code: the activation page (https://yt.be/activate, youtube.com/tv/activate), the app's
     * own sign-in QR code, https://accounts.google.com/device?enable_delegation=1&amp;user_code=&lt;code&gt; (see YTSignInPresenter),
     * or the one it showed before, https://youtube.com/qr/activate/&lt;code&gt;. Not a video: its code, e.g. NWF-WSH-NVF, is 11
     * characters, and was played as one (4Z0TV6X2 #1, #2).
     */
    public static boolean isSignInUrl(Intent intent) {
        return !isEmptyIntent(intent) && isSignInUri(extractUri(intent));
    }

    private static boolean isSignInUri(@Nullable Uri uri) {
        if (uri == null) {
            return false;
        }

        List<String> segments = uri.getPathSegments();

        return segments != null && (segments.contains(ACTIVATE_PATH_SEGMENT)
                || (GOOGLE_ACCOUNTS_HOST.equalsIgnoreCase(uri.getHost()) && segments.contains(DEVICE_PATH_SEGMENT)));
    }

    private static boolean isValid(String videoId) {
        return videoId != null && videoId.length() == 11;
    }

    public static boolean hasData(Intent intent) {
        return intent != null && extractUri(intent) != null;
    }

    /**
     * ATV: Channel icon url
     */
    public static boolean isATVChannelUrl(Intent intent) {
        return intent != null
                && extractUri(intent) != null
                && Helpers.startsWithAny(extractUri(intent).toString(), SUBSCRIPTIONS_URL, HISTORY_URL, RECOMMENDED_URL, MY_VIDEOS_URL);
    }

    /**
     * ATV: Subscriptions icon url
     */
    public static boolean isSubscriptionsUrl(Intent intent) {
        return intent != null
                && extractUri(intent) != null
                && Helpers.startsWith(extractUri(intent).toString(), SUBSCRIPTIONS_URL);
    }

    /**
     * ATV: History icon url
     */
    public static boolean isHistoryUrl(Intent intent) {
        return intent != null
                && extractUri(intent) != null
                && Helpers.startsWith(extractUri(intent).toString(), HISTORY_URL);
    }

    /**
     * ATV: Recommended icon url
     */
    public static boolean isRecommendedUrl(Intent intent) {
        return intent != null
                && extractUri(intent) != null
                && Helpers.startsWith(extractUri(intent).toString(), RECOMMENDED_URL);
    }

    /**
     * ATV: My videos icon url (its videos and its shorts)
     */
    public static boolean isMyVideosUrl(Intent intent) {
        return intent != null
                && extractUri(intent) != null
                && Helpers.startsWith(extractUri(intent).toString(), MY_VIDEOS_URL);
    }

    public static boolean isRootUrl(Intent intent) {
        return intent != null
                && extractUri(intent) != null
                && Helpers.endsWithAny(extractUri(intent).toString(), ".com/", ".com", ".com/launch=remote");
    }

    public static boolean isStartVoiceCommand(Intent intent) {
        return intent != null && extractUri(intent) != null && extractUri(intent).toString().contains("launch=voice");
    }

    /**
     * Detect Amazon Alexa play command, and MEDIA_PLAY_FROM_SEARCH with a query: Android's "play something matching this"
     */
    public static boolean isInstantPlayCommand(Intent intent) {
        if (intent != null && MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH.equals(intent.getAction()) && extractTextQuery(intent) != null) {
            return true;
        }

        return intent != null && extractUri(intent) != null && extractUri(intent).toString().contains("method=play");
    }

    public static boolean hasFinishOnEndedFlag(Intent intent) {
        return intent != null && (intent.getBooleanExtra("finish_on_ended", false)
                || "true".equals(intent.getStringExtra("finish_on_ended")));
    }

    public static long extractVideoTimeMs(Intent intent) {
        if (isEmptyIntent(intent)) {
            return -1;
        }

        UrlQueryString parser = parseQuery(extractUri(intent));

        if (parser == null) {
            return -1;
        }

        String time = parser.get(VIDEO_TIME_KEY);

        List<String> matches = Helpers.findAll(time, timePattern);

        if (matches == null) {
            return -1;
        }

        long result = 0;

        for (String match : matches) {
            long parsed = parseTimeStr(match);
            if (parsed == -1) {
                return -1;
            }
            result += parsed;
        }

        return result;
    }

    public static String extractAccountName(Intent intent) {
        if (intent == null) {
            return null;
        }

        return intent.getStringExtra("account_name");
    }

    /**
     * Example: https://www.youtube.com/tv?voice={"youtubeAssistantRequest":{"query":"Russian YouTube","queryIntent":"CgxTZWFyY2hJbnRlbnQSFAoFcXVlcnkSCxoJCgdSdXNzaWFuEiYKCGRvY190eXBlEhoaGAoWWU9VVFVCRV9ET0NfVFlQRV9WSURFTw==","youtubeAssistantParams":{"personalDataParams":{"showPersonalData":false}},"enablePrefetchLogging":true},"updateYoutubeSettings":{"enableSafetyMode":false,"enablePersonalResults":false},"hasEntityBar":false}&command_id=CWGIYL6nN8Gi3AP_5Y6wAQ&launch=voice&vq=Russian%20YouTube
     */
    private static String extractVoiceQuery(Uri data) {
        return Helpers.runMultiMatcher(data.toString(), voiceQueryPattern);
    }

    private static boolean isEmptyIntent(Intent intent) {
        return intent == null || (!Intent.ACTION_VIEW.equals(intent.getAction()) && !Intent.ACTION_SEND.equals(intent.getAction())) || extractUri(intent) == null;
    }

    private static Uri extractUri(Intent intent) {
        if (intent == null) {
            return null;
        }

        Uri uri = intent.getData() != null ? intent.getData() :
                intent.getStringExtra(Intent.EXTRA_TEXT) != null ?
                        Uri.parse(intent.getStringExtra(Intent.EXTRA_TEXT)) : null;

        // vnd.youtube:8kKDjRmHp0g, the form other apps hand YouTube's videos over in (e.g. trailers), has no host. Read as
        // vnd.youtube://8kKDjRmHp0g, its id is the host and its time (?t=) the query, as with that form.
        if (uri != null && VND_SCHEME.equals(uri.getScheme()) && uri.isOpaque()) {
            String link = uri.getEncodedSchemeSpecificPart();

            // Some add the parameters with no ?: vnd.youtube:8kKDjRmHp0g&t=30
            if (!link.contains("?")) {
                link = link.replaceFirst("&", "?");
            }

            uri = Uri.parse(VND_SCHEME + "://" + link);
        }

        return uri;
    }

    private static long parseTimeStr(String time) {
        if (time == null) {
            return -1;
        }

        Matcher matcher = timePattern.matcher(time);

        if (!matcher.matches()) {
            return -1;
        }

        String strValue = matcher.group(1);
        String unit = matcher.group(2);

        long multiplier = 1;

        if (unit != null && !unit.isEmpty()) {
            switch (unit.toLowerCase()) {
                case "s":
                    multiplier = 1000;
                    break;
                case "m":
                    multiplier = 60 * 1000;
                    break;
                case "h":
                    multiplier = 60 * 60 * 1000;
                    break;
                default:
                    return -1;
            }
        } else {
            // Assume seconds if no unit is present
            multiplier = 1000;
        }

        try {
            return multiplier * Long.parseLong(strValue);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Add the video to the playback queue instead of interrupting what is playing.<br/>
     * Example: am start -a android.intent.action.VIEW -d 'https://youtu.be/VIDEO_ID' --ez add_to_queue true
     */
    public static boolean isAddToQueueIntent(Intent intent) {
        return intent != null && (intent.getBooleanExtra(ADD_TO_QUEUE_INTENT, false)
                || "true".equals(intent.getStringExtra(ADD_TO_QUEUE_INTENT)));
    }

    public static boolean isIncognitoIntent(Intent intent) {
        return intent != null && intent.getBooleanExtra(INCOGNITO_INTENT, false);
    }

    public static boolean isATVIntent(Intent intent) {
        return intent != null && intent.getBooleanExtra(GlobalConstants.ATV_INTENT, false);
    }

    /**
     * @return the account whose home screen channel it comes from (see HomeScreenPlaylistsData.getAccountId), null for any other intent
     */
    @Nullable
    public static String extractATVAccountId(Intent intent) {
        return isATVIntent(intent) ? intent.getStringExtra(AppUtil.ATV_ACCOUNT_ID) : null;
    }

    /**
     * @return how far the video of a home screen card was watched, as YouTube told it with the card. Null when it isn't told.
     */
    @Nullable
    public static ClipProgress extractATVProgress(Intent intent) {
        CardProgress progress = isATVIntent(intent) ? CardProgress.from(intent) : null;

        return progress != null ? progress.getYouTube() : null;
    }
}
