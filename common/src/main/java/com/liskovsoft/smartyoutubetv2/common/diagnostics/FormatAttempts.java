package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.annotation.SuppressLint;
import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.Format;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.youtubeapi.videoinfo.V2.ClientAttempts;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The video and audio formats the player tried for the video playing, in order, and whether each worked, video and audio apart.
 * A failure of the video gets the ones tried so far (see PlayerFailure#record). When the video is left, the ones tried and found
 * out about after its last failure are recorded too, so that its failures end with the last one tried, whether it played or not
 * (see PlayerFailureLog#readAll). Used on the main thread.
 */
public final class FormatAttempts {
    /**
     * Played: the video rendered a frame, the audio's clock moved on while playing
     */
    public static final String STATUS_WORKED = "worked";
    /**
     * An error of the stream (its decoder, renderer or segments)
     */
    public static final String STATUS_FAILED = "failed";
    /**
     * Neither: e.g. the whole player failed before it played (a 403), or it's just started
     */
    public static final String STATUS_UNKNOWN = "unknown";
    /**
     * Of the counts only (see #countPlayback): audio failed for a silence from its start (see #onAudioSilent), counted apart from a
     * stream's failure. P9TR7YGS: 1351 of ~2900 plays "audio failed" on a Shield whose recorded failures were silent intros, so the
     * counts couldn't say whether a format's audio failed there.
     */
    static final String STATUS_SILENT = "silent";
    /**
     * Why an attempt began: the video's first formats
     */
    static final String REASON_FIRST = "first";
    /**
     * A card's preview (the embedded player), not the video's player: P48M563T's "640x360 avc1 30fps, first, played 0ms/4s" was a
     * muted preview, listed as the video's first attempt
     */
    static final String REASON_PREVIEW = "preview";
    /**
     * Other formats than the last attempt's (e.g. another quality, or a fallback)
     */
    static final String REASON_FORMATS_CHANGED = "formats_changed";
    /**
     * The same formats again, after the last attempt failed or a failure of the video was recorded (e.g. a stall)
     */
    static final String REASON_AFTER_FAILURE = "after_failure";
    /**
     * Other formats the user picked in the player's quality menu (see #onSelected): a change with nothing before it read as a fallback
     * of the app's, or a guess (0HCC641V #1, #2: AV1 to AVC 1080p50 at 0:45 and 0:20, no failure nor command before either)
     */
    public static final String REASON_USER_SELECTED = "user_selected";
    /**
     * Another codec the app picked for the playback speed: the one playing dropped frames at its rate on other videos (see
     * ErrorFixerController#applySpeedCodec)
     */
    public static final String REASON_SPEED_CODEC = "speed_codec";
    /**
     * A smaller size the app picked for the playback speed: every codec of the size playing had dropped frames at its rate on other
     * videos (see ErrorFixerController#applySpeedCodec)
     */
    public static final String REASON_SPEED_QUALITY = "speed_quality";
    /**
     * Another codec, a smaller size or a lower frame rate the app picked at the start, at the normal speed: the one playing dropped frames
     * on other videos of this process (see ErrorFixerController#applySpeedCodec)
     */
    public static final String REASON_DROPPED_LATELY = "dropped_lately";
    /**
     * The display's size the app picked: a bigger one dropped frames (see ErrorFixerController#applyDisplaySizeLowering)
     */
    public static final String REASON_DISPLAY_SIZE = "display_size";
    /**
     * A lower format the app picked in the player that plays, for stalls or frame drops (see ErrorFixerController#setLowerFormat): not
     * the user's pick of a moment before, whose reason it read as within SELECTED_REASON_MS (0MN3HFCF #2)
     */
    public static final String REASON_LOWERED = "lowered";
    /**
     * A higher format the app picked in the player that plays, back toward the one a lowering for the line's speed went down from, the
     * line keeping up with it again (see ErrorFixerController#checkRaise)
     */
    public static final String REASON_RAISED = "raised";
    /**
     * A reason told before the tracks change (see #onSelected) is theirs this long: a pick of the formats playing changes nothing
     */
    private static final long SELECTED_REASON_MS = 10_000;
    /**
     * Of the requested one: no format like it was tried
     */
    public static final String STATUS_NOT_ATTEMPTED = "not_attempted";
    /**
     * The last one is replaced past it: it's the one that matters most
     */
    @VisibleForTesting
    static final int MAX_ATTEMPTS = 20;
    private static final String AUTO = "auto";
    /**
     * E.g. 1920x1080 vp09 30fps, 3840x2160 vp09 hdr 60fps (see PlayerFailure#describeVideo)
     */
    private static final Pattern VIDEO = Pattern.compile("^(\\d+)x(\\d+) (\\S+)( hdr)?(?: (\\d+)fps)?$");
    private static String sVideoId;
    private static String sClient;
    private static String sProtocol;
    /**
     * The formats were asked with the account (see MediaItemFormatInfo#isSignedIn)
     */
    private static boolean sIsSignedIn;
    private static long sSessionStart;
    /**
     * The application's (no activity kept), for the counts of how the formats played (see #count)
     */
    @SuppressLint("StaticFieldLeak")
    private static Context sContext;
    /**
     * Played this long, or failed, to be counted
     */
    private static final long COUNTED_PLAYED_MS = 10_000;
    private static final List<Attempt> sAttempts = new ArrayList<>();
    /**
     * The video failed (see #snapshot)
     */
    private static boolean sHasFailed;
    /**
     * Since the video last failed, it tried another one, found out whether one worked, or played or stalled again: the failure's
     * formats are written again at the end (see #end)
     */
    private static boolean sIsChangedSinceFailure;
    /**
     * The one tried last failed: the same one again is another attempt
     */
    private static boolean sIsLastFailed;

    /**
     * Of the stream: past it the list is cut
     */
    private static final int MAX_OFFERED = 30;
    /**
     * Buffering this soon after a seek is the seek's, not a stall
     */
    private static final long SEEK_BUFFERING_MS = 2_000;
    /**
     * A buffering that begins this soon after a format was picked is the pick's (see #onFormatPicked)
     */
    private static final long PICK_BUFFERING_MS = 2_000;
    /**
     * Of an attempt's stalls, the last ones kept with when they began (see Attempt#recentStalls)
     */
    private static final int MAX_RECENT_STALLS = 32;
    /**
     * Of a live stream's head waits, the last requests told with a stall (see #describeHeadWaitRequests)
     */
    private static final int MAX_HEAD_WAIT_REQUESTS = 8;
    /**
     * The head waits that ended this long ago at most are told with a stall (see #describeEndedHeadWaits): its record comes once it plays
     * again, or after a few stalls close together
     */
    private static final long ENDED_HEAD_WAITS_MS = 60_000;
    @VisibleForTesting
    static Clock sClock = System::currentTimeMillis;
    private static final long RECENT_LOADS_MS = 30_000;
    /**
     * A load in flight counts toward the throughput once it's been going this long (see #getRecentThroughputKbps): before, its wait for
     * an answer is most of its time
     */
    private static final long MIN_IN_FLIGHT_MS = 2_000;
    /**
     * Of the video segments loaded in the last RECENT_LOADS_MS, at least this much of the video: fewer say too little of its bitrate
     * there (see getRecentVideoKbps)
     */
    private static final long MIN_RECENT_VIDEO_MS = 4_000;
    /**
     * Slower than the format plays by this much or more: far too slow for it (see #isFarTooSlow)
     */
    private static final int FAR_TOO_SLOW_RATIO = 4;
    /**
     * A start's video reading slower than it plays by this much or more: too slow for it (see #isStartTooSlow)
     */
    private static final float SLOW_START_RATIO = 1.33f;
    /**
     * A format that played this long on loads that came this many times faster than it plays, all in all, isn't on a line too slow
     * for it (see #isSlowedAfterLongPlay)
     */
    private static final long LONG_PLAY_MS = 10 * 60_000;
    private static final int LONG_PLAY_FAST_RATIO = 3;
    /**
     * Of #isFastOverLongPlay: how many times faster than the format's average bitrate its loads came over its long play
     */
    private static final float LONG_PLAY_FAST_ENOUGH_RATIO = 1.5f;
    /**
     * Of #isFastOverLongPlay: a shorter play, this long or more, on loads this many times faster than the format's average bitrate, its
     * own or the ones of the responses before a crawl cut (see #onCrawlCut). KQTV8EAX #1-#2: 4K crawled after 90 s and 3.5 min on a line
     * proven at 36 and 52 Mbps (2 and 1.9 times its bitrate, the attempt's own 1.8 times in #2), lowered for the rest of the video.
     */
    private static final long SHORT_PLAY_MS = 60_000;
    private static final float SHORT_PLAY_FAST_RATIO = 1.75f;
    /**
     * Buffering, a load in flight with no byte for this long has stopped (see #isLoadStopped)
     */
    @VisibleForTesting
    static final long STOPPED_LOAD_MS = 2_000;
    /**
     * Buffering, no load in flight and none finished for this long: the loads have stopped (see #isLoadStopped)
     */
    @VisibleForTesting
    static final long NO_LOAD_MS = 5_000;
    /**
     * Of an attempt: a server more is a redirect or another reload
     */
    @VisibleForTesting
    static final int MAX_HOSTS = 4;
    /**
     * The servers the video's segments were asked of, in the order first asked: a server's number is its place + 1. Of the video, not
     * of an attempt: the reload's server is told apart from the one before's. An attempt, a connection or a crawl cut tells a server's
     * number; a stall tells which host each number is (see #describeServers).
     */
    private static final List<String> sHosts = new ArrayList<>();
    /**
     * The server the video's last segment was asked of, null for none yet: where its stream is now (see #getLastHost)
     */
    @Nullable
    private static String sLastHost;
    /**
     * The servers of the video left (see #reset), till the next one asks its first: a start that never played is written up once it's
     * left, after its video ended here, and its connections were told with no server number (FE3H8Z7Z: two starts left after init
     * chunks timed out 2-3 times, 7FK3424J's live ones), so whether their retries left the first server wasn't known
     */
    private static final List<String> sLeftHosts = new ArrayList<>();
    /**
     * Of the video's formats (see #onFormatsMade), 0 for not known
     */
    private static long sFormatsCreatedMs;
    private static long sFormatsAskedMs;
    /**
     * The numbers of the servers asked since the player was prepared with its source (see #onPrepare), and that source's: an attempt
     * is made when its tracks are known, after the first requests (see #onTracks)
     */
    private static List<Integer> sSourceHosts = new ArrayList<>();
    private static long sSource;
    private static final Set<String> sOfferedVideo = new LinkedHashSet<>();
    private static final Set<String> sOfferedAudio = new LinkedHashSet<>();
    private static long sLastSeekMs = -1;
    /**
     * It hasn't played since its last seek (see #onSeek, #onPlaying): a buffering told meanwhile is still the seek's (see #onBuffering)
     */
    private static boolean sIsSeekUnplayed;
    /**
     * When a format was last picked in the player that plays, -1 for never (see #onFormatPicked), and whether it hasn't played since the
     * buffering of it
     */
    private static long sLastPickMs = -1;
    private static boolean sIsPickBuffering;
    /**
     * Another for each format tried (see #getAttemptId)
     */
    private static long sAttemptId;
    /**
     * Of the video, whatever the formats: its last stretch of playing, from when (-1 till it played) to when (-1 while it goes on), and
     * how long it hadn't played before it (-1 when it's the first)
     */
    private static long sStretchStart = -1;
    private static long sStretchEnd = -1;
    private static long sStoppedBeforeMs = -1;
    /**
     * Of the formats the stream played was made of, by their id (the itag): their average bitrate, from their size and length (see
     * #onFormats). The stream's, the Format's, is YouTube's "bitrate", nearer the peak: 104.7 Mbps for a 4K60 format the connection
     * kept up with at 52.6 Mbps (CX17FXZW #15). Read on the loads' threads too (see #getFormatAverageKbps).
     */
    private static final Map<String, Integer> sAverageKbps = new ConcurrentHashMap<>();
    /**
     * Of the same formats, by their id: how long each is, its media ending there (see #onFormats)
     */
    private static final Map<String, Integer> sFormatEndMs = new ConcurrentHashMap<>();
    /**
     * The responses ended for crawling lately, oldest first (see #onCrawlCut): a stall's (see #addStallDetails)
     */
    private static final ArrayDeque<CrawlCut> sCrawlCuts = new ArrayDeque<>();
    /**
     * How long the line's proven speed is kept (see #getProvenLineKbps): the crawl cuts' own line speed is of the last 10 minutes (see
     * CrawlCutDataSource#LINE_RECENT_MS), and a start after a pause had none (WJTBS6E6 #2: the last play 3 h before; #4: 17 min)
     */
    @VisibleForTesting
    static final long PROVEN_LINE_MEMORY_MS = 6 * 60 * 60_000;
    /**
     * The proven responses kept, the newest (see #onLineResponse)
     */
    @VisibleForTesting
    static final int PROVEN_LINE_RESPONSES = 32;
    /**
     * Fewer than this many responses prove nothing of the line (see #getProvenLineKbps)
     */
    @VisibleForTesting
    static final int MIN_PROVEN_LINE_RESPONSES = 3;
    /**
     * A load this many times slower than the line has proven, or more, crawls on its server (see #isReadCrawlOnProvenLine)
     */
    @VisibleForTesting
    static final int CRAWL_LINE_RATIO = 4;
    /**
     * Of the proven responses (see #onLineResponse): {when it was told, in the clock's time; its kbps}
     */
    private static final ArrayDeque<long[]> sProvenResponses = new ArrayDeque<>();
    /**
     * A stall tells the crawling responses ended this long before it (see #addStallDetails)
     */
    private static final long CRAWL_CUTS_TOLD_MS = 2 * 60_000;
    private static final int MAX_CRAWL_CUTS_KEPT = 8;
    /**
     * A crawl cut's load of the video (see #onCrawlCut): the responses before it tell the line's speed against the video's bitrate
     */
    public static final String LOAD_VIDEO_CHUNK = "video chunk";
    /**
     * A crawl cut's sessionRenewal when it asked for a new session (see CrawlCutDataSource#SESSION_RENEWAL_ASKED)
     */
    private static final String SESSION_RENEWAL_ASKED = "asked";
    /**
     * A crawl cut's sessionRenewal when its rest was asked for with the new session (see CrawlCutDataSource#SESSION_RENEWAL_MOVED)
     */
    private static final String SESSION_RENEWAL_MOVED = "moved";
    /**
     * Why the next other formats are played (see #onSelected), and when it was told: null for none
     */
    @Nullable
    private static String sSelectedReason;
    /**
     * The attempt switched from by the last one's tracks (see #onTracks), null for none: what the formats left had done (see #getLeft)
     */
    @Nullable
    private static Attempt sLeftAttempt;
    private static long sSelectedAt;
    /**
     * Since when the player buffers to play (see #onBuffering), -1 while it doesn't (playing, paused, stopped): see #isLoadStopped.
     * Read on the loaders' threads too (see #isBuffering).
     */
    private static volatile long sBufferingSince = -1;
    /**
     * When a segment last finished loading, with media or not (see #onLoad), and when the source was last prepared: -1 for not since
     * the video began
     */
    private static long sLastLoadEndMs = -1;
    /**
     * How many segments of a track brought media, of any video, since the app began (see #getMediaLoads)
     */
    private static long sMediaLoads;
    private static long sPreparedMs = -1;
    /**
     * The decoders the player has (see #onDecoder), and the codec family of the formats they were made for (e.g. "avc", "opus"): the
     * player keeps them from one source to the next (see ExoPlayerController#resetPlayerState), and a kept one decodes the next attempt
     * of its family without being told again. Null for none.
     */
    @Nullable
    private static String sVideoDecoderInUse;
    @Nullable
    private static String sVideoDecoderFamily;
    @Nullable
    private static String sAudioDecoderInUse;
    @Nullable
    private static String sAudioDecoderFamily;

    interface Clock {
        long now();
    }

    private static final class Attempt {
        /**
         * As the player's tracks told it (see #onTracks), null when they didn't: what tells another attempt from this one
         */
        @Nullable
        final String trackVideo;
        /**
         * The one reported: the tracks', else the video decoder's input (see #onVideoFormat)
         */
        @Nullable
        String video;
        final String audio;
        /**
         * Where its formats are from and how they're played, when it was tried (see #onSource): after a switch, another client's
         */
        @Nullable
        final String client;
        @Nullable
        final String protocol;
        /**
         * Its formats were asked with the account, when it was tried (see #onSource)
         */
        final boolean isSignedIn;
        /**
         * Of the video format, as the stream gives it: -1 when it doesn't
         */
        int videoBitrateKbps = -1;
        /**
         * Of the video format, from its size and length (see #onFormats): -1 when not known. What the throughput is to keep up with.
         */
        int videoAverageKbps = -1;
        /**
         * Where the media of its formats ends, -1 when not known (e.g. live, see #onFormats)
         */
        int videoEndMs = -1;
        int audioEndMs = -1;
        String videoStatus = STATUS_UNKNOWN;
        String audioStatus = STATUS_UNKNOWN;
        String videoDecoder;
        String audioDecoder;
        int droppedFrames;
        long playedMs;
        /**
         * Reported silent (see PlaybackHealth#KIND_AUDIO_SILENT), how long it had played when the sound came back: -1 for one that
         * wasn't, or whose sound didn't come back
         */
        long soundBackMs = -1;
        /**
         * Its audio was marked failed for a silence from its start (see #onAudioSilent): its sound coming back takes the mark back
         */
        boolean isAudioFailedSilent;
        int stalls;
        long stallMs;
        /**
         * Its last MAX_RECENT_STALLS stalls, oldest first: {how long it had played when the stall began, how long the stall lasted
         * (once it ended, see #endStall)}. A health check counts the ones of the last minutes played (see #getStallsWithin).
         */
        final ArrayDeque<long[]> recentStalls = new ArrayDeque<>();
        /**
         * Paused in a stall (see #onPausedInBuffering): played again while it still buffers, the stall goes on, it isn't another
         */
        boolean isStallPaused;
        long loadedBytes;
        long loadMs;
        /**
         * Finished in the last RECENT_LOADS_MS, oldest first: {when, bytes, load time}
         */
        final ArrayDeque<long[]> recentLoads = new ArrayDeque<>();
        /**
         * The video's segments of them whose place in the video is known: {when, bytes, ms of the video}
         */
        final ArrayDeque<long[]> recentVideoLoads = new ArrayDeque<>();
        /**
         * The most its recent video segments came at, as the bitrate of the video they held (see #getRecentVideoKbps): -1 till that's
         * known (see #getShownKbps)
         */
        long shownVideoKbps = -1;
        /**
         * Its video track's type, when its last video decoder made doesn't take it (see DecoderTypes, #onDecoder): null for one that
         * does, or not known. MJVAAQGF #2, #4: AVC on OMX.MS.VP9.Decoder.
         */
        @Nullable
        String videoDecoderWrongType;
        /**
         * Of each track's last load that brought media (see #onLoad): when it finished and where it ends in the video
         */
        long videoLoadedAt = -1;
        long audioLoadedAt = -1;
        long videoLoadedToMs = -1;
        long audioLoadedToMs = -1;
        /**
         * Of each track, the loads that brought no media since its last one that did: a SABR live stream's head waits (see #onLoad)
         */
        int videoHeadWaits;
        int audioHeadWaits;
        /**
         * The last of those loads, MAX_HEAD_WAIT_REQUESTS at most: {1 for the video's or 0, when its request was sent, when it was
         * answered}
         */
        final ArrayDeque<long[]> headWaitRequests = new ArrayDeque<>();
        /**
         * Of each track, its head waits that ended last, with the media that ended them (see #describeEndedHeadWaits): {how many, when
         * the first and the last of them were answered, when the media came}, null for none
         */
        @Nullable
        long[] videoEndedHeadWaits;
        @Nullable
        long[] audioEndedHeadWaits;
        /**
         * When the first of the head waits going on was answered (see videoHeadWaits)
         */
        long videoHeadWaitsFromMs;
        long audioHeadWaitsFromMs;
        boolean hasPlayed;
        boolean isVideoRendered;
        /**
         * Counted for good: done with (see #count)
         */
        boolean isCounted;
        /**
         * Counted so far while it played on (see #countSoFar): how long it had played, and its statuses then. -1 till it's counted.
         */
        long countedMs = -1;
        @Nullable
        String countedVideoStatus;
        @Nullable
        String countedAudioStatus;
        long playingSince = -1;
        /**
         * How long it played at each speed (see PlaybackSpeed): the drops of a 50 fps format at 1.5x are 75 frames a second's
         */
        final SpeedTimes speeds = new SpeedTimes();
        long stallSince = -1;
        /**
         * Of its stalls that ended, the longest (see #endStall)
         */
        long longestStallMs;
        /**
         * Of its stalls that ended with no stall failure of their own (see #onStallFailure), the longest: a stall's report goes by it
         * (see PlaybackHealth#LONG_STALL_MS)
         */
        long longestUnfailedStallMs;
        /**
         * Its stall going on got a failure of its own: the long buffering's (see #onStallFailure)
         */
        boolean isStallFailed;
        /**
         * The numbers of the servers its segments were asked of (see sHosts)
         */
        final List<Integer> hosts = new ArrayList<>();
        /**
         * Its requests are its source's (see sSource) from when its tracks were known
         */
        long source = -1;
        /**
         * Why it began (see REASON_FIRST)
         */
        String reason = REASON_FIRST;
        /**
         * Its responses ended for crawling (see #onCrawlCut)
         */
        int crawlCuts;

        Attempt(@Nullable String video, @Nullable String audio) {
            this.trackVideo = video;
            this.video = video;
            this.audio = audio;
            client = sClient;
            protocol = sProtocol;
            isSignedIn = sIsSignedIn;
        }

        boolean isSameFormats(Attempt other) {
            return Helpers.equals(trackVideo, other.trackVideo) && Helpers.equals(audio, other.audio);
        }
    }

    /**
     * A response ended for crawling (see #onCrawlCut)
     */
    private static final class CrawlCut {
        final long atMs;
        @Nullable
        final String load;
        final long kbps;
        final long provenKbps;
        /**
         * Of its server, as an attempt's hosts: -1 when not known
         */
        final int server;
        /**
         * What it did of the stream's session, e.g. "asked" (see CrawlCutDataSource#SESSION_RENEWAL_ASKED), null for nothing
         */
        @Nullable
        final String sessionRenewal;
        /**
         * Found over the long window, whatever the gaps between its bytes (see CrawlCutDataSource#isTrickling), not the short one
         */
        boolean isTrickle;
        /**
         * Its provenKbps is the line's, of the process's last responses whatever their source (see CrawlCutDataSource#getLineKbps),
         * not of its own source's: e.g. a video's first response
         */
        boolean isLineProven;
        /**
         * Of a cut past its session's limit (see CrawlCutDataSource#LOW_BUFFER_MS): what the player had left of the video, -1 for
         * another
         */
        long bufferAheadMs = -1;
        /**
         * Of one that asked for a new session: how long after the ask the new one was first seen in use (see #onSessionRenewed), -1
         * for none so far
         */
        long sessionCameMs = -1;
        /**
         * Of one that asked for a new session: why the one asked for wasn't swapped in (see #onSessionRenewalFailed), null while none
         * failed
         */
        @Nullable
        String sessionFailure;

        CrawlCut(long atMs, @Nullable String load, long kbps, long provenKbps, int server, @Nullable String sessionRenewal) {
            this.atMs = atMs;
            this.load = load;
            this.kbps = kbps;
            this.provenKbps = provenKbps;
            this.server = server;
            this.sessionRenewal = sessionRenewal;
        }
    }

    private FormatAttempts() {
    }

    /**
     * The same video again (a reload after a failure) goes on with its attempts
     */
    public static void onNewVideo(Context context, @Nullable String videoId) {
        if (videoId == null || videoId.equals(sVideoId)) {
            return;
        }

        end(context);

        sContext = context.getApplicationContext();
        sVideoId = videoId;
        sSessionStart = PlayerFailureLog.instance(context).now();
    }

    /**
     * The player selected these for the video
     */
    public static void onTracks(@Nullable FormatItem video, @Nullable FormatItem audio) {
        onTracks(video, audio, false);
    }

    /**
     * @param isPreview of a card's preview, the embedded player (see #REASON_PREVIEW)
     */
    public static void onTracks(@Nullable FormatItem video, @Nullable FormatItem audio, boolean isPreview) {
        if (sVideoId == null) {
            return;
        }

        Attempt attempt = new Attempt(PlayerFailure.describeVideo(video), PlayerFailure.describeAudio(audio));
        attempt.videoBitrateKbps = getBitrateKbps(video);
        attempt.videoAverageKbps = getAverageKbps(video);
        attempt.videoEndMs = getFormatEndMs(video);
        attempt.audioEndMs = getFormatEndMs(audio);
        Attempt last = getLast();

        if (last != null && last.isSameFormats(attempt) && !sIsLastFailed) {
            // Goes on, in this source too (e.g. the engine restarted)
            useSource(last);
            sLeftAttempt = null;
            return;
        }

        useSource(attempt);
        // Its decoders, when the player kept the ones of its codecs: it isn't told of them again (see #onDecoder)
        attempt.videoDecoder = getKeptDecoder(true, attempt.video);
        attempt.audioDecoder = getKeptDecoder(false, attempt.audio);

        if (last != null) {
            // The user's pick in the quality menu, the formats that failed too: theirs, a play of its own, not a retry of the app's
            // (ZZ56RGVF #4, #5: VP9 720p60 picked again after its drops read as after_failure)
            String selected = takeSelectedReason();
            attempt.reason = selected != null ? selected : last.isSameFormats(attempt) ? REASON_AFTER_FAILURE : REASON_FORMATS_CHANGED;
        } else if (REASON_DISPLAY_SIZE.equals(sSelectedReason)) {
            // The video's first ones, lower than asked for from its start (see ErrorFixerController#noteStartedAtDisplaySize)
            attempt.reason = takeSelectedReason();
        }

        if (isPreview) {
            attempt.reason = REASON_PREVIEW;
        }

        sLeftAttempt = last;

        // Switched while playing (e.g. another quality): this one plays from now
        boolean isPlaying = last != null && last.playingSince >= 0;
        stopTimers(last);
        count(last);

        if (last != null && REASON_AFTER_FAILURE.equals(attempt.reason) && last.countedMs >= 0) {
            // The same formats again after it failed (e.g. a restart, in a loop of them): the play it goes on with, not another. Each
            // restart was a play whose sound failed (FARAJV5R: 885 of 997 plays of vp9 720p24 + mp4a). Its time and how it ends count.
            attempt.countedMs = 0;
            attempt.countedVideoStatus = last.countedVideoStatus;
            attempt.countedAudioStatus = last.countedAudioStatus;
        }

        if (isPlaying) {
            attempt.playingSince = sClock.now();
        }

        if (sAttempts.size() >= MAX_ATTEMPTS) {
            sAttempts.set(sAttempts.size() - 1, attempt);
        } else {
            sAttempts.add(attempt);
        }

        sAttemptId++;

        sIsLastFailed = false;
        sIsChangedSinceFailure = true;
    }

    /**
     * The attempt just switched from, as the last tracks told (see #onTracks), and why the one after it began: null when none was left
     * (the video's first formats, or the same ones going on)
     */
    @Nullable
    public static Left getLeft() {
        Attempt left = sLeftAttempt;
        Attempt last = getLast();

        if (left == null || last == null || left == last) {
            return null;
        }

        return new Left(left.droppedFrames, left.playedMs, last.reason);
    }

    /**
     * Of the attempt just switched from (see #getLeft)
     */
    public static final class Left {
        public final int droppedFrames;
        /**
         * In real time, whatever the speed
         */
        public final long playedMs;
        /**
         * Of the attempt that followed it, e.g. REASON_USER_SELECTED
         */
        public final String nextReason;

        Left(int droppedFrames, long playedMs, String nextReason) {
            this.droppedFrames = droppedFrames;
            this.playedMs = playedMs;
            this.nextReason = nextReason;
        }
    }

    /**
     * Other formats are asked for, for this reason (see REASON_USER_SELECTED, REASON_SPEED_CODEC): the next attempt's, when its tracks
     * change within SELECTED_REASON_MS
     */
    public static void onSelected(String reason) {
        sSelectedReason = reason;
        sSelectedAt = sClock.now();
    }

    /**
     * The reason told for the next other formats (see #onSelected), null when none was within SELECTED_REASON_MS
     */
    @Nullable
    private static String takeSelectedReason() {
        String reason = sSelectedReason != null && sClock.now() - sSelectedAt <= SELECTED_REASON_MS ? sSelectedReason : null;
        sSelectedReason = null;

        return reason;
    }

    /**
     * The player's speed changes (see PlaybackSpeed#onChanged): the time played till now was at the speed before
     */
    static void onSpeedChanged() {
        Attempt last = getLast();

        if (last != null && last.playingSince >= 0) {
            long now = sClock.now();
            addPlayed(last, now - last.playingSince);
            last.playingSince = now;
        }
    }

    /**
     * Played this long at the speed it plays at now (see #onSpeedChanged)
     */
    private static void addPlayed(Attempt attempt, long playedMs) {
        attempt.playedMs += playedMs;
        attempt.speeds.add(PlaybackSpeed.get(), playedMs);
    }

    /**
     * The player was prepared with a source of the video (e.g. again, by a reload): its requests are of the attempt its tracks make
     */
    public static void onPrepare() {
        sSource++;
        sSourceHosts = new ArrayList<>();
        sPreparedMs = sClock.now();
    }

    /**
     * A segment of the video is asked of the server (see Uri#getHost)
     */
    public static void onRequest(@Nullable String host) {
        if (sVideoId == null || host == null) {
            return;
        }

        int index = sHosts.indexOf(host);

        if (index < 0) {
            // The video asks its own now: the left one's are another video's
            sLeftHosts.clear();
            sHosts.add(host);
            index = sHosts.size() - 1;
        }

        sLastHost = host;
        addHost(sSourceHosts, index + 1);
        Attempt last = getLast();

        if (last != null && last.source == sSource) {
            addHost(last.hosts, index + 1);
        }
    }

    /**
     * A media response of the video crawled, and was ended where it got to for the rest to be asked for again (see the app's
     * CrawlCutDataSource). On the player's thread.
     *
     * @param load e.g. "video chunk"
     * @param kbps how fast it came over its last seconds
     * @param provenKbps how fast the responses before it came
     * @param host its server's
     * @param sessionRenewal what it did of the SABR stream's session: "asked" (a new one asked for, its next host having crawled too),
     *                       "moved" (its rest asked with the one swapped in since it was asked), null for nothing
     */
    public static void onCrawlCut(@Nullable String load, long kbps, long provenKbps, @Nullable String host,
                                  @Nullable String sessionRenewal) {
        onCrawlCut(load, kbps, provenKbps, host, sessionRenewal, false, false, -1);
    }

    /**
     * @param sessionRenewal as above, or "not_asked": a new session was to be asked for and wasn't (one asked for lately or under way)
     * @param isTrickle found over the long window, whatever the gaps between its bytes (see CrawlCutDataSource#isTrickling)
     * @param isLineProven provenKbps is the line's, of the process's last responses whatever their source, not its own source's
     * @param bufferAheadMs of a cut past its session's limit: what the player had left of the video, -1 for another
     */
    public static void onCrawlCut(@Nullable String load, long kbps, long provenKbps, @Nullable String host,
                                  @Nullable String sessionRenewal, boolean isTrickle, boolean isLineProven, long bufferAheadMs) {
        if (sVideoId == null) {
            return;
        }

        Attempt last = getLast();

        if (last != null) {
            last.crawlCuts++;
        }

        CrawlCut cut = new CrawlCut(sClock.now(), load, kbps, provenKbps, getHostNumber(host), sessionRenewal);
        cut.isTrickle = isTrickle;
        cut.isLineProven = isLineProven;
        cut.bufferAheadMs = bufferAheadMs;
        sCrawlCuts.addLast(cut);

        while (sCrawlCuts.size() > MAX_CRAWL_CUTS_KEPT) {
            sCrawlCuts.removeFirst();
        }
    }

    /**
     * The new session a crawl cut asked for (its sessionRenewal is "asked") is in use: told with that cut, the last one that asked and
     * has none yet. YB67TAES #2: "sessionRenewal: asked" 20.5 s before the stall, and nothing said whether a session ever came. On the
     * player's thread.
     *
     * @param afterMs how long after the ask it was first seen in use (see CrawlCutDataSource#checkRenewal)
     */
    public static void onSessionRenewed(long afterMs) {
        CrawlCut asked = null;

        for (CrawlCut cut : sCrawlCuts) {
            // Not one whose session failed (see #onSessionRenewalFailed): a session in use after that is another ask's
            if (SESSION_RENEWAL_ASKED.equals(cut.sessionRenewal) && cut.sessionCameMs < 0 && cut.sessionFailure == null) {
                asked = cut;
            }
        }

        if (asked != null) {
            asked.sessionCameMs = Math.max(0, afterMs);
        }
    }

    /**
     * The new session a crawl cut asked for (its sessionRenewal is "asked") wasn't swapped in: told with that cut, the last one that
     * asked and has neither a session nor a failure yet. YB67TAES #2's record said a session was asked for, and nothing said why none
     * came. On the player's thread.
     *
     * @param reason as the stream said it (see SabrManifest.SessionRenewalListener), e.g. "none came", "without the format 248"
     */
    public static void onSessionRenewalFailed(@Nullable String reason) {
        CrawlCut asked = null;

        for (CrawlCut cut : sCrawlCuts) {
            if (SESSION_RENEWAL_ASKED.equals(cut.sessionRenewal) && cut.sessionCameMs < 0 && cut.sessionFailure == null) {
                asked = cut;
            }
        }

        if (asked != null) {
            asked.sessionFailure = reason;
        }
    }

    /**
     * Of the format the stream was made from, by its id (the itag): its average bitrate (see #onFormats), -1 when not known. On any thread.
     */
    public static int getFormatAverageKbps(@Nullable String id) {
        Integer averageKbps = id != null ? sAverageKbps.get(id) : null;

        return averageKbps != null ? averageKbps : -1;
    }

    /**
     * The number of a server among the ones the video's segments were asked of (see sHosts), -1 for another (e.g. not asked yet).
     * On the player's thread, as the requests are.
     */
    public static int getHostNumber(@Nullable String host) {
        if (host == null) {
            return -1;
        }

        int index = sHosts.indexOf(host);

        if (index < 0 && sHosts.isEmpty()) {
            index = sLeftHosts.indexOf(host);
        }

        return index >= 0 ? index + 1 : -1;
    }

    /**
     * The server the video's last segment was asked of, null for none: the one a stall's loads crawl or hang on (see
     * VideoLoaderController#leaveCrawlingServer). On the player's thread.
     */
    @Nullable
    public static String getLastHost() {
        return sLastHost;
    }

    /**
     * How many servers the video's segments were asked of so far (see sHosts): more than one, its stream moved, or was reloaded onto
     * another, or sent elsewhere by a redirect
     */
    public static int getHostCount() {
        return sHosts.size();
    }

    private static void useSource(Attempt attempt) {
        attempt.source = sSource;

        for (int host : sSourceHosts) {
            addHost(attempt.hosts, host);
        }
    }

    private static void addHost(List<Integer> hosts, int host) {
        if (!hosts.contains(host) && hosts.size() < MAX_HOSTS) {
            hosts.add(host);
        }
    }

    /**
     * The tracks the stream has, to see whether the requested one was there
     */
    public static void onOffered(@Nullable List<FormatItem> video, @Nullable List<FormatItem> audio) {
        if (sVideoId == null) {
            return;
        }

        addOffered(sOfferedVideo, video, true);
        addOffered(sOfferedAudio, audio, false);
    }

    /**
     * The decoder that took the stream of the one tried last (or failed to)
     */
    public static void onDecoder(boolean isVideo, @Nullable String name) {
        onDecoder(isVideo, name, null);
    }

    /**
     * @param wrongType the track's type, when the decoder doesn't take it (see DecoderTypes): a video attempt says so
     *                  (videoDecoderWrongType)
     */
    public static void onDecoder(boolean isVideo, @Nullable String name, @Nullable String wrongType) {
        Attempt last = getLast();

        if (isVideo && last != null && name != null) {
            last.videoDecoderWrongType = wrongType;
        }

        if (name == null) {
            return;
        }

        // The player's, whatever the attempt: of formats not known (no attempt yet), it's given to none (see #getKeptDecoder)
        if (isVideo) {
            sVideoDecoderInUse = name;
            sVideoDecoderFamily = last != null ? getFamily(true, last.video) : null;
        } else {
            sAudioDecoderInUse = name;
            sAudioDecoderFamily = last != null ? getFamily(false, last.audio) : null;
        }

        if (last == null) {
            return;
        }

        if (isVideo) {
            last.videoDecoder = name;
        } else {
            last.audioDecoder = name;
        }
    }

    /**
     * The player's decoders were released (see ExoPlayerController#releasePlayer): the next attempt's are made anew, and told
     */
    public static void onDecodersReleased() {
        sVideoDecoderInUse = null;
        sVideoDecoderFamily = null;
        sAudioDecoderInUse = null;
        sAudioDecoderFamily = null;
    }

    /**
     * The video decoder alone was released (see ExoPlayerController#releaseVideoDecoderOnReset): the next attempt's is made anew
     */
    public static void onVideoDecoderReleased() {
        sVideoDecoderInUse = null;
        sVideoDecoderFamily = null;
    }

    /**
     * The video decoder the player has for the codec of a source's format (see #getKeptDecoder), null for none: given the format,
     * it's kept unless another is made for it (see VideoStarts#onVideoFormat). One of another codec is replaced.
     */
    @Nullable
    public static String getKeptVideoDecoder(@Nullable Format format) {
        return format != null ? getKeptDecoder(true, PlayerFailure.describeVideo(format)) : null;
    }

    /**
     * The decoder the player has for the format's codec family (see #onDecoder): a decoder is kept only for a format of its own codec
     * (see MediaCodecRenderer#canKeepCodec), one that isn't is replaced and told. Null for none.
     */
    @Nullable
    private static String getKeptDecoder(boolean isVideo, @Nullable String format) {
        String family = getFamily(isVideo, format);
        String inUse = isVideo ? sVideoDecoderInUse : sAudioDecoderInUse;

        return family != null && family.equals(isVideo ? sVideoDecoderFamily : sAudioDecoderFamily) ? inUse : null;
    }

    /**
     * E.g. "avc" of "1920x1080 avc1 30fps", "opus" of "opus 160k": null when unknown
     */
    @Nullable
    private static String getFamily(boolean isVideo, @Nullable String format) {
        if (format == null) {
            return null;
        }

        if (!isVideo) {
            return getCodecFamily(format.split(" ")[0]);
        }

        Matcher matcher = VIDEO.matcher(format);

        return matcher.matches() ? getCodecFamily(matcher.group(3)) : null;
    }

    /**
     * The format the video decoder was given: the one tried last's, when the player's tracks didn't tell it (C4JB8CZX: a VISIONOS DASH
     * play recorded "video -" next to its VP9 decoder, and 3 plays counted as "- + mp4a")
     */
    public static void onVideoFormat(@Nullable Format format) {
        Attempt last = getLast();

        if (last == null || last.video != null || format == null) {
            return;
        }

        last.video = PlayerFailure.describeVideo(format);

        if (last.videoDecoder == null) {
            last.videoDecoder = getKeptDecoder(true, last.video);
        } else if (last.videoDecoder.equals(sVideoDecoderInUse) && sVideoDecoderFamily == null) {
            // Made before its format was known (see #onDecoder)
            sVideoDecoderFamily = getFamily(true, last.video);
        }

        if (last.videoBitrateKbps <= 0 && format.bitrate > 0) {
            last.videoBitrateKbps = format.bitrate / 1_000;
        }
    }

    public static void onDroppedFrames(int count) {
        Attempt last = getLast();

        if (last != null) {
            last.droppedFrames += count;
        }
    }

    /**
     * A segment loaded: the throughput of the one tried last
     */
    public static void onLoad(long bytes, long durationMs) {
        Attempt last = getLast();

        if (last != null && bytes > 0 && durationMs >= 0) {
            last.loadedBytes += bytes;
            last.loadMs += durationMs;
            long now = sClock.now();
            last.recentLoads.addLast(new long[]{now, bytes, durationMs});

            while (now - last.recentLoads.peekFirst()[0] > RECENT_LOADS_MS) {
                last.recentLoads.removeFirst();
            }
        }
    }

    /**
     * @param mediaEndMs where the segment ends in the video, negative when unknown
     */
    public static void onLoad(long bytes, long durationMs, boolean isVideo, boolean isAudio, long mediaEndMs) {
        onLoad(bytes, durationMs, isVideo, isAudio, -1, mediaEndMs);
    }

    /**
     * @param mediaStartMs where the segment starts in the video, negative when unknown
     * @param mediaEndMs where it ends, negative when unknown
     */
    public static void onLoad(long bytes, long durationMs, boolean isVideo, boolean isAudio, long mediaStartMs, long mediaEndMs) {
        onLoad(bytes, durationMs, isVideo, isAudio, mediaStartMs, mediaEndMs, true);
    }

    /**
     * @param mediaStartMs where the segment starts in the video, negative when unknown
     * @param mediaEndMs where it ends, negative when unknown
     * @param hasMedia it brought media. A SABR answer with none (a live stream's head wait, see
     * DefaultSabrChunkSource#maybeWaitForLiveSegment) has only the bounds its request guessed: it's counted apart, the track's last load
     * stays the last one that brought some. 6BX0H5B1 kdzde6WEifE read "loaded 5000 ahead" on both tracks with 0 video input buffers;
     * T9ZRj_81DDk 5049-5070 ahead, its audio renderer not ready for 2 min.
     */
    public static void onLoad(long bytes, long durationMs, boolean isVideo, boolean isAudio, long mediaStartMs, long mediaEndMs,
                              boolean hasMedia) {
        onLoad(bytes, durationMs);

        // Not a subtitle's: the buffer doesn't wait for them (see #isLoadStopped)
        if (isVideo || isAudio) {
            sLastLoadEndMs = sClock.now();
        }

        if ((isVideo || isAudio) && hasMedia && bytes > 0) {
            sMediaLoads++;
        }

        Attempt last = getLast();

        if (last == null) {
            return;
        }

        if (!hasMedia) {
            if (isVideo) {
                last.videoHeadWaitsFromMs = last.videoHeadWaits++ == 0 ? sClock.now() : last.videoHeadWaitsFromMs;
            } else if (isAudio) {
                last.audioHeadWaitsFromMs = last.audioHeadWaits++ == 0 ? sClock.now() : last.audioHeadWaitsFromMs;
            }

            if (isVideo || isAudio) {
                long answeredMs = sClock.now();
                last.headWaitRequests.addLast(new long[]{isVideo ? 1 : 0, answeredMs - Math.max(0, durationMs), answeredMs});

                if (last.headWaitRequests.size() > MAX_HEAD_WAIT_REQUESTS) {
                    last.headWaitRequests.removeFirst();
                }
            }

            return;
        }

        if (isVideo || isAudio) {
            keepEndedHeadWaits(last, isVideo);
            forgetHeadWaitRequests(last, isVideo);
        }

        if (isVideo) {
            long now = sClock.now();
            last.videoLoadedAt = now;
            last.videoLoadedToMs = mediaEndMs;
            last.videoHeadWaits = 0;

            if (bytes > 0 && mediaStartMs >= 0 && mediaEndMs > mediaStartMs) {
                last.recentVideoLoads.addLast(new long[]{now, bytes, mediaEndMs - mediaStartMs});

                while (now - last.recentVideoLoads.peekFirst()[0] > RECENT_LOADS_MS) {
                    last.recentVideoLoads.removeFirst();
                }

                last.shownVideoKbps = Math.max(last.shownVideoKbps, getRecentVideoKbps(last, now));
            }
        } else if (isAudio) {
            last.audioLoadedAt = sClock.now();
            last.audioLoadedToMs = mediaEndMs;
            last.audioHeadWaits = 0;
        }
    }

    /**
     * What a long stall (see ErrorFixerController#onLongBuffering) came from: which track ran out, and whether the connection is too slow
     * for the format or its request hangs. Of the format tried. A health "stalls" failure and a source's engine error have them too (see
     * ErrorFixerController#onHealthFailure, #addSourceErrorDetails).
     */
    public static void addStallDetails(PlayerFailure failure, long positionMs) {
        // Of the source, whether its tracks are known or not: a start hung on its first segment has no attempt yet
        addServerDetails(failure);
        Attempt last = getLast();

        if (last == null) {
            return;
        }

        long now = sClock.now();
        long throughputKbps = getRecentThroughputKbps(last, now);

        // Where the last segment loaded of each track ends, past the position: not what's buffered, a segment loaded before a seek
        // ends wherever it did (negative behind it). The player's buffer is its own detail (see ErrorFixerController#onLongBuffering).
        failure.detail("videoLoadedAheadMs", last.videoLoadedToMs >= 0 ? last.videoLoadedToMs - positionMs : null)
                .detail("audioLoadedAheadMs", last.audioLoadedToMs >= 0 ? last.audioLoadedToMs - positionMs : null)
                .detail("videoLoadAgoMs", last.videoLoadedAt >= 0 ? now - last.videoLoadedAt : null)
                .detail("audioLoadAgoMs", last.audioLoadedAt >= 0 ? now - last.audioLoadedAt : null)
                // One track's may end before the other's: DWKAC7K4 #1 was opened at 4:07.8, past the end of the video's AV1 formats
                // (4:04.7 of 4:14.7), and waited 21 s for a picture there wasn't. Only YouTube's formats, read a day later, told so.
                .detail("videoMediaEndMs", last.videoEndMs > 0 ? last.videoEndMs : null)
                .detail("audioMediaEndMs", last.audioEndMs > 0 ? last.audioEndMs : null)
                .detail("recentThroughputKbps", throughputKbps >= 0 ? throughputKbps : null)
                .detail("videoBitrateKbps", last.videoBitrateKbps > 0 ? last.videoBitrateKbps : null)
                .detail("videoAverageBitrateKbps", last.videoAverageKbps > 0 ? last.videoAverageKbps : null);
        long recentVideoKbps = getRecentVideoKbps(last, now);
        failure.detail("recentVideoBitrateKbps", recentVideoKbps > 0 ? recentVideoKbps : null);
        // The loads it waits for: trickling in, or stopped (see LoadsInFlight)
        failure.detail("loadsInFlight", LoadsInFlight.describe());
        failure.detail("loadStopped", isLoadStopped());

        // Beside them: the cache warmer's and the prefetcher's. A SABR source's: after another one's, they're of a playback before.
        if (PlayerFailure.PROTOCOL_SABR.equals(sProtocol)) {
            AheadRequests.addDetails(failure);
        }

        // Since each track's last load with media, the answers that brought none: the live head stands, and the "loaded ahead" above is
        // of the last media, not of a guess (see #onLoad)
        if (last.videoHeadWaits > 0) {
            failure.detail("videoHeadWaits", last.videoHeadWaits);
        }

        if (last.audioHeadWaits > 0) {
            failure.detail("audioHeadWaits", last.audioHeadWaits);
        }

        if (!last.headWaitRequests.isEmpty()) {
            failure.detail("headWaitRequests", describeHeadWaitRequests(last, now));
        }

        JSONArray endedHeadWaits = describeEndedHeadWaits(last, now);

        if (endedHeadWaits != null) {
            failure.detail("endedHeadWaits", endedHeadWaits);
        }

        // A crawl ended lately: its rest was asked for again, and the stall came all the same
        JSONArray crawlCuts = describeCrawlCuts(now);

        if (crawlCuts != null) {
            failure.detail("crawlCuts", crawlCuts);
        }
    }

    /**
     * The track's media came after answers that brought none: told with a stall recorded once it plays again (see
     * #describeEndedHeadWaits)
     */
    private static void keepEndedHeadWaits(Attempt attempt, boolean isVideo) {
        int waits = isVideo ? attempt.videoHeadWaits : attempt.audioHeadWaits;

        if (waits == 0) {
            return;
        }

        long lastAnsweredMs = -1;

        for (long[] request : attempt.headWaitRequests) {
            if (request[0] == 1 == isVideo) {
                lastAnsweredMs = request[2];
            }
        }

        long[] ended = {waits, isVideo ? attempt.videoHeadWaitsFromMs : attempt.audioHeadWaitsFromMs, lastAnsweredMs, sClock.now()};

        if (isVideo) {
            attempt.videoEndedHeadWaits = ended;
        } else {
            attempt.audioEndedHeadWaits = ended;
        }
    }

    /**
     * Of each track, the head waits its media ended within ENDED_HEAD_WAITS_MS, as {track, waits (how many), firstMsAgo and lastMsAgo
     * (when the first and the last were answered), mediaMsAgo (when the media came)}: a health "stalls" record is made once it plays
     * again, the next segment there, and the waits it stood for were gone with it. 8E2JHXFY #1 #2, 21XDDV6V #1, PT6MCVCH #1: live
     * stalls of 6-11 s, and nothing told whether the stream's head stood still or its line did. Null for none.
     */
    @Nullable
    private static JSONArray describeEndedHeadWaits(Attempt attempt, long now) {
        JSONArray result = new JSONArray();

        try {
            for (int track = 0; track < 2; track++) {
                long[] ended = track == 0 ? attempt.videoEndedHeadWaits : attempt.audioEndedHeadWaits;

                if (ended != null && now - ended[3] <= ENDED_HEAD_WAITS_MS) {
                    result.put(new JSONObject().put("track", track == 0 ? "video" : "audio").put("waits", ended[0])
                            .put("firstMsAgo", now - ended[1]).put("lastMsAgo", ended[2] >= 0 ? now - ended[2] : JSONObject.NULL)
                            .put("mediaMsAgo", now - ended[3]));
                }
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result.length() > 0 ? result : null;
    }

    /**
     * The track's media came: its requests before are of a wait that's over
     */
    private static void forgetHeadWaitRequests(Attempt attempt, boolean isVideo) {
        for (Iterator<long[]> requests = attempt.headWaitRequests.iterator(); requests.hasNext(); ) {
            if (requests.next()[0] == 1 == isVideo) {
                requests.remove();
            }
        }
    }

    /**
     * Of each track, its requests answered with no media since the last that brought some: when each was sent and answered, the oldest
     * first. EHAN719X #1: a live stream's audio came 21.9 s late with one such answer between, and whether the server held that request
     * or the next one was sent late wasn't told.
     */
    private static JSONArray describeHeadWaitRequests(Attempt attempt, long now) {
        JSONArray result = new JSONArray();

        try {
            for (long[] request : attempt.headWaitRequests) {
                result.put(new JSONObject().put("track", request[0] == 1 ? "video" : "audio").put("sentMsAgo", now - request[1])
                        .put("answeredMsAgo", now - request[2]));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    /**
     * Of a stall (see #addStallDetails): servers, loadErrors and the media connects' times (see Connections#addMediaConnectDetails)
     */
    private static void addServerDetails(PlayerFailure failure) {
        // Which servers the numbers are of (an attempt's hosts, a connection's, a load error's, a crawl cut's): F5D7BVNY's 55 stalls
        // said "server 1" of each video's first, and not whether the ones that crawled were the same from video to video
        JSONArray servers = describeServers();

        if (servers != null) {
            failure.detail("servers", servers);
        }

        // The loads that failed since it last played, each with its server: Z16EV9TS #2, #3 had the unopened loads, and neither their
        // errors nor their hosts
        JSONArray loadErrors = LoadErrors.describeSincePlay();

        if (loadErrors != null) {
            failure.detail("loadErrors", loadErrors);
        }

        // How long its first new connection to a media server took, against the device's usual
        Connections.addMediaConnectDetails(failure);
    }

    /**
     * The hosts of the servers the video's segments were asked of, in the order first asked: a server's number is its place + 1 (see
     * #getHostNumber). The video left's while the next one has asked none. Null for none.
     */
    @Nullable
    private static JSONArray describeServers() {
        List<String> hosts = sHosts.isEmpty() ? sLeftHosts : sHosts;

        if (hosts.isEmpty()) {
            return null;
        }

        JSONArray result = new JSONArray();

        for (String host : hosts) {
            result.put(host);
        }

        return result;
    }

    /**
     * A response was ended for crawling in the last ms given, at the kbps given or more (see #onCrawlCut): the line brought the video till
     * then, and the request made for the rest has had no time to receive (see ErrorFixerController#waitForSlowLoad)
     */
    public static boolean isCrawlCutWithin(long withinMs, long minKbps) {
        CrawlCut last = sCrawlCuts.peekLast();

        return last != null && sClock.now() - last.atMs <= withinMs && last.kbps >= minKbps;
    }

    /**
     * The responses ended for crawling in the last CRAWL_CUTS_TOLD_MS, oldest first, as {load, agoMs, kbps, provenKbps, server}: null for
     * none. With sessionRenewal for one that asked for a new session, was to and wasn't given one, or was ended for one swapped in
     * (sessionCameMs: how long after its ask the new one was first seen in use, null for none so far); trickle for one found over the
     * long window; lineProven when provenKbps is the line's, not its own source's; bufferAheadMs for the one more past its session's
     * limit, what the player had left of the video (see CrawlCutDataSource).
     */
    @Nullable
    private static JSONArray describeCrawlCuts(long now) {
        JSONArray result = new JSONArray();

        try {
            for (CrawlCut cut : sCrawlCuts) {
                if (now - cut.atMs > CRAWL_CUTS_TOLD_MS) {
                    continue;
                }

                JSONObject item = new JSONObject();
                item.put("load", nullable(cut.load));
                item.put("agoMs", Math.max(0, now - cut.atMs));
                item.put("kbps", cut.kbps);
                // None: cut on the format's need alone (see CrawlCutDataSource#UNPROVEN_WINDOW_MS)
                item.put("provenKbps", cut.provenKbps > 0 ? cut.provenKbps : JSONObject.NULL);
                item.put("server", cut.server > 0 ? cut.server : JSONObject.NULL);

                if (cut.sessionRenewal != null) {
                    item.put("sessionRenewal", cut.sessionRenewal);
                }

                // Of one that asked for a new session: when it was first seen in use, after the ask. None so far: not come in agoMs.
                if (SESSION_RENEWAL_ASKED.equals(cut.sessionRenewal)) {
                    item.put("sessionCameMs", cut.sessionCameMs >= 0 ? cut.sessionCameMs : JSONObject.NULL);
                }

                // Why the one it asked for wasn't swapped in (see #onSessionRenewalFailed): left out while none failed
                if (cut.sessionFailure != null) {
                    item.put("sessionFailure", cut.sessionFailure);
                }

                if (cut.isTrickle) {
                    item.put("trickle", true);
                }

                if (cut.isLineProven) {
                    item.put("lineProven", true);
                }

                if (cut.bufferAheadMs >= 0) {
                    item.put("bufferAheadMs", cut.bufferAheadMs);
                }

                result.put(item);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result.length() > 0 ? result : null;
    }

    /**
     * Buffering, the loads have stopped: the load in flight has had no byte for STOPPED_LOAD_MS or more (one with none yet, since it was
     * made), or no load is in flight and none finished for NO_LOAD_MS or more. A connection that stopped answering, not one too slow for
     * the format: a lower quality stalls the same way, another connection may not (see ErrorFixerController#isConnectionTooSlow).
     * VDQAHNWA #1 (the audio's last load 43 s old, every opening timed out for the next 50 s), J987Q2G7 #2 and 6BX0H5B1 #7 (neither
     * track loaded for 18 s) were lowered for a dead link. With a load of each track in flight, either one that stopped is the one the
     * buffer waits for. The subtitles' aren't waited for.
     */
    public static boolean isLoadStopped() {
        if (sBufferingSince < 0) {
            return false;
        }

        JSONArray loads = LoadsInFlight.describe();
        boolean isInFlight = false;

        if (loads != null) {
            for (int i = 0; i < loads.length(); i++) {
                JSONObject load = loads.optJSONObject(i);

                if (load == null || load.optString("load", "").startsWith("subtitle")) {
                    continue;
                }

                isInFlight = true;
                long noByteMs = load.isNull("byteAgoMs") ? load.optLong("ms", 0) : load.optLong("byteAgoMs", 0);

                if (noByteMs >= STOPPED_LOAD_MS) {
                    return true;
                }
            }
        }

        if (isInFlight) {
            return false;
        }

        // While it buffers, of this source: a load finished before either isn't the one waited for
        long fromMs = Math.max(sLastLoadEndMs, Math.max(sBufferingSince, sPreparedMs));

        return sClock.now() - fromMs >= NO_LOAD_MS;
    }

    /**
     * The segments of the format tried came faster than it plays, as far as the last 30 s tell: a stall then is the connection that
     * stops answering, not one too slow for the format (see ErrorFixerController#runLongBufferingAction). False when unknown.
     */
    public static boolean isFastEnough() {
        Attempt last = getLast();
        int neededKbps = getNeededKbps(last);

        if (neededKbps <= 0) {
            return false;
        }

        long throughputKbps = getRecentThroughputKbps(last, sClock.now());

        return throughputKbps >= neededKbps;
    }

    /**
     * The segments of the format tried came slower than it plays, as far as the last 30 s tell: a lower one may keep up (see
     * ErrorFixerController#onHealthFailure). False when unknown, e.g. no segment came in the last 30 s: a connection that stops
     * answering isn't one too slow for the format. False while the loads have stopped (see #isLoadStopped), for the same reason: what
     * came before they did doesn't tell.
     */
    public static boolean isTooSlow() {
        if (isLoadStopped()) {
            return false;
        }

        Attempt last = getLast();
        int neededKbps = getNeededKbps(last);

        if (neededKbps <= 0) {
            return false;
        }

        long throughputKbps = getRecentThroughputKbps(last, sClock.now());

        return throughputKbps >= 0 && throughputKbps < neededKbps;
    }

    /**
     * A start's video reads SLOW_START_RATIO times slower than it plays or more: it would begin late, and stall soon after (see
     * ErrorFixerController#checkSlowStart). Not when the line has proven as fast as it plays: its server is slow then, not the line (see
     * CrawlCutDataSource). Nor in a response's first 2 s, which reads slowly on any line (see LoadsInFlight#getReadKbps). False when
     * unknown.
     */
    public static boolean isStartTooSlow() {
        Attempt last = getLast();
        int neededKbps = getNeededKbps(last);

        if (last == null || neededKbps <= 0 || last.hasPlayed || isLoadStopped()) {
            return false;
        }

        long now = sClock.now();
        long kbps = LoadsInFlight.getReadKbps(LOAD_VIDEO_CHUNK);

        // Between two of its segments
        if (kbps < 0 && getRecentVideoKbps(last, now) >= 0) {
            kbps = getRecentThroughputKbps(last, now);
        }

        return kbps > 0 && kbps * SLOW_START_RATIO < neededKbps && (getProvenLineKbps() < neededKbps || isLineSlowed())
                && !isCrawlBeatenByLine();
    }

    /**
     * What the throughput is to keep up with to play the format tried, at the playback's speed (see #getNeededKbps(Attempt)): -1 when
     * not known
     */
    public static int getNeededKbps() {
        return getNeededKbps(getLast());
    }

    /**
     * How fast the video loads now: what its request in flight reads at, the segments of the last 30 s with none that has read long enough
     * to tell (see LoadsInFlight#getReadKbps). -1 when not known.
     */
    public static long getLoadKbps() {
        long kbps = LoadsInFlight.getReadKbps(LOAD_VIDEO_CHUNK);
        Attempt last = getLast();

        return kbps >= 0 || last == null ? kbps : getRecentThroughputKbps(last, sClock.now());
    }

    /**
     * The crawl cuts of the last CRAWL_CUTS_TOLD_MS were of responses from two servers or more, and the stream's session was renewed
     * for them: what the line had proven before them is over, and it's the line that is slow now. Its servers and its session aren't to
     * blame, and another reload crawls the same way: a lower size plays. NN79NGR2 #29, #30: five cuts in 20 s at 210-819 kbps on a
     * line proven at 3.4 Mbps, two servers, two sessions, then two reloads and 37 s without a picture; C933VEE6 #8, 8TRPP6JA #1,
     * 7R315NP4 #8, HG9ASG7C #56, #64 the same. Of 8 such reloads one helped (BVKRY80X #1): lowered, it's raised again two minutes later.
     * Not with cuts on one server, nor before the new session (KQTV8EAX #2, whose reload played at once).
     */
    public static boolean isLineSlowed() {
        long now = sClock.now();
        int server = -1;
        boolean isOnServers = false;
        boolean isSessionRenewed = false;

        for (CrawlCut cut : sCrawlCuts) {
            if (now - cut.atMs > CRAWL_CUTS_TOLD_MS) {
                continue;
            }

            if (cut.server > 0) {
                isOnServers |= server > 0 && cut.server != server;
                server = cut.server;
            }

            isSessionRenewed |= SESSION_RENEWAL_MOVED.equals(cut.sessionRenewal) || cut.sessionCameMs >= 0;
        }

        return isOnServers && isSessionRenewed;
    }

    /**
     * How far past the position the audio is loaded, -1 when not known
     */
    public static long getAudioLoadedAheadMs(long positionMs) {
        Attempt last = getLast();

        return last != null && last.audioLoadedToMs >= 0 ? Math.max(-1, last.audioLoadedToMs - positionMs) : -1;
    }

    /**
     * The segments of the format tried came FAR_TOO_SLOW_RATIO times slower than it plays or more, as far as the last 30 s tell: a request
     * that seems to hang is more likely one that crawls (see ErrorFixerController#runLongBufferingAction). RK5CCPXB #1: a 4K60 start's
     * first video chunk was still loading at 15.4 s on 1.1 Mbps of a 26.5 Mbps format, reloaded as a stuck load, which loaded the same
     * way. False when unknown.
     */
    public static boolean isFarTooSlow() {
        Attempt last = getLast();
        int neededKbps = getNeededKbps(last);

        if (neededKbps <= 0) {
            return false;
        }

        long throughputKbps = getRecentThroughputKbps(last, sClock.now());

        return throughputKbps >= 0 && throughputKbps * FAR_TOO_SLOW_RATIO < neededKbps;
    }

    /**
     * The crawl cuts of the last CRAWL_CUTS_TOLD_MS, one or more, were all of responses on a line that had proven at least as fast as
     * the format tried plays (their provenKbps): a crawl far too slow for it then is its servers' or a moment's, not the line's, and a
     * lower size waits on the same servers (see ErrorFixerController#runLongBufferingAction: the server is left instead). C07Y4AGE #1:
     * the video crawled at 380 kbps and the audio at 69 kbps on two servers, both cut on a line proven at 4364 kbps for a 4341 kbps
     * format; lowered to 720p, every start kept the cap for 41 min. False with no cut, and once the line itself slowed (see
     * #isLineSlowed).
     */
    public static boolean isCrawlBeatenByLine() {
        int neededKbps = getNeededKbps(getLast());

        if (neededKbps <= 0 || isLineSlowed()) {
            return false;
        }

        long now = sClock.now();
        boolean hasCut = false;

        for (CrawlCut cut : sCrawlCuts) {
            if (now - cut.atMs > CRAWL_CUTS_TOLD_MS) {
                continue;
            }

            if (cut.provenKbps < neededKbps) {
                return false;
            }

            hasCut = true;
        }

        return hasCut;
    }

    /**
     * A response of the player's that proved the line's speed ended (see CrawlCutDataSource#close): kept PROVEN_LINE_MEMORY_MS
     *
     * @param ms from its headers to its last byte
     */
    public static void onLineResponse(long bytes, long ms) {
        if (bytes <= 0 || ms <= 0) {
            return;
        }

        synchronized (sProvenResponses) {
            sProvenResponses.addLast(new long[] {sClock.now(), bytes * 8 / ms});

            while (sProvenResponses.size() > PROVEN_LINE_RESPONSES) {
                sProvenResponses.removeFirst();
            }
        }
    }

    /**
     * The line's speed as the player's responses of the last PROVEN_LINE_MEMORY_MS proved it: the median of the ones kept, -1 with
     * fewer than MIN_PROVEN_LINE_RESPONSES. A median: one burst from a cache, or one crawl, doesn't make it.
     */
    public static long getProvenLineKbps() {
        long now = sClock.now();
        List<Long> speeds = new ArrayList<>();

        synchronized (sProvenResponses) {
            while (!sProvenResponses.isEmpty() && now - sProvenResponses.peekFirst()[0] > PROVEN_LINE_MEMORY_MS) {
                sProvenResponses.removeFirst();
            }

            for (long[] response : sProvenResponses) {
                speeds.add(response[1]);
            }
        }

        if (speeds.size() < MIN_PROVEN_LINE_RESPONSES) {
            return -1;
        }

        Collections.sort(speeds);

        return speeds.get(speeds.size() / 2);
    }

    /**
     * The speed of the newest of them (see #onLineResponse): the line as it is now, -1 for none kept
     */
    public static long getLastLineKbps() {
        synchronized (sProvenResponses) {
            long[] newest = sProvenResponses.peekLast();

            return newest != null && sClock.now() - newest[0] <= PROVEN_LINE_MEMORY_MS ? newest[1] : -1;
        }
    }

    /**
     * A load reading at readKbps reads slower than the format tried plays, and CRAWL_LINE_RATIO times slower than the line has proven
     * (see #getProvenLineKbps) or more: its server crawls, the line doesn't (see ErrorFixerController#isStuckLoadCrawling). WJTBS6E6 #2:
     * a 4K30 start's first video chunk read at 5.6 Mbps for 10 s, where the next server then loaded at 35.9 Mbps; #4: 3.75 Mbps, the
     * next format measured 46 Mbps. Not DC36KVQY #1: 9.2 Mbps against a 6.2 Mbps format keeps up. False when unknown, and once the line
     * itself slowed (see #isLineSlowed).
     */
    public static boolean isReadCrawlOnProvenLine(long readKbps) {
        int neededKbps = getNeededKbps(getLast());
        long lineKbps = getProvenLineKbps();

        return readKbps >= 0 && neededKbps > 0 && readKbps < neededKbps && lineKbps > 0 && readKbps * CRAWL_LINE_RATIO <= lineKbps
                && !isLineSlowed();
    }

    /**
     * The format tried's segments came CRAWL_LINE_RATIO times slower than the line has proven or more, as far as the last 30 s tell,
     * where the line proved at least as fast as the format plays (see #getProvenLineKbps): a crawl far too slow for the format then is
     * its server's, not the line's, as #isCrawlBeatenByLine tells with crawl cuts. WJTBS6E6 #4: a start's crawl at 3.75 Mbps of a
     * 26.9 Mbps 4K60 was taken for the line's and lowered to 720p60, which then loaded at 46.4 Mbps; no cut could tell, the line's
     * recent speed being of the last 10 minutes and the last play 17 min before. False when unknown, and once the line itself slowed
     * (see #isLineSlowed).
     */
    public static boolean isCrawlBeatenByProvenLine() {
        Attempt last = getLast();
        int neededKbps = getNeededKbps(last);
        long lineKbps = getProvenLineKbps();

        if (neededKbps <= 0 || lineKbps < neededKbps || isLineSlowed()) {
            return false;
        }

        long throughputKbps = getRecentThroughputKbps(last, sClock.now());

        return throughputKbps >= 0 && throughputKbps * CRAWL_LINE_RATIO <= lineKbps;
    }

    /**
     * The player buffers to play now (see #onBuffering): a start, a seek or a stall, with nothing to play till its loads come. A
     * request that hangs then is waited for by the user (see HedgedDataSource). Read on any thread.
     */
    public static boolean isBuffering() {
        return sBufferingSince >= 0;
    }

    /**
     * The format tried stalls now: it had played, and its buffering isn't a seek's (see #onBuffering)
     */
    public static boolean isStalling() {
        Attempt last = getLast();

        return last != null && last.stallSince >= 0;
    }

    /**
     * The format tried's segments came slower than it plays lately, as far as the last 30 s tell (a load in flight counts), after a
     * response of its video crawled and was cut (see CrawlCutDataSource) in the last CRAWL_CUTS_TOLD_MS, the responses before that one
     * having come LONG_PLAY_FAST_ENOUGH_RATIO times faster than the format plays or more: the line proved fast, and its loads crawl, a
     * connection's or a session's (see ErrorFixerController#applyStallStartCrawlReload, #isCrawlAfterFastPlay). Unlike
     * #isFastOverLongPlay, after any time played.
     * KQTV8EAX #1: 1m30s into a 17.0 Mbps 4K, cuts at 5.3 and 1.9 Mbps after responses at 36.4 Mbps; #2: 3m32s into a 26.4 Mbps 4K60,
     * cuts at 5.5 and 1.85 Mbps after 49-52 Mbps. False when unknown, and once the line itself slowed (see #isLineSlowed).
     */
    public static boolean isCrawlOnFastLine() {
        Attempt last = getLast();
        int neededKbps = getNeededKbps(last);

        if (last == null || neededKbps <= 0 || isLineSlowed()) {
            return false;
        }

        long now = sClock.now();
        long throughputKbps = getRecentThroughputKbps(last, now);

        if (throughputKbps < 0 || throughputKbps >= neededKbps) {
            return false;
        }

        for (CrawlCut cut : sCrawlCuts) {
            if (now - cut.atMs <= CRAWL_CUTS_TOLD_MS && LOAD_VIDEO_CHUNK.equals(cut.load)
                    && cut.provenKbps >= neededKbps * LONG_PLAY_FAST_ENOUGH_RATIO) {
                return true;
            }
        }

        return false;
    }

    /**
     * How long the format tried plays on this much of its video, about: 0 when its bitrate isn't known
     */
    public static long getPlayedMsOf(long videoBytes) {
        int neededKbps = getNeededKbps(getLast());

        return neededKbps > 0 ? videoBytes * 8 / neededKbps : 0;
    }

    /**
     * The format tried's video plays on at this speed: a request of it that reads as fast (see LoadsInFlight#getReadKbps) is all it needs
     */
    public static boolean isFastEnough(long kbps) {
        int neededKbps = getNeededKbps(getLast());

        return neededKbps > 0 && kbps >= neededKbps;
    }

    /**
     * The format tried has played LONG_PLAY_MS or more, and its segments came LONG_PLAY_FAST_RATIO times faster than it plays or more
     * over all of that: slower than it plays now (see #isTooSlow), the stream slowed, not the line (see
     * ErrorFixerController#onHealthFailure). AQ20EQG9 #1, QC3559PG #1-#2: 25.5 and 21 Mbps over 45 min and 2.5 h of a 4.3 Mbps
     * format, then 1.4 and 3.8 Mbps. False when unknown.
     */
    public static boolean isSlowedAfterLongPlay() {
        Attempt last = getLast();
        int neededKbps = getNeededKbps(last);

        if (last == null || neededKbps <= 0 || last.loadMs <= 0 || getPlayedMs() < LONG_PLAY_MS) {
            return false;
        }

        return last.loadedBytes * 8 / last.loadMs >= (long) neededKbps * LONG_PLAY_FAST_RATIO;
    }

    /**
     * The format tried has played LONG_PLAY_MS or more, its segments coming LONG_PLAY_FAST_ENOUGH_RATIO times faster than its average
     * bitrate or more over all of that, at the playback's speed: a load that crawls now is one connection's, not the line's (see
     * ErrorFixerController#isCrawlAfterFastPlay). P7RH14PQ #1: 43.6 Mbps over 13m28s of an 18.6 Mbps 4K, then one load at 240 kbps,
     * lowered to 360p; the user put 4K back and it played at 17 Mbps. 8PPXEJY1 #2: 7.9 Mbps of a 1.8 Mbps 1080p, then one load of
     * 2.67 MB in 15.5 s, lowered to 360p, which loaded at 14.8 Mbps. Unlike #isSlowedAfterLongPlay, not against the recent segments'
     * bitrate, which a crawl's few segments make. A shorter play, of SHORT_PLAY_MS or more, on loads SHORT_PLAY_FAST_RATIO times faster,
     * the attempt's or the ones before a recent crawl cut (KQTV8EAX #1-#2). False when unknown.
     */
    public static boolean isFastOverLongPlay() {
        Attempt last = getLast();
        long playedMs = getPlayedMs();

        if (last == null || playedMs < SHORT_PLAY_MS) {
            return false;
        }

        int averageKbps = last.videoAverageKbps > 0 ? last.videoAverageKbps : last.videoBitrateKbps;
        float speed = PlaybackSpeed.get();
        float neededKbps = averageKbps * (speed > 0 ? speed : 1);
        long attemptKbps = last.loadMs > 0 ? last.loadedBytes * 8 / last.loadMs : -1;

        if (averageKbps <= 0) {
            return false;
        }

        if (playedMs >= LONG_PLAY_MS && attemptKbps >= neededKbps * LONG_PLAY_FAST_ENOUGH_RATIO) {
            return true;
        }

        return Math.max(attemptKbps, getRecentProvenKbps(sClock.now())) >= neededKbps * SHORT_PLAY_FAST_RATIO;
    }

    /**
     * How fast the responses before the crawl cuts of the last CRAWL_CUTS_TOLD_MS came, the most of them: -1 for none
     */
    private static long getRecentProvenKbps(long now) {
        long result = -1;

        for (CrawlCut cut : sCrawlCuts) {
            if (now - cut.atMs <= CRAWL_CUTS_TOLD_MS && cut.provenKbps > result) {
                result = cut.provenKbps;
            }
        }

        return result;
    }

    /**
     * How many segments of a track brought media so far, of any video: one more since a moment means the player loaded media since
     * (see ErrorFixerController#applySabrProtocolErrorAction)
     */
    public static long getMediaLoads() {
        return sMediaLoads;
    }

    /**
     * The bitrate of a video the connection keeps up with, at the playback's speed, as far as the last 30 s of the format tried tell (see
     * ErrorFixerController#lowerVideoQualityToThroughput): -1 when unknown
     */
    public static long getKeptUpKbps() {
        Attempt last = getLast();
        long throughputKbps = last != null ? getRecentThroughputKbps(last, sClock.now()) : -1;
        float speed = PlaybackSpeed.get();

        return throughputKbps > 0 ? Math.round(throughputKbps / (speed > 0 ? speed : 1)) : -1;
    }

    /**
     * As #getKeptUpKbps, of all the loads of the format tried rather than of the last 30 s, when they weren't faster than the margin
     * times what it takes: a video loaded to its end has none lately (see ErrorFixerController#capAfterEnd). -1 when they were, or when
     * it's unknown.
     */
    public static long getShortLineKbps(double margin) {
        Attempt last = getLast();
        int neededKbps = getNeededKbps(last);

        if (neededKbps <= 0 || last.loadMs <= 0) {
            return -1;
        }

        long throughputKbps = last.loadedBytes * 8 / last.loadMs;
        float speed = PlaybackSpeed.get();

        return throughputKbps > 0 && throughputKbps < neededKbps * margin ? Math.round(throughputKbps / (speed > 0 ? speed : 1)) : -1;
    }

    /**
     * The most the video segments of the format came at in this video's plays of it, as the bitrate of the video they held (see
     * #getRecentVideoKbps): what it takes, where its declared bitrate may say much less. PEXQ65WF #12: a live stream's 1080p60 declared
     * at 2056 kbps ran 11.2 Mbps, and was raised to on a line that kept up with 7.5 Mbps (see ErrorFixerController#checkRaise). -1 when
     * it wasn't played, or not long enough to tell. On the main thread (the player's loads are counted on it, see #onLoad).
     */
    public static int getShownKbps(@Nullable FormatItem format) {
        String described = PlayerFailure.describeVideo(format);

        if (described == null) {
            return -1;
        }

        long result = -1;

        for (Attempt attempt : sAttempts) {
            if (described.equals(attempt.trackVideo) && attempt.shownVideoKbps > result) {
                result = attempt.shownVideoKbps;
            }
        }

        return (int) result;
    }

    /**
     * What the throughput is to keep up with to play the attempt's video: its average bitrate, or the stream's when not known; the
     * bitrate of its segments loaded lately when that's higher, the part being played needing more than the video does on average.
     * H6ZWKZTQ #1: a 4K60 format of 45.3 Mbps on average (198.8 Mbps the stream's, a high-bitrate one) stalled 4 times in 2 minutes
     * at 55.5 Mbps, with no fix: faster than its average, not than what it played then. -1 when none is known.
     * <p>
     * Times the playback's speed: the video is played that much faster than its bitrates are of. N52TDY3Z #4: VP9 1080p50 at ~1.6x stalled
     * on 4.8 Mbps against a 2.8 Mbps average, taken as fast enough, and reloaded twice instead of lowered (2 more stalls of 21.6 s).
     */
    private static int getNeededKbps(@Nullable Attempt attempt) {
        if (attempt == null) {
            return -1;
        }

        int neededKbps = attempt.videoAverageKbps > 0 ? attempt.videoAverageKbps : attempt.videoBitrateKbps;
        long recentKbps = getRecentVideoKbps(attempt, sClock.now());
        long mediaKbps = recentKbps > neededKbps ? recentKbps : neededKbps;

        return mediaKbps > 0 ? Math.round(mediaKbps * PlaybackSpeed.get()) : (int) mediaKbps;
    }

    /**
     * Of the video segments that finished loading in the last RECENT_LOADS_MS, their bitrate: their bytes over the length of the video
     * they hold. -1 for less than MIN_RECENT_VIDEO_MS of it.
     */
    private static long getRecentVideoKbps(Attempt attempt, long now) {
        long bytes = 0;
        long mediaMs = 0;

        for (long[] load : attempt.recentVideoLoads) {
            if (now - load[0] <= RECENT_LOADS_MS) {
                bytes += load[1];
                mediaMs += load[2];
            }
        }

        return mediaMs >= MIN_RECENT_VIDEO_MS ? bytes * 8 / mediaMs : -1;
    }

    /**
     * Of the segments that finished loading in the last RECENT_LOADS_MS, while they loaded, and of the loads in flight for
     * MIN_IN_FLIGHT_MS or more, since they were made (see LoadsInFlight): -1 for none. A load that crawls is the connection's speed
     * before it ends: Q3NEV0RP #2, a 4K30 at 28 Mbps stalled with a video chunk 41 s in flight at 0.75 Mbps and none finished lately,
     * so the speed wasn't known, and the reload loaded the same 4K the same way; KWF356ZZ #4-#6, chunks 20 s in at 1.5-2.7 Mbps of a
     * 17.7 Mbps 4K, were taken for a client that hangs. The subtitles' aren't counted.
     */
    private static long getRecentThroughputKbps(Attempt attempt, long now) {
        long bytes = 0;
        long loadMs = 0;

        for (long[] load : attempt.recentLoads) {
            if (now - load[0] <= RECENT_LOADS_MS) {
                bytes += load[1];
                loadMs += load[2];
            }
        }

        JSONArray inFlight = LoadsInFlight.describe();

        if (inFlight != null) {
            for (int i = 0; i < inFlight.length(); i++) {
                JSONObject load = inFlight.optJSONObject(i);
                long ms = load != null ? load.optLong("ms", 0) : 0;

                String name = load != null ? load.optString("load", "") : "";

                // A segment's, not a manifest's nor the subtitles'
                if (ms < MIN_IN_FLIGHT_MS || !name.endsWith(Connections.LOAD_CHUNK) || name.startsWith(Connections.TRACK_SUBTITLE)) {
                    continue;
                }

                bytes += load.optLong("bytes", 0);
                loadMs += ms;
            }
        }

        return loadMs > 0 ? bytes * 8 / loadMs : -1;
    }

    /**
     * Playing, or not anymore (paused, buffering, failed)
     */
    public static void onPlaying(boolean isPlaying) {
        long now = sClock.now();
        onStretch(isPlaying, now);
        // Not buffering either way (see #onBuffering)
        sBufferingSince = -1;

        if (isPlaying) {
            sIsSeekUnplayed = false; // its seek's buffering is over
            sIsPickBuffering = false;
        }

        Attempt last = getLast();

        if (last == null) {
            return;
        }

        if (isPlaying) {
            last.isStallPaused = false;

            if (last.stallSince >= 0) {
                endStall(last, now);
            }

            if (last.playingSince < 0) {
                last.playingSince = now;
                // Its time played goes on
                sIsChangedSinceFailure = true;
            }

            last.hasPlayed = true;
        } else if (last.playingSince >= 0) {
            addPlayed(last, now - last.playingSince);
            last.playingSince = -1;
            sIsChangedSinceFailure = true;
        }
    }

    private static void onStretch(boolean isPlaying, long now) {
        if (sVideoId == null) {
            return;
        }

        boolean isGoingOn = sStretchStart >= 0 && sStretchEnd < 0;

        if (isPlaying && !isGoingOn) {
            sStoppedBeforeMs = sStretchEnd >= 0 ? now - sStretchEnd : -1;
            sStretchStart = now;
            sStretchEnd = -1;
        } else if (!isPlaying && isGoingOn) {
            sStretchEnd = now;
        }
    }

    /**
     * For a failure of the video: {"forMs": its last stretch of playing so far, "stoppedForMs": since it ended (null while it goes on),
     * "stoppedBeforeMs": how long it hadn't played before it (null when it's the first)}. A failure right after a long pause has a
     * short stretch and a long stop before it. Null when another video is playing, or it hasn't played.
     */
    @Nullable
    static JSONObject getPlaying(@Nullable String videoId) {
        if (videoId == null || !videoId.equals(sVideoId) || sStretchStart < 0) {
            return null;
        }

        long now = sClock.now();
        JSONObject result = new JSONObject();

        try {
            result.put("forMs", (sStretchEnd >= 0 ? sStretchEnd : now) - sStretchStart);
            result.put("stoppedForMs", sStretchEnd >= 0 ? now - sStretchEnd : JSONObject.NULL);
            result.put("stoppedBeforeMs", sStoppedBeforeMs >= 0 ? sStoppedBeforeMs : JSONObject.NULL);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    /**
     * Paused: a stall going on ends here, the wait after it is the pause's. One paused while it buffered was a stall till it played
     * again, a long one (see PlaybackHealth#LONG_STALL_MS) that the user made.
     */
    public static void onPaused() {
        onPlaying(false);
        Attempt last = getLast();

        if (last == null) {
            return;
        }

        // Ready: a stall paused in before is over
        last.isStallPaused = false;

        if (last.stallSince >= 0) {
            endStall(last, sClock.now());
        }
    }

    /**
     * Paused while it buffered (playWhenReady went false, see ExoPlayerController#onPlayerStateChanged): a stall going on ends here, the
     * wait after it is the pause's, as one paused when ready (see #onPaused). ExoPlayer tells no pause in its buffering state to the
     * controllers (see ErrorFixerController#onLongBuffering): RFH1606Q #100's attempt read 3 stalls of 209 s against its failure's
     * 10.5 s, the third counted on through a pause for about 200 s. Played again while it still buffers, the stall goes on (see
     * #onBuffering).
     */
    public static void onPausedInBuffering() {
        onPlaying(false);
        Attempt last = getLast();

        if (last != null && last.stallSince >= 0) {
            endStall(last, sClock.now());
            last.isStallPaused = true;
        }
    }

    /**
     * Waiting for data: a stall once it has played, unless it's a seek's
     */
    public static void onBuffering() {
        long now = sClock.now();
        long bufferingSince = sBufferingSince;
        Attempt playing = getLast();
        // It played till now: this buffering cut it off. Told when it didn't (paused in a buffering and played again), it goes on.
        boolean wasPlaying = playing != null && playing.playingSince >= 0;
        onPlaying(false);
        // Since it began, if it goes on (e.g. told again)
        sBufferingSince = bufferingSince >= 0 ? bufferingSince : now;
        Attempt last = getLast();

        if (last == null) {
            return;
        }

        // Played again in the stall it was paused in (see #onPausedInBuffering): the same one goes on
        if (last.isStallPaused && last.stallSince < 0) {
            last.isStallPaused = false;
            last.stallSince = now;
            sIsChangedSinceFailure = true;
            return;
        }

        // A seek's buffering goes on till it plays again, however long: paused and played in it, it's told again, and past
        // SEEK_BUFFERING_MS it was counted as a stall. 2B79Y46J #2: a skip of +90 s, paused and played twice while it buffered, was the
        // third "stall" of a 16 min play, which was lowered a size for it.
        boolean isSeekBuffering = sLastSeekMs >= 0 && (now - sLastSeekMs < SEEK_BUFFERING_MS || sIsSeekUnplayed && !wasPlaying);

        // Nor is a format switch's, till it plays again: the track picked has nothing buffered. JHX5G8QQ #3: the user picked the sound's
        // language four times in 22 s, and four stalls of 0.3-1.9 s were told, with 38 s ahead at 22 Mbps.
        sIsPickBuffering |= sLastPickMs >= 0 && now - sLastPickMs < PICK_BUFFERING_MS;

        if (!last.hasPlayed || last.stallSince >= 0 || isSeekBuffering || sIsPickBuffering) {
            return;
        }

        last.stalls++;
        last.stallSince = now;
        last.recentStalls.addLast(new long[]{last.playedMs, 0});

        if (last.recentStalls.size() > MAX_RECENT_STALLS) {
            last.recentStalls.removeFirst();
        }

        sIsChangedSinceFailure = true;
    }

    /**
     * Another video or audio format was picked in the player that plays (see ExoPlayerController#selectFormat): its buffering isn't a
     * stall. One going on goes on: the pick may be its fix. Not the formats picked for a start, which hasn't played: a stall just after it
     * is one.
     */
    public static void onFormatPicked() {
        Attempt last = getLast();

        // One switched to while it played plays from then, told so or not (see #onTracks)
        if (last != null && (last.hasPlayed || last.playingSince >= 0)) {
            sLastPickMs = sClock.now();
        }
    }

    public static void onSeek() {
        sLastSeekMs = sClock.now();
        sIsSeekUnplayed = true;
        Attempt last = getLast();

        if (last == null) {
            return;
        }

        // Its buffering, if any, isn't a stall, nor the one paused in before it
        last.isStallPaused = false;

        if (last.stallSince >= 0) {
            endStall(last, sLastSeekMs);
        }
    }

    /**
     * Its stall ended now (it played, the user seeked, or it was left)
     */
    private static void endStall(Attempt attempt, long now) {
        long stallMs = now - attempt.stallSince;
        attempt.stallMs += stallMs;
        attempt.longestStallMs = Math.max(attempt.longestStallMs, stallMs);

        if (!attempt.isStallFailed) {
            attempt.longestUnfailedStallMs = Math.max(attempt.longestUnfailedStallMs, stallMs);
        }

        attempt.isStallFailed = false;
        attempt.stallSince = -1;
        // Of the stall counted last: one paused in and played again goes on as the same one (see #onBuffering)
        long[] recent = attempt.recentStalls.peekLast();

        if (recent != null) {
            recent[1] += stallMs;
        }
    }

    /**
     * Of the format tried, the stalls that began in its last playedWindowMs of playing (see PlaybackHealth#STALLS_WINDOW_MS): the time
     * it didn't play (paused, stalled) isn't in the window. Of its last MAX_RECENT_STALLS at most.
     */
    public static int getStallsWithin(long playedWindowMs) {
        Attempt last = getLast();

        if (last == null) {
            return 0;
        }

        long fromMs = getPlayedMs() - playedWindowMs;
        int stalls = 0;

        for (long[] recent : last.recentStalls) {
            if (recent[0] >= fromMs) {
                stalls++;
            }
        }

        return stalls;
    }

    /**
     * How long the stalls of getStallsWithin lasted, up to now
     */
    public static long getStallMsWithin(long playedWindowMs) {
        Attempt last = getLast();

        if (last == null) {
            return 0;
        }

        long fromMs = getPlayedMs() - playedWindowMs;
        long stallMs = 0;

        for (long[] recent : last.recentStalls) {
            if (recent[0] >= fromMs) {
                stallMs += recent[1];
            }
        }

        // The one going on is the last counted: it began with all it has played
        return stallMs + (last.stallSince >= 0 ? sClock.now() - last.stallSince : 0);
    }

    /**
     * The stall going on got a failure of its own (the long buffering's, see ErrorFixerController#onLongBuffering): once it ends, it isn't
     * reported again as a long one (see #getLongestUnfailedStallMs). 0A4V80D1 #2: a 21.7 s stall, a stall failure at its 20 s, and a
     * "stalls" one 1.7 s later for the same stall, once it played again.
     */
    public static void onStallFailure() {
        Attempt last = getLast();

        if (last != null && last.stallSince >= 0) {
            last.isStallFailed = true;
        }
    }

    /**
     * The video rendered a frame of the one tried last
     */
    public static void onVideoRendered() {
        Attempt last = getLast();

        if (last != null) {
            last.isVideoRendered = true;
        }

        setStatus(true, STATUS_WORKED);
    }

    /**
     * Of the format tried now: another one, another ID (see PlaybackHealth)
     */
    public static long getAttemptId() {
        return sAttemptId;
    }

    /**
     * A frame of the format tried now was shown
     */
    public static boolean isVideoRendered() {
        Attempt last = getLast();

        return last != null && last.isVideoRendered;
    }

    public static int getStalls() {
        Attempt last = getLast();

        return last != null ? last.stalls : 0;
    }

    /**
     * Of the format tried, its longest stall that ended: one that's still going isn't over yet (see BufferingDetector)
     */
    public static long getLongestStallMs() {
        Attempt last = getLast();

        return last != null ? last.longestStallMs : 0;
    }

    /**
     * As getLongestStallMs, of the stalls that ended with no failure of their own (see #onStallFailure)
     */
    public static long getLongestUnfailedStallMs() {
        Attempt last = getLast();

        return last != null ? last.longestUnfailedStallMs : 0;
    }

    /**
     * Of the one tried last, up to now
     */
    public static long getStallMs() {
        Attempt last = getLast();

        return last != null ? last.stallMs + (last.stallSince >= 0 ? sClock.now() - last.stallSince : 0) : 0;
    }

    /**
     * Of the one tried last, up to now
     */
    public static long getPlayedMs() {
        Attempt last = getLast();

        return last != null ? last.playedMs + (last.playingSince >= 0 ? sClock.now() - last.playingSince : 0) : 0;
    }

    /**
     * The formats the player's stream is made of (e.g. the adaptive ones of SABR or DASH), null for none: their average bitrates and how
     * long they are, by itag. A format's id in the stream is its itag (see SabrManifestParser, YouTubeMPDBuilder#createRepresentationId).
     */
    public static void onFormats(@Nullable List<MediaFormat> formats) {
        sAverageKbps.clear();
        sFormatEndMs.clear();

        if (formats == null) {
            return;
        }

        for (MediaFormat format : formats) {
            long bytes = format != null ? Helpers.parseLong(format.getClen()) : -1;
            int durationMs = format != null ? format.getApproxDurationMs() : 0;

            if (format != null && format.getITag() != null && bytes > 0 && durationMs > 0) {
                // Bytes per ms * 8 is kbit/s
                sAverageKbps.put(format.getITag(), (int) (bytes * 8 / durationMs));
            }

            if (format != null && format.getITag() != null && durationMs > 0) {
                sFormatEndMs.put(format.getITag(), durationMs);
            }
        }
    }

    /**
     * When the video's formats were made and when the load asked for them, on the wall clock, 0 for not known: made before they were asked
     * for, they were cached or prefetched (see #addRefusedPreviewDetails)
     */
    public static void onFormatsMade(long createdMs, long askedMs) {
        sFormatsCreatedMs = createdMs;
        sFormatsAskedMs = askedMs;
    }

    /**
     * A card's preview refused with HTTP 401 or 403: how old its formats were (formatsAgeMs), whether they were made before the load asked
     * for them (formatsReused: cached or prefetched), and each client's answer of their fetch. 3FE9JHPQ: every preview on TV_SAMSUNG's
     * DASH was refused, one video's formats then reused by the player were refused too (#8, #9), and nothing told why.
     */
    public static void addRefusedPreviewDetails(PlayerFailure failure, @Nullable String videoId) {
        addFormatsAge(failure);

        if (videoId != null) {
            failure.clientAttempts(ClientAttempts.get(videoId));
        }
    }

    /**
     * How old the video's formats were (formatsAgeMs), and whether they were made before the load asked for them (formatsReused: cached
     * or prefetched). Nothing when not known. A subtitle file's URL comes with them: yt-dlp found YouTube refused its translations
     * asked for soon after the formats came and served them about a minute later (yt-dlp#13831).
     */
    public static void addFormatsAge(PlayerFailure failure) {
        if (sFormatsCreatedMs > 0) {
            failure.detail("formatsAgeMs", Math.max(0, System.currentTimeMillis() - sFormatsCreatedMs));

            if (sFormatsAskedMs > 0) {
                failure.detail("formatsReused", sFormatsCreatedMs < sFormatsAskedMs);
            }
        }
    }

    /**
     * Where the formats of the video are from, and how they're played (see PlayerFailure#source)
     */
    public static void onSource(@Nullable String client, @Nullable String protocol) {
        onSource(client, protocol, false);
    }

    /**
     * @param isSignedIn the formats were asked with the account: the TV sign-in's, or a VR client's own (see MediaItemFormatInfo#isSignedIn)
     */
    public static void onSource(@Nullable String client, @Nullable String protocol, boolean isSignedIn) {
        sClient = client;
        sProtocol = protocol;
        sIsSignedIn = isSignedIn;
    }

    @Nullable
    public static String getClient() {
        return sClient;
    }

    @Nullable
    public static String getProtocol() {
        return sProtocol;
    }

    /**
     * The sound of the one tried last came back after it was reported silent (see PlaybackHealth#takeSoundBackMs): a silent intro
     * comes back in seconds, a silence that lasts till another format is tried doesn't. The silence was the video's: an audio marked
     * failed for it worked (MKEAJE1M #1: a card's preview silent for 16.7 s, its sound back at 24 s, read "opus 116k [failed]" and
     * counted an audio failure).
     *
     * @param playedMs how long it had played then
     */
    public static void onSoundBack(long playedMs) {
        Attempt last = getLast();

        if (last == null || last.audio == null || last.soundBackMs >= 0) {
            return;
        }

        last.soundBackMs = playedMs;
        sIsChangedSinceFailure = true;

        if (last.isAudioFailedSilent) {
            last.isAudioFailedSilent = false;
            setStatus(false, STATUS_WORKED);
        }
    }

    /**
     * The audio's clock moved on while it played (it's the player's clock): its sound is output
     */
    public static void onAudioPlayed() {
        setStatus(false, STATUS_WORKED);
    }

    /**
     * An error of the stream of the one tried last
     */
    public static void onStreamFailed(boolean isVideo) {
        setStatus(isVideo, STATUS_FAILED);
        sIsLastFailed = true;

        // Failed for another reason, its sound coming back doesn't take this back
        Attempt last = getLast();

        if (!isVideo && last != null) {
            last.isAudioFailedSilent = false;
        }
    }

    /**
     * The audio of the one tried last was silent for all it played (see PlaybackHealth#isSilentFromStart): failed as the stream's, unless
     * its sound comes back (see #onSoundBack), the video's silence then
     */
    public static void onAudioSilent() {
        Attempt last = getLast();
        // Failed before for another reason (e.g. its segments): that stands, whatever its sound does
        boolean wasFailed = last != null && STATUS_FAILED.equals(last.audioStatus);
        onStreamFailed(false);

        if (last != null && last.audio != null && !wasFailed) {
            last.isAudioFailedSilent = true;
        }
    }

    /**
     * Written now what end() would write, and the video goes on: the app goes to the background, where it may be killed
     *
     * @param isNow before it returns: the app is about to die (a crash)
     */
    public static void flush(Context context, boolean isNow) {
        countSoFar(getLast());

        if (sVideoId != null && sHasFailed && isChangedSinceFailure()) {
            PlayerFailureLog.instance(context).recordFormats(sVideoId, sSessionStart, toJson(context), isNow);
            sIsChangedSinceFailure = false;
        }
    }

    /**
     * Of the video playing, null when none is
     */
    @Nullable
    public static String getVideoId() {
        return sVideoId;
    }

    /**
     * The video is left (another one, or the player is closed)
     */
    public static void end(Context context) {
        if (sVideoId != null && sHasFailed && isChangedSinceFailure()) {
            PlayerFailureLog.instance(context).recordFormats(sVideoId, sSessionStart, toJson(context), false);
        }

        reset();
    }

    /**
     * Changed since the failure (see #sIsChangedSinceFailure), or it plays or stalls still: its time has gone on (see #toJson)
     */
    private static boolean isChangedSinceFailure() {
        Attempt last = getLast();

        return sIsChangedSinceFailure || (last != null && (last.playingSince >= 0 || last.stallSince >= 0));
    }

    /**
     * For a failure of the video: the formats asked for in the settings, the ones tried so far and the last one, with whether each
     * worked. Null when another video is playing.
     */
    @Nullable
    static JSONObject snapshot(Context context, @Nullable String videoId) {
        if (videoId == null || !videoId.equals(sVideoId)) {
            return null;
        }

        sHasFailed = true;
        sIsChangedSinceFailure = false;
        sIsLastFailed = true;

        return toJson(context);
    }

    @VisibleForTesting
    public static void resetForTesting() {
        sContext = null; // nothing counted
        reset();

        synchronized (sProvenResponses) {
            sProvenResponses.clear();
        }

        sLeftHosts.clear();
        onDecodersReleased();
        sPreparedMs = -1;
    }

    private static void reset() {
        stopTimers(getLast());
        count(getLast());
        sOfferedVideo.clear();
        sOfferedAudio.clear();
        sLastSeekMs = -1;
        sIsSeekUnplayed = false;
        sLastPickMs = -1;
        sIsPickBuffering = false;
        sAttemptId++;
        sVideoId = null;
        sStretchStart = -1;
        sStretchEnd = -1;
        sStoppedBeforeMs = -1;
        sClient = null;
        sFormatsCreatedMs = 0;
        sFormatsAskedMs = 0;
        sProtocol = null;
        sIsSignedIn = false;
        sAttempts.clear();
        sLeftAttempt = null;

        if (!sHosts.isEmpty()) {
            sLeftHosts.clear();
            sLeftHosts.addAll(sHosts);
        }

        sHosts.clear();
        sLastHost = null;
        sSourceHosts = new ArrayList<>();
        sCrawlCuts.clear();
        sHasFailed = false;
        sIsChangedSinceFailure = false;
        sIsLastFailed = false;
        sSelectedReason = null;
        sBufferingSince = -1;
        sLastLoadEndMs = -1;
    }

    private static void setStatus(boolean isVideo, String status) {
        Attempt last = getLast();

        if (last == null || (isVideo ? last.video : last.audio) == null) {
            return;
        }

        String current = isVideo ? last.videoStatus : last.audioStatus;

        if (status.equals(current)) {
            return;
        }

        if (isVideo) {
            last.videoStatus = status;
        } else {
            last.audioStatus = status;
        }

        sIsChangedSinceFailure = true;
    }

    /**
     * A format tried is done with: how it played is counted (see PlayerFailureLog#countPlayback), what's left of it when it was
     * counted so far (see #countSoFar). Not one switched from right away.
     */
    private static void count(@Nullable Attempt attempt) {
        if (attempt == null || sContext == null || attempt.isCounted) {
            return;
        }

        if (countPlayed(attempt, attempt.playedMs)) {
            attempt.isCounted = true;
        }
    }

    /**
     * The one playing, in the background, where the app may be killed: how it played up to now is counted, the rest when it's done
     * with (see #count). Before, a video left to the background and killed there was never counted (AWHPECZK: ZJMM3fSIykY).
     */
    private static void countSoFar(@Nullable Attempt attempt) {
        if (attempt == null || sContext == null || attempt.isCounted) {
            return;
        }

        countPlayed(attempt, attempt.playedMs + (attempt.playingSince >= 0 ? sClock.now() - attempt.playingSince : 0));
    }

    /**
     * Not known yet (e.g. a retry that goes on with the play before, see onTracks): what was counted stands
     */
    @Nullable
    private static String known(String status, @Nullable String counted) {
        return STATUS_UNKNOWN.equals(status) && counted != null ? counted : status;
    }

    /**
     * What it played since it was last counted, once it played long enough or failed: a play the first time, then the time added and
     * its statuses' change
     *
     * @return whether it's counted (now or before)
     */
    private static boolean countPlayed(Attempt attempt, long playedMs) {
        String videoStatus = attempt.video != null ? known(attempt.videoStatus, attempt.countedVideoStatus) : null;
        String audioStatus = attempt.audio != null ? known(attempt.audioStatus, attempt.countedAudioStatus) : null;

        // A silence from its start: counted as such, not as the stream's failure (see #STATUS_SILENT)
        if (STATUS_FAILED.equals(audioStatus) && attempt.isAudioFailedSilent) {
            audioStatus = STATUS_SILENT;
        }

        boolean isFirst = attempt.countedMs < 0;
        boolean hasFailed = STATUS_FAILED.equals(attempt.videoStatus) || STATUS_FAILED.equals(attempt.audioStatus);

        if (isFirst && playedMs < COUNTED_PLAYED_MS && !hasFailed) {
            return false;
        }

        long addedMs = playedMs - Math.max(attempt.countedMs, 0);
        int videoWorked = PlayerFailureLog.is(videoStatus, STATUS_WORKED) - PlayerFailureLog.is(attempt.countedVideoStatus, STATUS_WORKED);
        int videoFailed = PlayerFailureLog.is(videoStatus, STATUS_FAILED) - PlayerFailureLog.is(attempt.countedVideoStatus, STATUS_FAILED);
        int audioWorked = PlayerFailureLog.is(audioStatus, STATUS_WORKED) - PlayerFailureLog.is(attempt.countedAudioStatus, STATUS_WORKED);
        int audioFailed = PlayerFailureLog.is(audioStatus, STATUS_FAILED) - PlayerFailureLog.is(attempt.countedAudioStatus, STATUS_FAILED);
        int audioSilent = PlayerFailureLog.is(audioStatus, STATUS_SILENT) - PlayerFailureLog.is(attempt.countedAudioStatus, STATUS_SILENT);
        attempt.countedMs = playedMs;
        attempt.countedVideoStatus = videoStatus;
        attempt.countedAudioStatus = audioStatus;

        if (!isFirst && addedMs == 0 && videoWorked == 0 && videoFailed == 0 && audioWorked == 0 && audioFailed == 0 && audioSilent == 0) {
            return true; // nothing new
        }

        try {
            PlayerFailureLog.instance(sContext).countPlayback(getStatsVideo(attempt.video), getStatsAudio(attempt.audio),
                    isFirst ? 1 : 0, addedMs, videoWorked, videoFailed, audioWorked, audioFailed, audioSilent);
            PlayerFailureLog.instance(sContext).countClientPlayback(attempt.client, attempt.protocol, attempt.isSignedIn,
                    isFirst ? 1 : 0, addedMs);
        } catch (RuntimeException e) {
            // Not counted
        }

        return true;
    }

    /**
     * E.g. "vp9 1080p30" of "1920x1080 vp09 30fps": the codec, the shorter side and the frame rate. "vp9 hdr 2160p60" of
     * "3840x2160 vp09 hdr 60fps".
     */
    @Nullable
    @VisibleForTesting
    static String getStatsVideo(@Nullable String video) {
        if (video == null) {
            return null;
        }

        Matcher matcher = VIDEO.matcher(video);

        if (!matcher.matches()) {
            return video;
        }

        int side = Math.min(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
        String hdr = matcher.group(4) != null ? " hdr" : "";
        String fps = matcher.group(5) != null ? matcher.group(5) : "";

        return getCodecFamily(matcher.group(3)) + hdr + " " + side + "p" + fps;
    }

    /**
     * E.g. "opus" of "opus 160k"
     */
    @Nullable
    @VisibleForTesting
    static String getStatsAudio(@Nullable String audio) {
        return audio != null ? getCodecFamily(audio.split(" ")[0]) : null;
    }

    private static void stopTimers(@Nullable Attempt attempt) {
        if (attempt == null) {
            return;
        }

        long now = sClock.now();

        if (attempt.playingSince >= 0) {
            addPlayed(attempt, now - attempt.playingSince);
            attempt.playingSince = -1;
        }

        if (attempt.stallSince >= 0) {
            endStall(attempt, now);
        }
    }

    private static void addOffered(Set<String> offered, @Nullable List<FormatItem> formats, boolean isVideo) {
        if (formats == null) {
            return;
        }

        for (FormatItem format : formats) {
            String description = isVideo ? PlayerFailure.describeVideo(format) : PlayerFailure.describeAudio(format);

            if (description != null && offered.size() < MAX_OFFERED) {
                offered.add(description);
            }
        }
    }

    @Nullable
    private static Attempt getLast() {
        return sAttempts.isEmpty() ? null : sAttempts.get(sAttempts.size() - 1);
    }

    /**
     * {"requested": {…}, "attempted": [{…}, …], "final": {…}}
     */
    private static JSONObject toJson(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        String requestedVideo = PlayerFailure.describeVideo(playerData.getFormat(FormatItem.TYPE_VIDEO));
        String requestedAudio = PlayerFailure.describeAudio(playerData.getFormat(FormatItem.TYPE_AUDIO));
        JSONObject result = new JSONObject();

        try {
            // Not set (auto): whatever the player picks
            JSONObject requested = new JSONObject();
            requested.put("video", requestedVideo != null ? requestedVideo : AUTO);
            requested.put("videoStatus", getRequestedStatus(requestedVideo, true));
            requested.put("audio", requestedAudio != null ? requestedAudio : AUTO);
            requested.put("audioStatus", getRequestedStatus(requestedAudio, false));
            result.put("requested", requested);

            JSONArray attempted = new JSONArray();

            for (Attempt attempt : sAttempts) {
                attempted.put(toJson(attempt));
            }

            result.put("attempted", attempted);

            Attempt last = getLast();
            result.put("final", last != null ? toJson(last) : JSONObject.NULL);

            JSONObject offered = new JSONObject();
            offered.put("video", new JSONArray(sOfferedVideo));
            offered.put("audio", new JSONArray(sOfferedAudio));
            result.put("offered", offered);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    private static int getBitrateKbps(@Nullable FormatItem item) {
        int bitrate = item != null && item.getTrack() != null && item.getTrack().format != null ? item.getTrack().format.bitrate : -1;

        return bitrate > 0 ? bitrate / 1000 : -1;
    }

    /**
     * Of the format the stream was made from (see #onFormats): -1 when not known, e.g. an HLS one
     */
    private static int getAverageKbps(@Nullable FormatItem item) {
        String id = item != null && item.getTrack() != null && item.getTrack().format != null ? item.getTrack().format.id : null;

        return getFormatAverageKbps(id);
    }

    /**
     * How long the format is (see #onFormats), -1 when not known
     */
    private static int getFormatEndMs(@Nullable FormatItem item) {
        String id = item != null && item.getTrack() != null && item.getTrack().format != null ? item.getTrack().format.id : null;
        Integer endMs = id != null ? sFormatEndMs.get(id) : null;

        return endMs != null ? endMs : -1;
    }

    private static JSONObject toJson(Attempt attempt) throws JSONException {
        JSONObject result = new JSONObject();
        long now = sClock.now();
        // Still going: up to now
        long playedMs = attempt.playedMs + (attempt.playingSince >= 0 ? now - attempt.playingSince : 0);
        long stallMs = attempt.stallMs + (attempt.stallSince >= 0 ? now - attempt.stallSince : 0);

        result.put("video", nullable(attempt.video));
        result.put("videoStatus", attempt.video != null ? attempt.videoStatus : JSONObject.NULL);
        result.put("videoDecoder", nullable(attempt.videoDecoder));

        if (attempt.videoDecoderWrongType != null) {
            result.put("videoDecoderWrongType", attempt.videoDecoderWrongType);
        }
        result.put("audio", nullable(attempt.audio));
        result.put("audioStatus", attempt.audio != null ? attempt.audioStatus : JSONObject.NULL);
        result.put("audioDecoder", nullable(attempt.audioDecoder));
        result.put("droppedFrames", attempt.droppedFrames);
        result.put("playedMs", playedMs);
        result.put("speeds", attempt.speeds.toJson(attempt.playingSince >= 0 ? now - attempt.playingSince : 0));

        if (attempt.soundBackMs >= 0) {
            result.put("soundBackMs", attempt.soundBackMs);
        }

        result.put("stalls", attempt.stalls);
        result.put("stallMs", stallMs);
        // Bits per millisecond are kilobits per second
        result.put("throughputKbps", attempt.loadMs > 0 ? attempt.loadedBytes * 8 / attempt.loadMs : JSONObject.NULL);
        result.put("videoBitrateKbps", attempt.videoBitrateKbps > 0 ? attempt.videoBitrateKbps : JSONObject.NULL);
        result.put("hosts", new JSONArray(attempt.hosts));

        if (attempt.crawlCuts > 0) {
            result.put("crawlCuts", attempt.crawlCuts);
        }

        result.put("client", nullable(attempt.client));
        result.put("protocol", nullable(attempt.protocol));
        result.put("reason", attempt.reason);

        return result;
    }

    /**
     * Of the first one tried like it (the same size, codec and frame rate; for audio, the codec). Not set: the first one tried.
     */
    private static String getRequestedStatus(@Nullable String requested, boolean isVideo) {
        for (Attempt attempt : sAttempts) {
            String tried = isVideo ? attempt.video : attempt.audio;

            if (tried != null && (requested == null || (isVideo ? isSameVideo(requested, tried) : isSameAudio(requested, tried)))) {
                return isVideo ? attempt.videoStatus : attempt.audioStatus;
            }
        }

        return STATUS_NOT_ATTEMPTED;
    }

    /**
     * The longer side (1920 of 1920x800 or 1080x1920 is 1080p), the codec, HDR or not, and the frame rate (when both have one)
     */
    @VisibleForTesting
    static boolean isSameVideo(String requested, String tried) {
        Matcher a = VIDEO.matcher(requested);
        Matcher b = VIDEO.matcher(tried);

        if (!a.matches() || !b.matches()) {
            return requested.equals(tried);
        }

        int sideA = Math.max(Integer.parseInt(a.group(1)), Integer.parseInt(a.group(2)));
        int sideB = Math.max(Integer.parseInt(b.group(1)), Integer.parseInt(b.group(2)));
        boolean isSameHdr = (a.group(4) != null) == (b.group(4) != null);
        boolean isSameFps = a.group(5) == null || b.group(5) == null || Math.abs(Integer.parseInt(a.group(5)) - Integer.parseInt(b.group(5))) <= 1;

        return sideA == sideB && getCodecFamily(a.group(3)).equals(getCodecFamily(b.group(3))) && isSameHdr && isSameFps;
    }

    /**
     * The codec: "opus 160k" is opus
     */
    @VisibleForTesting
    static boolean isSameAudio(String requested, String tried) {
        return getCodecFamily(requested.split(" ")[0]).equals(getCodecFamily(tried.split(" ")[0]));
    }

    /**
     * vp09 and vp9 are vp9, avc1 and avc are avc…
     */
    private static String getCodecFamily(String codec) {
        String result = codec.toLowerCase(Locale.ROOT);

        switch (result) {
            case "vp09":
                return "vp9";
            case "avc1":
            case "avc3":
                return "avc";
            case "av01":
                return "av1";
            case "hev1":
            case "hvc1":
                return "hevc";
            default:
                return result;
        }
    }

    private static Object nullable(@Nullable Object value) {
        return value != null ? value : JSONObject.NULL;
    }
}
