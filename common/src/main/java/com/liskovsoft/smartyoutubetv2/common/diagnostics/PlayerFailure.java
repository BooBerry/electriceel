package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.Format;
import com.liskovsoft.smartyoutubetv2.common.BuildConfig;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.videoinfo.V2.ClientAttempts.Attempt;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * A player failure and what the app did about it, recorded to {@link PlayerFailureLog}. Built where the failure is handled and
 * recorded once that's done.
 */
public final class PlayerFailure {
    public static final String KIND_ENGINE_ERROR = "engine_error";
    public static final String KIND_FORMAT_ERROR = "format_error";
    public static final String KIND_UNPLAYABLE = "unplayable";
    public static final String KIND_EMPTY_FORMATS = "empty_formats";
    public static final String KIND_STALL = "stall";
    public static final String KIND_TRACK_LOAD_ERROR = "track_load_error";
    public static final String PROTOCOL_DASH = "dash";
    public static final String PROTOCOL_SABR = "sabr";
    public static final String PROTOCOL_DASH_LIVE = "dash_live";
    public static final String PROTOCOL_HLS = "hls";
    public static final String PROTOCOL_URL_LIST = "url_list";
    /**
     * Of an HTTP failure's load (see #http): its track, from the load's track type
     */
    public static final String TRACK_AUDIO = "audio";
    public static final String TRACK_VIDEO = "video";
    /**
     * Subtitles
     */
    public static final String TRACK_TEXT = "text";
    /**
     * Not of a track (e.g. a manifest), or not known
     */
    public static final String TRACK_OTHER = "other";
    /**
     * Of the media servers (see #describeHost)
     */
    public static final String DOMAIN_MEDIA = "googlevideo.com";
    /**
     * The domains a server's name is told by (see #describeHost)
     */
    private static final String[] KNOWN_DOMAINS = {DOMAIN_MEDIA, "youtube.com"};
    private static final String HOST_OTHER = "other";
    private static final int MAX_STACK_FRAMES = 20;
    /**
     * A crash's frames past the root cause's first ones (see #error): the bottom of its stack and the top of the one it was thrown as
     */
    private static final int CRASH_BOTTOM_FRAMES = 8;
    private static final int CRASH_OUTER_FRAMES = 12;
    private static final int MAX_CAUSES = 8;
    /**
     * The player's buffer ends this far before its position at most, by the clock's granularity: farther, it has no media (see #buffered)
     */
    private static final long MAX_BUFFERED_BEHIND_MS = 1_000;
    private final Context mContext;
    private final String mKind;
    private final List<String> mActions = new ArrayList<>();
    private String mVideoId;
    private Boolean mIsLive;
    private Long mPositionMs;
    private Long mDurationMs;
    private Boolean mStartedPlaying;
    /**
     * It happened in a card's preview (the embed player), not the player the user watches (see #embed)
     */
    private boolean mIsEmbed;
    private JSONObject mError;
    private String mErrorClass;
    private String mErrorMessage;
    private JSONObject mPlayability;
    private JSONObject mHttp;
    private Integer mHttpCode;
    // Of a text track's failure, which subtitle file (see #http): part of its signature
    @Nullable
    private String mHttpSubtitles;
    /**
     * Its HTTP failure was a text track's (see #http)
     */
    private boolean mIsHttpText;
    private String mEngineSelected;
    private String mEngineEffective;
    private String mClient;
    private String mProtocol;
    private String mVideoFormat;
    private String mAudioFormat;
    private List<Attempt> mClientAttempts;
    /**
     * What SABR's server made of the video's poToken (see ProtectionStatuses), when it's recorded
     */
    private JSONArray mProtection;
    private JSONObject mFormats;
    /**
     * How it played up to the failure (see FormatAttempts#getPlaying)
     */
    private JSONObject mPlaying;
    private JSONObject mSettings;
    private JSONObject mDetails;
    /**
     * What the player was told and did before it (see PlayerCommands)
     */
    private JSONArray mCommands;
    private long mTs;
    /**
     * Of the process it happened in, -1 when not known (see #withoutState)
     */
    private long mSinceProcessStartMs = -1;
    private boolean mIsStateIncluded = true;
    /**
     * Once: a handler may record it early (e.g. before the app restarts), then in its finally
     */
    private boolean mIsRecorded;

    private PlayerFailure(Context context, String kind) {
        mContext = context.getApplicationContext();
        mKind = kind;
    }

    /**
     * With the network engine chosen and the one in use
     */
    public static PlayerFailure create(Context context, String kind) {
        PlayerFailure failure = createOfApp(context, kind);
        failure.mEngineSelected = Utils.getNetworkEngineId(PlayerTweaksData.instance(context).getPlayerDataSource());
        failure.mCommands = PlayerCommands.snapshot();

        try {
            failure.mEngineEffective = Utils.getEffectiveNetworkEngine(context);
        } catch (RuntimeException e) {
            // Cronet couldn't be checked: the failure is recorded without it
        }

        return failure;
    }

    /**
     * Of the app, not of the player (e.g. a failed update check, see UpdateErrors): without the player's network engine, chosen and in
     * use, nor what the player was told. Telling the engine in use can make Cronet's (see Utils#getEffectiveNetworkEngine), loading
     * its native library on the main thread (see Utils#warmUpNetworkEngine), for a failure its requests weren't made with.
     */
    public static PlayerFailure createOfApp(Context context, String kind) {
        PlayerFailure failure = new PlayerFailure(context, kind);
        failure.mSinceProcessStartMs = VideoStarts.getSinceProcessStartMs();
        Scrubber.update(context);

        try {
            // Before the fix: it may change them (switch the engine, turn the subtitles off…)
            failure.mSettings = DiagnosticsReport.buildPlaybackSettings(context);
        } catch (JSONException | RuntimeException e) {
            // Recorded without them
        }

        return failure;
    }

    public String getKind() {
        return mKind;
    }

    /**
     * Of the video playing, when there's no Video at hand (e.g. a crash)
     */
    public PlayerFailure videoId(@Nullable String videoId) {
        mVideoId = videoId;

        if (videoId != null) {
            updatePlaybackMode(Video.from(videoId));
        }

        return this;
    }

    /**
     * It happened before it's recorded (e.g. an app exit found on the next start)
     */
    public PlayerFailure at(long ts) {
        mTs = ts;

        return this;
    }

    long getTs() {
        return mTs;
    }

    public PlayerFailure video(@Nullable Video video) {
        if (video != null) {
            mVideoId = video.videoId;
            mIsLive = video.isLive;
            updatePlaybackMode(video);
        }

        return this;
    }

    /**
     * The settings are taken before the video is known (see #createOfApp), and a music video may have a playback mode of its own
     */
    private void updatePlaybackMode(Video video) {
        if (mSettings == null) {
            return;
        }

        try {
            mSettings.put("playbackMode", DiagnosticsReport.getPlaybackModeOf(mContext, video));
        } catch (JSONException | RuntimeException e) {
            // Recorded with the other videos' one
        }
    }

    /**
     * In a card's preview, the embed player: the user doesn't see its errors (see ErrorFixerController#runEngineErrorAction, which
     * closes it), and they would read as the player's own (BVNWJ4GF #1–#5: 503s and a 403 on 360p, a preview)
     */
    public PlayerFailure embed(boolean isEmbed) {
        mIsEmbed = isEmbed;

        return this;
    }

    public PlayerFailure playback(long positionMs, long durationMs, boolean startedPlaying) {
        mStartedPlaying = startedPlaying;

        return position(positionMs, durationMs);
    }

    public PlayerFailure position(long positionMs, long durationMs) {
        mPositionMs = positionMs;
        mDurationMs = durationMs;

        return this;
    }

    public PlayerFailure formats(@Nullable FormatItem video, @Nullable FormatItem audio) {
        mVideoFormat = describeVideo(video);
        mAudioFormat = describeAudio(audio);

        return this;
    }

    /**
     * The YouTube client the formats are from and the way they're played (see the PROTOCOL_ constants)
     */
    public PlayerFailure source(@Nullable String client, @Nullable String protocol) {
        mClient = client;
        mProtocol = protocol;

        return this;
    }

    /**
     * @param type see PlayerEventListener.ERROR_TYPE_
     */
    public PlayerFailure engineError(int type, int rendererIndex, @Nullable Throwable error) {
        error(error);

        try {
            mError.put("type", getTypeName(type));
            mError.put("rendererIndex", rendererIndex);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return this;
    }

    public PlayerFailure error(@Nullable Throwable error) {
        mError = new JSONObject();

        if (error == null) {
            return this;
        }

        mErrorClass = error.getClass().getSimpleName();
        mErrorMessage = scrub(error.getMessage());
        JSONArray causes = new JSONArray();
        Throwable root = error;

        for (Throwable cause = error.getCause(); cause != null && cause != root && causes.length() < MAX_CAUSES; cause = cause.getCause()) {
            causes.put(cause.getClass().getSimpleName() + ": " + scrub(cause.getMessage()));
            root = cause;
        }

        JSONArray stack = new JSONArray();
        StackTraceElement[] frames = root.getStackTrace();
        putFrames(stack, frames, 0, MAX_STACK_FRAMES);

        // A crash, how it came where it crashed too: the root cause's first frames may all be a library's (53M2PA8E: OkHttp's call
        // cancelled, not what of the app ran it, nor what threw it to the uncaught exception handler)
        if (AppExits.KIND_CRASH.equals(mKind)) {
            int rest = frames.length - MAX_STACK_FRAMES;

            if (rest > 0) {
                int bottom = Math.min(rest, CRASH_BOTTOM_FRAMES);

                if (rest > bottom) {
                    stack.put("... " + (rest - bottom) + " more");
                }

                putFrames(stack, frames, frames.length - bottom, bottom);
            }

            if (root != error) {
                stack.put("--- thrown as " + error.getClass().getSimpleName());
                putFrames(stack, error.getStackTrace(), 0, CRASH_OUTER_FRAMES);
            }
        }

        try {
            mError.put("class", mErrorClass);
            mError.put("message", mErrorMessage != null ? mErrorMessage : JSONObject.NULL);
            mError.put("causes", causes);
            mError.put("stack", stack);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return this;
    }

    private static void putFrames(JSONArray stack, StackTraceElement[] frames, int from, int count) {
        for (int i = from; i < frames.length && i < from + count; i++) {
            stack.put(frames[i].toString());
        }
    }

    public PlayerFailure playability(@Nullable String status, @Nullable String reason) {
        mPlayability = new JSONObject();

        try {
            mPlayability.put("status", status != null ? status : JSONObject.NULL);
            mPlayability.put("reason", reason != null ? reason : JSONObject.NULL);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return this;
    }

    /**
     * A segment of the track failed with the HTTP code
     *
     * @param track audio, video, text or other (see TrackErrorFixer#trackOf)
     */
    public PlayerFailure http(int code, String track, @Nullable Format failed) {
        return http(code, track, null, failed);
    }

    /**
     * Of a server's name, its domain only: googlevideo.com (the media), youtube.com (e.g. subtitles), else other. Not the server itself:
     * its name says where the user is. Null when not known.
     */
    @Nullable
    public static String describeHost(@Nullable String host) {
        if (host == null || host.isEmpty()) {
            return null;
        }

        String name = host.toLowerCase(Locale.US);

        for (String domain : KNOWN_DOMAINS) {
            if (name.equals(domain) || name.endsWith("." + domain)) {
                return domain;
            }
        }

        return HOST_OTHER;
    }

    /**
     * @param host a media server's name, of another's only its domain (see #describeHost): null when not known
     */
    public PlayerFailure http(int code, String track, @Nullable String host, @Nullable Format failed) {
        return http(code, track, host, failed, null);
    }

    /**
     * @param host a media server's name, of another's only its domain (see #describeHost): null when not known
     * @param subtitles of a text track's failure, the file's languages (see SubtitleLoads#describe), e.g. "en asr to sk": which
     *                  subtitles failed, and whether they were YouTube's translation. Null for another track or when not known.
     */
    public PlayerFailure http(int code, String track, @Nullable String host, @Nullable Format failed, @Nullable String subtitles) {
        mHttp = new JSONObject();
        mHttpCode = code;
        mHttpSubtitles = TRACK_TEXT.equals(track) ? subtitles : null;
        mIsHttpText = TRACK_TEXT.equals(track);

        try {
            mHttp.put("code", code);
            mHttp.put("track", track);
            putOpt(mHttp, "host", host);
            putOpt(mHttp, "format", TRACK_AUDIO.equals(track) ? describeAudio(failed) : TRACK_VIDEO.equals(track) ? describeVideo(failed) :
                    TRACK_TEXT.equals(track) ? subtitles : null);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return this;
    }

    /**
     * Why each YouTube client failed to give the formats (see ClientAttempts)
     */
    public PlayerFailure clientAttempts(@Nullable List<Attempt> attempts) {
        mClientAttempts = attempts;

        return this;
    }

    /**
     * bufferedMs: what the player has past the position, the least of its tracks. Null when it isn't known: with no media (idle, or
     * its source just changed) the player's buffer ends at 0, wherever the video is (Q7VV14QQ #4: -86538164). 0 for one that ends just
     * behind the position: the two are read one after the other.
     */
    public PlayerFailure buffered(long bufferedPositionMs, long positionMs) {
        long aheadMs = bufferedPositionMs - positionMs;

        return detail("bufferedMs", bufferedPositionMs >= 0 && aheadMs > -MAX_BUFFERED_BEHIND_MS ? Math.max(0, aheadMs) : null);
    }

    /**
     * What else tells about it, e.g. the frames dropped
     */
    public PlayerFailure detail(String name, @Nullable Object value) {
        if (mDetails == null) {
            mDetails = new JSONObject();
        }

        try {
            mDetails.put(name, value != null ? value : JSONObject.NULL);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return this;
    }

    /**
     * The detail of the name (see #detail), null when it has none
     */
    @Nullable
    public Object getDetail(String name) {
        return mDetails != null ? mDetails.opt(name) : null;
    }

    /**
     * The HTTP failure as recorded (see #http): code, track, host and format. Null for none.
     */
    @VisibleForTesting
    @Nullable
    public JSONObject getHttp() {
        return mHttp;
    }

    /**
     * Something done about it, e.g. "reload_video", in the order done
     */
    public PlayerFailure action(String action) {
        mActions.add(action);

        return this;
    }

    public List<String> getActions() {
        return mActions;
    }

    /**
     * To the log. Never throws: it's recorded while the failure is being fixed.
     */
    public void record() {
        if (mIsRecorded) {
            return;
        }

        mIsRecorded = true;

        try {
            mFormats = FormatAttempts.snapshot(mContext, mVideoId);
            mPlaying = mIsStateIncluded ? FormatAttempts.getPlaying(mVideoId) : null;
            // Of this process: not of a failure from one before (e.g. an app exit), whose video may be playing again
            mProtection = mIsStateIncluded ? ProtectionStatuses.snapshot(mVideoId) : null;
            PlayerFailureLog.instance(mContext).record(this);
        } catch (RuntimeException e) {
            android.util.Log.e("PlayerFailure", "Can't record: " + e);
        }
    }

    /**
     * Written before it returns (see PlayerFailureLog#recordNow): the app is about to die. Never throws.
     */
    public void recordNow() {
        if (mIsRecorded) {
            return;
        }

        mIsRecorded = true;

        try {
            mFormats = FormatAttempts.snapshot(mContext, mVideoId);
            mPlaying = mIsStateIncluded ? FormatAttempts.getPlaying(mVideoId) : null;
            // Of this process: not of a failure from one before (e.g. an app exit), whose video may be playing again
            mProtection = mIsStateIncluded ? ProtectionStatuses.snapshot(mVideoId) : null;
            PlayerFailureLog.instance(mContext).recordNow(this);
        } catch (RuntimeException e) {
            android.util.Log.e("PlayerFailure", "Can't record: " + e);
        }
    }

    /**
     * Not where the device is at now: e.g. an app exit found on the next start
     */
    public PlayerFailure withoutState() {
        mIsStateIncluded = false;
        // It happened in a process before this one
        mSinceProcessStartMs = -1;
        // This process's: the one that exited told the player nothing of these (e.g. a seek of the video this one started)
        mCommands = null;

        return this;
    }

    /**
     * Built in the background as it's written, a repeat's too (see PlayerFailureLog)
     */
    @Nullable
    PlayerFailureLog.StateSource getStateSource() {
        if (!mIsStateIncluded) {
            return null;
        }

        Context context = mContext;
        long afrSwitchTimeMs = PlayerData.instance(context).getAfrSwitchTimeMs();

        return () -> DeviceCapabilities.buildState(context, afrSwitchTimeMs);
    }

    /**
     * The same failure again: its repeats within a minute are counted, not written (see PlayerFailureLog). On another client it's
     * another: the line of the repeats has the last one's client only, and a round of the clients at the attestation wall read as
     * WEB repeated 8 times, the WEB_SAFARI and MWEB failures between them unseen (EENAQFZF #3). Of subtitles, another file's is another
     * too, unless YouTube limits them all.
     */
    String getSignature() {
        // YouTube's rate limit of the network's subtitles, whatever the video: AE7JK8ER #6-#14, #17 wrote 10 lines of HTTP 429 in 27 min
        // over five videos, the user turning them on again five times on one. And whatever the file, the second subtitles' too: 7R315NP4
        // wrote 28 lines for 12 videos, each video's first and second subtitles apart. The repeats' line tells each (see #getRepeatedOf).
        if (isSubtitleRateLimit()) {
            return mKind + "|subtitles 429";
        }

        // By what the user was told, e.g. "timed out (www.youtube.com)": in one outage R2CZKTF9's Home timed out connecting, then reading,
        // each with its own message, and each was another failure. The repeats' line tells the sections.
        Object told = BrowseErrors.KIND_BROWSE_ERROR.equals(mKind) ? getDetail(BrowseErrors.DETAIL_TOLD) : null;

        if (told instanceof String) {
            return mKind + "|" + told;
        }

        return mKind + "|" + mVideoId + "|" + mClient + "|" + mErrorClass + "|" + toSignatureText(mErrorMessage) + "|" + mHttpCode + "|"
                + mHttpSubtitles;
    }

    /**
     * As a repeat (see #getSignature), what tells it from the others counted with it: of subtitles, the video and the file's languages,
     * e.g. "pfNF2Vqr3l0 hi asr to en"; of a home screen section's error, the section. Null for a failure whose repeats are all alike.
     */
    @Nullable
    String getRepeatedOf() {
        if (isSubtitleRateLimit()) {
            return mHttpSubtitles == null ? mVideoId : mVideoId == null ? mHttpSubtitles : mVideoId + " " + mHttpSubtitles;
        }

        Object section = BrowseErrors.KIND_BROWSE_ERROR.equals(mKind) ? getDetail(BrowseErrors.DETAIL_SECTION) : null;

        return section instanceof String ? (String) section : null;
    }

    /**
     * A subtitle file refused with HTTP 429: its repeats are counted longer, whatever the video (see PlayerFailureLog#getRepeatWindowMs)
     */
    boolean isSubtitleRateLimit() {
        return mIsHttpText && mHttpCode != null && mHttpCode == 429;
    }

    /**
     * Of its HTTP failure (see #http), the server's host, null for none or not known
     */
    @Nullable
    public String getHttpHost() {
        String host = mHttp != null ? mHttp.optString("host", "") : "";

        return host.isEmpty() ? null : host;
    }

    /**
     * Its message as the same failure has it again: no URL query, no numbers. Each request's own (a query's signature, a socket's local
     * port) made every repeat another failure: BWA1P6Z1's outage wrote "Unable to connect to https://r1---…/videoplayback?…" and
     * "failed to connect to www.youtube.com/<ip> (port 443) from /<ip> (port 42916)" once each, 44 lines in 21 minutes.
     */
    @VisibleForTesting
    @Nullable
    static String toSignatureText(@Nullable String message) {
        return message != null ? message.replaceAll("\\?\\S*", "").replaceAll("\\d+", "#") : null;
    }

    JSONObject toJson(long ts, String appVersion, int appVersionCode, int account) {
        JSONObject result = new JSONObject();

        try {
            result.put("ts", ts);
            result.put("time", formatUtc(ts));
            result.put("appVersion", appVersion);
            result.put("appVersionCode", appVersionCode);
            result.put("account", account);
            putOpt(result, "build", BuildConfig.BUILD_ID);

            if (mSinceProcessStartMs >= 0) {
                result.put("sinceProcessStartMs", mSinceProcessStartMs);
            }

            result.put("kind", mKind);
            putOpt(result, "videoId", mVideoId);
            putOpt(result, "live", mIsLive);
            // Only when it is: the player the user watches is most of them
            putOpt(result, "embed", mIsEmbed ? Boolean.TRUE : null);
            putOpt(result, "positionMs", mPositionMs);
            putOpt(result, "durationMs", mDurationMs);
            putOpt(result, "startedPlaying", mStartedPlaying);
            putOpt(result, "playing", mPlaying);
            putOpt(result, "error", mError);
            putOpt(result, "playability", mPlayability);
            putOpt(result, "http", mHttp);
            putOpt(result, "details", mDetails);

            JSONObject player = new JSONObject();
            putOpt(player, "engineSelected", mEngineSelected);
            putOpt(player, "engineEffective", mEngineEffective);
            putOpt(player, "client", mClient);
            putOpt(player, "protocol", mProtocol);
            putOpt(player, "video", mVideoFormat);
            putOpt(player, "audio", mAudioFormat);

            // Not of the player (see #createOfApp): none
            if (player.length() > 0) {
                result.put("player", player);
            }
            putOpt(result, "formats", mFormats);
            putOpt(result, "settings", mSettings);

            if (mClientAttempts != null && !mClientAttempts.isEmpty()) {
                JSONArray attempts = new JSONArray();

                for (Attempt attempt : mClientAttempts) {
                    JSONObject item = new JSONObject();
                    item.put("client", attempt.client);
                    item.put("result", attempt.result);
                    putOpt(item, "status", attempt.status);
                    putOpt(item, "reason", attempt.reason);
                    putOpt(item, "error", scrub(attempt.error));
                    // It couldn't connect, e.g. "refused": the network's, not the client's
                    putOpt(item, "connectionError", attempt.connectionError);
                    // Refused for the viewer's age (see ErrorFixerController#getLastingCause, age_gated_*): which client said so. Of
                    // 21ex9zU6iWg, ten clients said it isn't available in the country and WEB_EMBED that it's age-restricted, and the
                    // record didn't tell where the age gate came from.
                    putOpt(item, "ageGated", attempt.ageGated ? true : null);
                    // Not played in the request's country (see ErrorFixerController#getLastingCause, region_blocked_*, and
                    // age_gated_region_blocked_* when both): which client's answer said so
                    putOpt(item, "regionBlocked", attempt.regionBlocked ? true : null);
                    // Its request went with the account, the TV sign-in's or a VR client's own: a sign-in asked for then isn't a bot
                    // check of a session without one
                    putOpt(item, "signedIn", attempt.signedIn ? true : null);
                    attempts.put(item);
                }

                result.put("clientAttempts", attempts);
            }

            putOpt(result, "protection", mProtection);
            putOpt(result, "commands", mCommands);

            result.put("actions", new JSONArray(mActions));
            result.put("repeats", 0);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    /**
     * E.g. 2026-10-23T07:31:53.013Z
     */
    private static String formatUtc(long ms) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));

        return format.format(new Date(ms));
    }

    private static void putOpt(JSONObject json, String name, @Nullable Object value) throws JSONException {
        if (value != null) {
            json.put(name, value);
        }
    }

    private static String getTypeName(int type) {
        switch (type) {
            case PlayerEventListener.ERROR_TYPE_SOURCE:
                return "SOURCE";
            case PlayerEventListener.ERROR_TYPE_RENDERER:
                return "RENDERER";
            case PlayerEventListener.ERROR_TYPE_UNEXPECTED:
                return "UNEXPECTED";
            default:
                return "TYPE_" + type;
        }
    }

    /**
     * A URL keeps its host and path, its query is left out
     */
    @Nullable
    static String scrub(@Nullable String text) {
        return Scrubber.scrub(text);
    }

    /**
     * E.g. "1920x1080 vp09 30fps", "3840x2160 vp09 hdr 60fps": YouTube's HDR (see TrackSelectorUtil#isHdrFormat), whose codec
     * reads as the SDR one's (vp09, av01)
     */
    @Nullable
    static String describeVideo(@Nullable FormatItem item) {
        if (item == null) {
            return null;
        }

        Format format = item.getTrack() != null ? item.getTrack().format : null;

        if (format != null) {
            return describeVideo(format);
        }

        return item.getWidth() > 0 && item.getHeight() > 0 ? item.getWidth() + "x" + item.getHeight() : null;
    }

    @Nullable
    static String describeVideo(@Nullable Format format) {
        // E.g. the settings' auto
        if (format == null || (format.width <= 0 && format.height <= 0 && format.codecs == null && format.sampleMimeType == null)) {
            return null;
        }

        String size = format.width > 0 && format.height > 0 ? format.width + "x" + format.height + " " : "";
        String fps = format.frameRate > 0 ? " " + Math.round(format.frameRate) + "fps" : "";
        String hdr = TrackSelectorUtil.isHdrFormat(format) ? " hdr" : "";

        return size + getCodec(format) + hdr + fps;
    }

    /**
     * E.g. "opus 160k"
     */
    @Nullable
    static String describeAudio(@Nullable FormatItem item) {
        return item != null && item.getTrack() != null ? describeAudio(item.getTrack().format) : null;
    }

    @Nullable
    private static String describeAudio(@Nullable Format format) {
        // E.g. the settings' auto
        if (format == null || (format.codecs == null && format.sampleMimeType == null)) {
            return null;
        }

        return format.bitrate > 0 ? getCodec(format) + " " + format.bitrate / 1000 + "k" : getCodec(format);
    }

    /**
     * E.g. vp09 of vp09.00.40.08
     */
    private static String getCodec(Format format) {
        String codecs = format.codecs != null ? format.codecs : format.sampleMimeType;

        if (codecs == null) {
            return "unknown";
        }

        int end = codecs.indexOf('.');

        return end > 0 ? codecs.substring(0, end) : codecs;
    }
}
