package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.RendererReadiness;
import com.google.android.exoplayer2.StartPlaybackCheck;
import com.google.android.exoplayer2.mediacodec.CodecInitTimes;
import com.google.android.exoplayer2.source.sabr.DefaultSabrChunkSource;
import com.google.android.exoplayer2.source.sabr.SabrHeldStart;
import com.google.android.exoplayer2.source.sabr.parser.SabrStream;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.cronet.CronetManager;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.LiveStartBuffer;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.liskovsoft.youtubeapi.videoinfo.V2.FetchStages;
import com.liskovsoft.youtubeapi.videoinfo.V2.WarmUps;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Times each video started, from the user's action to the video playing: when a frame is shown and the playback runs. Each start is
 * recorded (see VideoStartLog), logged as a graph (see StartGraphText) and shown when the user wants it (see VideoStartController),
 * with where its time went: the player screen, the formats fetched (each stage of the fetch, see FetchStages), the source opened,
 * the buffering… Used on the main thread.
 */
public final class VideoStarts {
    private static final String TAG = VideoStarts.class.getSimpleName();
    /**
     * Of the graphs logged, for adb users: adb logcat -s VideoStart
     */
    static final String LOG_TAG = "VideoStart";
    /**
     * Not playing by then, the start is late: ready and paused, it's recorded as paused (see #giveUp); otherwise it's timed on, till
     * it plays, is left, or MAX_RECORDED_MS
     */
    static final long MAX_START_MS = 15_000;
    /**
     * Not playing by then, the start is given up and recorded as it is (see VideoStart#OUTCOME_GAVE_UP). Given up at 15 s, a start's
     * record stopped there though the video went on to play: 97Z1YWD3's start 92 was ready ~26 s after the click, its last ~11 s not
     * recorded, and R71TW3F4's oKgDcmHScsM (gave_up) played 0.7 s after. A player's first preprocess takes 22-27 s on a slow box
     * (H5B64KBE, Y1D66CNW); past a minute the user has most likely gone.
     */
    static final long MAX_RECORDED_MS = 60_000;
    /**
     * Ready and paused past its 15 s: paused from then if it still is this long after (see #onPlayerState). The app pauses too: auto
     * frame rate holds the playback for the display's mode switch, and its pause setting goes up to 15 s (see AutoFrameRateController).
     */
    static final long LATE_PAUSED_MS = 16_000;
    /**
     * A start that never played is recorded when it ran this long: one left sooner was skipped by the user (e.g. pressing next
     * twice), not stuck. One found unplayable is recorded however soon.
     */
    static final long MIN_ABANDONED_MS = 2_000;
    /**
     * A link processed this long after the process started didn't start it (something else did, e.g. a service)
     */
    static final long MAX_COLD_START_MS = 30_000;
    static final String STAGE_APP_START = "app start";
    /**
     * Of a cold start's "app start" (see #addAppStartParts): the process's start till the Application's onCreate reached the diagnostics
     * (the system's part: the process forked and bound, its content providers made), from there to the process's first component (the
     * rest of the onCreate and the component's own start, its detail which component), and from that to the video's start
     */
    static final String STAGE_BEFORE_APPLICATION = "before the application";
    static final String STAGE_FIRST_COMPONENT = "to the first component";
    static final String STAGE_TO_VIDEO = "to the video";
    /**
     * A moment at the start of a reload that played after one gave up (see onReload): how many reloads it took, and since when
     */
    static final String STAGE_RECOVERY = "recovery";
    /**
     * A reload this long after a start that gave up isn't its recovery any more
     */
    static final long MAX_RECOVERY_MS = 10 * 60 * 1_000;
    static final String STAGE_PLAYER_SCREEN = "player screen";
    /**
     * The player's screen was behind another and came back (see onViewPaused), as one row from when it went
     */
    static final String STAGE_SCREEN_BEHIND = "screen behind";
    /**
     * Behind another screen this long, the start was left (see onViewPaused)
     */
    static final long VIEW_PAUSED_MS = 5_000;
    static final String STAGE_ENGINE_RESTART = "engine restart";
    /**
     * A moment at the start of an engine restart the user's keys put off (see VideoLoaderController#deferRestartForKeys), its detail how
     * long: a key press cancelled the error fixer's restart, and nothing said so (TZGYENAR #2, D5ZZKPFW #1 and #3, GJ60PAC4 #2,
     * EQ82C19S #1)
     */
    static final String STAGE_RESTART_PUT_OFF = "restart put off";
    /**
     * Of an engine restart: the player released, then the next one built (see #onEngineReleaseEnded)
     */
    static final String STAGE_ENGINE_RELEASE = "release";
    static final String STAGE_ENGINE_BUILD = "build";
    static final String STAGE_FORMATS = "formats";
    static final String STAGE_QUEUE = "queue";
    /**
     * A wait this long for the fetch to begin says what the threads were busy with (see #getQueueDetail)
     */
    private static final long QUEUE_LOAD_MS = 500;
    static final String STAGE_TO_PLAYER = "to the player";
    static final String STAGE_OPEN = "open";
    /**
     * Steps of the open stage, on the main thread (see timeOpenStep): the controllers' handling of the formats, the build of the
     * media source, and the controllers' handling of the source change, each of those that takes long
     */
    public static final String STAGE_CENSORED_WORDS = "censored words";
    public static final String STAGE_END_SCREEN = "end screen";
    public static final String STAGE_MEDIA_SOURCE = "media source";
    public static final String STAGE_SOURCE_CHANGED = "source changed";
    public static final String STAGE_CONTROLLER = "controller";
    /**
     * A step inside another (e.g. a controller's part of the source change) shorter than this isn't a stage of its own: some twenty
     * controllers take ~0 ms each
     */
    private static final long MIN_INNER_STEP_MS = 2;
    static final String STAGE_BUFFERING = "buffering";
    static final String STAGE_FIRST_VIDEO_CHUNK = "first video chunk";
    static final String STAGE_FIRST_AUDIO_CHUNK = "first audio chunk";
    static final String STAGE_VIDEO_INIT_CHUNK = "video init chunk";
    static final String STAGE_AUDIO_INIT_CHUNK = "audio init chunk";
    static final String STAGE_LOADING_HELD = "loading held";
    /**
     * What an edge was made to cache, and the responses asked for ahead, beside the player's own requests (see AheadRequests)
     */
    static final String STAGE_CACHE_WARMER = "cache warmer";
    static final String STAGE_ASKED_AHEAD = "asked ahead";
    /**
     * A new connection of the player, its detail the load that made it first, e.g. "video init chunk" (see Connections)
     */
    static final String STAGE_CONNECT = "connect";
    /**
     * A request of the player, from being sent to the first byte of its answer, its detail the load it's of (see Connections)
     */
    static final String STAGE_RESPONSE = "response";
    /**
     * A request of the player on an engine other than OkHttp, from being made to its answer's headers, connect included (see
     * Connections#timeOpenings)
     */
    static final String STAGE_OPENING = "opening";
    /**
     * The wait SABR's server asked for, from when it said so (see ServerBackoffs)
     */
    static final String STAGE_SERVER_BACKOFF = "server backoff";
    /**
     * More waits of SABR's server than rows are shown for, as one: from the first told to the end of the last, its detail how many,
     * and the first and last asked (see ServerBackoffs)
     */
    static final String STAGE_SERVER_HOLD = "server hold";
    /**
     * A SABR request whose first try didn't answer in time, from it to the one sent again, its detail why and where (see InitResends)
     */
    static final String STAGE_SENT_AGAIN = "sent again";
    /**
     * A live stream at its head: its request for the next segment got none, and the next one waits, from then for as long (see
     * LiveHeadWaits)
     */
    static final String STAGE_LIVE_HEAD = "live head";
    /**
     * What SABR's server made of the poToken when it said so, a moment: the first, then each change (see ProtectionStatuses)
     */
    static final String STAGE_PROTECTION = "protection";
    /**
     * A load of the player that failed, from when it was asked for, its detail the load and why, e.g. "video chunk, timed out" (see
     * LoadErrors): the player tries it again after a wait
     */
    static final String STAGE_LOAD_ERROR = "load error";
    /**
     * A load of the player cancelled while it started (e.g. by a seek), from when it was asked for, its detail the load and the bytes
     * it got, e.g. "video chunk, 36 KB" (see #onLoadCanceled)
     */
    static final String STAGE_LOAD_CANCELLED = "load cancelled";
    /**
     * Of a start: a seek cancels a load of each track at most (see MAX_SEEKS)
     */
    static final int MAX_CANCELLED_LOADS = 20;
    /**
     * What the player did that cancels its loads, told on a cancelled load's row when it came within CANCELLER_MS before (see
     * #onLoadCanceller): a seek, another format selected, a source prepared (the one before's loads go), the player stopped
     */
    public static final String CANCELLED_BY_SEEK = "seek";
    public static final String CANCELLED_BY_SELECTION = "format selected";
    public static final String CANCELLED_BY_SOURCE = "source prepared";
    public static final String CANCELLED_BY_STOP = "player stopped";
    @VisibleForTesting
    static final long CANCELLER_MS = 1_000;
    /**
     * A moment of the formats stage: the formats the player got were made before this start's fetch began (e.g. cached, or the ones a
     * reload took), its detail how long before, e.g. "made 11h36m ago" (see #onFormats)
     */
    static final String STAGE_REUSED = "reused";
    /**
     * Made this much before the fetch began, formats are another fetch's
     */
    private static final long REUSED_MIN_MS = 1_000;
    /**
     * The first segments of a start, by kind: each its own row
     */
    private static final String[] CHUNK_STAGES = {STAGE_VIDEO_INIT_CHUNK, STAGE_AUDIO_INIT_CHUNK, STAGE_FIRST_VIDEO_CHUNK,
            STAGE_FIRST_AUDIO_CHUNK};
    static final String STAGE_VIDEO_INIT_AGAIN = "video init chunk again";
    static final String STAGE_AUDIO_INIT_AGAIN = "audio init chunk again";
    /**
     * The init segments' loads after the first one, by track (as CHUNK_STAGES' first two), as one row: from the first of them to the
     * end of the last, its detail how many and their bytes, e.g. "57 more, 9 KB". SABR asks again when an init request's answer had
     * no init segment (e.g. the server held the stream, KKSJMSQX: 0 KB, then seconds with no row), or the format changed.
     */
    private static final String[] INIT_AGAIN_STAGES = {STAGE_VIDEO_INIT_AGAIN, STAGE_AUDIO_INIT_AGAIN};
    static final String STAGE_MORE_VIDEO_CHUNKS = "more video chunks";
    static final String STAGE_MORE_AUDIO_CHUNKS = "more audio chunks";
    /**
     * The media segments loaded after the first one, by track (as CHUNK_STAGES' last two), as one row: from the first of them to the
     * end of the last, its detail how many and their bytes, e.g. "5, 12.3 MB". Of a start that didn't play at its first frame (see
     * AFTER_FRAME_MIN_MS): what the player went on loading while it waited, e.g. the audio asked for again after a seek back. The one
     * still loading is a row of its own, e.g. "still loading, answered in 120 ms, 345 KB so far (rr3---sn-ixh7rn76.googlevideo.com)":
     * JR8FJB4K ceO-5C3hmog waited 4.8 s for the video's second one, and nothing told of which server, nor how it answered.
     */
    private static final String[] MORE_CHUNK_STAGES = {STAGE_MORE_VIDEO_CHUNKS, STAGE_MORE_AUDIO_CHUNKS};
    /**
     * A renderer that couldn't play from where it was after the start's first frame, till it could (see RendererWaits): the player is
     * ready only once the video's and the audio's both can
     */
    static final String STAGE_VIDEO_NOT_READY = "video not ready";
    static final String STAGE_AUDIO_NOT_READY = "audio not ready";
    /**
     * Played this long after its first frame, a start has rows for what it waited on meanwhile (see MORE_CHUNK_STAGES and
     * STAGE_AUDIO_NOT_READY). The frame was shown at 1226 ms and it played at 2882 ms, with 30.8 s buffered and no row between
     * (6EZTNXBF): sooner, the two are one moment.
     */
    static final long AFTER_FRAME_MIN_MS = 200;
    static final String STAGE_VIDEO_DECODER = "video decoder";
    /**
     * A moment of a start whose video decoder wasn't made for it (no STAGE_VIDEO_DECODER row): the one of the video before was kept
     * (see ExoPlayerController), or the source's own was reused. When the decoder the player had was given the start's format (see
     * #onVideoFormat), with its name: told with the first frame only, a kept decoder that showed none left no row (YB67TAES #3: a
     * reload's kept AV1 decoder took 16 buffers and showed nothing for 10 s). At the first frame when that wasn't told.
     */
    static final String STAGE_DECODER_KEPT = "video decoder kept";
    /**
     * A start recorded with no frame says its decoder was kept only this long after the decoder was given the format: one that can't
     * take the format after all (e.g. a size past what it was made for) is replaced, and the new one is told only once it's made,
     * 0.56-1.9 s on a slow box (see #onDecoder). Sooner, a start left while its decoder was being made read as one whose kept decoder
     * showed nothing.
     */
    static final long KEPT_NO_FRAME_MIN_MS = 2_000;
    /**
     * From the start (or the end of what it began with) to when its formats were first asked for (see #onFetch), with the player up:
     * what the app did first (e.g. leaving the video before), a time no other stage has. YB67TAES 03:46:19: a suggestion's 2963 ms
     * start had 1178 ms before its fetch began, with no row.
     */
    static final String STAGE_BEFORE_FORMATS = "before the formats";
    /**
     * Shorter, the time before the formats were asked for isn't told
     */
    static final long BEFORE_FORMATS_MIN_MS = 100;
    /**
     * The frames decoded only to reach where the video starts (e.g. a resume's position), from the keyframe before it, till its first
     * frame: from the first of them (see DebugInfoMediaCodecVideoRenderer#getSkippedToPosition). Of a resume that went back to its
     * keyframe with frames decoded on the way, till it went back (see #onKeyframeGoneBack).
     */
    static final String STAGE_TO_POSITION = "to the position";
    /**
     * From when the video decoder was there with its first chunk loaded to the first frame it gave, one on the way to the position
     * included: told when it's FIRST_OUTPUT_MIN_MS or more. A gap no other row covered: 0.5-3.2 s of eleven AV1 starts on Fire TV sticks,
     * an Amlogic box and an Onn (QWCHB5R3, 9V77788Y, 4XSMHQTK, TMGWMHG0), 5.0 s of BPD3603V's QmFlDaVlP1w, 1.1 s of FY4E2RGY's
     * D3QHKyYvH_8 after it went back to its keyframe.
     */
    static final String STAGE_FIRST_OUTPUT = "first output";
    @VisibleForTesting
    static final long FIRST_OUTPUT_MIN_MS = 300;
    /**
     * What a resume made of the keyframe before its position (see #onKeyframeResume), after the frames on its "to the position" row.
     * Told only to the log, a resume that decoded 72 4K frames in 1084 ms, not gone back to its keyframe, didn't say why (WVE7ZKDD
     * 11-24 22:43:55).
     */
    public static final String KEYFRAME_GONE_BACK = "gone back to the keyframe";
    /**
     * Why a re-check went back: the video wasn't loaded to the position (see ExoPlayerController#isKeyframeWorthGoingBack)
     */
    public static final String KEYFRAME_MEDIA_SHORT = "its video not loaded to the position";
    public static final String KEYFRAME_DECODER_THERE = "decoder there already";
    public static final String KEYFRAME_AUDIO_LOADING = "audio still loading";
    public static final String KEYFRAME_OTHER_POSITION = "decoded to another position";
    public static final String KEYFRAME_NOT_WORTH_IT = "not worth going back";
    /**
     * Before a decision made again once the audio came in (see KEYFRAME_AUDIO_LOADING)
     */
    static final String KEYFRAME_AFTER_AUDIO = "after the audio";
    /**
     * Before a decision made again once the time told left was up (see #describeKeyframeRecheck)
     */
    static final String KEYFRAME_RECHECKED = "re-checked";
    /**
     * A moment: a tunneled decoder was given the first sample since the start was sent to a position, the keyframe before it (see
     * #onTunneledKeyframe). Its detail how far before the position that keyframe is, and what a resume made of it. A tunneled decoder
     * shows the frames itself, so a start has no "to the position" row, and the distance was told only with a freeze (3ZDV41CQ #1:
     * tunneledKeyframeBehindMs 4474, the picture still 2.5 s).
     */
    static final String STAGE_TUNNELED_KEYFRAME = "tunneled keyframe";
    /**
     * Of a start: a resume tells its keyframe, once more when its audio came in, and the one it went back to
     */
    static final int MAX_TUNNELED_KEYFRAMES = 4;
    static final String STAGE_MODE_SWITCH = "display mode switch";
    /**
     * The playback held by auto frame rate's pause setting (see AutoFrameRateController#savePlayback), till it was let go: starts with
     * their first frame up and a full buffer played seconds later, no row said why (6PYNS53T, 1P5GQ87Z, G58H8T4Y)
     */
    static final String STAGE_AFR_PAUSE = "afr pause";
    /**
     * Its first frame up and not playing: what the player's last check of whether to start said while it waited (see StartPlaybackCheck),
     * from the first frame to the play. AX3FKJJ1 12-06 07:27 and 08:12 waited 2.7-2.8 s with their first frame up and no "not ready"
     * row, as RFH1606Q mJMDps9ubhE with 33 s buffered, and nothing said what the check was given.
     */
    static final String STAGE_START_CHECK = "start check";
    /**
     * Its first frame up and not playing while a subtitle file loads, from the first look that saw it to the last (see #pollStartCheck):
     * the player's buffered time is its shortest track's, and the start waits for the subtitles that are on. TMGWMHG0 ZC2y_Ac2Ke0: "no
     * start: buffered 0.00 s" for 5.8 s with 110 s of video in, most likely for them, and no row said so.
     */
    static final String STAGE_SUBTITLES_LOADING = "subtitles loading";
    /**
     * Each subtitle file's load, from its request till it came or was cancelled, e.g. "12 KB (www.youtube.com)", "still loading",
     * "cancelled, 0 KB (www.youtube.com)"; one that failed is a load error's row (see LoadErrors). RR8299Q4: four starts waited 4.8-6.4 s
     * with their picture up for the subtitles, and nothing told how that request ended, nor whether another was made.
     */
    static final String STAGE_SUBTITLE_FILE = "subtitle file";
    /**
     * A manifest's load, with how long it waited for its bytes and how long it took to parse, e.g. "4812 KB, read 9.1 s, parsed 3.2 s
     * (manifest.googlevideo.com)" (TSXEVZD3, see LoadsInFlight#describe)
     */
    static final String STAGE_MANIFEST = "manifest";
    /**
     * Of a start, rows of each of the two: a live stream's playlists are loaded again and again
     */
    static final int MAX_FILE_LOADS = 6;
    /**
     * While a start waits after its first frame, the player's check is looked at this often (see #pollStartCheck)
     */
    private static final long START_CHECK_POLL_MS = 250;
    /**
     * Played this long after the user's action or more, a start says the state of the memory too, as one that never played does (see
     * #build): 4S30S8TQ's heap of 229-246 MB (16-50 MB on the same box before) couldn't be dated, and its starts were slow
     */
    static final long STATE_PLAYED_MIN_MS = 5_000;
    static final String STAGE_FIRST_FRAME = "first frame";
    /**
     * A moment: the playback was sent elsewhere while it started, its detail where to (see #onSeek)
     */
    static final String STAGE_SEEK = "seek";
    /**
     * A moment of the formats: a live stream's, "live" or "ended" (see #onLiveState), a live one's with its DVR when off and its
     * latency class, e.g. "live, DVR off, latency low" (see #describeLiveState)
     */
    static final String STAGE_LIVE_STATE = "live state";
    /**
     * What a live stream's latency class has before its name, e.g. MDE_STREAM_OPTIMIZATIONS_RENDERER_LATENCY_LOW (see
     * #describeLatencyClass)
     */
    private static final String LATENCY_CLASS_MARK = "LATENCY_";
    /**
     * A moment of the formats: why they came from another client than the order's first (see #onClientReason)
     */
    static final String STAGE_CLIENT_REASON = "client reason";
    /**
     * A moment: the video starts no higher than a lowering for the line's speed went to a short while before (see #onLineCap)
     */
    static final String STAGE_LINE_CAP = "line cap";
    /**
     * A notice the user was shown as the video started, e.g. "poToken: TLS failed (www.google.com)" (see #onNotice): a moment
     */
    static final String STAGE_NOTICE = "notice";
    /**
     * Moments: the user paused or played while it started, "not ready" when the player wasn't (see #onPlayerState)
     */
    static final String STAGE_PAUSE = "pause";
    static final String STAGE_PLAY = "play";
    /**
     * Of a start: a user pausing and playing again and again isn't a row each
     */
    static final int MAX_PLAY_PAUSES = 10;
    /**
     * Of a start: a user scrubbing past it isn't a row each
     */
    static final int MAX_SEEKS = 10;
    /**
     * A moment: the start played from elsewhere than its last seek sent it, its detail where from (see #onPlaying). KR3PR5X5 #1: sent to
     * 22:18, it played from 22:10.4, its audio from before the position, and the picture stood at 22:17.5 for 7.6 s till the clock got
     * there; only the commands' "ready at 22:10.0" told.
     */
    static final String STAGE_POSITION_MOVED = "position moved";
    /**
     * A moment: the player ended or went idle before the start played, so it loads nothing more till it's sent elsewhere (see
     * #onPlayerStopped)
     */
    static final String STAGE_PLAYER_STATE = "player state";
    static final int MAX_PLAYER_STOPS = 5;
    /**
     * The playback thread stood still, its detail in what (see PlaybackThreadHolds#take)
     */
    static final String STAGE_PLAYBACK_THREAD = "playback thread held";
    /**
     * Played this far or more from where its seek sent it, a start says so (see STAGE_POSITION_MOVED): a keyframe re-seek is a seek of
     * its own, a resume's catch-up starts at its position
     */
    static final long POSITION_MOVED_MIN_MS = 1_000;
    /**
     * A moment, when the player played: the main thread heard of it this much later, its detail how much, e.g. "1.3 s later" (see
     * StartPlaybackCheck#getPlayingSinceMs). The start ends then, or at its first frame when that's told later. 6AMXMC39 3kgbzavVRiY:
     * "played from 0:01.2, 1.3 s after the seek's 0:00.0" at 3.3 s, where nothing was skipped: it had played from 0:00 since 2.1 s.
     */
    static final String STAGE_TOLD_LATE = "playing told late";
    static final long TOLD_LATE_MIN_MS = 200;
    /**
     * How a mode switch the playback waited for ended (see onModeSwitchEnd)
     */
    public static final String MODE_SWITCH_REPORTED = "reported";
    public static final String MODE_SWITCH_TIMED_OUT = "timed out";
    /**
     * Made by the system for the surface's frame rate before the app asked for it (see AutoFrameRateController#onSystemSwitchMade)
     */
    public static final String MODE_SWITCH_BY_SYSTEM = "made by the system";
    /**
     * The display went to another mode than the one asked for (see AutoFrameRateController#onOtherModeMade)
     */
    public static final String MODE_SWITCH_OTHER = "another mode made";
    private static final int MAX_MODE_REPORTS = 3;
    private static final String APP_PACKAGE = "com.liskovsoft.smartyoutubetv2.";
    /**
     * The methods that pass a seek on to the player (see describeSeekCaller): not what made it
     */
    private static final java.util.Set<String> SEEK_PASS_THROUGHS = new java.util.HashSet<>(java.util.Arrays.asList(
            "setPositionMs", "setResumePositionMs", "seekTo", "onSeek", "run", "handleMessage", "dispatchMessage", "dispatchSeekTo"));
    /**
     * The methods that pass a play or a pause on to the player (see describeCommandCaller): not what told it
     */
    private static final java.util.Set<String> COMMAND_PASS_THROUGHS = new java.util.HashSet<>(java.util.Arrays.asList(
            "setPlayWhenReady", "setPlay", "setPlayEnabled", "run", "handleMessage", "dispatchMessage"));
    /**
     * The player's controls (Leanback's glue), whose methods tell a skip's pause from the user's (see #describeControlsCaller)
     */
    private static final String CONTROLS_PACKAGE = "androidx.leanback.media.";
    /**
     * As COMMAND_PASS_THROUGHS, of the controls' plays and pauses
     */
    private static final java.util.Set<String> CONTROLS_PASS_THROUGHS = new java.util.HashSet<>(java.util.Arrays.asList(
            "dispatchSetPlayWhenReady", "setPlayWhenReady", "play", "pause", "togglePlayback", "run", "handleMessage", "dispatchMessage"));
    /**
     * The whole of a fetch (see FetchStages#open): its stages are shown, not it
     */
    private static final String FETCH = "fetch";
    private static final String DETAIL_RETRY = "retry";
    /**
     * Of the formats stage whose fetch failed (see onFormatsFailed)
     */
    static final String DETAIL_FAILED = "failed";
    /**
     * Of a segment not loaded whole when the video played
     */
    private static final String DETAIL_LOADING = "still loading";
    /**
     * Of a stage that hadn't ended when the start was looked at or given up
     */
    static final String DETAIL_GOING = "still going";
    /**
     * logcat cuts an entry at about 4 KB
     */
    private static final int MAX_LOG_ENTRY = 3_000;
    @VisibleForTesting
    static Clock sClock = SystemClock::elapsedRealtime;
    @VisibleForTesting
    static Clock sWallClock = System::currentTimeMillis;
    /**
     * In the clock's time
     */
    @VisibleForTesting
    static Clock sProcessStart = Process::getStartElapsedRealtime;
    /**
     * What last cancelled the player's loads, and when on sClock (see #onLoadCanceller). Under CANCELLER_LOCK.
     */
    private static final Object CANCELLER_LOCK = new Object();
    @Nullable
    private static String sCanceller;
    private static long sCancellerMs = -1;
    @VisibleForTesting
    static FetchStageSource sFetchStages = new FetchStageSource() {
        @Override
        public List<FetchStages.Stage> take(String videoId) {
            return FetchStages.take(videoId);
        }

        @Override
        public List<FetchStages.Stage> peek(String videoId) {
            return FetchStages.peek(videoId);
        }
    };
    @VisibleForTesting
    static Scheduler sScheduler = new HandlerScheduler();
    /**
     * A start not playing 15 s after the user's action is late, then given up a minute after it, even when nothing happens any more
     * (e.g. a request hangs)
     */
    private static final Runnable sGiveUp = VideoStarts::giveUp;
    @VisibleForTesting
    static final Runnable sLeaveBehind = VideoStarts::leaveBehind;
    /**
     * The network engine the player uses (see Utils#getEffectiveNetworkEngine)
     */
    @VisibleForTesting
    static EngineSource sEngine = VideoStarts::getEffectiveEngine;
    @VisibleForTesting
    static LoadHoldSource sLoadHolds = LoadHolds::take;
    @VisibleForTesting
    static LoadHoldSource sConnections = Connections::take;
    @VisibleForTesting
    static LoadHoldSource sBackoffs = ServerBackoffs::take;
    @VisibleForTesting
    static LoadHoldSource sLiveHeadWaits = LiveHeadWaits::take;
    /**
     * The times the playback thread stood still (see PlaybackThreadHolds)
     */
    @VisibleForTesting
    static LoadHoldSource sThreadHolds = PlaybackThreadHolds::take;
    @VisibleForTesting
    static LoadHoldSource sInitResends = InitResends::take;
    @VisibleForTesting
    static ProtectionSource sProtection = ProtectionStatuses::take;
    @VisibleForTesting
    static LoadHoldSource sLoadErrors = LoadErrors::take;
    @VisibleForTesting
    static LoadHoldSource sRendererWaits = RendererWaits::take;
    @VisibleForTesting
    static Recorder sRecorder = VideoStarts::save;
    /**
     * Draws the starts' graphs for the log (see #record), one at a time
     */
    private static final Executor sGraphExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "VideoStartGraph");
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.setDaemon(true);
        return thread;
    });
    @VisibleForTesting
    static FramesRecorder sFramesRecorder = VideoStarts::saveFrames;
    /**
     * The playback warm-ups of the run (see WarmUps in MediaServiceCore), for its first start
     */
    @VisibleForTesting
    static WarmUpSource sWarmUps = WarmUps::snapshot;
    /**
     * The starts after the run's first that have its warm-ups too, as they are then: one still going when it was recorded (e.g. a
     * player's first preprocess, still going 95 s on when QJVVSYS7's first start gave up at 15 s) ends in a later one's (see build).
     * At most this many: one that never ends isn't in every start.
     */
    private static final int MAX_WARM_UP_FOLLOW_UPS = 3;
    private static int sWarmUpFollowUps;
    /**
     * Where the device is at, for a start that never played (see DeviceCapabilities#buildStartState)
     */
    @VisibleForTesting
    static StateSource sState = VideoStarts::getState;
    /**
     * Whether the heap holds a lot (see HeapContents#isHigh): a start says where the device is at then too, however it went (see build)
     */
    @VisibleForTesting
    static HeapSource sIsHeapHigh = HeapContents::isHigh;
    /**
     * How the process before this one ended, for the run's first start (see AppExits#describePreviousExit)
     */
    @VisibleForTesting
    static StateSource sPreviousExit = VideoStarts::getPreviousExit;
    /**
     * For a start that's recorded: that it's the first since the app was installed or updated, null when it isn't (see
     * AppUpdates#takeFirstStart)
     */
    @VisibleForTesting
    static StateSource sAfterUpdate = VideoStarts::getAfterUpdate;
    /**
     * The player's last check of whether to start (see StartPlaybackCheck#describe)
     */
    @VisibleForTesting
    static TextSource sStartCheck = StartPlaybackCheck::describe;
    /**
     * Since when the player plays, on its own thread, in the clock's time: -1 for not known (see StartPlaybackCheck#getPlayingSinceMs)
     */
    @VisibleForTesting
    static TimeSource sPlayingSince = StartPlaybackCheck::getPlayingSinceMs;
    /**
     * The create, configure and start times of the last decoder init of a track type (see CodecInitTimes#last)
     */
    @VisibleForTesting
    static CodecInitSource sCodecInit = CodecInitTimes::last;
    /**
     * Told whether a start is going on (see #updateStartInProgress)
     */
    @VisibleForTesting
    static StartProgressSink sStartProgress = VideoStarts::tellStartInProgress;
    /**
     * What sStartProgress was told last
     */
    private static boolean sIsStartInProgressTold;
    /**
     * A start replaces the one going on (see #start): not told in between
     */
    private static boolean sIsReplacing;
    @VisibleForTesting
    static final Runnable sPollStartCheck = VideoStarts::pollStartCheck;
    /**
     * The application's (no activity kept), for the log of the starts
     */
    @SuppressLint("StaticFieldLeak")
    private static Context sContext;
    @Nullable
    private static Listener sListener;
    private static boolean sHasStarted;
    @Nullable
    private static Timer sTimer;
    /**
     * The thread the last fetch of formats runs on, and when it began there (see #onFetchRunning): set on that thread, read on the
     * main one
     */
    @Nullable
    private static volatile FetchThread sFetchThread;
    /**
     * Of a queue still going, the frames of the fetch's thread told (see #describeWait)
     */
    private static final int MAX_WAIT_FRAMES = 3;
    /**
     * The last ones that played, by video, till their first seconds are measured (see #onFrames): when a video starts before the
     * one before is measured, the one before still is. Their time, see VideoStart#ts.
     */
    private static final LinkedHashMap<String, Long> sPlayed = new LinkedHashMap<>();
    private static final int MAX_PLAYED = 4;
    /**
     * The video that played last, till the app loads it again (see #onReload)
     */
    @Nullable
    private static String sReloadableId;
    /**
     * The video whose start gave up (see #abandon), and when that start began: its reloads are timed, only the one that plays recorded,
     * with how many it took (QYZPW0FN: four reloads in an outage left no start, the recovery's time not known). -1 for none.
     */
    @Nullable
    private static String sRecoveryId;
    private static long sRecoveryFromMs = -1;
    private static int sRecoveryReloads;
    /**
     * Of each kind of first segment (see CHUNK_STAGES) since the player was prepared, timed or not (a start is given up after 15 s):
     * it started to load, and it loaded (see #isOneTrackStuck)
     */
    private static final boolean[] sIsChunkStarted = new boolean[CHUNK_STAGES.length];
    private static final boolean[] sIsChunkDone = new boolean[CHUNK_STAGES.length];
    /**
     * Of each kind of first segment (see CHUNK_STAGES) since the player was prepared: when it first started to load, in the clock's time,
     * -1 for not yet (see #isTrackStuck). The first: an init asked for again keeps the time it was first asked at (V6Q9HA5D #3).
     */
    private static final long[] sChunkStartedMs = new long[CHUNK_STAGES.length];
    /**
     * Of each kind of first segment since the player was prepared: when it last loaded, in the clock's time, -1 for not yet (see
     * #getInitLoadedAtMs)
     */
    private static final long[] sChunkDoneMs = new long[CHUNK_STAGES.length];
    /**
     * A first segment that started to load and hasn't loaded is stuck once it's been loading this long (see #isTrackStuck)
     */
    @VisibleForTesting
    static final long MIN_STUCK_LOAD_MS = 3_000;
    /**
     * A byte of a stuck chunk's answer this recent: it reads, it doesn't hang (see #isStuckLoadReading)
     */
    static final long READING_BYTE_MS = 1_000;
    /**
     * Of each of CHUNK_STAGES, its requests' load as LoadsInFlight tells them (see Connections#describeLoad)
     */
    private static final String[] CHUNK_LOADS = {"video " + Connections.LOAD_INIT_CHUNK, "audio " + Connections.LOAD_INIT_CHUNK,
            "video " + Connections.LOAD_CHUNK, "audio " + Connections.LOAD_CHUNK};
    /**
     * When the player was prepared, in the clock's time: a load of the source before is told after it
     */
    private static long sPreparedMs = -1;
    /**
     * Of the open stage's steps running (see timeOpenValue): main thread only
     */
    private static int sOpenStepDepth;

    interface Clock {
        long now();
    }

    /**
     * Where the video starts and what with, at its first frame
     */
    public static final class FirstFrame {
        /**
         * In ms into the video, -1 when not known
         */
        final long positionMs;
        /**
         * E.g. "3840x2160 vp09 60fps"
         */
        @Nullable
        final String video;
        final int videoBitrateKbps;
        /**
         * The frames decoded only to reach the position, and when the first of them was, in the clock's time (-1 for none)
         */
        final int skippedFrames;
        final long skipStartMs;

        @VisibleForTesting
        FirstFrame(long positionMs, @Nullable String video, int videoBitrateKbps, int skippedFrames, long skipStartMs) {
            this.positionMs = positionMs;
            this.video = video;
            this.videoBitrateKbps = videoBitrateKbps;
            this.skippedFrames = skippedFrames;
            this.skipStartMs = skipStartMs;
        }

        /**
         * @param format the video's, null when not known
         * @param skipStartMs {@link SystemClock#elapsedRealtime()} of the first frame skipped, -1 for none
         */
        public static FirstFrame of(long positionMs, @Nullable Format format, int skippedFrames, long skipStartMs) {
            int bitrateKbps = format != null && format.bitrate > 0 ? format.bitrate / 1000 : -1;

            return new FirstFrame(positionMs, PlayerFailure.describeVideo(format), bitrateKbps, skippedFrames, skipStartMs);
        }
    }

    interface EngineSource {
        @Nullable
        String get();
    }

    interface LoadHoldSource {
        List<VideoStart.Stage> take(long fromMs, long toMs);
    }

    interface ProtectionSource {
        List<VideoStart.Stage> take(String videoId, long fromMs, long toMs);
    }

    interface FetchStageSource {
        List<FetchStages.Stage> take(String videoId);

        /**
         * The fetch going on: its stages so far, the ones still going too
         */
        List<FetchStages.Stage> peek(String videoId);
    }

    interface Scheduler {
        void schedule(Runnable task, long delayMs);

        void cancel(Runnable task);
    }

    private static final class HandlerScheduler implements Scheduler {
        private Handler mHandler;

        @Override
        public void schedule(Runnable task, long delayMs) {
            getHandler().postDelayed(task, delayMs);
        }

        @Override
        public void cancel(Runnable task) {
            getHandler().removeCallbacks(task);
        }

        private Handler getHandler() {
            if (mHandler == null) {
                mHandler = new Handler(Looper.getMainLooper());
            }

            return mHandler;
        }
    }

    interface Recorder {
        void record(VideoStart start);
    }

    interface FramesRecorder {
        void record(long ts, JSONObject frames);
    }

    interface WarmUpSource {
        List<WarmUps.Run> get();
    }

    interface StateSource {
        @Nullable
        JSONObject get();
    }

    interface HeapSource {
        boolean isHigh();
    }

    interface TextSource {
        @Nullable
        String get();
    }

    interface TimeSource {
        long get();
    }

    interface CodecInitSource {
        /**
         * @return {createMs, configureMs, startMs}, null for none
         */
        @Nullable
        long[] last(int trackType);
    }

    interface StartProgressSink {
        void set(boolean isInProgress);
    }

    public interface Listener {
        /**
         * The user started a video
         */
        void onStart();

        /**
         * The video plays, or never did and was given up: how long it took, and where the time went (see VideoStart#outcome)
         */
        void onTimed(VideoStart start);
    }

    /**
     * Of the start going on: its stages are kept in the clock's time till it ends
     */
    private static final class Timer {
        final String videoId;
        final String trigger;
        /**
         * Where it was opened from (see VideoStart#origin), null for none
         */
        @Nullable
        String origin;
        final long t0;
        final long ts;
        final boolean isFirstOfRun;
        final long sinceProcessStartMs;
        final List<Group> groups = new ArrayList<>();
        long fetchMs = -1;
        /**
         * What the threads of the tasks were busy with when the formats were asked for (see RxHelper#describeLoad), null when unknown
         */
        @Nullable
        String fetchLoad;
        int fetches;
        /**
         * When the player screen's engine was up (see #onEngineInitialized), -1 for none: formats there before it reach the player after
         * the main thread's messages since (see MainThreadHolds#takeFormatsWait)
         */
        long engineUpMs = -1;
        long prepareMs = -1;
        long firstFrameMs = -1;
        long playingMs = -1;
        /**
         * Since it's been ready and paused (see #onPlayerState), -1 when it isn't
         */
        long pausedMs = -1;
        /**
         * As the player was last told (see #onPlayerState), null before; the pauses and plays told as rows
         */
        @Nullable
        Boolean playWhenReady;
        int playPauses;
        /**
         * Its STAGE_PLAYER_STATE rows, MAX_PLAYER_STOPS at most
         */
        int playerStops;
        /**
         * Since its screen has been behind another (see #onViewPaused), -1 when it isn't
         */
        long behindMs = -1;
        long modeSwitchMs = -1;
        /**
         * Of the mode switch going on: the mode asked for, and the ones the display reported (see onDisplayModeReported)
         */
        @Nullable
        String modeSwitchMode;
        /**
         * The display's mode it switched from, null when not known
         */
        @Nullable
        String modeSwitchFrom;
        final List<String> modeReports = new ArrayList<>(2);
        /**
         * Since the playback has been held by auto frame rate's pause (see #onAfrPauseStart), -1 when it isn't, and the row's detail
         */
        long afrPauseMs = -1;
        @Nullable
        String afrPauseDetail;
        /**
         * The player's last check of whether to start that said no, after its first frame (see #pollStartCheck), null for none
         */
        @Nullable
        String startCheck;
        /**
         * When the player's check said start after it said no (e.g. ready, held by the AFR pause or paused), -1 while it says no or
         * never did: the wait for the load control ended there
         */
        long startCheckEndMs = -1;
        /**
         * When a subtitle file was first and last seen loading after its first frame (see STAGE_SUBTITLES_LOADING), -1 for never
         */
        long subtitlesFirstSeenMs = -1;
        long subtitlesLastSeenMs = -1;
        /**
         * When the subtitle file being loaded was asked for (see STAGE_SUBTITLE_FILE), -1 for none
         */
        long subtitleLoadMs = -1;
        int subtitleLoads;
        int manifestLoads;
        /**
         * Of its first frame (see FirstFrame)
         */
        long positionMs = -1;
        /**
         * Where its last seek sent it, -1 for none (see #onPlaying)
         */
        long seekToMs = -1;
        @Nullable
        String video;
        int videoBitrateKbps = -1;
        /**
         * Of each kind of first segment (see CHUNK_STAGES): loaded, and when it started to, -1 till then (SABR streams a response for
         * long, past the first frame)
         */
        final boolean[] isChunkLoaded = new boolean[CHUNK_STAGES.length];
        final long[] chunkLoadMs = new long[CHUNK_STAGES.length];
        /**
         * Where in the media the first segment of each kind begins, -1 for not known (an init segment's, one not asked yet): 1K88X8R9 #1,
         * a live seek's audio began 4.9 s past its target and the picture stood 4.6 s, and whether a video segment was skipped wasn't
         * known
         */
        final long[] chunkMediaMs = new long[CHUNK_STAGES.length];
        /**
         * Of the init segments' loads after the first one, by track (see INIT_AGAIN_STAGES): how many, their bytes, and from the start
         * of the first to the end of the last
         */
        final int[] initAgainLoads = new int[INIT_AGAIN_STAGES.length];
        final long[] initAgainBytes = new long[INIT_AGAIN_STAGES.length];
        final long[] initAgainStartMs = new long[INIT_AGAIN_STAGES.length];
        final long[] initAgainEndMs = new long[INIT_AGAIN_STAGES.length];
        /**
         * Of each track's first init segment load, what its SABR response held (see #onInitParts), null for not known
         */
        final String[] initFirstParts = new String[INIT_AGAIN_STAGES.length];
        /**
         * Of the media segments' loads after the first one, by track (see MORE_CHUNK_STAGES): how many, their bytes, and from the
         * start of the first to the end of the last
         */
        final int[] moreChunkLoads = new int[MORE_CHUNK_STAGES.length];
        final long[] moreChunkBytes = new long[MORE_CHUNK_STAGES.length];
        final long[] moreChunkStartMs = new long[MORE_CHUNK_STAGES.length];
        final long[] moreChunkEndMs = new long[MORE_CHUNK_STAGES.length];
        boolean hasVideoDecoder;
        /**
         * When the video decoder the player had before this source was given its format (see #onVideoFormat), -1 for not told, and
         * the decoder's name: kept, unless one is made after (see #onDecoder)
         */
        long keptDecoderMs = -1;
        @Nullable
        String keptDecoder;
        int seeks;
        /**
         * Of the loads cancelled (see #onLoadCanceled)
         */
        int cancelledLoads;
        /**
         * What the resume made of its keyframe (see #onKeyframeResume), null for nothing told
         */
        @Nullable
        String keyframeResume;
        /**
         * Its "tunneled keyframe" rows so far (see #onTunneledKeyframe)
         */
        int tunneledKeyframes;
        /**
         * Not playing at MAX_START_MS: timed on (see #giveUp)
         */
        boolean isLate;
        boolean isCached;
        String client;
        String protocol;
        /**
         * See VideoStart#signedIn
         */
        @Nullable
        Boolean signedIn;
        /**
         * See VideoStart#mediaNetworks
         */
        @Nullable
        String mediaNetworks;
        /**
         * Of the player, when it was prepared
         */
        @Nullable
        String engine;

        /**
         * Of a reload: why (see VideoStart#reason)
         */
        @Nullable
        String reason;
        /**
         * A reload after a start that gave up (see sRecoveryId): recorded only if it plays
         */
        boolean isRecovery;

        Timer(String videoId, String trigger, long t0, long ts, boolean isFirstOfRun, long sinceProcessStartMs) {
            Arrays.fill(chunkLoadMs, -1);
            Arrays.fill(chunkMediaMs, -1);
            this.videoId = videoId;
            this.trigger = trigger;
            this.t0 = t0;
            this.ts = ts;
            this.isFirstOfRun = isFirstOfRun;
            this.sinceProcessStartMs = sinceProcessStartMs;
        }

        Group open(String name, @Nullable String detail, long startMs) {
            Group group = new Group(name, detail, startMs);
            groups.add(group);
            return group;
        }

        /**
         * The last one of the name, ended or not
         */
        @Nullable
        Group findLast(String name) {
            for (int i = groups.size() - 1; i >= 0; i--) {
                Group group = groups.get(i);

                if (group.name.equals(name)) {
                    return group;
                }
            }

            return null;
        }

        @Nullable
        Group findOpen(String name) {
            for (int i = groups.size() - 1; i >= 0; i--) {
                Group group = groups.get(i);

                if (group.endMs < 0 && group.name.equals(name)) {
                    return group;
                }
            }

            return null;
        }

        void close(String name, long endMs) {
            Group group = findOpen(name);

            if (group != null) {
                group.endMs = endMs;
            }
        }
    }

    /**
     * A stage of the start and the ones in it
     */
    private static final class Group {
        final String name;
        @Nullable
        String detail;
        final long startMs;
        long endMs = -1;
        final List<VideoStart.Stage> children = new ArrayList<>();

        Group(String name, @Nullable String detail, long startMs) {
            this.name = name;
            this.detail = detail;
            this.startMs = startMs;
        }
    }

    private VideoStarts() {
    }

    /**
     * For the log of the starts
     */
    public static void init(Context context) {
        if (context != null) {
            sContext = context.getApplicationContext();
        }

        SabrStream.setBackoffListener(ServerBackoffs::onBackoff);
        SabrHeldStart.setListener(ServerBackoffs::onHeldAhead);
        DefaultSabrChunkSource.setLiveHeadWaitListener(new DefaultSabrChunkSource.LiveHeadWaitListener() {
            @Override
            public void onLiveHeadWait(int trackType, long waitMs) {
                LiveHeadWaits.onWait(trackType, waitMs);
            }

            @Override
            public void onLiveHead(long positionMs) {
                LiveHeadWaits.onHead(positionMs);
            }

            @Override
            public void onLiveAdHold(DefaultSabrChunkSource.LiveAdHold hold) {
                LiveHeadWaits.onAdHold(hold.trackType, hold.waitMs);
                LiveAdHolds.onHold(hold);
            }

            @Override
            public void onLiveInitWait(int trackType, long waitMs) {
                LiveHeadWaits.onInitWait();
            }
        });
        // Whether each track was told its end, with a stall while the loading is held
        DefaultSabrChunkSource.setTrackEndListener(TrackEnds::onTrackEnd);
        SabrStream.setProtectionStatusListener(ProtectionStatuses::onStatus);
        RendererReadiness.setListener(RendererWaits::onReadiness);
        // Where a Cronet opening's time went
        CronetManager.setRequestFinishedListener(Connections::onRequestFinished);
        // Each /next as it went, kept with its play
        NextRequests.init();
        // The larger seek previews asked for, and why they didn't come
        LargePreviews.init();
        // Which Rx task held the main thread (see MainThreadHolds)
        MainThreadRxTasks.install();
        // When and how the run's client changed (see VideoLoaderController#describeClientReason)
        RunClient.init();
        Plays.init(context);
    }

    public static void setListener(@Nullable Listener listener) {
        sListener = listener;
    }

    /**
     * The user started the video: a start before it is given up. One going on that hasn't played is replaced.
     *
     * @param trigger see VideoStart#TRIGGER_OPEN
     */
    public static void start(String videoId, String trigger) {
        start(videoId, trigger, null);
    }

    /**
     * @param origin of a video opened from a row or a grid, its kind (see VideoStart#originOf), null for none
     */
    public static void start(String videoId, String trigger, @Nullable String origin) {
        // The services aren't told the one before is over, then a start again: a poToken refresh put off would run in between
        sIsReplacing = true;

        try {
            abandon(VideoStart.OUTCOME_REPLACED);
        } finally {
            sIsReplacing = false;
        }

        if (videoId == null) {
            updateStartInProgress();
            return;
        }

        if (sRecoveryId != null && !sRecoveryId.equals(videoId)) {
            sRecoveryId = null; // another video: that one's reloads are over
        }

        long now = sClock.now();
        boolean isFirstOfRun = !sHasStarted;
        sHasStarted = true;
        long processStart = sProcessStart.now();
        long t0 = now;
        String actual = trigger;

        if (VideoStart.TRIGGER_COLD_INTENT.equals(trigger)) {
            if (isFirstOfRun && processStart > 0 && now >= processStart && now - processStart <= MAX_COLD_START_MS) {
                t0 = processStart;
            } else {
                actual = VideoStart.TRIGGER_INTENT;
            }
        }

        sTimer = new Timer(videoId, actual, t0, sWallClock.now() - (now - t0), isFirstOfRun,
                processStart > 0 && t0 >= processStart ? t0 - processStart : -1);
        sTimer.origin = origin;
        updateStartInProgress();

        if (t0 != now) {
            String startedBy = BackgroundWork.getStartedBy();
            Group appStart = sTimer.open(STAGE_APP_START, startedBy != null ? "started by " + startedBy : null, t0);
            appStart.endMs = now;
            addAppStartParts(appStart, BackgroundWork.getStartTimes(), startedBy, t0, now);
        }

        sScheduler.cancel(sGiveUp);
        sScheduler.schedule(sGiveUp, Math.max(0, MAX_START_MS - (now - t0)));

        if (sListener != null) {
            sListener.onStart();
        }
    }

    /**
     * Where a cold start's "app start" went, each part that's known, in order: before the Application's onCreate reached the diagnostics,
     * from there to the process's first component, and from that to the video's start. PEXQ65WF 12-18T20:10:06: 14.2 s of "app start"
     * before the video was asked for, and nothing said where.
     *
     * @param times {the Application's onCreate reached the diagnostics, the first component ran}, -1 for one not known (see
     *              BackgroundWork#getStartTimes)
     * @param startedBy the first component, e.g. "activity SplashActivity", null when not known
     * @param t0 the process's start
     */
    @VisibleForTesting
    static void addAppStartParts(Group appStart, long[] times, @Nullable String startedBy, long t0, long now) {
        long fromMs = t0;
        String[] names = {STAGE_BEFORE_APPLICATION, STAGE_FIRST_COMPONENT};
        String[] details = {null, startedBy};

        for (int i = 0; i < names.length && i < times.length; i++) {
            long atMs = times[i];

            if (atMs < fromMs || atMs > now) {
                continue;
            }

            appStart.children.add(new VideoStart.Stage(names[i], details[i], 1, fromMs, atMs));
            fromMs = atMs;
        }

        if (!appStart.children.isEmpty() && fromMs < now) {
            appStart.children.add(new VideoStart.Stage(STAGE_TO_VIDEO, null, 1, fromMs, now));
        }
    }

    /**
     * The app loads the video that played again (see VideoLoaderController#reloadVideo and #restartEngine), e.g. the error fixer after
     * the SABR server asked it to: timed as a start of its own, how long the picture was gone and whether it came back. One still
     * starting goes on (see #onFetch). Once per time it played: a reload that doesn't play isn't timed again (an ended live stream is
     * reloaded every 30 s).
     */
    public static void onReload(@Nullable String videoId) {
        onReload(videoId, null);
    }

    /**
     * @param reason why it's loaded again, e.g. the kind of failure the error fixer acted on (see VideoStart#reason), null when not known
     */
    public static void onReload(@Nullable String videoId, @Nullable String reason) {
        onReload(videoId, reason, 0);
    }

    /**
     * @param putOffMs of an engine restart the user's keys put off (see VideoLoaderController#deferRestartForKeys), how long after it
     *                 was due it ran, 0 for none: a moment at its start says so (see STAGE_RESTART_PUT_OFF)
     */
    public static void onReload(@Nullable String videoId, @Nullable String reason, long putOffMs) {
        if (videoId == null || getTimer(videoId) != null) {
            return;
        }

        boolean isRecovery = !videoId.equals(sReloadableId) && videoId.equals(sRecoveryId)
                && sClock.now() - sRecoveryFromMs <= MAX_RECOVERY_MS;

        if (!videoId.equals(sReloadableId) && !isRecovery) {
            return;
        }

        sReloadableId = null;
        start(videoId, VideoStart.TRIGGER_RELOAD);

        if (sTimer != null) {
            sTimer.reason = reason;
            sTimer.isRecovery = isRecovery;

            if (putOffMs > 0) {
                sTimer.open(STAGE_RESTART_PUT_OFF, putOffMs + " ms, by the user's keys", sTimer.t0).endMs = sTimer.t0;
            }
        }

        if (isRecovery) {
            sRecoveryReloads++;
        }
    }

    /**
     * The video waits for the player to start (see VideoLoaderController#onNewVideo)
     */
    public static void onEngineWait(String videoId) {
        Timer timer = getTimer(videoId);

        if (timer != null && timer.findOpen(STAGE_PLAYER_SCREEN) == null) {
            timer.open(STAGE_PLAYER_SCREEN, null, sClock.now());
            // What holds the main thread while it opens, told on its row (see #onEngineInitialized)
            MainThreadHolds.onScreenOpening();
        }
    }

    /**
     * Released while the video starts, it's restarted (e.g. by the error fixer). Released for good, the start is cancelled.
     */
    public static void onEngineReleased() {
        Timer timer = getTimer();

        if (timer != null && timer.findOpen(STAGE_PLAYER_SCREEN) == null) {
            timer.open(STAGE_ENGINE_RESTART, null, sClock.now());
        }
    }

    /**
     * The player released for a restart (see #onEngineReleased) is gone, and the next one is built: the restart's two parts are told
     * apart. CQ4YADYT #1: a 5.2 s restart, and nothing told what took it.
     */
    public static void onEngineReleaseEnded() {
        Timer timer = getTimer();
        Group restart = timer != null ? timer.findOpen(STAGE_ENGINE_RESTART) : null;

        if (restart != null && restart.children.isEmpty()) {
            restart.children.add(new VideoStart.Stage(STAGE_ENGINE_RELEASE, null, 1, restart.startMs, sClock.now()));
        }
    }

    public static void onEngineInitialized() {
        Timer timer = getTimer();

        if (timer == null) {
            return;
        }

        long now = sClock.now();
        Group screen = timer.findOpen(STAGE_PLAYER_SCREEN);
        Group restart = timer.findOpen(STAGE_ENGINE_RESTART);

        if (restart != null && restart.children.size() == 1) {
            restart.children.add(new VideoStart.Stage(STAGE_ENGINE_BUILD, null, 1, restart.children.get(0).endMs, now));
        }

        if (screen != null) {
            // E.g. "held 4.6 s by Handler (android.app.ActivityThread$H) null: 159": 35T6R91C's screen took 5.1 s and 7.7 s+ at a run's
            // first video, and nothing told what held it
            screen.detail = MainThreadHolds.takeScreenHold();
            // What runs from here till the formats reach the player (see #onFormats)
            timer.engineUpMs = now;
            MainThreadHolds.onFormatsWaiting();
        }

        timer.close(STAGE_PLAYER_SCREEN, now);
        timer.close(STAGE_ENGINE_RESTART, now);
    }

    private static final class FetchThread {
        final String videoId;
        final Thread thread;
        final long startMs;

        FetchThread(String videoId, Thread thread, long startMs) {
            this.videoId = videoId;
            this.thread = thread;
            this.startMs = startMs;
        }
    }

    /**
     * The fetch of the video's formats began on its thread (see MediaServiceManager#getFormatInfoObserveNow), before its own stages (see
     * FetchStages#open): a long queue then says whether it waited for a thread or on it (see #getQueueDetail). Any thread: the fetch's.
     */
    public static void onFetchRunning(String videoId) {
        if (videoId != null) {
            sFetchThread = new FetchThread(videoId, Thread.currentThread(), sClock.now());
        }
    }

    /**
     * The formats of the video are fetched (again, for a reload before it played)
     */
    public static void onFetch(String videoId) {
        Timer timer = getTimer(videoId);

        if (timer == null) {
            return;
        }

        long now = sClock.now();
        Group replaced = timer.findOpen(STAGE_FORMATS);

        if (replaced != null) {
            // What its fetch was at when it was replaced, its stages so far (see getFetchSoFar): 4MCWXHZB 19:26:07, a formats stage of
            // 42 s "replaced" with nothing in it, the retry then waiting 4.7 s for the lock that fetch still held
            replaced.children.addAll(getFetchSoFar(timer, now));
            replaced.endMs = now;
            replaced.detail = "replaced";
        }

        if (timer.fetches == 0) {
            addBeforeFormats(timer, now);
        }

        timer.fetches++;
        timer.fetchMs = now;
        timer.fetchLoad = RxHelper.describeLoad();
        timer.open(STAGE_FORMATS, timer.fetches > 1 ? DETAIL_RETRY : null, now);
    }

    /**
     * The start's formats are first asked for with no stage going on (the player is up: a suggestion, the next video, a reload): the
     * time since the start, or since its last stage ended, gets a row of its own (see STAGE_BEFORE_FORMATS). Asked for while the
     * player screen opens or the engine restarts, it's in that stage.
     */
    private static void addBeforeFormats(Timer timer, long now) {
        long fromMs = timer.t0;

        for (Group group : timer.groups) {
            if (group.endMs < 0) {
                return;
            }

            fromMs = Math.max(fromMs, group.endMs);
        }

        if (now - fromMs >= BEFORE_FORMATS_MIN_MS) {
            timer.open(STAGE_BEFORE_FORMATS, null, fromMs).endMs = now;
        }
    }

    /**
     * The formats reached the player: the stages of their fetch are the start's
     *
     * @param client the one they're from, e.g. TV
     */
    public static void onFormats(String videoId, @Nullable String client) {
        onFormats(videoId, client, 0);
    }

    /**
     * @param createdTimeMs when the formats were made, on the wall clock (see MediaItemFormatInfo#getCreatedTimeMs), 0 for not known
     */
    public static void onFormats(String videoId, @Nullable String client, long createdTimeMs) {
        Timer timer = getTimer(videoId);

        if (timer == null || timer.fetchMs < 0) {
            return;
        }

        long now = sClock.now();
        long lastFetchEndMs = closeFormats(timer, videoId, now, null);

        // There before the player's engine was up (e.g. cached): what the main thread ran from then till they were brought, e.g. "4
        // messages before, the longest 85 ms by …", then each of them with its time; "no messages before, 12 ms left of the engine's
        // message" since they're brought at the queue's front (see VideoLoaderController#takeFormatInfoObserve)
        String formatsWait = MainThreadHolds.takeFormatsWait();
        boolean isBeforeEngine = timer.engineUpMs >= 0 && lastFetchEndMs >= 0 && lastFetchEndMs <= timer.engineUpMs;

        if (lastFetchEndMs >= 0 && now > lastFetchEndMs) {
            timer.findLast(STAGE_FORMATS).children.add(new VideoStart.Stage(STAGE_TO_PLAYER, isBeforeEngine ? formatsWait : null, 1,
                    lastFetchEndMs, now));
        }

        // Made before the fetch began: how old they are. A reload 11.5 h after a pause got formats in 13 ms with no row to say where
        // from, and the server sent it no media (S4PGCB6X #1).
        long ageMs = createdTimeMs > 0 ? sWallClock.now() - createdTimeMs : -1;

        if (ageMs - (now - timer.fetchMs) >= REUSED_MIN_MS) {
            timer.findLast(STAGE_FORMATS).children.add(new VideoStart.Stage(STAGE_REUSED, "made " + formatAge(ageMs) + " ago", 1, now,
                    now));
        }

        timer.client = client;
        timer.open(STAGE_OPEN, null, now);
    }

    /**
     * Of a live stream's formats, or ones of a stream that was live: "live", or "ended" (see #describeLiveState). A moment of the
     * formats' stage, after #onFormats. KZQW70NM: a DVR resume 32 min behind the end waited on "live head" rows, and nothing said whether
     * the formats were still live's.
     */
    public static void onLiveState(String videoId, @Nullable String liveState) {
        Timer timer = getTimer(videoId);

        if (timer == null || liveState == null) {
            return;
        }

        Group formats = timer.findLast(STAGE_FORMATS);

        if (formats != null) {
            long now = sClock.now();
            formats.children.add(new VideoStart.Stage(STAGE_LIVE_STATE, liveState, 1, now, now));
        }
    }

    /**
     * Why the formats came from another client than the order's first, e.g. "moved for the video", "after TV http_403": a moment of the
     * formats' stage. Y82PWJXE's videos started on TV_SAMSUNG, whose DASH refused them, and nothing said why not on TV.
     */
    /**
     * Its formats were asked with the account or not (see VideoStart#signedIn), after #onFormats
     */
    public static void onSignedIn(String videoId, boolean signedIn) {
        Timer timer = getTimer(videoId);

        if (timer != null) {
            timer.signedIn = signedIn;
        }
    }

    /**
     * The media networks its formats name (see VideoStart#mediaNetworks), after #onFormats
     */
    public static void onMediaNetworks(String videoId, Collection<String> networks) {
        Timer timer = getTimer(videoId);

        if (timer != null && !networks.isEmpty()) {
            timer.mediaNetworks = TextUtils.join(",", new TreeSet<>(networks));
        }
    }

    public static void onClientReason(String videoId, @Nullable String reason) {
        Timer timer = getTimer(videoId);

        if (timer == null || reason == null) {
            return;
        }

        Group formats = timer.findLast(STAGE_FORMATS);

        if (formats != null) {
            long now = sClock.now();
            formats.children.add(new VideoStart.Stage(STAGE_CLIENT_REASON, reason, 1, now, now));
        }
    }

    /**
     * The user was shown a notice as the video started, e.g. "poToken: TLS failed (www.google.com)" (see
     * VideoLoaderController#showPoTokenNetworkFailure): a moment. 7R8WXK5J: BotGuard's www.google.com was refused, and nothing told
     * whether the user was told so.
     */
    public static void onNotice(@Nullable String videoId, String detail) {
        Timer timer = getTimer(videoId);

        if (timer == null) {
            return;
        }

        long now = sClock.now();
        timer.open(STAGE_NOTICE, detail, now).endMs = now;
    }

    /**
     * The video starts no higher than a lowering for the line's speed went to (see ErrorFixerController#applyLineCap), e.g. "1080p30
     * vp9, lowered 3 min ago": a moment. 0X2AC3EJ: a capped start read as a lower format with no reason.
     */
    public static void onLineCap(@Nullable String videoId, String detail) {
        Timer timer = getTimer(videoId);

        if (timer == null) {
            return;
        }

        long now = sClock.now();
        timer.open(STAGE_LINE_CAP, detail, now).endMs = now;
    }

    /**
     * @param isLive the formats are a live stream's
     * @param isLiveContent they're of a stream that is or was live
     * @param wasListedLive the video was listed as live (e.g. its card)
     * @return "live", "ended" (listed live or live content, its formats not live), null for a video that was never live
     */
    @Nullable
    public static String describeLiveState(boolean isLive, boolean isLiveContent, boolean wasListedLive) {
        if (isLive) {
            return "live";
        }

        return isLiveContent || wasListedLive ? "ended" : null;
    }

    /**
     * As #describeLiveState(boolean, boolean, boolean), a live stream's with what its formats' answer says of it: "DVR off" when its
     * server plays it at one position only (see MediaItemFormatInfo#isLiveDvrDisabled), and its latency class (see
     * MediaItemFormatInfo#getLiveLatencyClass), e.g. "live, latency low", "live, DVR off, latency ultra low". PTVE2AZS: four starts of
     * one stream played from 11.9 s past the position asked, 4.0 s before its end, and nothing said whether its DVR was off or how
     * near its head it's made to be played.
     *
     * @param wasListedLive the video was listed as live (e.g. its card)
     */
    @Nullable
    public static String describeLiveState(MediaItemFormatInfo formatInfo, boolean wasListedLive) {
        String state = describeLiveState(formatInfo.isLive(), formatInfo.isLiveContent(), wasListedLive);

        if (!formatInfo.isLive()) {
            // Not ended: one yet to start. RSYE1W4J 11:52: a premiere opened an hour before it began read "ended".
            return "ended".equals(state) && isUpcoming(formatInfo.getStartTimestamp(), System.currentTimeMillis()) ? "upcoming" : state;
        }

        StringBuilder result = new StringBuilder(state);

        if (formatInfo.isLiveDvrDisabled()) {
            result.append(", DVR off");
        }

        String latency = describeLatencyClass(formatInfo.getLiveLatencyClass());

        if (latency != null) {
            result.append(", latency ").append(latency);
        }

        return result.toString();
    }

    /**
     * The stream's start time (UTC, e.g. "2026-12-21T07:00:00+00:00", see MediaItemFormatInfo#getStartTimestamp) is after now: it's yet
     * to start. False when not known.
     */
    @VisibleForTesting
    static boolean isUpcoming(@Nullable String startTimestamp, long nowMs) {
        if (startTimestamp == null || startTimestamp.length() < 20) {
            return false;
        }

        // Its offset without its colon, as SimpleDateFormat's Z reads it: XXX is Android 7's
        String text = startTimestamp.endsWith("Z") ? startTimestamp.substring(0, startTimestamp.length() - 1) + "+0000"
                : startTimestamp.replaceFirst("([+-]\\d\\d):(\\d\\d)$", "$1$2");

        try {
            java.util.Date start = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).parse(text);
            return start != null && start.getTime() > nowMs;
        } catch (java.text.ParseException | RuntimeException e) {
            return false;
        }
    }

    /**
     * E.g. "ultra low" of MDE_STREAM_OPTIMIZATIONS_RENDERER_LATENCY_ULTRA_LOW: what follows its LATENCY_, the whole of one without it.
     * Null for none.
     */
    @VisibleForTesting
    @Nullable
    static String describeLatencyClass(@Nullable String latencyClass) {
        if (latencyClass == null) {
            return null;
        }

        int at = latencyClass.lastIndexOf(LATENCY_CLASS_MARK);
        String name = at >= 0 ? latencyClass.substring(at + LATENCY_CLASS_MARK.length()) : latencyClass;

        return name.isEmpty() ? null : name.toLowerCase(Locale.US).replace('_', ' ');
    }

    /**
     * E.g. "11h36m", "4m05s", "35s"
     */
    @VisibleForTesting
    static String formatAge(long ageMs) {
        long seconds = ageMs / 1_000;

        if (seconds < 60) {
            return seconds + "s";
        }

        long minutes = seconds / 60;

        if (minutes < 60) {
            return String.format(Locale.US, "%dm%02ds", minutes, seconds % 60);
        }

        return String.format(Locale.US, "%dh%02dm", minutes / 60, minutes % 60);
    }

    /**
     * Of a step's result (see timeOpenValue)
     */
    public interface Step<T> {
        T run();
    }

    /**
     * A step of the open stage (see STAGE_OPEN), on the main thread: its time is a stage in it, inside the step it runs in. On the
     * first start after a launch, open took 1374 ms (AWHPECZK NWQCGxvVVeo) with nothing to say where the main thread went.
     *
     * @param detail e.g. a controller's name, null for none
     */
    public static void timeOpenStep(String name, @Nullable String detail, Runnable step) {
        timeOpenValue(name, detail, () -> {
            step.run();
            return null;
        });
    }

    /**
     * A step of the open stage that gives a result, e.g. the media source (see timeOpenStep)
     */
    public static <T> T timeOpenValue(String name, @Nullable String detail, Step<T> step) {
        Timer timer = getTimer();
        Group open = timer != null ? timer.findOpen(STAGE_OPEN) : null;

        if (open == null) {
            return step.run();
        }

        long startMs = sClock.now();
        sOpenStepDepth++;

        try {
            return step.run();
        } finally {
            sOpenStepDepth--;
            long endMs = sClock.now();
            int depth = sOpenStepDepth + 1;

            if (depth == 1 || endMs - startMs >= MIN_INNER_STEP_MS) {
                open.children.add(new VideoStart.Stage(name, detail, depth, startMs, endMs));
            }
        }
    }

    /**
     * The fetch failed (see ErrorFixerController.runFormatErrorAction): the formats stage ends there with the fetch's stages, not when the
     * user leaves. No client plays it: the start ends, unplayable. Another error (e.g. no network) is fetched again (see onFetch).
     *
     * @param isUnplayable every client said it can't be played (e.g. members only)
     */
    public static void onFormatsFailed(String videoId, boolean isUnplayable) {
        Timer timer = getTimer(videoId);

        if (timer == null || timer.fetchMs < 0) {
            return;
        }

        closeFormats(timer, videoId, sClock.now(), DETAIL_FAILED);

        if (isUnplayable) {
            abandon(VideoStart.OUTCOME_UNPLAYABLE);
        }
    }

    /**
     * The formats stage ends now, with the stages of its fetch
     *
     * @param detail of the stage, e.g. DETAIL_FAILED, null for none
     * @return when the last fetch ended, -1 when not known
     */
    private static long closeFormats(Timer timer, String videoId, long now, @Nullable String detail) {
        Group formats = timer.findOpen(STAGE_FORMATS);

        if (formats == null) {
            formats = timer.open(STAGE_FORMATS, null, timer.fetchMs);
        }

        formats.endMs = now;

        if (detail != null) {
            formats.detail = detail;
        }

        long firstFetchMs = -1;
        long lastFetchEndMs = -1;
        List<FetchStages.Stage> fetched = new ArrayList<>();

        for (FetchStages.Stage stage : sFetchStages.take(videoId)) {
            // Of this fetch, not of one before (e.g. the history's)
            if (stage.startMs < timer.fetchMs || stage.endMs > now) {
                continue;
            }

            if (stage.depth == 0 && FETCH.equals(stage.name)) {
                firstFetchMs = firstFetchMs < 0 ? stage.startMs : Math.min(firstFetchMs, stage.startMs);
                lastFetchEndMs = Math.max(lastFetchEndMs, stage.endMs);
            } else {
                fetched.add(stage);
            }
        }

        if (firstFetchMs > timer.fetchMs) {
            formats.children.add(new VideoStart.Stage(STAGE_QUEUE, getQueueDetail(timer, firstFetchMs, null), 1, timer.fetchMs,
                    firstFetchMs));
        }

        for (FetchStages.Stage stage : fetched) {
            formats.children.add(new VideoStart.Stage(stage.name, stage.detail, Math.max(1, stage.depth), stage.startMs, stage.endMs));
            timer.isCached |= "cached".equals(stage.name);
        }

        return lastFetchEndMs;
    }

    /**
     * The formats are of a live stream or a premiere that hasn't begun (see VideoLoaderController#isUpcoming): the start ends, with
     * nothing to play yet
     */
    public static void onUpcoming(String videoId) {
        if (getTimer(videoId) != null) {
            abandon(VideoStart.OUTCOME_UPCOMING);
        }
    }

    /**
     * How the formats are played, e.g. sabr (see PlayerFailure#PROTOCOL_SABR). Null for none: the video can't be played.
     */
    public static void onProtocol(@Nullable String protocol) {
        Timer timer = getTimer();

        if (timer == null) {
            return;
        }

        if (protocol == null) {
            abandon(VideoStart.OUTCOME_UNPLAYABLE); // It loads another one, or reloads later
            return;
        }

        timer.protocol = protocol;
    }

    /**
     * The player buffers the formats
     */
    public static void onPrepare() {
        onPrepare(null);
    }

    /**
     * @param engine the network engine the source's requests go over (see ExoMediaSourceFactory#getBuiltEngine), null when not known:
     *               the one the settings give then
     */
    public static void onPrepare(@Nullable String engine) {
        Arrays.fill(sIsChunkStarted, false);
        Arrays.fill(sIsChunkDone, false);
        Arrays.fill(sChunkStartedMs, -1);
        Arrays.fill(sChunkDoneMs, -1);
        sPreparedMs = sClock.now();
        Timer timer = getTimer();

        if (timer == null) {
            return;
        }

        timer.engine = engine != null ? engine : sEngine.get();
        long now = sClock.now();
        timer.close(STAGE_OPEN, now);
        Group replaced = timer.findOpen(STAGE_BUFFERING);

        if (replaced != null) {
            // What it waited for when it was replaced (e.g. reloaded by the error fixer): a segment that never came
            replaced.children.addAll(getBufferingExtras(timer, now));
            replaced.endMs = now;
            replaced.detail = "replaced";
        }

        timer.open(STAGE_BUFFERING, null, now);
        timer.prepareMs = now;
        timer.firstFrameMs = -1;
        timer.playingMs = -1;

        // A late one's pause is over with its player: given up at its minute again (see #onPlayerState)
        if (timer.isLate && timer.pausedMs >= 0) {
            sScheduler.cancel(sGiveUp);
            sScheduler.schedule(sGiveUp, Math.max(0, MAX_RECORDED_MS - (now - timer.t0)));
        }

        timer.pausedMs = -1;
        timer.positionMs = -1;
        timer.video = null;
        timer.videoBitrateKbps = -1;
        Arrays.fill(timer.isChunkLoaded, false);
        Arrays.fill(timer.chunkLoadMs, -1);
        Arrays.fill(timer.chunkMediaMs, -1);
        Arrays.fill(timer.initAgainLoads, 0);
        Arrays.fill(timer.initAgainBytes, 0);
        Arrays.fill(timer.initFirstParts, null);
        Arrays.fill(timer.moreChunkLoads, 0);
        Arrays.fill(timer.moreChunkBytes, 0);
        timer.hasVideoDecoder = false;
        timer.keptDecoderMs = -1;
        timer.keptDecoder = null;
        timer.keyframeResume = null;
        timer.tunneledKeyframes = 0;
        timer.startCheck = null;
        timer.startCheckEndMs = -1;
        sScheduler.cancel(sPollStartCheck);
    }

    /**
     * A segment starts loading, in the clock's time
     *
     * @param isInit its initialization (the format's header), not its media
     */
    public static void onLoadStarted(boolean isInit, boolean isVideo, boolean isAudio, long startMs) {
        onLoadStarted(isInit, isVideo, isAudio, startMs, -1);
    }

    /**
     * @param mediaStartMs where in the media the segment begins, -1 for not known
     */
    public static void onLoadStarted(boolean isInit, boolean isVideo, boolean isAudio, long startMs, long mediaStartMs) {
        Timer timer = getTimer();
        int chunk = chunkOf(isInit, isVideo, isAudio);

        if (chunk >= 0 && startMs >= sPreparedMs) {
            // An init asked for again before its track's first segment came isn't loaded, whatever the load before it said: SABR's
            // server answered that one with no init segment, only its other parts (and often a wait), and the chunk source asks
            // again. V6Q9HA5D #3: the audio's init was "done" in 37 ms with under 500 bytes and asked again for 11 s more while the
            // video's first chunk had loaded at 100 Mbps, so the track wasn't seen as stuck (see #isOneTrackStuck), and the start
            // waited for a network that was there, 2m33s. Not one asked again later (e.g. another format's): the track had loaded.
            if (isInit && sIsChunkStarted[chunk] && !sIsChunkDone[chunkOf(false, isVideo, isAudio)]) {
                sIsChunkDone[chunk] = false;
            }

            if (!sIsChunkStarted[chunk]) {
                sChunkStartedMs[chunk] = startMs;
            }

            sIsChunkStarted[chunk] = true;
        }

        if (timer == null || chunk < 0 || timer.prepareMs < 0 || startMs < timer.prepareMs) {
            return;
        }

        if (timer.chunkLoadMs[chunk] < 0) {
            timer.chunkLoadMs[chunk] = startMs;
            timer.chunkMediaMs[chunk] = isInit || isSabr(timer) ? -1 : mediaStartMs;
        }
    }

    /**
     * A segment loaded, in the clock's time
     *
     * @param isInit its initialization (the format's header), not its media
     */
    public static void onLoad(boolean isInit, boolean isVideo, boolean isAudio, long startMs, long endMs, long bytes) {
        onLoad(isInit, isVideo, isAudio, startMs, endMs, bytes, -1);
    }

    /**
     * @param mediaStartMs where in the media the segment begins, -1 for not known: told on the first one's row, e.g. "162 KB, from
     *                     9:07:05.0"
     */
    public static void onLoad(boolean isInit, boolean isVideo, boolean isAudio, long startMs, long endMs, long bytes,
                              long mediaStartMs) {
        onLoad(isInit, isVideo, isAudio, startMs, endMs, bytes, mediaStartMs, false);
    }

    /**
     * @param isSegmentStart mediaStartMs is where its segment began as the server said (SABR's media header, see SabrSegmentTimes), not
     *                       its chunk's start, which SABR guesses when it's asked for
     */
    public static void onLoad(boolean isInit, boolean isVideo, boolean isAudio, long startMs, long endMs, long bytes,
                              long mediaStartMs, boolean isSegmentStart) {
        Timer timer = getTimer();
        int chunk = chunkOf(isInit, isVideo, isAudio);

        if (chunk >= 0 && startMs >= sPreparedMs) {
            sIsChunkDone[chunk] = true;
            sChunkDoneMs[chunk] = endMs;
        }

        if (timer == null || chunk < 0 || timer.prepareMs < 0 || startMs < timer.prepareMs) {
            return;
        }

        if (timer.isChunkLoaded[chunk]) {
            if (isInit) {
                addInitAgain(timer, chunk, startMs, endMs, bytes);
            } else {
                // After the init segments in CHUNK_STAGES: the video's, then the audio's
                addMoreChunk(timer, chunk - INIT_AGAIN_STAGES.length, startMs, endMs, bytes);
            }

            return;
        }

        timer.isChunkLoaded[chunk] = true;
        long mediaMs = !isInit && (isSegmentStart || !isSabr(timer)) && mediaStartMs >= 0 ? mediaStartMs : timer.chunkMediaMs[chunk];
        addToBuffering(timer, CHUNK_STAGES[chunk], withMediaStart(formatBytes(bytes), mediaMs), startMs, endMs);

        // A live stream's first media from past the position asked came from its head: its start buffers a segment more (see
        // LiveStartBuffer)
        if (!isInit) {
            LiveStartBuffer.onFirstMedia(timer.seekToMs, mediaMs);
        }
    }

    /**
     * Its segments' times are guesses when asked for: SABR's server picks the segment, and a chunk's time is the end of the one before
     * (a video's first is 0:00 whatever the position, a live stream's the time asked for, see DefaultSabrChunkSource). The emulator's
     * resume at 10:52 had its first chunks "from 0:00.0". A loaded one's is its media header's (see SabrSegmentTimes).
     */
    private static boolean isSabr(Timer timer) {
        return PlayerFailure.PROTOCOL_SABR.equals(timer.protocol);
    }

    /**
     * E.g. "162 KB, from 9:07:05.0", "still loading, from 0:20.0": where in the media a first segment begins, when it's known
     *
     * @param mediaMs -1 for not known
     */
    private static String withMediaStart(String detail, long mediaMs) {
        return mediaMs >= 0 ? detail + ", from " + formatPositionTenths(mediaMs) : detail;
    }

    /**
     * E.g. "still loading, answered in 120 ms, 345 KB so far (rr3---sn-ixh7rn76.googlevideo.com)", "still loading, from 0:20.0, no answer
     * yet (rr3---sn-ixh7rn76.googlevideo.com)"
     *
     * @param progress of its request, null for none known
     */
    private static String withProgress(String detail, @Nullable LoadsInFlight.Progress progress) {
        if (progress == null) {
            return detail;
        }

        String answered = progress.answeredMs >= 0
                ? "answered in " + progress.answeredMs + " ms, " + formatBytes(progress.bytes) + " so far" : "no answer yet";

        return withHost(detail + ", " + answered, progress.host);
    }

    /**
     * What a SABR init request's response held (see SabrInitParts), told with its load before #onLoad: kept for the track's first one,
     * shown when its init is asked for again (PB228QS1: six starts asked each init 2-3 times after 1 KB answers, and nothing said what
     * those held)
     */
    public static void onInitParts(boolean isVideo, boolean isAudio, @Nullable String parts) {
        Timer timer = getTimer();
        int chunk = chunkOf(true, isVideo, isAudio);

        if (timer == null || chunk < 0 || parts == null || timer.prepareMs < 0 || timer.isChunkLoaded[chunk]
                || timer.initFirstParts[chunk] != null) {
            return;
        }

        timer.initFirstParts[chunk] = parts;
    }

    /**
     * A segment's load was cancelled (e.g. by a seek), in the clock's time: a row of its own, from when it was asked for, with the
     * bytes it got. It left nothing before (2M1DY5CD -BwLZBMKW4g: no load from 0.96 s to a jump to the live position at 1.76 s, then
     * the first chunks took 2.3-2.6 s on new connections, as loads cut off mid-response do).
     *
     * @param isInit its initialization (the format's header), not its media
     */
    /**
     * The player did something that cancels its loads (see the CANCELLED_BY_ constants): a load cancelled within CANCELLER_MS after
     * says so (see #onLoadCanceled). Any thread.
     */
    public static void onLoadCanceller(String cause) {
        synchronized (CANCELLER_LOCK) {
            sCanceller = cause;
            sCancellerMs = sClock.now();
        }
    }

    /**
     * Of a load cancelled at endMs: e.g. "after a seek 12 ms before", "cause not known" (e.g. the player's own: an upswitch that discards
     * what it loaded). PHWFHRH5's start fq3nH9pkJcI lost 2.5 MB with no seek, and 4B89N758's loads were cancelled ten times in four
     * seconds, and nothing told why.
     */
    @VisibleForTesting
    static String describeCanceller(long endMs) {
        synchronized (CANCELLER_LOCK) {
            long agoMs = endMs - sCancellerMs;

            if (sCanceller == null || sCancellerMs < 0 || agoMs < 0 || agoMs > CANCELLER_MS) {
                return "cause not known";
            }

            return "after " + (CANCELLED_BY_SEEK.equals(sCanceller) ? "a " : "") + sCanceller + " " + agoMs + " ms before";
        }
    }

    public static void onLoadCanceled(boolean isInit, boolean isVideo, boolean isAudio, long startMs, long endMs, long bytes) {
        Timer timer = getTimer();
        int chunk = chunkOf(isInit, isVideo, isAudio);

        if (timer == null || chunk < 0 || timer.prepareMs < 0 || startMs < timer.prepareMs) {
            return;
        }

        // Its kind's first not loaded yet: the next one's load is the one still loading (see getBufferingExtras)
        if (!timer.isChunkLoaded[chunk]) {
            timer.chunkLoadMs[chunk] = -1;
            timer.chunkMediaMs[chunk] = -1;
        }

        if (timer.cancelledLoads++ < MAX_CANCELLED_LOADS) {
            String load = (isVideo ? "video " : "audio ") + (isInit ? Connections.LOAD_INIT_CHUNK : Connections.LOAD_CHUNK);
            addToBuffering(timer, STAGE_LOAD_CANCELLED, load + ", " + formatBytes(bytes) + ", " + describeCanceller(endMs), startMs, endMs);
        }
    }

    /**
     * A subtitle file is asked for, in the clock's time (see STAGE_SUBTITLE_FILE)
     */
    public static void onSubtitleLoadStarted(long startMs) {
        Timer timer = getTimer();

        if (timer != null && timer.prepareMs >= 0 && startMs >= timer.prepareMs) {
            timer.subtitleLoadMs = startMs;
        }
    }

    /**
     * It ended: came, cancelled, or failed (told by LoadErrors)
     *
     * @param host its server's, null when not known
     */
    public static void onSubtitleLoadEnded(long startMs, long endMs, long bytes, @Nullable String host, boolean isCancelled,
                                           boolean isFailed) {
        Timer timer = getTimer();

        if (timer == null || timer.prepareMs < 0 || startMs < timer.prepareMs) {
            return;
        }

        timer.subtitleLoadMs = -1;

        if (!isFailed && timer.subtitleLoads++ < MAX_FILE_LOADS) {
            String detail = (isCancelled ? "cancelled, " : "") + formatBytes(bytes);
            addToBuffering(timer, STAGE_SUBTITLE_FILE, withHost(detail, host), startMs, endMs);
        }
    }

    /**
     * A manifest came and was parsed, in the clock's time (see STAGE_MANIFEST)
     *
     * @param host its server's, null when not known
     */
    public static void onManifestLoaded(long startMs, long endMs, long bytes, @Nullable String host) {
        // Taken whatever the start: the next one's isn't told with it
        long readMs = LoadsInFlight.takeManifestReadMs(bytes);
        Timer timer = getTimer();

        if (timer == null || timer.prepareMs < 0 || startMs < timer.prepareMs || timer.manifestLoads++ >= MAX_FILE_LOADS) {
            return;
        }

        String detail = formatBytes(bytes);

        if (readMs >= 0) {
            detail += String.format(Locale.US, ", read %.1f s, parsed %.1f s", readMs / 1_000f,
                    Math.max(0, endMs - startMs - readMs) / 1_000f);
        }

        addToBuffering(timer, STAGE_MANIFEST, withHost(detail, host), startMs, endMs);
    }

    private static String withHost(String detail, @Nullable String host) {
        return host != null ? RetrofitHelper.withHost(detail, host) : detail;
    }

    /**
     * A media segment's load after the first one of its track (see MORE_CHUNK_STAGES)
     *
     * @param track of the segment, in MORE_CHUNK_STAGES
     */
    private static void addMoreChunk(Timer timer, int track, long startMs, long endMs, long bytes) {
        if (timer.moreChunkLoads[track]++ == 0) {
            timer.moreChunkStartMs[track] = startMs;
            timer.moreChunkEndMs[track] = endMs;
        } else {
            timer.moreChunkStartMs[track] = Math.min(timer.moreChunkStartMs[track], startMs);
            timer.moreChunkEndMs[track] = Math.max(timer.moreChunkEndMs[track], endMs);
        }

        timer.moreChunkBytes[track] += Math.max(bytes, 0);
    }

    /**
     * An init segment's load after the first one of its track (see INIT_AGAIN_STAGES)
     *
     * @param chunk of the init segment, in CHUNK_STAGES
     */
    private static void addInitAgain(Timer timer, int chunk, long startMs, long endMs, long bytes) {
        if (timer.initAgainLoads[chunk]++ == 0) {
            timer.initAgainStartMs[chunk] = startMs;
            timer.initAgainEndMs[chunk] = endMs;
        } else {
            timer.initAgainStartMs[chunk] = Math.min(timer.initAgainStartMs[chunk], startMs);
            timer.initAgainEndMs[chunk] = Math.max(timer.initAgainEndMs[chunk], endMs);
        }

        timer.initAgainBytes[chunk] += Math.max(bytes, 0);
    }

    /**
     * Since the player was prepared, one track's first segment came and the other's started to load and never did: a request that
     * hangs, not formats that can't be played (see ErrorFixerController#onLongBuffering)
     */
    public static boolean isOneTrackStuck() {
        return isTrackStuck(true) && sIsChunkDone[chunkOf(false, false, true)]
                || isTrackStuck(false) && sIsChunkDone[chunkOf(false, true, false)];
    }

    /**
     * Of one track stuck while the other's first segment came (see #isOneTrackStuck): whether it's the video, null for none
     */
    @Nullable
    public static Boolean isVideoStuck() {
        return !isOneTrackStuck() ? null : isTrackStuck(true) && sIsChunkDone[chunkOf(false, false, true)];
    }

    /**
     * Each chunk found stuck (see #isOneTrackStuck) is answered, and a byte of its answer came within READING_BYTE_MS: it reads (a big
     * first segment, a slow line), it doesn't hang, and a reload throws away what it loaded for new connections (see
     * ErrorFixerController#isStartHung). C07Y4AGE #3: the video's first chunk had opened in 331 ms and was reading (229 KB, the last
     * byte 23 ms before) when the start was reloaded at 10 s, on a network whose connects then took 4-5 s; PEXQ65WF #7: 921 KB read in
     * 9.4 s, the last byte 57 ms before. False with none stuck.
     */
    public static boolean isStuckLoadReading() {
        long nowMs = sClock.now();
        boolean isStuck = false;

        for (int chunk = 0; chunk < CHUNK_LOADS.length; chunk++) {
            if (!isChunkStuck(chunk, nowMs)) {
                continue;
            }

            if (!LoadsInFlight.isReading(CHUNK_LOADS[chunk], READING_BYTE_MS)) {
                return false;
            }

            isStuck = true;
        }

        return isStuck;
    }

    /**
     * Of the chunks found stuck (see #isOneTrackStuck), how fast the slowest reads (see LoadsInFlight#getReadKbps): -1 for none read
     */
    public static long getStuckLoadReadKbps() {
        long nowMs = sClock.now();
        long result = -1;

        for (int chunk = 0; chunk < CHUNK_LOADS.length; chunk++) {
            long kbps = isChunkStuck(chunk, nowMs) ? LoadsInFlight.getReadKbps(CHUNK_LOADS[chunk]) : -1;

            if (kbps >= 0) {
                result = result < 0 ? kbps : Math.min(result, kbps);
            }
        }

        return result;
    }

    private static boolean isTrackStuck(boolean isVideo) {
        int init = chunkOf(true, isVideo, !isVideo);
        int media = chunkOf(false, isVideo, !isVideo);
        long nowMs = sClock.now();

        return isChunkStuck(init, nowMs) || isChunkStuck(media, nowMs);
    }

    /**
     * When the track's init segment loaded since the player was prepared, in the clock's time (elapsed realtime), -1 for not yet: a
     * request of the other track's still unanswered is held by its server, not slow on its path (see the app's
     * SabrInitRetryDataSource#getEarlyResend)
     */
    public static long getInitLoadedAtMs(boolean isVideo) {
        int chunk = chunkOf(true, isVideo, !isVideo);

        return chunk >= 0 && sIsChunkDone[chunk] ? sChunkDoneMs[chunk] : -1;
    }

    /**
     * It started to load MIN_STUCK_LOAD_MS ago or more and hasn't loaded: a request that hangs, not one just asked. MY1KNMNW #1: the start
     * was reloaded 10 s in for the audio's first chunk, asked 474 ms before, its init having come 0.4 s before that, on a Wi-Fi whose
     * new connections took 1-2.6 s; the reload cost 1.5 s more. The stuck ones this helps took 8 s and more (DMSTNYZ2 #1, WJC1078J #1).
     */
    private static boolean isChunkStuck(int chunk, long nowMs) {
        return sIsChunkStarted[chunk] && !sIsChunkDone[chunk] && sChunkStartedMs[chunk] >= 0
                && nowMs - sChunkStartedMs[chunk] >= MIN_STUCK_LOAD_MS;
    }

    /**
     * Its index in CHUNK_STAGES, -1 for one not timed (e.g. a subtitle's)
     */
    private static int chunkOf(boolean isInit, boolean isVideo, boolean isAudio) {
        if (isVideo) {
            return isInit ? 0 : 2;
        }

        if (isAudio) {
            return isInit ? 1 : 3;
        }

        return -1;
    }

    /**
     * The video renderer was given the source's format (see AnalyticsListener#onDecoderInputFormatChanged), before any decoder is made
     * for it: with a decoder already there, it's kept unless one is made after (see #onDecoder), and the start says so from now, not
     * from its first frame (see STAGE_DECODER_KEPT)
     *
     * @param decoderInUse the video decoder the player has for the format's codec (see FormatAttempts#getKeptVideoDecoder), null for
     *                     none
     */
    public static void onVideoFormat(@Nullable String decoderInUse) {
        Timer timer = getTimer();

        if (timer == null || timer.prepareMs < 0 || decoderInUse == null || timer.hasVideoDecoder || timer.keptDecoderMs >= 0
                || timer.firstFrameMs >= 0) {
            return;
        }

        timer.keptDecoderMs = sClock.now();
        timer.keptDecoder = decoderInUse;
    }

    /**
     * Its decoder took that long to get ready, till now
     */
    public static void onDecoder(boolean isVideo, String name, long initializationMs) {
        onDecoder(isVideo, name, initializationMs, null);
    }

    /**
     * @param wrongType its track's type, when the decoder doesn't take it (see DecoderTypes), e.g. "video/avc": its row says so, e.g.
     *                  "OMX.MS.VP9.Decoder, takes no video/avc, create 27 ms, …" (MJVAAQGF #2, #4)
     */
    public static void onDecoder(boolean isVideo, String name, long initializationMs, @Nullable String wrongType) {
        Timer timer = getTimer();

        if (timer == null || timer.prepareMs < 0 || !isVideo || timer.hasVideoDecoder) {
            return;
        }

        long now = sClock.now();
        timer.hasVideoDecoder = true;
        String described = describeDecoder(name, initializationMs);

        if (wrongType != null) {
            String takesNo = "takes no " + wrongType;
            described = described == null ? takesNo : name != null && described.startsWith(name)
                    ? name + ", " + takesNo + described.substring(name.length()) : takesNo + ", " + described;
        }

        addToBuffering(timer, STAGE_VIDEO_DECODER, described, Math.max(timer.prepareMs, now - Math.max(0, initializationMs)), now);
    }

    /**
     * E.g. "OMX.amlogic.vp9.decoder.awesome2, create 36 ms, configure 512 ms, start 12 ms": which of its calls the init waited for (see
     * CodecInitTimes). It took 0.56-1.9 s on 40 of 77 starts of one box, and its one figure didn't say (Q9Z128AF, MGVXCBXR). The name
     * alone when the split isn't this init's (another one was made since).
     */
    @Nullable
    private static String describeDecoder(@Nullable String name, long initializationMs) {
        long[] split;

        try {
            split = sCodecInit.last(C.TRACK_TYPE_VIDEO);
        } catch (RuntimeException e) {
            return name; // diagnostics only
        }

        if (split == null || split.length != 3 || Math.abs(split[0] + split[1] + split[2] - initializationMs) > 1) {
            return name;
        }

        String times = String.format(Locale.US, "create %d ms, configure %d ms, start %d ms", split[0], split[1], split[2]);

        return name != null ? name + ", " + times : times;
    }

    /**
     * The display switches to the video's refresh rate: the playback waits for it (see AutoFrameRateController)
     */
    public static void onModeSwitchStart() {
        Timer timer = getTimer();

        if (timer != null && timer.modeSwitchMs < 0) {
            timer.modeSwitchMs = sClock.now();
            timer.modeSwitchMode = null;
            timer.modeSwitchFrom = null;
            timer.modeReports.clear();
        }
    }

    /**
     * The mode the display is asked for, e.g. "3840x2160@48.0"
     */
    public static void onModeSwitchRequested(@Nullable String mode) {
        onModeSwitchRequested(mode, null);
    }

    /**
     * @param fromMode the display's mode before it, e.g. "3840x2160@60.00": a 60.00 to 59.94 frame rate correction is told from a
     *                 resolution's switch (FBBFGHVH: three "to 3840x2160@59.94" rows of 1.65-1.81 s, from what not said). Null when not
     *                 known.
     */
    public static void onModeSwitchRequested(@Nullable String mode, @Nullable String fromMode) {
        Timer timer = getTimer();

        if (timer != null && timer.modeSwitchMs >= 0) {
            timer.modeSwitchMode = mode;
            timer.modeSwitchFrom = fromMode;
        }
    }

    /**
     * The display told of a change, e.g. "3840x2160@48.0 id 7" (see UhdHelper): the one asked for or not. A switch only ended by its
     * timeout said nothing of why (DBRPJG76: 12 holds of 5.5 s).
     */
    public static void onDisplayModeReported(String mode, boolean isExpected) {
        Timer timer = getTimer();

        if (timer != null && timer.modeSwitchMs >= 0 && timer.modeReports.size() < MAX_MODE_REPORTS) {
            timer.modeReports.add("display said " + mode + (isExpected ? "" : ", not it"));
        }
    }

    /**
     * Auto frame rate's pause setting holds the playback (see AutoFrameRateController#savePlayback): the start waits for it
     *
     * @param pauseMs of the setting
     */
    public static void onAfrPauseStart(long pauseMs) {
        onAfrPauseStart(pauseMs, null);
    }

    /**
     * @param switchDetail the switch it pauses for, e.g. "1920x1080@60.0 to 1920x1080@25.0", "back to the original mode", "not
     *                     foreseen", null for not told. 24HGQG0D q2CtSx4kvyA: an autoplay at 25 fps after one at 25 fps was paused 2.5 s,
     *                     and nothing told what switch was coming; 83YXA33T 14:15:00: a 1.9 s switch with AFR off.
     */
    public static void onAfrPauseStart(long pauseMs, @Nullable String switchDetail) {
        Timer timer = getTimer();

        if (timer != null && timer.afrPauseMs < 0) {
            timer.afrPauseMs = sClock.now();
            timer.afrPauseDetail = String.format(Locale.US, "setting %.2f s", pauseMs / 1_000f)
                    + (switchDetail != null ? ", " + switchDetail : "");
        }
    }

    /**
     * Auto frame rate's pause let the playback go (see AutoFrameRateController#restorePlayback)
     *
     * @param how e.g. "after the mode switch", null for not told
     */
    public static void onAfrPauseEnd(@Nullable String how) {
        Timer timer = getTimer();

        if (timer == null || timer.afrPauseMs < 0) {
            return;
        }

        addToBuffering(timer, STAGE_AFR_PAUSE, how != null ? timer.afrPauseDetail + ", " + how : timer.afrPauseDetail,
                timer.afrPauseMs, sClock.now());
        timer.afrPauseMs = -1;
    }

    /**
     * @param how e.g. MODE_SWITCH_REPORTED, MODE_SWITCH_TIMED_OUT
     */
    public static void onModeSwitchEnd(@Nullable String how) {
        Timer timer = getTimer();

        if (timer == null || timer.modeSwitchMs < 0) {
            return;
        }

        addToBuffering(timer, STAGE_MODE_SWITCH, describeModeSwitch(timer, how), timer.modeSwitchMs, sClock.now());
        timer.modeSwitchMs = -1;
    }

    /**
     * E.g. "to 3840x2160@48.0, timed out, display said 3840x2160@48.0 id 9, not it", null for nothing known
     */
    @Nullable
    private static String describeModeSwitch(Timer timer, @Nullable String how) {
        List<String> parts = new ArrayList<>(timer.modeReports.size() + 2);

        if (timer.modeSwitchFrom != null) {
            parts.add("from " + timer.modeSwitchFrom);
        }

        if (timer.modeSwitchMode != null) {
            parts.add("to " + timer.modeSwitchMode);
        }

        if (how != null) {
            parts.add(how);
        }

        parts.addAll(timer.modeReports);

        return parts.isEmpty() ? null : TextUtils.join(", ", parts);
    }

    /**
     * The playback is sent elsewhere while it starts (e.g. back to 0:00 from a resume at its end, then skipped ahead): what its first
     * frame waited for is the last one's
     */
    public static void onSeek(long positionMs) {
        onSeek(positionMs, -1, -1);
    }

    /**
     * Of a live stream, where it was and where the live end is: its jump to the live position is made when it's within 1 s of it (see
     * VideoStateController#isLiveEnd). 2M1DY5CD -BwLZBMKW4g jumped there at 1.76 s, 15 s behind it since 0.74 s, by what wasn't known.
     *
     * @param fromMs where it was, -1 for not told
     * @param liveEndMs where the live stream's window ends, -1 for not told (e.g. not live)
     */
    public static void onSeek(long positionMs, long fromMs, long liveEndMs) {
        onSeek(positionMs, fromMs, liveEndMs, C.TIME_UNSET);
    }

    /**
     * @param windowEndAgoMs of a live stream, how long before now its window ends as the player has it (its manifest's), C.TIME_UNSET
     *                       for not told: a window made of formats fetched long ago ends that long ago (DPR56WAW #2: formats of 19m48s
     *                       before, a 26.8 s start, and nothing told where its window was)
     */
    public static void onSeek(long positionMs, long fromMs, long liveEndMs, long windowEndAgoMs) {
        Timer timer = getTimer();

        // Till it's recorded, its first frame or not (a tunneled one plays before it): the play's own seeks are kept from then (see
        // Plays#onSeek)
        if (timer == null || timer.prepareMs < 0) {
            return;
        }

        // Sent elsewhere, its decoder's way to the position is another's
        timer.keyframeResume = null;
        timer.seekToMs = positionMs;

        if (timer.seeks >= MAX_SEEKS) {
            return;
        }

        long now = sClock.now();
        timer.seeks++;
        // What sent it there (0J159Z0Z: the tunneled resumes that froze had one seek, the ones that played two, made by what wasn't known)
        String caller = describeSeekCaller(Thread.currentThread().getStackTrace());
        String detail = describeSeek(positionMs, fromMs, liveEndMs, windowEndAgoMs);
        addToBuffering(timer, STAGE_SEEK, caller != null ? detail + ", " + caller : detail, now, now);
    }

    /**
     * E.g. "to 9:11, live end 9:12, window end 19m48s ago" (see #describeSeek(long, long, long))
     */
    @VisibleForTesting
    static String describeSeek(long positionMs, long fromMs, long liveEndMs, long windowEndAgoMs) {
        String result = describeSeek(positionMs, fromMs, liveEndMs);

        if (windowEndAgoMs == C.TIME_UNSET) {
            return result;
        }

        return result + ", window end " + (windowEndAgoMs >= 0 ? formatAge(windowEndAgoMs) + " ago" : "in " + formatAge(-windowEndAgoMs));
    }

    /**
     * E.g. "to 0:30", "to 9:11, from 9:10, 850 ms before the live end", "to 9:11, live end 9:12". From 0:00, where a player that hasn't
     * gone anywhere in the window is (a start's restore), the distance is the place it's sent's: "to 23:59:45, 15000 ms before the live
     * end, from 0:00". The from's was the window's length (KpUfCFic_XY in NBFFQG45: "86400054 ms before the live end").
     */
    @VisibleForTesting
    static String describeSeek(long positionMs, long fromMs, long liveEndMs) {
        StringBuilder result = new StringBuilder("to ").append(VideoStart.formatPosition(positionMs));

        if (liveEndMs >= 0 && fromMs == 0 && positionMs > 0) {
            appendToLiveEnd(result, liveEndMs - positionMs);
            result.append(", from ").append(VideoStart.formatPosition(fromMs));

            return result.toString();
        }

        if (fromMs >= 0) {
            result.append(", from ").append(VideoStart.formatPosition(fromMs));
        }

        if (liveEndMs >= 0 && fromMs >= 0) {
            appendToLiveEnd(result, liveEndMs - fromMs);
        } else if (liveEndMs >= 0) {
            result.append(", live end ").append(VideoStart.formatPosition(liveEndMs));
        }

        return result.toString();
    }

    private static void appendToLiveEnd(StringBuilder result, long toEndMs) {
        result.append(", ").append(Math.abs(toEndMs)).append(toEndMs >= 0 ? " ms before the live end" : " ms past the live end");
    }

    /**
     * What the resume made of the keyframe before its position (e.g. KEYFRAME_GONE_BACK, see ExoPlayerController#maybeResumeFromKeyframe):
     * said after the frames on its "to the position" row. The last told counts.
     */
    public static void onKeyframeResume(String decision) {
        Timer timer = getTimer();

        if (timer != null && timer.prepareMs >= 0 && timer.firstFrameMs < 0) {
            timer.keyframeResume = decision;
        }
    }

    /**
     * The resume went back to its keyframe (see ExoPlayerController#maybeResumeFromKeyframe), told after its seek: the frames its
     * decoder had decoded on the way to the position get their "to the position" row now, till here, with what was made of the
     * keyframe. The first frame's row has the frames since the position was last set only, none after going back, so a resume that
     * went back on its re-check told nothing of the decision before, nor of the time its decoder spent: 547 ms and 816 ms of two
     * resumes had the seek's row alone (PQY6RA3A JjqlD2ilHPY 11:08:38, 11:21:11).
     *
     * @param decision e.g. "not worth going back, 162 ms to go, at 31 frames in 91 ms; re-checked: gone back to the keyframe, at 109
     *                 frames in 816 ms"
     * @param decodedFrames decoded on the way when it went back
     * @param skipStartMs {@link SystemClock#elapsedRealtime()} of the first of them, -1 for none
     */
    public static void onKeyframeGoneBack(String decision, int decodedFrames, long skipStartMs) {
        Timer timer = getTimer();

        if (timer == null || timer.prepareMs < 0 || timer.firstFrameMs >= 0) {
            return;
        }

        // On its own row: the frames decoded after its seek are another way's
        timer.keyframeResume = null;

        if (decodedFrames > 0 && skipStartMs >= timer.prepareMs) {
            addToBuffering(timer, STAGE_TO_POSITION, decodedFrames + " frames, " + decision, skipStartMs, sClock.now());
        }
    }

    /**
     * E.g. "not worth going back, 162 ms to go, at 31 frames in 91 ms": a decision, with the frames the decoder had decoded on its way
     * to the position as it was made and how long since the first of them. A decoder's first frames come out together (see
     * KeyframeResume#MIN_SETTLED_MS), and a row's frames and time at the first frame didn't tell what a decision had gone by.
     */
    public static String describeKeyframeProgress(String decision, int decodedFrames, long decodingMs) {
        return decision + ", at " + decodedFrames + " frames in " + Math.max(0, decodingMs) + " ms";
    }

    /**
     * A tunneled decoder was given the keyframe before the position the start was sent to (see
     * DebugInfoMediaCodecVideoRenderer#onQueueInputBuffer): a moment of the start (see STAGE_TUNNELED_KEYFRAME), till it's recorded.
     * MAX_TUNNELED_KEYFRAMES of them at most.
     *
     * @param behindMs how far before the position the keyframe is
     * @param decision what a resume made of it (e.g. KEYFRAME_GONE_BACK), null when nothing (e.g. not a resume)
     */
    public static void onTunneledKeyframe(long behindMs, @Nullable String decision) {
        Timer timer = getTimer();

        if (timer == null || timer.prepareMs < 0 || timer.tunneledKeyframes >= MAX_TUNNELED_KEYFRAMES) {
            return;
        }

        long now = sClock.now();
        timer.tunneledKeyframes++;
        addToBuffering(timer, STAGE_TUNNELED_KEYFRAME, describeTunneledKeyframe(behindMs, decision), now, now);
    }

    /**
     * E.g. "4474 ms behind, gone back to the keyframe", "320 ms behind, not worth going back", "0 ms behind"
     */
    @VisibleForTesting
    static String describeTunneledKeyframe(long behindMs, @Nullable String decision) {
        String behind = Math.max(0, behindMs) + " ms behind";

        return decision != null ? behind + ", " + decision : behind;
    }

    /**
     * E.g. "not worth going back, 380 ms to go": the decoder gets to the position sooner than going back costs, as it was estimated
     * (see KeyframeResume)
     *
     * @param isAfterAudio decided again once the audio came in (see KEYFRAME_AUDIO_LOADING)
     */
    public static String describeKeyframeNotWorthIt(long remainingMs, boolean isAfterAudio) {
        return describeKeyframeDecision(KEYFRAME_NOT_WORTH_IT + ", " + remainingMs + " ms to go", isAfterAudio);
    }

    /**
     * E.g. "gone back to the keyframe, audio loaded 106.2-138.0 s": what the audio held as the resume was decided. C933VEE6: the seek
     * back to a keyframe asked for 30 s of audio again, and nothing told where the audio loaded began.
     */
    public static String describeKeyframeAudio(String decision, long fromMs, long toMs) {
        return decision + String.format(Locale.US, ", audio loaded %.1f-%.1f s", fromMs / 1_000f, toMs / 1_000f);
    }

    /**
     * E.g. "decoder there already", "after the audio, gone back to the keyframe"
     *
     * @param isAfterAudio decided again once the audio came in (see KEYFRAME_AUDIO_LOADING)
     */
    public static String describeKeyframeDecision(String decision, boolean isAfterAudio) {
        return isAfterAudio ? KEYFRAME_AFTER_AUDIO + ", " + decision : decision;
    }

    /**
     * A resume not gone back to, decided again once the time it was told left was up (see KeyframeResume#getRecheckDelayMs): the
     * decision before, then the new one, e.g. "not worth going back, 408 ms to go; re-checked: gone back to the keyframe". An Amlogic
     * box's AV1 decoder took 1.3 s where 408 ms was told (NBFFQG45 G1hi8wvhDjk).
     *
     * @param before the decision it was made after, null for none
     */
    public static String describeKeyframeRecheck(@Nullable String before, String decision) {
        String recheck = KEYFRAME_RECHECKED + ": " + decision;

        return before != null ? before + "; " + recheck : recheck;
    }

    /**
     * Of a start's seek, the app's code that made it: the first of the app's frames past the ones that pass it on (e.g.
     * "VideoStateController.restoreState, resume", "ExoPlayerController.maybeResumeFromKeyframe"), null when none is the app's (e.g. a
     * test's)
     */
    @Nullable
    static String describeSeekCaller(StackTraceElement[] stack) {
        return describeCaller(stack, SEEK_PASS_THROUGHS, null);
    }

    /**
     * Of a play or a pause the app told the player (see ExoPlayerController#setPlayWhenReady), the app's code that told it, as a seek's
     * (see #describeSeekCaller): e.g. "PlaybackFragment.onSeekStarted". Null when none is the app's. D0NKKXXQ's first play counted six
     * pauses "by app", 0.1 s each, one at each 10 s skip: the skip's own pause, with nothing to tell it from the app pausing the video.
     */
    @Nullable
    public static String describeCommandCaller(StackTraceElement[] stack) {
        return describeCaller(stack, COMMAND_PASS_THROUGHS, null);
    }

    /**
     * As #describeCommandCaller, of a play or a pause told through the player's controls (see PlaybackFragment's control dispatcher), the
     * controls' own code named too: "PlaybackTransportControlGlue.onSeekStarted" is a skip's or a scrub's. 4XSMHQTK: hundreds of pauses
     * "by app", one at each skip, and none said what they were.
     */
    @Nullable
    public static String describeControlsCaller(StackTraceElement[] stack) {
        return describeCaller(stack, CONTROLS_PASS_THROUGHS, CONTROLS_PACKAGE);
    }

    /**
     * @param otherPackage whose code is named as the app's is, null for none
     */
    @Nullable
    private static String describeCaller(StackTraceElement[] stack, java.util.Set<String> passThroughs, @Nullable String otherPackage) {
        boolean isResume = false;

        for (StackTraceElement frame : stack) {
            String className = frame.getClassName();
            String method = frame.getMethodName();

            boolean isOwn = className.startsWith(APP_PACKAGE) || otherPackage != null && className.startsWith(otherPackage);

            if (!isOwn || className.startsWith(VideoStarts.class.getName())) {
                continue;
            }

            String simpleName = className.substring(className.lastIndexOf('.') + 1);
            int inner = simpleName.indexOf('$');
            simpleName = inner > 0 ? simpleName.substring(0, inner) : simpleName;

            if (simpleName.endsWith("Test")) {
                return null;
            }

            if (passThroughs.contains(method) || method.startsWith("lambda$")) {
                isResume |= "setResumePositionMs".equals(method);
                continue;
            }

            return simpleName + "." + method + (isResume ? ", resume" : "");
        }

        return isResume ? "resume" : null;
    }

    public static void onFirstFrame() {
        onFirstFrame(null);
    }

    /**
     * @param frame where it starts and what with, null when not known
     */
    public static void onFirstFrame(@Nullable FirstFrame frame) {
        Timer timer = getTimer();

        if (timer == null || timer.prepareMs < 0 || timer.firstFrameMs >= 0) {
            return;
        }

        timer.firstFrameMs = sClock.now();

        if (frame != null) {
            timer.positionMs = frame.positionMs;
            timer.video = frame.video;
            timer.videoBitrateKbps = frame.videoBitrateKbps;

            // No init of its own: a start's decoder took 0.56-1.9 s on Q9Z128AF and MGVXCBXR, and one kept takes none. From when it was
            // given the format, when that was told (see #onVideoFormat).
            if (!timer.hasVideoDecoder && frame.video != null) {
                long keptMs = timer.keptDecoderMs >= 0 ? timer.keptDecoderMs : timer.firstFrameMs;
                addToBuffering(timer, STAGE_DECODER_KEPT, timer.keptDecoder, keptMs, keptMs);
            }

            // Of this source: the renderer counts since its position was set. Gone back to the keyframe, it has none: its seek says so.
            if (frame.skippedFrames > 0 && frame.skipStartMs >= timer.prepareMs) {
                String frames = frame.skippedFrames + " frames";
                addToBuffering(timer, STAGE_TO_POSITION, timer.keyframeResume != null ? frames + ", " + timer.keyframeResume : frames,
                        frame.skipStartMs, timer.firstFrameMs);
            }

            if (frame.video != null) {
                boolean isOnTheWay = frame.skippedFrames > 0 && frame.skipStartMs >= timer.prepareMs;
                addFirstOutput(timer, isOnTheWay ? frame.skipStartMs : timer.firstFrameMs);
            }
        }

        maybeFinish(timer, true);

        // Not playing at its first frame: what the player's check to start says while it waits (see STAGE_START_CHECK)
        if (sTimer == timer && timer.playingMs < 0) {
            sScheduler.cancel(sPollStartCheck);
            sScheduler.schedule(sPollStartCheck, START_CHECK_POLL_MS);
        }
    }

    /**
     * See STAGE_FIRST_OUTPUT. Not with the first chunk still loading: what the decoder had of it isn't known.
     *
     * @param outputMs when the decoder gave its first frame
     */
    private static void addFirstOutput(Timer timer, long outputMs) {
        Group buffering = timer.findOpen(STAGE_BUFFERING);

        if (buffering == null) {
            return;
        }

        boolean isDecoderKnown = false;
        boolean isChunkLoaded = false;
        long readyMs = -1;

        for (VideoStart.Stage stage : buffering.children) {
            boolean isDecoder = STAGE_VIDEO_DECODER.equals(stage.name) || STAGE_DECODER_KEPT.equals(stage.name);
            boolean isChunk = STAGE_FIRST_VIDEO_CHUNK.equals(stage.name);

            if (stage.endMs > outputMs) {
                continue;
            }

            isDecoderKnown |= isDecoder;
            isChunkLoaded |= isChunk;

            // Sent elsewhere (a seek, back to its keyframe): its frames are from there
            if (isDecoder || isChunk || STAGE_SEEK.equals(stage.name)) {
                readyMs = Math.max(readyMs, stage.endMs);
            }
        }

        if (isDecoderKnown && isChunkLoaded && readyMs >= 0 && outputMs - readyMs >= FIRST_OUTPUT_MIN_MS) {
            addToBuffering(timer, STAGE_FIRST_OUTPUT, null, readyMs, outputMs);
        }
    }

    /**
     * While the start waits with its first frame up: the player's last check of whether to start, kept when it said no
     */
    private static void pollStartCheck() {
        Timer timer = sTimer;

        if (timer == null || timer.firstFrameMs < 0 || timer.playingMs >= 0) {
            return;
        }

        String text = readCheckText();
        String check = toNoStart(text);

        if (check != null) {
            timer.startCheck = check;
            timer.startCheckEndMs = -1;
        } else if (text != null && text.startsWith("start") && timer.startCheck != null && timer.startCheckEndMs < 0) {
            // It may start now: what it waits on from here isn't the load control (e.g. the AFR pause)
            timer.startCheckEndMs = sClock.now();
        }

        if (LoadsInFlight.isLoading(Connections.TRACK_SUBTITLE)) {
            timer.subtitlesLastSeenMs = sClock.now();
            timer.subtitlesFirstSeenMs = timer.subtitlesFirstSeenMs >= 0 ? timer.subtitlesFirstSeenMs : timer.subtitlesLastSeenMs;
        }

        sScheduler.schedule(sPollStartCheck, START_CHECK_POLL_MS);
    }

    /**
     * The player's last check of whether to start, when it said no, without how long ago it was, e.g. "no start: buffered 1.20 s of
     * 2.50 s needed, loading, not ready: video". Null for none.
     */
    @Nullable
    private static String readStartCheck() {
        return toNoStart(readCheckText());
    }

    /**
     * The player's last check of whether to start, as it tells it (see StartPlaybackCheck#describe), null for none
     */
    @Nullable
    private static String readCheckText() {
        try {
            return sStartCheck.get();
        } catch (RuntimeException e) {
            return null; // diagnostics only
        }
    }

    /**
     * Of the check's text (see #readCheckText), when it said no: without how long ago it was. Null otherwise.
     */
    @Nullable
    private static String toNoStart(@Nullable String check) {
        if (check == null || !check.startsWith("no start")) {
            return null;
        }

        int ago = check.lastIndexOf(", ");

        return check.endsWith(" ago") && ago > 0 ? check.substring(0, ago) : check;
    }

    /**
     * The player's state changed: ready and paused (by the user, or prepared so) still when its time is up, the start is paused, not
     * stuck (see #giveUp). Before #onPlaying.
     *
     * @param isReady it can play from where it is (ExoPlayer's STATE_READY)
     */
    public static void onPlayerState(boolean isReady, boolean playWhenReady) {
        Timer timer = getTimer();

        if (timer == null || timer.prepareMs < 0) {
            return;
        }

        // The user's pause or play while it starts, ready or not: a start held by a pause is told from one no timer saw (6Z4EERJW: ~27 s
        // not ready after a scrub, no stall recorded, and nothing said whether it was paused)
        if (timer.playWhenReady != null && timer.playWhenReady != playWhenReady && timer.playPauses < MAX_PLAY_PAUSES) {
            long now = sClock.now();
            timer.playPauses++;
            addToBuffering(timer, playWhenReady ? STAGE_PLAY : STAGE_PAUSE, isReady ? null : "not ready", now, now);
        }

        timer.playWhenReady = playWhenReady;

        if (!isReady || playWhenReady) {
            // A late one's pause is over: given up at its minute again, not at the pause's end (see below)
            if (timer.isLate && timer.pausedMs >= 0) {
                sScheduler.cancel(sGiveUp);
                sScheduler.schedule(sGiveUp, Math.max(0, MAX_RECORDED_MS - (sClock.now() - timer.t0)));
            }

            timer.pausedMs = -1;
        } else if (timer.pausedMs < 0) {
            timer.pausedMs = sClock.now();

            // Past its 15 s (see #giveUp): still paused a while after, paused from now, as it would have been then. Else a play long
            // after would count the pause as start time, and a leave would read as never ready.
            if (timer.isLate) {
                sScheduler.cancel(sGiveUp);
                sScheduler.schedule(sGiveUp, LATE_PAUSED_MS);
            }
        }
    }

    /**
     * The player has nothing more to do where it is, before the start played: a moment, e.g. "ended at 3:10.1 of 3:10.2". A4XC89JA
     * OQgUvDIu1Q4: a live start joined 95 ms before its window's end stood still for 11.7 s with no load running, till the user pressed
     * play, and nothing said that the player had ended there.
     *
     * @param isEnded it played to its end, false for idle (stopped, or an error)
     * @param durationMs of what it plays, 0 or less for not known
     */
    public static void onPlayerStopped(boolean isEnded, long positionMs, long durationMs) {
        Timer timer = getTimer();

        if (timer == null || timer.prepareMs < 0 || timer.playingMs >= 0 || timer.playerStops >= MAX_PLAYER_STOPS) {
            return;
        }

        timer.playerStops++;
        String state = (isEnded ? "ended at " : "idle at ") + formatPositionTenths(Math.max(0, positionMs));
        long now = sClock.now();
        addToBuffering(timer, STAGE_PLAYER_STATE, durationMs > 0 ? state + " of " + formatPositionTenths(durationMs) : state, now, now);
    }

    /**
     * The player is ready and plays
     *
     * @param hasSurface the video is shown: with none, no frame is
     */
    public static void onPlaying(boolean hasSurface) {
        onPlaying(hasSurface, -1);
    }

    /**
     * @param positionMs where it plays from, -1 for not known
     */
    public static void onPlaying(boolean hasSurface, long positionMs) {
        Timer timer = getTimer();

        if (timer == null || timer.prepareMs < 0) {
            return;
        }

        if (timer.playingMs < 0) {
            long now = sClock.now();
            long sinceMs = sPlayingSince.get();
            // Of this source: not of the player before it
            timer.playingMs = sinceMs >= 0 && sinceMs >= timer.prepareMs && sinceMs <= now ? sinceMs : now;
            long lateMs = now - timer.playingMs;

            if (lateMs >= TOLD_LATE_MIN_MS) {
                addToBuffering(timer, STAGE_TOLD_LATE, String.format(Locale.US, "%.1f s later", lateMs / 1_000f), timer.playingMs,
                        timer.playingMs);
            }

            // What it played till now isn't a move
            long fromMs = positionMs >= 0 ? Math.max(0, positionMs - (long) (lateMs * PlaybackSpeed.get())) : -1;

            // Not where its seek sent it: a track's samples from before the position were played, or a live one's moved (KR3PR5X5 #1)
            if (fromMs >= 0 && timer.seekToMs >= 0 && Math.abs(fromMs - timer.seekToMs) >= POSITION_MOVED_MIN_MS) {
                // Which renderer got ready first: whether the sound ran ahead of the picture (see RendererWaits#describeReadyOrder)
                String readyOrder = RendererWaits.describeReadyOrder();
                String moved = describePositionMoved(fromMs, timer.seekToMs);
                addToBuffering(timer, STAGE_POSITION_MOVED, readyOrder != null ? moved + ", " + readyOrder : moved, timer.playingMs,
                        timer.playingMs);
            }
        }

        maybeFinish(timer, hasSurface);
    }

    /**
     * E.g. "played from 22:10.4, 7.6 s before the seek's 22:18.0"
     */
    static String describePositionMoved(long positionMs, long seekToMs) {
        long movedMs = positionMs - seekToMs;

        return String.format(Locale.US, "played from %s, %.1f s %s the seek's %s", formatPositionTenths(positionMs),
                Math.abs(movedMs) / 1_000f, movedMs < 0 ? "before" : "after", formatPositionTenths(seekToMs));
    }

    /**
     * E.g. "22:10.4", "1:02:03.5"
     */
    private static String formatPositionTenths(long positionMs) {
        return VideoStart.formatPosition(positionMs) + "." + positionMs % 1_000 / 100;
    }

    /**
     * How the first seconds of a video that played went, or what it played of them when it was left sooner: added to its start, which
     * says nothing of them (it ends at the first frame)
     */
    public static void onFrames(PlaybackHealth.StartFrames frames) {
        onFrames(frames, null);
    }

    /**
     * @param rebuild its sound made again for a clock that stood still, null when it wasn't
     */
    public static void onFrames(PlaybackHealth.StartFrames frames, @Nullable StartClock.Rebuild rebuild) {
        Long ts = frames.videoId != null ? sPlayed.remove(frames.videoId) : null;

        if (ts == null) {
            return;
        }

        JSONObject result = new JSONObject();

        try {
            result.put("playedMs", frames.playedMs);
            // A 50 fps video's first 10 s at 1.5x are 75 frames a second: its drops are of that rate (0HCC641V)
            result.put("speed", Double.parseDouble(Float.toString(PlaybackSpeed.get())));
            result.put("rendered", frames.renderedFrames);
            result.put("dropped", frames.droppedFrames);
            result.put("droppedToKeyframes", frames.droppedToKeyframes);
            result.put("longestFrozenMs", frames.longestFrozenMs);

            // Whether the picture waited on an audio timestamp that didn't advance, and for how long: below what's a failure too
            PlaybackHealth.StartAudioClock audio = frames.audioClock;

            if (audio != null) {
                result.put("audioTimestampState", audio.timestampState);
                result.put("audioFramesMismatches", audio.framesMismatches);
                result.put("audioClockMismatches", audio.clockMismatches);
                result.put("audioHoldReleases", audio.holdReleases);
                result.put("audioLongestHoldMs", audio.longestHoldMs);

                if (audio.holdSkips >= 0) {
                    result.put("audioHoldSkips", audio.holdSkips);
                }
            }

            if (rebuild != null) {
                result.put("soundRebuiltAfterMs", rebuild.afterMs);
                result.put("clockMovedAfterRebuildMs", rebuild.movedAfterMs);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        sFramesRecorder.record(ts, result);
    }

    /**
     * Forgotten, not recorded: it wasn't the user's (e.g. a crash's restore)
     */
    public static void cancel() {
        if (sTimer != null) {
            Log.d(TAG, "Video start cancelled: %s", sTimer.videoId);
        }

        sTimer = null;
        sScheduler.cancel(sGiveUp);
        sScheduler.cancel(sPollStartCheck);
        updateStartInProgress();
    }

    /**
     * The player's screen went behind another while the video starts (not a dialog of its own, nor PIP, see
     * VideoStartController#onViewPaused): left, unless it's back within VIEW_PAUSED_MS, as of when it went. A remote's start into a
     * process just begun was recorded as left at 2.2 s, and the video played on to its end: the next start of that process, 15.6 min
     * later, was the autoplay of a video prefetched while it played (0HCC641V gN3LBlDbUjs). Its screen came up, was behind something
     * for a moment as the app came up, and the start was over for good.
     */
    public static void onViewPaused() {
        Timer timer = sTimer;

        if (timer == null || timer.behindMs >= 0) {
            return;
        }

        timer.behindMs = sClock.now();
        sScheduler.cancel(sLeaveBehind);
        sScheduler.schedule(sLeaveBehind, VIEW_PAUSED_MS);
    }

    /**
     * The player was let go with its screen (stopped or closed), not for a restart (see #onEngineReleased): left, unless it's made again
     * in a moment, as with the screen behind another. 8Y8GQD8P 8o3dqoNen1k: the next video began by itself as the player was being
     * closed, after its screen had gone behind (see #onViewPaused, which marks a start that runs already). Its engine was let go 0.95 s
     * in, none was made again, and the start was waited for till it was given up at 60 s, as one that was lost.
     */
    public static void onEngineLetGo() {
        onViewPaused();
    }

    /**
     * The player's screen is in front again: its start goes on, the time behind as a row of its own
     */
    public static void onViewResumed() {
        sScheduler.cancel(sLeaveBehind);
        Timer timer = sTimer;

        if (timer == null || timer.behindMs < 0) {
            return;
        }

        timer.open(STAGE_SCREEN_BEHIND, null, timer.behindMs).endMs = sClock.now();
        timer.behindMs = -1;
    }

    private static void leaveBehind() {
        Timer timer = sTimer;

        if (timer != null && timer.behindMs >= 0) {
            abandon(VideoStart.OUTCOME_LEFT, timer.behindMs);
        }
    }

    /**
     * The start going on never played: it's recorded as it is, with why (see VideoStart#OUTCOME_LEFT), unless it was left at once
     */
    public static void abandon(String outcome) {
        Timer timer = sTimer;
        // Left with its screen behind another (e.g. the player closed there): as of when it went. The app's own verdicts (unplayable,
        // upcoming) and another video's start are as of now.
        boolean isLeftBehind = timer != null && timer.behindMs >= 0 && VideoStart.OUTCOME_LEFT.equals(outcome);
        abandon(outcome, isLeftBehind ? timer.behindMs : -1);
    }

    /**
     * @param atMs when it was left, in the clock's time (e.g. when its screen went behind another, see #onViewPaused), -1 for now
     */
    private static void abandon(String outcome, long atMs) {
        Timer timer = sTimer;

        if (timer == null) {
            return;
        }

        sTimer = null;
        sScheduler.cancel(sGiveUp);
        sScheduler.cancel(sLeaveBehind);
        sScheduler.cancel(sPollStartCheck);
        updateStartInProgress();
        long now = atMs >= 0 ? atMs : sClock.now();

        // A reload after a start that gave up, that didn't play either: counted, not recorded (see #onReload)
        if (timer.isRecovery) {
            Log.d(TAG, "Recovery reload %s after %d ms: %s", outcome, now - timer.t0, timer.videoId);
            return;
        }

        // Unplayable (or not begun) is the app's own outcome, not the user skipping it
        if (now - timer.t0 < MIN_ABANDONED_MS && !Helpers.equalsAny(outcome, VideoStart.OUTCOME_UNPLAYABLE, VideoStart.OUTCOME_UPCOMING)) {
            Log.d(TAG, "Video start %s after %d ms: %s", outcome, now - timer.t0, timer.videoId);
            return;
        }

        // Ready and paused when it was left: paused, timed till it was ready, as it would have been then (see #onPlayerState). Not
        // finished as a play: the player is closing. Before its 15 s too: ZDE2XT95's two Shorts opened by "next" showed their first frame
        // at 1.4 s with 32-36 s buffered and were left at 4.7 s and 9.7 s, recorded as never played, as if they were stuck.
        boolean isPaused = timer.pausedMs >= 0 && Helpers.equalsAny(outcome, VideoStart.OUTCOME_LEFT, VideoStart.OUTCOME_REPLACED);
        record(isPaused ? build(timer, Math.max(timer.pausedMs, timer.firstFrameMs), VideoStart.OUTCOME_PAUSED)
                : build(timer, now, outcome));

        if (VideoStart.OUTCOME_GAVE_UP.equals(outcome)) {
            // Its reloads are timed till one plays (see #onReload)
            sRecoveryId = timer.videoId;
            sRecoveryFromMs = timer.t0;
            sRecoveryReloads = 0;
        }
    }

    /**
     * A video starts: from the user's action till it plays, is left or given up (see MAX_RECORDED_MS)
     */
    public static boolean isStartInProgress() {
        return getTimer() != null;
    }

    /**
     * The services are told whether a start is going on, each time that changes, whatever its outcome: a TV poToken refresh falling due
     * meanwhile waits for its end (see ServiceManager#setStartInProgress). One built its WebView on the main thread 4 s into a start
     * (Q9Z128AF #1).
     */
    private static void updateStartInProgress() {
        boolean isInProgress = sTimer != null;

        if (sIsReplacing || isInProgress == sIsStartInProgressTold) {
            return;
        }

        sIsStartInProgressTold = isInProgress;

        try {
            sStartProgress.set(isInProgress);
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't tell the start: %s", e.getMessage());
        }
    }

    private static void tellStartInProgress(boolean isInProgress) {
        YouTubeServiceManager.instance().setStartInProgress(isInProgress);
    }

    /**
     * The start going on, as it is now: what it's waiting for. Null with none.
     */
    @Nullable
    public static VideoStart snapshot() {
        Timer timer = getTimer();

        return timer != null ? build(timer, sClock.now(), VideoStart.OUTCOME_WAITING) : null;
    }

    private static void maybeFinish(Timer timer, boolean hasSurface) {
        if (timer.playingMs < 0 || (timer.firstFrameMs < 0 && hasSurface)) {
            return;
        }

        finish(timer, Math.max(timer.playingMs, timer.firstFrameMs), VideoStart.OUTCOME_PLAYED);
    }

    /**
     * Not playing 15 s after the user's action: recorded as paused if it's been ready and paused since (by the user, or started so),
     * timed till it was ready. A paused start was recorded as given up, as if it were stuck: one that showed its first frame with 54 s
     * buffered, then played 97 s once the user played it. Otherwise it's late: timed on till it plays or is left, given up at
     * MAX_RECORDED_MS.
     */
    private static void giveUp() {
        Timer timer = sTimer;

        if (timer == null) {
            return;
        }

        if (timer.pausedMs >= 0) {
            finish(timer, Math.max(timer.pausedMs, timer.firstFrameMs), VideoStart.OUTCOME_PAUSED);
            return;
        }

        long leftMs = MAX_RECORDED_MS - (sClock.now() - timer.t0);

        if (leftMs > 0) {
            timer.isLate = true;
            sScheduler.cancel(sGiveUp);
            sScheduler.schedule(sGiveUp, leftMs);
            return;
        }

        // Its screen behind another before its time was up (see #onViewPaused): the user left it then, it didn't give up
        abandon(timer.behindMs >= 0 ? VideoStart.OUTCOME_LEFT : VideoStart.OUTCOME_GAVE_UP);
    }

    /**
     * It got ready (see VideoStart#isReady): the video plays from it, its first seconds are added to it once they're played
     */
    private static void finish(Timer timer, long endMs, String outcome) {
        sTimer = null;
        sScheduler.cancel(sGiveUp);
        sScheduler.cancel(sLeaveBehind);
        sScheduler.cancel(sPollStartCheck);
        updateStartInProgress();
        sReloadableId = timer.videoId;

        if (timer.isRecovery) {
            // E.g. "reload 4 since a start gave up 67 s before it"
            timer.open(STAGE_RECOVERY, "reload " + sRecoveryReloads + " since a start gave up " + (timer.t0 - sRecoveryFromMs) / 1_000
                    + " s before it", timer.t0).endMs = timer.t0;
        }

        if (timer.videoId.equals(sRecoveryId)) {
            sRecoveryId = null;
        }
        // The same video again: its new start
        sPlayed.remove(timer.videoId);
        sPlayed.put(timer.videoId, timer.ts);

        for (Iterator<String> oldest = sPlayed.keySet().iterator(); sPlayed.size() > MAX_PLAYED; ) {
            oldest.next();
            oldest.remove();
        }
        record(build(timer, endMs, outcome));
        // After it's recorded: how its play goes on from here is added to it (see Plays)
        Plays.onStarted(timer.videoId, timer.ts, VideoStart.OUTCOME_PLAYED.equals(outcome));
    }

    private static void record(VideoStart start) {
        // FIX: off the main thread: drawn there as the video begins to play, it held it for 368 ms, frames dropped with it (66RYAMN4 #1)
        sGraphExecutor.execute(() -> logGraph(StartGraphText.render(start)));
        sRecorder.record(start);

        if (sListener != null) {
            sListener.onTimed(start);
        }
    }

    /**
     * In entries under the size logcat cuts them at, whole lines each
     */
    private static void logGraph(String graph) {
        StringBuilder entry = new StringBuilder();

        for (String line : graph.split("\n")) {
            if (entry.length() > 0 && entry.length() + line.length() + 1 > MAX_LOG_ENTRY) {
                android.util.Log.i(LOG_TAG, entry.toString());
                entry.setLength(0);
            }

            if (entry.length() > 0) {
                entry.append('\n');
            }

            entry.append(line);
        }

        if (entry.length() > 0) {
            android.util.Log.i(LOG_TAG, entry.toString());
        }
    }

    /**
     * The timer isn't changed: a start going on is built again each time it's looked at (see #snapshot)
     *
     * @param endMs when it played, or was given up or looked at
     */
    private static VideoStart build(Timer timer, long endMs, String outcome) {
        // Ready to play (played, or paused then): its stages ended by then
        boolean isReady = VideoStart.OUTCOME_PLAYED.equals(outcome) || VideoStart.OUTCOME_PAUSED.equals(outcome);
        boolean isLookedAt = VideoStart.OUTCOME_WAITING.equals(outcome);
        // It played before the main thread heard of it (see STAGE_TOLD_LATE): what came in between isn't of the start
        boolean isPlayed = VideoStart.OUTCOME_PLAYED.equals(outcome);
        List<VideoStart.Stage> stages = new ArrayList<>();
        List<Group> groups = new ArrayList<>(timer.groups);
        Collections.sort(groups, (a, b) -> Long.compare(a.startMs, b.startMs));
        Comparator<VideoStart.Stage> byStart =
                (a, b) -> a.startMs != b.startMs ? Long.compare(a.startMs, b.startMs) : Integer.compare(a.depth, b.depth);
        Group buffering = timer.findOpen(STAGE_BUFFERING);
        Group formats = timer.findOpen(STAGE_FORMATS);
        List<VideoStart.Stage> bufferingExtras = getBufferingExtras(timer, endMs);

        if (buffering == null) {
            // E.g. a display mode switch before the player buffers: rows of their own
            for (VideoStart.Stage extra : bufferingExtras) {
                Group group = new Group(extra.name, extra.detail, extra.startMs);
                group.endMs = extra.endMs;
                groups.add(group);
            }

            Collections.sort(groups, (a, b) -> Long.compare(a.startMs, b.startMs));
        }

        for (Group group : groups) {
            boolean isOpen = group.endMs < 0;

            // Begun after the record's end, e.g. the engine released by leaving a late start recorded paused at its pause (see #abandon):
            // not of it
            if (group.startMs > endMs) {
                continue;
            }

            // Leaving the player released its engine: no restart
            if (isOpen && STAGE_ENGINE_RESTART.equals(group.name) && VideoStart.OUTCOME_LEFT.equals(outcome)) {
                continue;
            }

            long groupEndMs = isOpen ? endMs : isPlayed ? Math.min(group.endMs, endMs) : group.endMs;
            // Not played, it hadn't ended
            // Of the player's screen still being made, what held the main thread so far: TSXEVZD3's wasn't there after 61 s, and nothing
            // told why
            String groupDetail = isOpen && STAGE_PLAYER_SCREEN.equals(group.name) ? MainThreadHolds.getScreenHold() : group.detail;
            String detail = isOpen && !isReady ? (groupDetail != null ? groupDetail + ", " + DETAIL_GOING : DETAIL_GOING) : groupDetail;
            stages.add(new VideoStart.Stage(group.name, detail, 0, group.startMs - timer.t0, groupEndMs - timer.t0));
            List<VideoStart.Stage> children = isPlayed ? cutAt(group.children, endMs) : new ArrayList<>(group.children);

            if (group == buffering) {
                children.addAll(bufferingExtras);
            } else if (group == formats) {
                children.addAll(getFetchSoFar(timer, endMs));
            }

            Collections.sort(children, byStart); // stable: a fetch's stages keep their order

            for (VideoStart.Stage child : children) {
                // Too short to see, unless it's a moment, or how a poToken was got at once (e.g. none, see PoTokenGate#getPoToken)
                if (child.getDurationMs() < 1 && child.getCategory() != VideoStart.Category.MARK
                        && child.getCategory() != VideoStart.Category.POTOKEN) {
                    continue;
                }

                stages.add(new VideoStart.Stage(child.name, child.detail, child.depth, child.startMs - timer.t0, child.endMs - timer.t0));
            }
        }

        if (timer.firstFrameMs >= 0) {
            long frameMs = timer.firstFrameMs - timer.t0;
            stages.add(new VideoStart.Stage(STAGE_FIRST_FRAME, null, 0, frameMs, frameMs));
        }

        // Whether the run's first video found ready what the warm-up was to get ready, or the warm-up never ran. Still going then, when
        // it ended is in the next starts'.
        boolean isWarmUpFollowUp = !timer.isFirstOfRun && sWarmUpFollowUps > 0;
        List<VideoStart.WarmUp> warmUps = (timer.isFirstOfRun || isWarmUpFollowUp) && !isLookedAt ? buildWarmUps(timer, endMs) : null;

        if (warmUps != null) {
            sWarmUpFollowUps = !hasOpen(warmUps) ? 0 : timer.isFirstOfRun ? MAX_WARM_UP_FOLLOW_UPS : sWarmUpFollowUps - 1;
        }
        // E.g. starved of memory: of one that never played, and of a slow one that played (see STATE_PLAYED_MIN_MS). And of any one
        // while the heap holds a lot, with what it holds (see HeapContents): KZT4NKF7's heap went from 277 to 374 of 384 MB over a
        // video that played with no failure, and only the stalls before and after it said so. The starts of a process date it.
        boolean isSlowPlayed = VideoStart.OUTCOME_PLAYED.equals(outcome) && endMs - timer.t0 >= STATE_PLAYED_MIN_MS;
        JSONObject state = !isLookedAt && (!isReady || isSlowPlayed || sIsHeapHigh.isHigh()) ? sState.get() : null;
        // The run's first: how the process before ended (A82ZMX0Z's process restarted three times, 13-34 s after the user left a video,
        // and nothing said why)
        JSONObject previousExit = timer.isFirstOfRun && !isLookedAt ? getPreviousExitSafely() : null;

        VideoStart start = new VideoStart(timer.ts, timer.videoId, timer.trigger, timer.isFirstOfRun, timer.sinceProcessStartMs,
                timer.client, timer.protocol, timer.engine, timer.isCached, outcome, endMs - timer.t0, stages, timer.positionMs, timer.video,
                timer.videoBitrateKbps, warmUps, state, timer.reason, previousExit);
        start.origin = timer.origin;
        start.signedIn = timer.signedIn;
        start.mediaNetworks = timer.mediaNetworks;

        if (!isLookedAt) {
            addSettings(start);
        }

        // The first one recorded since an install or an update: its code wasn't compiled yet
        start.afterUpdate = !isLookedAt ? getAfterUpdateSafely() : null;

        return start;
    }

    /**
     * What it was made with: the picture off, the AFR, and the network it went over
     */
    private static void addSettings(VideoStart start) {
        Context context = sContext;

        if (context == null) {
            return;
        }

        try {
            PlayerData playerData = PlayerData.instance(context);
            start.isPictureOff = playerData.isVideoOff();
            start.afr = AfrStatus.describeForStart(playerData);
            start.transport = DeviceCapabilities.getNetworkTransport(context);
        } catch (RuntimeException e) {
            // E.g. the system's service died: recorded without them
            Log.e(TAG, "Can't tell what the start was made with: %s", e.getMessage());
        }
    }

    @Nullable
    private static JSONObject getAfterUpdateSafely() {
        try {
            return sAfterUpdate.get();
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't tell whether the app was updated: %s", e.getMessage());
            return null;
        }
    }

    @Nullable
    private static JSONObject getAfterUpdate() {
        return sContext != null ? AppUpdates.takeFirstStart(sContext) : null;
    }

    @Nullable
    private static JSONObject getPreviousExitSafely() {
        try {
            return sPreviousExit.get();
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't read the previous exit: %s", e.getMessage());
            return null;
        }
    }

    /**
     * The warm-ups that began before the start's end: as they are now, a step that ended after it too
     */
    private static List<VideoStart.WarmUp> buildWarmUps(Timer timer, long endMs) {
        List<VideoStart.WarmUp> result = new ArrayList<>();

        try {
            for (WarmUps.Run run : sWarmUps.get()) {
                if (run.startMs > endMs) {
                    continue;
                }

                List<VideoStart.WarmUpStep> steps = new ArrayList<>();

                for (WarmUps.Step step : run.steps) {
                    steps.add(new VideoStart.WarmUpStep(step.name, step.startMs - timer.t0,
                            step.isOpen() ? VideoStart.WarmUp.OPEN : step.endMs - timer.t0, step.result, step.detail));
                }

                result.add(new VideoStart.WarmUp(run.startMs - timer.t0, run.isOpen() ? VideoStart.WarmUp.OPEN : run.endMs - timer.t0,
                        steps));
            }
        } catch (RuntimeException e) {
            // Recorded without them
            Log.e(TAG, "Can't read the warm-ups: %s", e.getMessage());
        }

        return result;
    }

    private static boolean hasOpen(List<VideoStart.WarmUp> warmUps) {
        for (VideoStart.WarmUp warmUp : warmUps) {
            if (warmUp.isOpen()) {
                return true;
            }

            for (VideoStart.WarmUpStep step : warmUp.steps) {
                if (step.isOpen()) {
                    return true;
                }
            }
        }

        return false;
    }

    @Nullable
    private static JSONObject getState() {
        return sContext != null ? DeviceCapabilities.buildStartState(sContext) : null;
    }

    @Nullable
    private static JSONObject getPreviousExit() {
        return sContext != null ? AppExits.describePreviousExit(sContext) : null;
    }

    /**
     * The stages up to the start's end, without what was recorded after it (see STAGE_TOLD_LATE)
     */
    private static List<VideoStart.Stage> cutAt(List<VideoStart.Stage> stages, long endMs) {
        List<VideoStart.Stage> result = new ArrayList<>();

        for (VideoStart.Stage stage : stages) {
            if (stage.startMs > endMs) {
                continue;
            }

            result.add(stage.endMs <= endMs ? stage : new VideoStart.Stage(stage.name, stage.detail, stage.depth, stage.startMs, endMs));
        }

        return result;
    }

    /**
     * What the buffering waits for at the time, not ended yet: the first segments still loading, a display mode switch, the player
     * holding its loading back
     */
    private static List<VideoStart.Stage> getBufferingExtras(Timer timer, long endMs) {
        List<VideoStart.Stage> result = new ArrayList<>();

        for (int chunk = 0; chunk < CHUNK_STAGES.length; chunk++) {
            // Still loading: it played from what had come, or it's what doesn't come
            if (!timer.isChunkLoaded[chunk] && timer.chunkLoadMs[chunk] >= 0) {
                LoadsInFlight.Progress progress = LoadsInFlight.getProgress(CHUNK_LOADS[chunk], timer.prepareMs);
                String detail = withProgress(withMediaStart(DETAIL_LOADING, timer.chunkMediaMs[chunk]), progress);
                result.add(new VideoStart.Stage(CHUNK_STAGES[chunk], detail, 1, timer.chunkLoadMs[chunk], endMs));
            }
        }

        for (int chunk = 0; chunk < INIT_AGAIN_STAGES.length; chunk++) {
            // Asked again: the first one's answer had no init segment, or the format changed
            if (timer.initAgainLoads[chunk] > 0) {
                String detail = String.format(Locale.US, "%d more, %s", timer.initAgainLoads[chunk],
                        formatBytes(timer.initAgainBytes[chunk]));

                // What the first answer held instead of the init segment (see SabrInitParts), e.g. "the first held 35:120 42:60"
                if (timer.initFirstParts[chunk] != null) {
                    detail += ", the first held " + timer.initFirstParts[chunk];
                }

                result.add(new VideoStart.Stage(INIT_AGAIN_STAGES[chunk], detail, 1, timer.initAgainStartMs[chunk],
                        Math.min(timer.initAgainEndMs[chunk], endMs)));
            }
        }

        if (timer.subtitleLoadMs >= 0) {
            result.add(new VideoStart.Stage(STAGE_SUBTITLE_FILE, DETAIL_LOADING, 1, timer.subtitleLoadMs, endMs));
        }

        if (timer.modeSwitchMs >= 0) {
            result.add(new VideoStart.Stage(STAGE_MODE_SWITCH, DETAIL_GOING, 1, timer.modeSwitchMs, endMs));
        }

        if (timer.afrPauseMs >= 0) {
            result.add(new VideoStart.Stage(STAGE_AFR_PAUSE, timer.afrPauseDetail + ", " + DETAIL_GOING, 1, timer.afrPauseMs, endMs));
        }

        // The decoder kept was given the format and no frame came yet: told at its first frame otherwise (see #onFirstFrame). Not
        // while another may still be made in its place (see KEPT_NO_FRAME_MIN_MS).
        if (timer.keptDecoderMs >= 0 && !timer.hasVideoDecoder && timer.firstFrameMs < 0
                && endMs - timer.keptDecoderMs >= KEPT_NO_FRAME_MIN_MS) {
            result.add(new VideoStart.Stage(STAGE_DECODER_KEPT, timer.keptDecoder + ", no frame yet", 1, timer.keptDecoderMs,
                    timer.keptDecoderMs));
        }

        if (timer.prepareMs >= 0) {
            // The player didn't load (e.g. its buffer was full): what a segment asked for late waited for
            result.addAll(sLoadHolds.take(timer.prepareMs, endMs));
            // A new connection to the server, and each request's wait for the answer: without a long one, a slow segment is slow to
            // come
            result.addAll(sConnections.take(timer.prepareMs, endMs));
            // What's asked for beside them: it takes the same line and CPU
            result.addAll(AheadRequests.take(timer.prepareMs, endMs));
            // A wait asked for by the server and not waited: what's asked for in it may be answered late
            result.addAll(sBackoffs.take(timer.prepareMs, endMs));
            // A live stream at its head: the next segment wasn't there yet, and its request waits
            result.addAll(sLiveHeadWaits.take(timer.prepareMs, endMs));
            // The player's own thread stood still: nothing is asked for, read or seeked meanwhile
            result.addAll(sThreadHolds.take(timer.prepareMs, endMs));
            // An init or a request after a seek sent again: its first try's wait, and where the second went
            result.addAll(sInitResends.take(timer.prepareMs, endMs));
            // Whether the server took the poToken: past its grace period, it sends no media with one it hasn't
            result.addAll(sProtection.take(timer.videoId, timer.prepareMs, endMs));
            // A load that failed: the player waits before it tries again, a gap with no row of its own
            result.addAll(sLoadErrors.take(timer.prepareMs, endMs));
        }

        // Its first frame was shown and it didn't play: what it waited on from there
        if (timer.firstFrameMs >= 0 && endMs - timer.firstFrameMs >= AFTER_FRAME_MIN_MS) {
            for (int track = 0; track < MORE_CHUNK_STAGES.length; track++) {
                if (timer.moreChunkLoads[track] > 0 && timer.moreChunkStartMs[track] < endMs) {
                    String detail = String.format(Locale.US, "%d, %s", timer.moreChunkLoads[track],
                            formatBytes(timer.moreChunkBytes[track]));
                    result.add(new VideoStart.Stage(MORE_CHUNK_STAGES[track], detail, 1, timer.moreChunkStartMs[track],
                            Math.min(timer.moreChunkEndMs[track], endMs)));
                }

                // After the init segments in CHUNK_STAGES. The first one still loading is told above.
                int chunk = INIT_AGAIN_STAGES.length + track;
                LoadsInFlight.Progress progress = timer.isChunkLoaded[chunk]
                        ? LoadsInFlight.getProgress(CHUNK_LOADS[chunk], timer.prepareMs) : null;

                if (progress != null && progress.startMs < endMs) {
                    result.add(new VideoStart.Stage(MORE_CHUNK_STAGES[track], withProgress(DETAIL_LOADING, progress), 1, progress.startMs,
                            endMs));
                }
            }

            // The renderer that couldn't play from where it was: the player is ready only once both can
            result.addAll(sRendererWaits.take(timer.firstFrameMs, endMs));

            if (timer.subtitlesLastSeenMs > timer.subtitlesFirstSeenMs && timer.subtitlesFirstSeenMs < endMs) {
                result.add(new VideoStart.Stage(STAGE_SUBTITLES_LOADING, null, 1, timer.subtitlesFirstSeenMs,
                        Math.min(timer.subtitlesLastSeenMs, endMs)));
            }

            // What the player's check to start said while it waited (see STAGE_START_CHECK): looked at now too, for one not playing yet
            String startCheck = timer.playingMs < 0 ? readStartCheck() : null;
            // Said no till now, or till it said start
            long startCheckEndMs = startCheck != null || timer.startCheckEndMs < 0 ? endMs : Math.min(timer.startCheckEndMs, endMs);
            startCheck = startCheck != null ? startCheck : timer.startCheck;

            if (startCheck != null && startCheckEndMs > timer.firstFrameMs) {
                result.add(new VideoStart.Stage(STAGE_START_CHECK, startCheck, 1, timer.firstFrameMs, startCheckEndMs));
            }
        }

        return result;
    }

    /**
     * Of the fetch of the formats going on: its stages so far, the ones still going up to now. Before it runs, it waits in the queue.
     */
    private static List<VideoStart.Stage> getFetchSoFar(Timer timer, long endMs) {
        List<VideoStart.Stage> result = new ArrayList<>();
        long fetchStartMs = -1;

        for (FetchStages.Stage stage : sFetchStages.peek(timer.videoId)) {
            // Of this fetch, not of one before (e.g. the history's)
            if (stage.startMs < timer.fetchMs) {
                continue;
            }

            if (stage.depth == 0 && FETCH.equals(stage.name)) {
                fetchStartMs = fetchStartMs < 0 ? stage.startMs : Math.min(fetchStartMs, stage.startMs);
            } else if (stage.isOpen()) {
                // What it's at too, e.g. the lock wait's holder, the warm-up's stage it waits through (C4JB8CZX)
                String detail = stage.detail != null ? stage.detail + ", " + DETAIL_GOING : DETAIL_GOING;
                result.add(new VideoStart.Stage(stage.name, detail, Math.max(1, stage.depth), stage.startMs, endMs));
            } else {
                result.add(new VideoStart.Stage(stage.name, stage.detail, Math.max(1, stage.depth), stage.startMs, stage.endMs));
            }
        }

        if (timer.fetchMs >= 0) {
            long queueEndMs = fetchStartMs >= 0 ? fetchStartMs : endMs;

            if (queueEndMs > timer.fetchMs) {
                result.add(new VideoStart.Stage(STAGE_QUEUE, getQueueDetail(timer, queueEndMs, fetchStartMs >= 0 ? null : DETAIL_GOING), 1,
                        timer.fetchMs, queueEndMs));
            }
        }

        return result;
    }

    /**
     * Of a long wait for the fetch to begin, what the threads of the tasks were busy with when the formats were asked for: a video
     * opened as the app started waited 7.4-13.4 s and nothing told for what (CGHFJ3BZ). Then when the fetch's own thread began, and
     * of one still going, where that thread waits (see #describeWait): the fetch runs on a thread of its own, which the pool's load says
     * nothing of. N888ND4C: a reload sat 21.9 s with "pool 1 of 1 busy, 0 queued, 0 now, still going", nothing told for what.
     */
    @Nullable
    private static String getQueueDetail(Timer timer, long queueEndMs, @Nullable String detail) {
        if (queueEndMs - timer.fetchMs < QUEUE_LOAD_MS) {
            return detail;
        }

        StringBuilder result = new StringBuilder();

        if (timer.fetchLoad != null) {
            result.append(timer.fetchLoad);
        }

        FetchThread fetchThread = sFetchThread;
        boolean isOfThisFetch = fetchThread != null && fetchThread.videoId.equals(timer.videoId) && fetchThread.startMs >= timer.fetchMs
                && fetchThread.startMs <= queueEndMs;

        boolean isGoing = DETAIL_GOING.equals(detail);

        if (isOfThisFetch) {
            appendPart(result, "on its thread at " + (fetchThread.startMs - timer.fetchMs) + " ms");

            // Still waiting, on its thread: where
            if (isGoing) {
                appendPart(result, describeWait(fetchThread.thread));
            }
        } else if (isGoing) {
            appendPart(result, "no thread yet");
        }

        appendPart(result, detail);

        return result.length() > 0 ? result.toString() : null;
    }

    private static void appendPart(StringBuilder result, @Nullable String part) {
        if (part != null) {
            result.append(result.length() > 0 ? ", " : "").append(part);
        }
    }

    /**
     * Where the thread is, e.g. "BLOCKED in FetchStages.begin < FormatInfoWrapper.getFormatInfo": its state, then its first frames of
     * the app and the services, innermost first. Null for one that ended.
     */
    @VisibleForTesting
    @Nullable
    static String describeWait(Thread thread) {
        Thread.State state = thread.getState();

        if (state == Thread.State.TERMINATED) {
            return null;
        }

        StringBuilder frames = new StringBuilder();
        int count = 0;

        for (StackTraceElement frame : thread.getStackTrace()) {
            String className = frame.getClassName();

            if (!className.startsWith("com.liskovsoft.") || className.equals(VideoStarts.class.getName())
                    || className.startsWith(VideoStarts.class.getName() + "$")) {
                continue;
            }

            String simpleName = className.substring(className.lastIndexOf('.') + 1);
            int inner = simpleName.indexOf('$');
            simpleName = inner > 0 ? simpleName.substring(0, inner) : simpleName;
            frames.append(count > 0 ? " < " : "").append(simpleName).append('.').append(frame.getMethodName());

            if (++count >= MAX_WAIT_FRAMES) {
                break;
            }
        }

        return count > 0 ? state + " in " + frames : state.toString();
    }

    private static void addToBuffering(Timer timer, String name, @Nullable String detail, long startMs, long endMs) {
        Group buffering = timer.findOpen(STAGE_BUFFERING);

        if (buffering != null) {
            buffering.children.add(new VideoStart.Stage(name, detail, 1, startMs, endMs));
        } else {
            timer.open(name, detail, startMs).endMs = endMs;
        }
    }

    /**
     * The start going on. One that's run too long is late or given up (see #giveUp), its give-up not run yet (e.g. the main thread busy).
     */
    @Nullable
    private static Timer getTimer() {
        Timer timer = sTimer;

        if (timer != null && sClock.now() - timer.t0 > (timer.isLate ? MAX_RECORDED_MS : MAX_START_MS)) {
            giveUp();
            return sTimer == timer ? timer : null;
        }

        return timer;
    }

    /**
     * The start going on, if it's the video's: none for a video with no ID
     */
    @Nullable
    private static Timer getTimer(@Nullable String videoId) {
        Timer timer = getTimer();

        return timer != null && videoId != null && videoId.equals(timer.videoId) ? timer : null;
    }

    /**
     * E.g. 2.1 MB, 640 KB
     */
    static String formatBytes(long bytes) {
        if (bytes >= 1_000_000) {
            return String.format(Locale.US, "%.1f MB", bytes / 1_000_000f);
        }

        return String.format(Locale.US, "%d KB", Math.round(bytes / 1_000f));
    }

    private static void save(VideoStart start) {
        if (sContext != null) {
            VideoStartLog.instance(sContext).record(start);
        }
    }

    private static void saveFrames(long ts, JSONObject frames) {
        if (sContext != null) {
            VideoStartLog.instance(sContext).addFrames(ts, frames);
        }
    }

    /**
     * Prepared, the player has its engine: Cronet's is made by then
     */
    @Nullable
    private static String getEffectiveEngine() {
        if (sContext == null) {
            return null;
        }

        try {
            return Utils.getEffectiveNetworkEngine(sContext);
        } catch (RuntimeException e) {
            // Cronet couldn't be checked: recorded without it
            return null;
        }
    }

    /**
     * Of the app's process, now. -1 when not known.
     */
    static long getSinceProcessStartMs() {
        long processStart = sProcessStart.now();
        long now = sClock.now();

        return processStart > 0 && now >= processStart ? now - processStart : -1;
    }

    @VisibleForTesting
    static void resetForTesting() {
        sTimer = null;

        synchronized (CANCELLER_LOCK) {
            sCanceller = null;
            sCancellerMs = -1;
        }

        sFetchThread = null;
        sOpenStepDepth = 0;
        sPlayed.clear();
        Plays.resetForTesting();
        sReloadableId = null;
        sRecoveryId = null;
        sRecoveryFromMs = -1;
        sRecoveryReloads = 0;
        Arrays.fill(sIsChunkStarted, false);
        Arrays.fill(sIsChunkDone, false);
        Arrays.fill(sChunkStartedMs, -1);
        Arrays.fill(sChunkDoneMs, -1);
        sPreparedMs = -1;
        sEngine = VideoStarts::getEffectiveEngine;
        sHasStarted = false;
        sListener = null;
        sClock = SystemClock::elapsedRealtime;
        sWallClock = System::currentTimeMillis;
        sProcessStart = Process::getStartElapsedRealtime;
        sFetchStages = new FetchStageSource() {
            @Override
            public List<FetchStages.Stage> take(String videoId) {
                return FetchStages.take(videoId);
            }

            @Override
            public List<FetchStages.Stage> peek(String videoId) {
                return FetchStages.peek(videoId);
            }
        };
        sScheduler = new HandlerScheduler();
        sLoadHolds = LoadHolds::take;
        sConnections = Connections::take;
        sBackoffs = ServerBackoffs::take;
        sLiveHeadWaits = LiveHeadWaits::take;
        sThreadHolds = PlaybackThreadHolds::take;
        sInitResends = InitResends::take;
        sProtection = ProtectionStatuses::take;
        sLoadErrors = LoadErrors::take;
        sRendererWaits = RendererWaits::take;
        sRecorder = VideoStarts::save;
        sFramesRecorder = VideoStarts::saveFrames;
        sWarmUps = WarmUps::snapshot;
        sWarmUpFollowUps = 0;
        sState = VideoStarts::getState;
        sIsHeapHigh = HeapContents::isHigh;
        sPreviousExit = VideoStarts::getPreviousExit;
        sAfterUpdate = VideoStarts::getAfterUpdate;
        sStartCheck = StartPlaybackCheck::describe;
        sPlayingSince = StartPlaybackCheck::getPlayingSinceMs;
        sCodecInit = CodecInitTimes::last;
        sStartProgress = VideoStarts::tellStartInProgress;
        sIsStartInProgressTold = false;
        sIsReplacing = false;
    }
}
