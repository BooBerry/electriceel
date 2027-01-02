package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * How a video's play went on from its start (see VideoStarts): how long it played, each time it was paused and what asked for it, and
 * how it ended. Kept with its start (see VideoStartLog#addPlay), failure or not. A video "stopping at random" was a pause from the
 * media session about every 64.5 s, each played on by the user (QYZPW0FN: six in 13 minutes, known only because a failure that
 * followed had the player's last commands); with no failure, five plays that ended 10 to 381 s in recorded nothing of it (6EZTNXBF).
 * Used on the main thread.
 */
public final class Plays {
    /**
     * The video reached its end, and wasn't played again since (see #onEnded)
     */
    public static final String END_ENDED = "ended";
    /**
     * The player was closed
     */
    public static final String END_LEFT = "left";
    /**
     * Another video was loaded in the player
     */
    public static final String END_REPLACED = "replaced";
    /**
     * The video started again (a reload timed as a start of its own, or opened again): what went on is with that start
     */
    public static final String END_RESTARTED = "restarted";
    /**
     * The player's screen went behind another (the app sent to the background, a dialog over it, the screen it was opened from when
     * the player is kept), and it wasn't seen playing since: e.g. the app was closed there
     */
    public static final String END_BACKGROUND = "background";
    /**
     * A load of the video's metadata (YouTube's /next, which says what plays next, see SuggestionsController#loadSuggestions): the one
     * asked as the video loads
     */
    public static final String METADATA_START = "start";
    /**
     * Asked again after a failed load (see SuggestionsController#onMetadataFailed)
     */
    public static final String METADATA_RETRY = "retry";
    /**
     * Asked again by the end of the video, which waited for it (see VideoLoaderController#waitMetadataSync)
     */
    public static final String METADATA_END = "end";
    /**
     * Asked again by the Next button, which waited for it
     */
    public static final String METADATA_NEXT = "next";
    /**
     * Another load, e.g. of a video skipped (see VideoLoaderController#skipMembersVideo)
     */
    public static final String METADATA_OTHER = "other";
    public static final String METADATA_OK = "ok";
    public static final String METADATA_FAILED = "failed";
    /**
     * Dropped before it answered: another video, the player closed or its engine released, another load of it
     */
    public static final String METADATA_CANCELLED = "cancelled";
    /**
     * The next video was waited for (see #onNextWait): it opened once the metadata said what it is
     */
    public static final String NEXT_WAIT_OPENED = "opened";
    /**
     * The next video was waited for: the user was told it can't be loaded, the player stays at the video
     */
    public static final String NEXT_WAIT_GAVE_UP = "gave_up";
    /**
     * The next video was waited for: the metadata loaded, and nothing plays next (e.g. its suggestions hidden). The player stays at the
     * video.
     */
    public static final String NEXT_WAIT_NONE = "none";
    /**
     * The next video was waited for: the metadata never came (asked again till none was due), and the card after the video in the row it
     * was opened from opened instead (see VideoLoaderController#pollNextVideo)
     */
    public static final String NEXT_WAIT_ROW = "row";
    /**
     * A load of the video's comments (see CommentsController): the panel's first page
     */
    public static final String COMMENTS_OPEN = "open";
    /**
     * The next page, as the panel is scrolled down
     */
    public static final String COMMENTS_MORE = "more";
    /**
     * The first page of a comment's replies
     */
    public static final String COMMENTS_REPLIES = "replies";
    /**
     * Asked again after a failed load (see CommentsController#COMMENTS_RETRY_MS)
     */
    public static final String COMMENTS_RETRY = "retry";
    /**
     * It answered, with comments
     */
    public static final String COMMENTS_OK = "ok";
    /**
     * It answered, with no comment: the panel says there's nothing there. Why is the answer's (see CommentGroup#getEmptyReason).
     */
    public static final String COMMENTS_EMPTY = "empty";
    public static final String COMMENTS_FAILED = "failed";
    /**
     * Dropped before it answered: the panel closed, another page asked, the player's engine released
     */
    public static final String COMMENTS_CANCELLED = "cancelled";
    /**
     * The last ones are kept one by one: how many there were is in the count
     */
    static final int MAX_METADATA_LOADS = 10;
    /**
     * The last ones are kept one by one: how many there were is in the count
     */
    static final int MAX_COMMENTS_LOADS = 10;
    /**
     * The last ones are kept, the failures before the others: how many there were is in the count
     */
    static final int MAX_NEXT_REQUESTS = 20;
    /**
     * The last ones are kept one by one: how many there were is in the counts
     */
    static final int MAX_PAUSES = 20;
    /**
     * The last ones are kept one by one: how many there were is in the count
     */
    static final int MAX_SEEKS = 10;
    /**
     * The last ones are kept one by one: how many there were is in the count
     */
    static final int MAX_REMAKES = 5;
    /**
     * Why the player was let go before it was made again (see #onPlayerRemade): its screen stopped (the TV off or switched to another
     * input, the home screen), paused (Android 6 and older), or the engine restarted (a fix of the app's)
     */
    public static final String REMADE_SCREEN_STOPPED = "screen stopped";
    public static final String REMADE_SCREEN_PAUSED = "screen paused";
    public static final String REMADE_ENGINE_RESTART = "engine restart";
    /**
     * What turned the video off or on (see #onVideoOff): the player's Audio only button, the app as it went behind another screen, a
     * format picked in the player (Disabled turns it off), or a preset
     */
    public static final String VIDEO_OFF_BY_BUTTON = "button";
    public static final String VIDEO_OFF_BY_BACKGROUND = "background";
    public static final String VIDEO_OFF_BY_FORMAT = "format";
    public static final String VIDEO_OFF_BY_PRESET = "preset";
    private static final int MAX_VIDEO_OFFS = 10;
    /**
     * What changed the network engine (see #onEngine): the user's pick, or the app's, for the video only
     */
    public static final String ENGINE_BY_USER = "user";
    public static final String ENGINE_BY_FIX = "fix";
    private static final int MAX_ENGINES = 10;
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    @VisibleForTesting
    static VideoStarts.Clock sWallClock = System::currentTimeMillis;
    @VisibleForTesting
    static Writer sWriter = Plays::save;
    /**
     * The application's (no activity kept), for the log of the starts
     */
    @SuppressLint("StaticFieldLeak")
    private static Context sContext;
    /**
     * The one going on, null for none: no start played, or its play ended
     */
    @Nullable
    private static Play sPlay;
    /**
     * The player made again while its video was away (see #onPlayerRemade), the last MAX_REMAKES, and the video: kept with its play
     * once it's seen playing again, the one an engine restart's reload begins too, not when another video plays instead (the player
     * screen left with the home key, then another video opened)
     */
    private static final ArrayDeque<Remake> sPendingRemakes = new ArrayDeque<>();
    @Nullable
    private static String sPendingRemakeVideoId;
    /**
     * The player's screen is behind another, or the app in the background (see #onViewPaused, #onViewResumed)
     */
    private static volatile boolean sIsViewPaused;
    /**
     * The loads of the metadata of a video before its play began: it's asked as the video loads, before its start is ready (see
     * #onStarted)
     */
    @Nullable
    private static Metadata sPendingMetadata;
    /**
     * The lookups of a video's larger seek previews before its play began: they're asked for once it plays, which may be told before its
     * first frame (see #onStarted)
     */
    @Nullable
    private static LargePreviewsLog sPendingLargePreviews;
    /**
     * The last ones are kept one by one: how many there were is in the count
     */
    static final int MAX_LARGE_PREVIEWS = 5;
    /**
     * Of how many videos at most the /next requests before their play began are kept (see sPendingNext)
     */
    private static final int MAX_PENDING_NEXT_VIDEOS = 3;
    /**
     * The /next requests of videos before their play began (a video's metadata's, asked as it loads), by video: kept for its play
     * (see #onStarted). Another video's (e.g. a card's channels) doesn't take its place.
     */
    private static final Map<String, NextLog> sPendingNext = new LinkedHashMap<String, NextLog>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, NextLog> eldest) {
            return size() > MAX_PENDING_NEXT_VIDEOS;
        }
    };

    interface Writer {
        /**
         * @param startTs of the start it's the play of (see VideoStart#ts)
         */
        void write(long startTs, JSONObject play);
    }

    private static final class Pause {
        /**
         * Wall clock
         */
        final long ts;
        /**
         * In the clock's time
         */
        final long timeMs;
        final long positionMs;
        final String source;
        @Nullable
        final String sender;
        /**
         * -1 while it's paused
         */
        long resumedAfterMs = -1;
        @Nullable
        String resumedBy;

        Pause(long ts, long timeMs, long positionMs, String source, @Nullable String sender) {
            this.ts = ts;
            this.timeMs = timeMs;
            this.positionMs = positionMs;
            this.source = source;
            this.sender = sender;
        }
    }

    private static final class Remake {
        /**
         * Wall clock
         */
        final long ts;
        final String why;
        /**
         * How long it was without a player
         */
        final long goneMs;
        final long positionMs;

        Remake(long ts, String why, long goneMs, long positionMs) {
            this.ts = ts;
            this.why = why;
            this.goneMs = goneMs;
            this.positionMs = positionMs;
        }
    }

    private static final class Seek {
        /**
         * Wall clock
         */
        final long ts;
        /**
         * Where to
         */
        final long positionMs;
        final String source;
        /**
         * The app's code that sent it (see VideoStarts#describeSeekCaller), null when not known
         */
        @Nullable
        final String caller;

        Seek(long ts, long positionMs, String source, @Nullable String caller) {
            this.ts = ts;
            this.positionMs = positionMs;
            this.source = source;
            this.caller = caller;
        }
    }

    private static final class MetadataLoad {
        /**
         * Wall clock
         */
        final long ts;
        /**
         * In the clock's time
         */
        final long timeMs;
        final String trigger;
        /**
         * -1 while it goes on
         */
        long ms = -1;
        /**
         * One of the METADATA_ results, null while it goes on
         */
        @Nullable
        String result;
        @Nullable
        String error;

        MetadataLoad(long ts, long timeMs, String trigger) {
            this.ts = ts;
            this.timeMs = timeMs;
            this.trigger = trigger;
        }
    }

    /**
     * The loads of a video's metadata (see #onMetadataAsked). The end of a video that never went on to the next one (the last frame up,
     * "Please wait while data is loading…", Next doing nothing) had none of it recorded: its one load had failed on a proxy, and was
     * never asked again (YFYMBQ6A, electriceel#157).
     */
    private static final class Metadata {
        final String videoId;
        int count;
        final ArrayDeque<MetadataLoad> loads = new ArrayDeque<>();

        Metadata(String videoId) {
            this.videoId = videoId;
        }

        @Nullable
        MetadataLoad going() {
            MetadataLoad last = loads.peekLast();

            return last != null && last.result == null ? last : null;
        }
    }

    private static final class CommentsLoad {
        /**
         * Wall clock
         */
        final long ts;
        /**
         * In the clock's time
         */
        final long timeMs;
        final String trigger;
        /**
         * -1 while it goes on
         */
        long ms = -1;
        /**
         * One of the COMMENTS_ results, null while it goes on
         */
        @Nullable
        String result;
        /**
         * The comments it brought, -1 for none told
         */
        int count = -1;
        /**
         * Of an empty answer, what it lacked (see CommentGroup#getEmptyReason)
         */
        @Nullable
        String empty;
        @Nullable
        String error;

        CommentsLoad(long ts, long timeMs, String trigger) {
            this.ts = ts;
            this.timeMs = timeMs;
            this.trigger = trigger;
        }
    }

    /**
     * The loads of a video's comments (see #onCommentsAsked). The panel said "Oops! Nothing here" over "130 comments" while YouTube's
     * /next refused the app (NBFFQG45): nothing of it was recorded.
     */
    private static final class Comments {
        int count;
        final ArrayDeque<CommentsLoad> loads = new ArrayDeque<>();

        @Nullable
        CommentsLoad going() {
            CommentsLoad last = loads.peekLast();

            return last != null && last.result == null ? last : null;
        }
    }

    /**
     * The /next requests of a video (see NextRequests)
     */
    private static final class NextLog {
        final String videoId;
        int count;
        final ArrayDeque<NextRequests.Request> requests = new ArrayDeque<>();

        NextLog(String videoId) {
            this.videoId = videoId;
        }

        /**
         * Over MAX_NEXT_REQUESTS, the oldest that didn't fail goes, or the oldest when all failed
         */
        void add(NextRequests.Request request) {
            count++;
            requests.addLast(request);

            if (requests.size() <= MAX_NEXT_REQUESTS) {
                return;
            }

            for (Iterator<NextRequests.Request> it = requests.iterator(); it.hasNext(); ) {
                if (!it.next().isFailure()) {
                    it.remove();
                    return;
                }
            }

            requests.removeFirst();
        }
    }

    /**
     * The lookups of a video's larger seek previews (see LargePreviews)
     */
    private static final class LargePreviewsLog {
        final String videoId;
        int count;
        final ArrayDeque<JSONObject> lookups = new ArrayDeque<>();

        LargePreviewsLog(String videoId) {
            this.videoId = videoId;
        }
    }

    /**
     * The end of the video, or the Next button, waiting for the next video: the metadata that says what it is wasn't loaded
     */
    private static final class NextWait {
        /**
         * Wall clock
         */
        final long ts;
        /**
         * In the clock's time
         */
        final long timeMs;
        /**
         * METADATA_END or METADATA_NEXT
         */
        final String by;
        /**
         * -1 while it goes on
         */
        long waitedMs = -1;
        /**
         * One of the NEXT_WAIT_ outcomes, null while it goes on, or when the play ended otherwise (left, another video opened)
         */
        @Nullable
        String outcome;

        NextWait(long ts, long timeMs, String by) {
            this.ts = ts;
            this.timeMs = timeMs;
            this.by = by;
        }
    }

    private static final class VideoOff {
        /**
         * Wall clock
         */
        final long ts;
        final boolean isOff;
        final String by;
        final long positionMs;

        VideoOff(long ts, boolean isOff, String by, long positionMs) {
            this.ts = ts;
            this.isOff = isOff;
            this.by = by;
            this.positionMs = positionMs;
        }
    }

    private static final class Engine {
        /**
         * Wall clock
         */
        final long ts;
        final String engine;
        final String by;
        final long positionMs;

        Engine(long ts, String engine, String by, long positionMs) {
            this.ts = ts;
            this.engine = engine;
            this.by = by;
            this.positionMs = positionMs;
        }
    }

    private static final class Play {
        final String videoId;
        final long startTs;
        long playedMs;
        /**
         * In the clock's time, -1 when it doesn't play
         */
        long playingSinceMs = -1;
        /**
         * How long it played at each speed (see PlaybackSpeed): 21 min of a 33 min video played to its end in 20 min 45 s, at 1.5x
         * (0HCC641V -LPIayq78Zw)
         */
        final SpeedTimes speeds = new SpeedTimes();
        /**
         * By what asked for them (see PlayerCommands#SOURCE_APP), in the order each first did
         */
        final Map<String, Integer> pauseCounts = new LinkedHashMap<>();
        final ArrayDeque<Pause> pauses = new ArrayDeque<>();
        /**
         * The last pause, till it's played on
         */
        @Nullable
        Pause openPause;
        int seekCount;
        final ArrayDeque<Seek> seeks = new ArrayDeque<>();
        int remakeCount;
        final ArrayDeque<Remake> remakes = new ArrayDeque<>();
        /**
         * The last ones (see #onVideoOff)
         */
        final ArrayDeque<VideoOff> videoOffs = new ArrayDeque<>();
        /**
         * The last ones (see #onEngine)
         */
        final ArrayDeque<Engine> engines = new ArrayDeque<>();
        /**
         * How long after it began to play its sound began, -1 for not known, and where it goes, null for not known (see #onSoundStarted)
         */
        long soundAfterMs = -1;
        @Nullable
        String soundOutput;
        /**
         * How it ended, or was last seen (see END_BACKGROUND), null while it goes on
         */
        @Nullable
        String end;
        /**
         * Where it was last known to be, -1 for not known
         */
        long positionMs = -1;
        /**
         * When positionMs was told, in the clock's time (-1 for never): playing since, it went on from there (see #estimatePosition)
         */
        long positionAtMs = -1;
        @Nullable
        Metadata metadata;
        @Nullable
        Comments comments;
        @Nullable
        NextLog next;
        @Nullable
        LargePreviewsLog largePreviews;
        /**
         * The last one, null for none
         */
        @Nullable
        NextWait nextWait;
        int nextWaitCount;

        Play(String videoId, long startTs) {
            this.videoId = videoId;
            this.startTs = startTs;
        }
    }

    private Plays() {
    }

    /**
     * For the log of the starts
     */
    static void init(Context context) {
        if (context != null) {
            sContext = context.getApplicationContext();
        }
    }

    /**
     * A start got ready (see VideoStarts#finish): its play begins. One going on ends there.
     *
     * @param startTs the start's time (see VideoStart#ts): what its play is kept by
     * @param isPlaying it plays, not ready and paused (see VideoStart#OUTCOME_PAUSED)
     */
    static void onStarted(String videoId, long startTs, boolean isPlaying) {
        Play before = sPlay;

        if (before != null) {
            end(before.videoId.equals(videoId) ? END_RESTARTED : END_REPLACED, -1);
        }

        Play play = new Play(videoId, startTs);
        play.playingSinceMs = isPlaying ? sClock.now() : -1;
        Metadata pending = sPendingMetadata;

        if (pending != null && pending.videoId.equals(videoId)) {
            play.metadata = pending;
        }

        LargePreviewsLog pendingPreviews = sPendingLargePreviews;

        if (pendingPreviews != null && pendingPreviews.videoId.equals(videoId)) {
            play.largePreviews = pendingPreviews;
        }

        play.next = sPendingNext.get(videoId);
        sPendingLargePreviews = null;
        sPendingMetadata = null;
        sPendingNext.clear();
        sPlay = play;
    }

    /**
     * A load of the video's comments begins (see CommentsController). Kept with the video's play: one opened elsewhere (a card's menu)
     * isn't.
     *
     * @param trigger one of the COMMENTS_ triggers
     */
    public static void onCommentsAsked(@Nullable String videoId, String trigger) {
        Play play = sPlay;

        if (videoId == null || play == null || !play.videoId.equals(videoId)) {
            return;
        }

        if (play.comments == null) {
            play.comments = new Comments();
        }

        CommentsLoad going = play.comments.going();

        // Another load takes its place (see CommentsController#loadComments)
        if (going != null) {
            finish(going, COMMENTS_CANCELLED, -1, null, null);
        }

        play.comments.count++;
        play.comments.loads.addLast(new CommentsLoad(sWallClock.now(), sClock.now(), trigger));

        if (play.comments.loads.size() > MAX_COMMENTS_LOADS) {
            play.comments.loads.removeFirst();
        }
    }

    /**
     * A load of the video's comments answered, failed or was dropped. A failure is written at once.
     *
     * @param result one of the COMMENTS_ results
     * @param count the comments it brought, -1 for none
     * @param empty of an empty answer, what it lacked, null for not known
     * @param error why it failed, null for none
     */
    public static void onCommentsDone(@Nullable String videoId, String result, int count, @Nullable String empty, @Nullable String error) {
        Play play = sPlay;
        CommentsLoad going = videoId != null && play != null && play.videoId.equals(videoId) && play.comments != null
                ? play.comments.going() : null;

        if (going == null) {
            return;
        }

        finish(going, result, count, empty, error);

        if (COMMENTS_FAILED.equals(result)) {
            write(play);
        }
    }

    private static void finish(CommentsLoad load, String result, int count, @Nullable String empty, @Nullable String error) {
        load.ms = Math.max(0, sClock.now() - load.timeMs);
        load.result = result;
        load.count = count;
        load.empty = empty;
        load.error = Scrubber.scrub(error);
    }

    /**
     * A /next request ended (see NextRequests): kept with the play of its video, or of the one playing for a continuation's (comments,
     * suggestions). Of a video before its play began, kept for its play (see #onStarted). A failure is written at once.
     */
    static void onNextRequest(NextRequests.Request request) {
        Play play = sPlay;
        NextLog log;

        if (play != null && (request.videoId == null || play.videoId.equals(request.videoId))) {
            if (play.next == null) {
                play.next = new NextLog(play.videoId);
            }

            log = play.next;
        } else if (request.videoId != null) {
            log = sPendingNext.get(request.videoId);

            if (log == null) {
                log = new NextLog(request.videoId);
                sPendingNext.put(request.videoId, log);
            }

            play = null;
        } else {
            return;
        }

        log.add(request);

        if (play != null && request.isFailure()) {
            write(play);
        }
    }

    /**
     * The web client was asked for the video's larger seek previews, or wasn't as it refused lately (see LargePreviews). Kept with the
     * video's play, or for it when it hasn't begun (see #onStarted). A failure is written at once.
     */
    static void onLargePreviews(String videoId, JSONObject lookup, boolean isFailure) {
        Play play = sPlay != null && sPlay.videoId.equals(videoId) ? sPlay : null;
        LargePreviewsLog log = play != null ? play.largePreviews : sPendingLargePreviews;

        if (log == null || !log.videoId.equals(videoId)) {
            log = new LargePreviewsLog(videoId);
        }

        log.count++;
        log.lookups.addLast(lookup);

        if (log.lookups.size() > MAX_LARGE_PREVIEWS) {
            log.lookups.removeFirst();
        }

        if (play == null) {
            sPendingLargePreviews = log;
            return;
        }

        play.largePreviews = log;

        if (isFailure) {
            write(play);
        }
    }

    /**
     * A load of the video's metadata begins (see SuggestionsController#loadSuggestions). Before its play began (it's asked as the video
     * loads), it's kept for the play (see #onStarted).
     *
     * @param trigger one of the METADATA_ triggers
     */
    public static void onMetadataAsked(@Nullable String videoId, String trigger) {
        if (videoId == null) {
            return;
        }

        Metadata metadata = getMetadata(videoId, true);
        MetadataLoad going = metadata.going();

        // Another load of it takes its place (see SuggestionsController#loadMetadata)
        if (going != null) {
            finish(going, METADATA_CANCELLED, null);
        }

        metadata.count++;
        metadata.loads.addLast(new MetadataLoad(sWallClock.now(), sClock.now(), trigger));

        if (metadata.loads.size() > MAX_METADATA_LOADS) {
            metadata.loads.removeFirst();
        }
    }

    /**
     * A load of the video's metadata answered, failed or was dropped. A failure is written at once: the app may be closed at the end of
     * the video that waits for it.
     *
     * @param result one of the METADATA_ results
     * @param error why it failed, null for none
     */
    public static void onMetadataDone(@Nullable String videoId, String result, @Nullable String error) {
        Metadata metadata = videoId != null ? getMetadata(videoId, false) : null;
        MetadataLoad going = metadata != null ? metadata.going() : null;

        if (going == null) {
            return;
        }

        finish(going, result, error);
        Play play = sPlay;

        if (play != null && play.metadata == metadata && (METADATA_FAILED.equals(result) || isWaiting(play))) {
            write(play);
        }
    }

    /**
     * The end of the video (METADATA_END) or the Next button (METADATA_NEXT) waits for the next video: its metadata, which says what it
     * is, wasn't loaded (see VideoLoaderController#waitMetadataSync). Written at once.
     */
    public static void onNextWait(String by) {
        Play play = sPlay;

        if (play == null) {
            return;
        }

        play.nextWait = new NextWait(sWallClock.now(), sClock.now(), by);
        play.nextWaitCount++;
        write(play);
    }

    /**
     * The wait for the next video (see #onNextWait) ended: one of the NEXT_WAIT_ outcomes. Written at once.
     */
    public static void onNextWaitEnd(String outcome) {
        Play play = sPlay;

        if (play == null || !isWaiting(play)) {
            return;
        }

        NextWait wait = play.nextWait;
        wait.waitedMs = Math.max(0, sClock.now() - wait.timeMs);
        wait.outcome = outcome;
        write(play);
    }

    private static boolean isWaiting(Play play) {
        return play.nextWait != null && play.nextWait.outcome == null && play.nextWait.waitedMs < 0;
    }

    /**
     * Of the play of the video, or the one kept for its play (see #onStarted)
     *
     * @param create a new one is kept when there's none
     */
    @Nullable
    private static Metadata getMetadata(String videoId, boolean create) {
        Play play = sPlay;

        if (play != null && play.videoId.equals(videoId)) {
            if (play.metadata == null && create) {
                play.metadata = new Metadata(videoId);
            }

            return play.metadata;
        }

        Metadata pending = sPendingMetadata;

        if ((pending == null || !pending.videoId.equals(videoId)) && create) {
            pending = new Metadata(videoId);
            sPendingMetadata = pending;
        }

        return pending != null && pending.videoId.equals(videoId) ? pending : null;
    }

    private static void finish(MetadataLoad load, String result, @Nullable String error) {
        load.ms = Math.max(0, sClock.now() - load.timeMs);
        load.result = result;
        load.error = Scrubber.scrub(error);
    }

    /**
     * Playing, or not anymore (paused, buffering, the engine released)
     *
     * @param positionMs where it is, -1 when not known
     */
    public static void onPlaying(boolean isPlaying, long positionMs) {
        Play play = sPlay;

        if (play == null) {
            return;
        }

        setToldPosition(play, positionMs);

        if (isPlaying) {
            if (play.playingSinceMs < 0) {
                play.playingSinceMs = sClock.now();
            }

            keepPendingRemakes(play);

            // Seen playing: it didn't end at its video's end (played again), nor where its screen went behind another
            play.end = null;
        } else {
            stop(play);
        }
    }

    /**
     * The player was told to play or pause (see PlayerCommands#onPlayWhenReady). A pause the app didn't ask for (its UI, the remote's
     * keys it handles) is written at once: the app may be closed before the play ends.
     */
    static void onCommand(boolean playWhenReady, String source, @Nullable String sender, long positionMs) {
        Play play = sPlay;

        if (play == null) {
            return;
        }

        long nowMs = sClock.now();
        setToldPosition(play, positionMs);

        if (playWhenReady) {
            Pause paused = play.openPause;

            if (paused != null) {
                paused.resumedAfterMs = nowMs - paused.timeMs;
                paused.resumedBy = source;
                play.openPause = null;
            }

            return;
        }

        Pause pause = new Pause(sWallClock.now(), nowMs, positionMs, source, sender);
        play.pauses.addLast(pause);

        if (play.pauses.size() > MAX_PAUSES) {
            play.pauses.removeFirst();
        }

        Integer count = play.pauseCounts.get(source);
        play.pauseCounts.put(source, count != null ? count + 1 : 1);
        play.openPause = pause;

        if (!PlayerCommands.SOURCE_APP.equals(source)) {
            write(play);
        }
    }

    /**
     * The player's speed changes (see PlaybackSpeed#onChanged): the time played till now was at the speed before
     */
    static void onSpeedChanged() {
        Play play = sPlay;

        if (play != null && play.playingSinceMs >= 0) {
            long nowMs = sClock.now();
            // Where it got to at the speed before (see #estimatePosition)
            setPosition(play, estimatePosition(play));
            addPlayed(play, nowMs - play.playingSinceMs);
            play.playingSinceMs = nowMs;
        }
    }

    /**
     * The player was told to go to a position (see PlayerCommands#onSeek): kept with the play, written with it. A resume from 0:07 was
     * left at 0:00.711 after 858 ms played, the position the player itself gave, and nothing said what had sent it back (XF9KYTK1
     * 0zujjiTyeiA): a start's seeks are recorded only till its first frame.
     *
     * @param positionMs where to
     */
    static void onSeek(String source, long positionMs) {
        Play play = sPlay;

        if (play == null) {
            return;
        }

        play.seekCount++;
        play.seeks.addLast(new Seek(sWallClock.now(), positionMs, source,
                VideoStarts.describeSeekCaller(Thread.currentThread().getStackTrace())));
        // It plays on from there (see #estimatePosition)
        setPosition(play, positionMs);

        if (play.seeks.size() > MAX_SEEKS) {
            play.seeks.removeFirst();
        }
    }

    /**
     * How long ago the video was turned on again last, in the play going on, -1 for not
     */
    public static long getVideoOnAgoMs() {
        Play play = sPlay;
        VideoOff last = play != null ? play.videoOffs.peekLast() : null;

        return last != null && !last.isOff ? Math.max(0, sWallClock.now() - last.ts) : -1;
    }

    /**
     * The video was turned off (only its sound plays), or on again, kept with the play. 7S3DHT55: 12 of 26 starts had no picture, and that
     * a play in the background had turned it off, and the user back on each time, was worked out from the AFR's holds.
     *
     * @param by one of the VIDEO_OFF_BY_ constants
     */
    public static void onVideoOff(boolean isOff, String by, long positionMs) {
        Play play = sPlay;

        if (play == null) {
            return;
        }

        play.videoOffs.addLast(new VideoOff(sWallClock.now(), isOff, by, positionMs));

        if (play.videoOffs.size() > MAX_VIDEO_OFFS) {
            play.videoOffs.removeFirst();
        }

        write(play);
    }

    /**
     * The network engine was changed, kept with the play: C933VEE6's changed five times in 24 min, and only the failures' and the
     * starts' engine told it, not by whom.
     *
     * @param engine e.g. "okhttp" (see Utils#getNetworkEngineId)
     * @param by ENGINE_BY_USER or ENGINE_BY_FIX
     */
    static void onEngine(String engine, String by, long positionMs) {
        Play play = sPlay;

        if (play == null) {
            return;
        }

        play.engines.addLast(new Engine(sWallClock.now(), engine, by, positionMs));

        if (play.engines.size() > MAX_ENGINES) {
            play.engines.removeFirst();
        }

        write(play);
    }

    /**
     * The sound of the play's start began to leave the output (see StartClock#takeSoundAtMs). DMXQ7KWJ #7, #38: the sound of two
     * starts on a Bluetooth speaker came 5 s late or not at all, and nothing told when that of the other 163 had.
     *
     * @param output where it goes, e.g. "bluetooth_a2dp" (see DeviceCapabilities#getMediaOutput), null for not known
     */
    public static void onSoundStarted(long afterMs, @Nullable String output) {
        Play play = sPlay;

        // The start's alone: the play goes on over a reload
        if (play == null || play.soundAfterMs >= 0) {
            return;
        }

        play.soundAfterMs = afterMs;
        play.soundOutput = output;
        write(play);
    }

    /**
     * The player was made again while the video plays: why it was let go (one of the REMADE_ constants) and how long it was gone, kept
     * with its video's play once it's seen playing again (see #keepPendingRemakes). QNXHB8CA: made again three times in a play, each followed by a seek to where it was, and nothing said why (the TV
     * going off and on, as the dead AudioTrack after it suggested).
     */
    public static void onPlayerRemade(String why, long goneMs) {
        Play play = sPlay;

        if (play == null) {
            return;
        }

        if (!play.videoId.equals(sPendingRemakeVideoId)) {
            sPendingRemakes.clear();
            sPendingRemakeVideoId = play.videoId;
        }

        sPendingRemakes.addLast(new Remake(sWallClock.now(), why, Math.max(0, goneMs), estimatePosition(play)));

        if (sPendingRemakes.size() > MAX_REMAKES) {
            sPendingRemakes.removeFirst();
        }
    }

    /**
     * The play is seen playing: the players made again for its video meanwhile are its (see #onPlayerRemade). QNXHB8CA-like on the
     * emulator: the home key, then the player's return dropped frames and its engine restart's reload began a play of its own.
     */
    private static void keepPendingRemakes(Play play) {
        if (sPendingRemakes.isEmpty()) {
            return;
        }

        boolean isOfVideo = play.videoId.equals(sPendingRemakeVideoId);

        for (Remake remake : sPendingRemakes) {
            if (!isOfVideo) {
                break;
            }

            play.remakeCount++;
            play.remakes.addLast(remake);

            if (play.remakes.size() > MAX_REMAKES) {
                play.remakes.removeFirst();
            }
        }

        sPendingRemakes.clear();
        sPendingRemakeVideoId = null;
    }

    /**
     * Another video is loaded in the player: the play of the one before ended. The same one again (a reload) goes on.
     */
    public static void onNewVideo(@Nullable String videoId) {
        Play play = sPlay;

        if (play != null && !play.videoId.equals(videoId)) {
            end(END_REPLACED, -1);
        }
    }

    /**
     * The video reached its end: written as it is. Played again from there (repeated, see VideoLoaderController#applyPlaybackModeInt,
     * or gone back in), it goes on: a repeat is a seek to its start, no start of its own, and the pauses of its next passes had no
     * play to be kept with.
     */
    public static void onEnded(long positionMs) {
        Play play = sPlay;

        if (play == null) {
            return;
        }

        stop(play);
        setPosition(play, positionMs);
        play.end = END_ENDED;
        write(play);
    }

    /**
     * The player was closed
     */
    public static void onFinish(long positionMs) {
        end(END_LEFT, positionMs);
    }

    /**
     * The player's screen is in front: not behind another screen, nor the app in the background (see #onViewPaused)
     */
    public static boolean isViewInFront() {
        return !sIsViewPaused;
    }

    /**
     * The player's screen went behind another: written as it is, the app may be closed there. It goes on when it's seen again.
     */
    public static void onViewPaused(long positionMs) {
        sIsViewPaused = true;
        Play play = sPlay;

        if (play == null) {
            return;
        }

        setToldPosition(play, positionMs);

        // One that reached its end ended there
        if (play.end == null) {
            play.end = END_BACKGROUND;
        }

        write(play);
    }

    /**
     * The player's screen is back in front: its play goes on. Written, what's kept said it ended behind another screen: closed there
     * later with nothing more written (e.g. a crash), it would have ended where a dialog was opened over it.
     */
    public static void onViewResumed() {
        sIsViewPaused = false;
        Play play = sPlay;

        if (play != null && END_BACKGROUND.equals(play.end)) {
            play.end = null;
            write(play);
        }
    }

    /**
     * @param how one of the END_ constants. One that reached its end, or whose screen went behind another, and wasn't seen playing
     *            since ended there, however it's cleared away later (e.g. the next video loaded, the player closed in the background).
     */
    private static void end(String how, long positionMs) {
        Play play = sPlay;

        if (play == null) {
            return;
        }

        // Where it got to: the player's own may be gone. Replaced by another video, no position is told, and the one last told was where
        // it began to play (1HCGPPJ3 bK4X5LbWhLk "played 22m25s, replaced at 8:17.0", begun at 8:16.95; M9VD87Y0 V3ofDOWSdhU "played
        // 16m16s at 1.5x, replaced at 0:23.9"). Closed, a released player tells 0 (BPK85E69 4eSV_0p7zq4: "left at 0:00.0" after a pause
        // at 5:05.5).
        long knownMs = estimatePosition(play);
        boolean isReleased = positionMs == 0 && knownMs > 0;
        sPlay = null;
        stop(play);
        setPosition(play, positionMs < 0 || isReleased ? knownMs : positionMs);

        if (play.end == null) {
            play.end = how;
        }

        // Still waiting for the next video when it ended: e.g. the user opened another one (no outcome)
        if (isWaiting(play)) {
            play.nextWait.waitedMs = Math.max(0, sClock.now() - play.nextWait.timeMs);
        }

        write(play);
    }

    private static void stop(Play play) {
        if (play.playingSinceMs >= 0) {
            // Where it got to, for a stop told with no position (see #estimatePosition)
            setPosition(play, estimatePosition(play));
            addPlayed(play, sClock.now() - play.playingSinceMs);
            play.playingSinceMs = -1;
        }
    }

    /**
     * Played this long at the speed it plays at now (see #onSpeedChanged)
     */
    private static void addPlayed(Play play, long playedMs) {
        long addedMs = Math.max(0, playedMs);
        play.playedMs += addedMs;
        play.speeds.add(PlaybackSpeed.get(), addedMs);
    }

    /**
     * A position the player's state told (playing or not, a command, the screen behind), not a seek: 0 from a player already released
     * isn't where the play got to, and the end took it (TT9GX87Y LjceVuYC8Eg: played 1m10s, last sent to 2:48.5, "left at 0:00.0";
     * 0HSR38HD: a live play paused at 1:58:49.9, "ended at 0:00.0"; 11 plays so in 6 submissions on 32.97.1, which had the end's own
     * fix, c4f0d59a3). Kept from the one known then (see #estimatePosition). A seek to 0:00 sets 0 itself (see #onSeek).
     */
    private static void setToldPosition(Play play, long positionMs) {
        if (positionMs == 0 && play.positionMs > 0) {
            return;
        }

        setPosition(play, positionMs);
    }

    private static void setPosition(Play play, long positionMs) {
        if (positionMs >= 0) {
            play.positionMs = positionMs;
            play.positionAtMs = sClock.now();
        }
    }

    /**
     * Where it is now: the position last told, and played on from it at the speed while it plays (told again at every play, pause,
     * buffering, seek and speed change). -1 when none was told.
     */
    private static long estimatePosition(Play play) {
        if (play.positionMs < 0) {
            return -1;
        }

        if (play.playingSinceMs < 0 || play.positionAtMs < 0) {
            return play.positionMs;
        }

        long playedMs = Math.max(0, sClock.now() - Math.max(play.positionAtMs, play.playingSinceMs));

        return play.positionMs + Math.round(playedMs * PlaybackSpeed.get());
    }

    private static void write(Play play) {
        try {
            sWriter.write(play.startTs, toJson(play));
        } catch (RuntimeException e) {
            // The start is kept without it
            android.util.Log.e(VideoStarts.LOG_TAG, "Can't write the play: " + e.getMessage());
        }
    }

    /**
     * {"playedMs", "speeds": [{"speed", "playedMs"}], "end", "endPositionMs", "pauseCounts": {source: count}, "pauses": [{"ts",
     * "positionMs", "source", "sender", "resumedAfterMs", "resumedBy"}], "seekCount", "seeks": [{"ts", "positionMs", "source",
     * "caller"}], "remakeCount", "remakes": [{"ts", "why", "goneMs", "positionMs"}], "videoOff": [{"ts", "off", "by", "positionMs"}],
     * "engineChanges": [{"ts", "engine", "by", "positionMs"}], "sound": {"afterMs", "output"},
     * "metadata": {see #toJson(Metadata)}, "comments": {see #toJson(Comments)}, "nextRequests": {see
     * #toJson(NextLog)}, "largePreviews": {"count", "lookups": [see LargePreviews#toJson]}, "nextWait": {"ts", "by", "waitedMs", "outcome", "count"}}: as it is now, its time played up to now
     */
    private static JSONObject toJson(Play play) {
        JSONObject result = new JSONObject();

        try {
            long goingOnMs = play.playingSinceMs >= 0 ? Math.max(0, sClock.now() - play.playingSinceMs) : 0;
            result.put("playedMs", play.playedMs + goingOnMs);
            result.put("speeds", play.speeds.toJson(goingOnMs));

            if (play.end != null) {
                result.put("end", play.end);
            }

            // Of one still playing: where it is now, as its time played is now's, not where it was at its last change (NM059WHK: "played
            // 14m54s, going on at 1:32.5" at 2x, near 28 min)
            long positionMs = estimatePosition(play);

            if (positionMs >= 0) {
                result.put("endPositionMs", positionMs);
            }

            if (!play.pauseCounts.isEmpty()) {
                JSONObject counts = new JSONObject();

                for (Map.Entry<String, Integer> count : play.pauseCounts.entrySet()) {
                    counts.put(count.getKey(), count.getValue().intValue());
                }

                result.put("pauseCounts", counts);
                JSONArray pauses = new JSONArray();

                for (Pause pause : play.pauses) {
                    JSONObject item = new JSONObject();
                    item.put("ts", pause.ts);

                    if (pause.positionMs >= 0) {
                        item.put("positionMs", pause.positionMs);
                    }

                    item.put("source", pause.source);

                    if (pause.sender != null) {
                        item.put("sender", pause.sender);
                    }

                    if (pause.resumedAfterMs >= 0) {
                        item.put("resumedAfterMs", pause.resumedAfterMs);
                        item.put("resumedBy", pause.resumedBy);
                    }

                    pauses.put(item);
                }

                result.put("pauses", pauses);
            }

            if (play.seekCount > 0) {
                result.put("seekCount", play.seekCount);
                JSONArray seeks = new JSONArray();

                for (Seek seek : play.seeks) {
                    JSONObject item = new JSONObject();
                    item.put("ts", seek.ts);
                    item.put("positionMs", seek.positionMs);
                    item.put("source", seek.source);

                    if (seek.caller != null) {
                        item.put("caller", seek.caller);
                    }

                    seeks.put(item);
                }

                result.put("seeks", seeks);
            }

            if (play.remakeCount > 0) {
                result.put("remakeCount", play.remakeCount);
                JSONArray remakes = new JSONArray();

                for (Remake remake : play.remakes) {
                    JSONObject item = new JSONObject();
                    item.put("ts", remake.ts);
                    item.put("why", remake.why);
                    item.put("goneMs", remake.goneMs);

                    if (remake.positionMs >= 0) {
                        item.put("positionMs", remake.positionMs);
                    }

                    remakes.put(item);
                }

                result.put("remakes", remakes);
            }

            if (!play.videoOffs.isEmpty()) {
                JSONArray videoOffs = new JSONArray();

                for (VideoOff videoOff : play.videoOffs) {
                    JSONObject item = new JSONObject();
                    item.put("ts", videoOff.ts);
                    item.put("off", videoOff.isOff);
                    item.put("by", videoOff.by);
                    item.put("positionMs", videoOff.positionMs);
                    videoOffs.put(item);
                }

                result.put("videoOff", videoOffs);
            }

            if (!play.engines.isEmpty()) {
                JSONArray engines = new JSONArray();

                for (Engine engine : play.engines) {
                    JSONObject item = new JSONObject();
                    item.put("ts", engine.ts);
                    item.put("engine", engine.engine);
                    item.put("by", engine.by);
                    item.put("positionMs", engine.positionMs);
                    engines.put(item);
                }

                result.put("engineChanges", engines);
            }

            if (play.soundAfterMs >= 0) {
                JSONObject sound = new JSONObject();
                sound.put("afterMs", play.soundAfterMs);
                sound.put("output", play.soundOutput != null ? play.soundOutput : JSONObject.NULL);
                result.put("sound", sound);
            }

            if (play.metadata != null && play.metadata.count > 0) {
                result.put("metadata", toJson(play.metadata));
            }

            if (play.comments != null && play.comments.count > 0) {
                result.put("comments", toJson(play.comments));
            }

            if (play.next != null && play.next.count > 0) {
                result.put("nextRequests", toJson(play.next));
            }

            if (play.largePreviews != null) {
                JSONObject item = new JSONObject();
                item.put("count", play.largePreviews.count);
                item.put("lookups", new JSONArray(play.largePreviews.lookups));
                result.put("largePreviews", item);
            }

            if (play.nextWait != null) {
                NextWait wait = play.nextWait;
                JSONObject item = new JSONObject();
                item.put("ts", wait.ts);
                item.put("by", wait.by);
                item.put("waitedMs", wait.waitedMs >= 0 ? wait.waitedMs : Math.max(0, sClock.now() - wait.timeMs));

                if (wait.outcome != null) {
                    item.put("outcome", wait.outcome);
                }

                item.put("count", play.nextWaitCount);
                result.put("nextWait", item);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    /**
     * {"loadCount", "loads": [{"ts", "trigger", "ms", "result", "error"}]}: a load going on has no ms or result
     */
    private static JSONObject toJson(Metadata metadata) throws JSONException {
        JSONObject result = new JSONObject();
        result.put("loadCount", metadata.count);
        JSONArray loads = new JSONArray();

        for (MetadataLoad load : metadata.loads) {
            JSONObject item = new JSONObject();
            item.put("ts", load.ts);
            item.put("trigger", load.trigger);

            if (load.result != null) {
                item.put("ms", load.ms);
                item.put("result", load.result);
            }

            if (load.error != null) {
                item.put("error", load.error);
            }

            loads.put(item);
        }

        result.put("loads", loads);

        return result;
    }

    /**
     * {"loadCount", "loads": [{"ts", "trigger", "ms", "result", "count", "empty", "error"}]}: a load going on has no ms or result
     */
    private static JSONObject toJson(Comments comments) throws JSONException {
        JSONObject result = new JSONObject();
        result.put("loadCount", comments.count);
        JSONArray loads = new JSONArray();

        for (CommentsLoad load : comments.loads) {
            JSONObject item = new JSONObject();
            item.put("ts", load.ts);
            item.put("trigger", load.trigger);

            if (load.result != null) {
                item.put("ms", load.ms);
                item.put("result", load.result);
            }

            if (load.count >= 0) {
                item.put("count", load.count);
            }

            if (load.empty != null) {
                item.put("empty", load.empty);
            }

            if (load.error != null) {
                item.put("error", load.error);
            }

            loads.put(item);
        }

        result.put("loads", loads);

        return result;
    }

    /**
     * {"count", "requests": [see NextRequests#toJson]}. A body is whole the first time its start comes, its start only after that:
     * YA5NJ51X's play got the same refusal page up to 5 times, and 100 plays of 20 such would be 6 MB.
     */
    private static JSONObject toJson(NextLog log) throws JSONException {
        JSONObject result = new JSONObject();
        result.put("count", log.count);
        JSONArray requests = new JSONArray();
        Set<String> bodyStarts = new HashSet<>();

        for (NextRequests.Request request : log.requests) {
            requests.put(NextRequests.toJson(request, request.body != null && bodyStarts.add(NextRequests.shortBody(request.body))));
        }

        result.put("requests", requests);

        return result;
    }

    private static void save(long startTs, JSONObject play) {
        if (sContext != null) {
            VideoStartLog.instance(sContext).addPlay(startTs, play);
        }
    }

    @VisibleForTesting
    static void resetForTesting() {
        sPlay = null;
        sPendingRemakes.clear();
        sPendingRemakeVideoId = null;
        sPendingMetadata = null;
        sPendingLargePreviews = null;
        sPendingNext.clear();
        sClock = SystemClock::elapsedRealtime;
        sWallClock = System::currentTimeMillis;
        sWriter = Plays::save;
    }
}
