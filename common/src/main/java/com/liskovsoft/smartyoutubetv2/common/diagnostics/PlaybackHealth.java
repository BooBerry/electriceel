package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.helpers.Helpers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The failures that throw no error: the player is fed a sample every couple of seconds, closer at the start (see #getTickMs), and
 * tells when the video never shows, freezes, drops many frames, stalls again and again, its clock crawls, or the sound is silent. Each
 * once per format tried.
 * Used on the main thread.
 */
public final class PlaybackHealth {
    public static final String KIND_NO_VIDEO = "no_video";
    public static final String KIND_VIDEO_FROZEN = "video_frozen";
    /**
     * The picture stood still at the start while the sound played, then went on
     */
    public static final String KIND_START_FROZEN = "start_frozen";
    public static final String KIND_FRAME_DROPS = "frame_drops";
    public static final String KIND_STALLS = "stalls";
    public static final String KIND_AUDIO_SILENT = "audio_silent";
    /**
     * The clock crawls while it plays, with or without a picture: the position moved less than half the time played for CRAWL_MS or
     * more (see #checkCrawl). MGVXCBXR: 6 plays crawled at 0-30 % (6LzV95a1qt0 0.2 s in 5.0 s, T0GTIFP6fEs 2.8 s in 10.3 s,
     * rycNQ5MAkxY 3.6 s in 16.7 s; 6XaouLDdijk sat 31.7 s at 0:00.0 with no surface) and the user left each, with nothing recorded:
     * the clock rules need the picture shown, and a clock that moves at least half the time or stands still with it.
     */
    public static final String KIND_CLOCK_CRAWL = "clock_crawl";
    /**
     * What it plays again after (see #onInterrupted): a seek makes another AudioTrack, a pause or buffering pauses the one it has. Its
     * clock starts over either way.
     */
    public static final String RESUMED_BY_SEEK = "seek";
    public static final String RESUMED_BY_PAUSE = "pause";
    public static final String RESUMED_BY_BUFFERING = "buffering";
    /**
     * The source was prepared again past the start (see #onStarted): its decoder and its AudioTrack started over
     */
    public static final String RESUMED_BY_PREPARE = "prepare";
    /**
     * The more likely to have started the audio clock over, the later: one comes before the ones it's in front of
     */
    private static final List<String> RESUME_CAUSES = Arrays.asList(RESUMED_BY_BUFFERING, RESUMED_BY_PAUSE, RESUMED_BY_SEEK);
    /**
     * Playing this long and no frame shown
     */
    @VisibleForTesting
    static final long NO_VIDEO_MS = 6_000;
    /**
     * The position moved on this long and the frames didn't
     */
    @VisibleForTesting
    static final long FROZEN_MS = 5_000;
    /**
     * Of playing time: the start, sampled closer and with its frames kept. A freeze there can end by itself: the renderer waits till
     * the clock passes the next keyframe (about 5 s in) to drop what it's late for.
     */
    @VisibleForTesting
    static final long START_MS = 10_000;
    /**
     * Times frame drops that got no fix are counted again, of a format tried (see #onDropsUnfixed)
     */
    private static final int MAX_DROPS_UNFIXED_RETRIES = 1;
    /**
     * Drops reported again this long after a report with no fix went on, as a decoder too slow for the rate does, which skips to a
     * keyframe every few seconds (see #getDropsAgainMs). Later, they're another moment's: Z1EQX261 #4, one skip 8.5 min and 25,000
     * frames after the last, lowered the format.
     */
    public static final long DROPS_AGAIN_MS = 30_000;
    /**
     * This near the video's end, its picture may stay on its last frame (see #onSample)
     */
    private static final long END_SLACK_MS = 500;
    /**
     * A freeze of the start this long is reported when it ends
     */
    @VisibleForTesting
    static final long START_FROZEN_MS = 2_000;
    /**
     * A freeze of the start this long isn't one that ends by itself
     */
    @VisibleForTesting
    static final long START_STUCK_MS = 8_000;
    /**
     * A freeze of the start whose video decoder has taken no sample this long, with START_NO_INPUT_BUFFERED_MS or more of the video
     * loaded past the position, isn't one that ends by itself either (see #getStartStuckMs): nothing waits for media or for a
     * keyframe, the decoder stands. FDM7WJN5 #1: 13 frames, then 8.5 s of still picture after a display mode switch, 40 buffers
     * taken and no more with 33 s loaded; its decoder was flushed at 8.8 s, and the user had left by 9.2 s.
     */
    @VisibleForTesting
    static final long START_NO_INPUT_MS = 3_000;
    @VisibleForTesting
    static final long START_NO_INPUT_BUFFERED_MS = 5_000;
    /**
     * After the position stood still and jumped, or a seek, the renderer drops what it's now late for: at most this long
     */
    @VisibleForTesting
    static final long CATCH_UP_MS = 2_000;
    /**
     * Past CATCH_UP_MS, a catch-up still dropping goes on till a sample drops none, at most this long: JN3YTH6J #1, a live seek's
     * catch-up still dropping 40-50 frames a sample at 2.3 s, was ended by the timer and its next jump to a keyframe reported as frame
     * drops
     */
    @VisibleForTesting
    static final long CATCH_UP_MAX_MS = 5_000;
    /**
     * A stall this long while it plays: its resume is a catch-up as a seek's is (see #onResumed). R2CZKTF9 #34: 69 of 74 frames of
     * 4K60 dropped in the 0.5 s after a 14 s stall, with none of the 553 before it, went to another codec and an engine restart.
     */
    @VisibleForTesting
    static final long CATCH_UP_STALL_MS = 2_000;
    /**
     * What a renderer still drops once a hold is over, before it's caught up: more than the hold's frames and this long of them are the
     * decoder's own (see #isMoreThanHold)
     */
    private static final long HOLD_CATCH_UP_MS = 1_500;
    /**
     * The position went back this far or more between two samples while it played, with no seek between them: the audio clock started
     * over from earlier media (see #getClockBackMs)
     */
    static final long CLOCK_BACK_MIN_MS = 1_000;
    /**
     * Played again this soon after a seek, it's the seek's resume (see #onResumed): the buffering after it can come between, and a
     * moment of playing before that
     */
    @VisibleForTesting
    static final long SEEK_RESUME_MS = 5_000;
    public static final long START_TICK_MS = 500;
    private static final long TICK_MS = 2_000;
    /**
     * Ticks farther apart stopped meanwhile (e.g. the player was released, then the video opened again): the time between isn't
     * playing time
     */
    @VisibleForTesting
    static final long MAX_TICK_GAP_MS = 3 * TICK_MS;
    /**
     * A sample later than this wasn't held up by the main thread: the process didn't run (the device slept, e.g. a TV in standby with the
     * playback left on for its sound), and the time to it isn't time played. F4C1JC2P #1: a sample 650 s late, the position 2.3 s on with
     * no surface for 11 min, was told as a clock that crawled 652.6 s.
     */
    @VisibleForTesting
    static final long MAX_LATE_TICK_MS = 60_000;
    /**
     * Pausing again and again doesn't add to the ticks of the start's playing time
     */
    private static final int MAX_START_TRAIL = 40;
    @VisibleForTesting
    static final long SILENT_MS = 15_000;
    /**
     * Silence that didn't start with the playback is the video's own, unless it goes on this long
     */
    @VisibleForTesting
    static final long LONG_SILENT_MS = 60_000;
    /**
     * Played before the silence, for it to still be from the start
     */
    @VisibleForTesting
    static final long SILENT_START_SLACK_MS = 3_000;
    /**
     * An audio track of fewer bits a second than this carries no sound (see #isSoundlessBitrate): the lowest an audio format offers is
     * about 48 kbps
     */
    private static final int MIN_SOUND_BITRATE = 16_000;
    @VisibleForTesting
    static final int STALLS = 3;
    /**
     * In all: stalls adding up to less can't be seen
     */
    @VisibleForTesting
    static final long STALLS_MIN_MS = 1_000;
    /**
     * The stalls counted are the ones of the format's last minutes of playing (see Sample#recentStalls), not all it had since it
     * began: STALLS of them that close are a line that doesn't keep up. 2B79Y46J #2: 3 stalls of 3.1 s in all over 16m29s played
     * lowered the video a size, a stall every five and a half minutes.
     */
    public static final long STALLS_WINDOW_MS = 5 * 60_000;
    /**
     * One stall that ended after this long is reported as well: ZB3SENJ6's 1p2uV5xZOac stalled 12.8 s once, under the long buffering's
     * 20 s (see BufferingDetector), and nothing but the attempt's totals told it
     */
    @VisibleForTesting
    static final long LONG_STALL_MS = 5_000;
    @VisibleForTesting
    static final long DROPS_WINDOW_MS = 10_000;
    @VisibleForTesting
    static final int DROPS_MIN = 30;
    /**
     * Of the frames in the window
     */
    private static final double DROPS_RATIO = 0.25;
    /**
     * Of the time played: the new pictures the screen gets are told over this at least, by stretches of NEW_PICTURES_STRETCH_MS or more
     * (see #getNewPicturesPerSecond)
     */
    @VisibleForTesting
    static final long NEW_PICTURES_MS = 3_000;
    private static final long NEW_PICTURES_STRETCH_MS = 400;
    /**
     * A sample this late or more: the main thread was held, and the drops of its window may be the device's catch-up after it (see
     * #isDropsAtStillOrLate)
     */
    @VisibleForTesting
    static final long HOLD_LATE_MS = 1_000;
    /**
     * The picture stood still this long while it played: the drops of its window may be its catch-up (see #isDropsAtStillOrLate)
     */
    @VisibleForTesting
    static final long STILL_PICTURE_MS = 1_000;
    /**
     * Playing this long with the position moving less than CRAWL_RATIO of the time played (see KIND_CLOCK_CRAWL)
     */
    @VisibleForTesting
    static final long CRAWL_MS = 5_000;
    /**
     * Of the time played, at the playback's speed: the clock moved less than this, as one that hasn't moved (see #onSample)
     */
    private static final double CRAWL_RATIO = 0.5;
    /**
     * Of the time played: a clock that moved less than this with the picture still stands still with it, a freeze the clock rules tell
     * (see KIND_START_FROZEN, KIND_VIDEO_FROZEN)
     */
    private static final double CRAWL_MIN_RATIO = 0.1;
    /**
     * So many of the frames due in the time played were shown: the playback ran on time, it's the position asked for that's late (see
     * #checkCrawl)
     */
    private static final double CRAWL_ON_TIME_RATIO = 0.9;
    private long mAttempt = -1;
    private final Set<String> mReported = new HashSet<>();
    /**
     * The playback's, 0 till it's told (see #onSpeedChanged)
     */
    private float mSpeed;
    /**
     * When the clock last stood still with the picture while it played (see #isDropsAfterStillClock), -1 for not in this attempt
     */
    private long mClockStillAtMs = -1;
    /**
     * Of that stand: how long it was, and the frames dropped before it, -1 when unknown (see #isMoreThanHold)
     */
    private long mClockStoodMs;
    private long mClockStillDropped = -1;
    /**
     * When the picture had last stood still STILL_PICTURE_MS or more while it played, whatever the clock did (see
     * #isDropsAtStillOrLate), -1 for not in this attempt. How long it has now.
     */
    private long mPictureStillAtMs = -1;
    private long mPictureStillMs;
    /**
     * The samples of the last DROPS_WINDOW_MS that had how late they were, oldest first: {time, sampled late by}. Of the main thread,
     * whatever the format.
     */
    private final ArrayDeque<long[]> mLateSamples = new ArrayDeque<>();
    /**
     * The clock's crawl going on (see #checkCrawl): the time it played, how far the position moved meanwhile, the frames shown before
     * it (-1 when unknown), whether a picture was shown all along. 0 played for none. The frames it showed, as it was reported (-1 when
     * unknown).
     */
    private long mCrawlMs;
    private long mCrawlMovedMs;
    private long mCrawlStartRendered = -1;
    private boolean mIsCrawlShown;
    private long mCrawlFrames = -1;
    private long mLastTickMs = -1;
    private long mLastPositionMs = -1;
    private long mLastRendered = -1;
    private long mNoFrameMs;
    private long mFrozenMs;
    /**
     * How long the video decoder has taken no sample (see Sample#inputBuffers) while the picture stands, and the count it stood at, -1
     * for none yet
     */
    private long mInputStillMs;
    private long mLastInputBuffers = -1;
    /**
     * The position and the frames stood still this long, while it's playing (the audio clock, see AudioClockInfo)
     */
    private long mClockStillMs;
    /**
     * The farthest the position went back while it played, with no seek, since the format was tried (see #getClockBackMs)
     */
    private long mClockBackMs;
    private boolean mIsStartClockStill;
    /**
     * When frame drops were last let go for a hold and counted again (see #onDropsAtHold), -1 for not since the format was tried
     */
    private long mDropsAtHoldAtMs = -1;
    /**
     * When a let-go for a hold put off comes (see #onDropsAtHold), -1 for none
     */
    private long mDropsHoldRearmAtMs = -1;
    /**
     * Frame drops that got no fix and counted again (see #onDropsUnfixed), of the format tried
     */
    private int mDropsUnfixedRetries;
    /**
     * When the last report with no fix was, -1 for none
     */
    private long mDropsUnfixedAtMs = -1;
    /**
     * When it began to buffer while it played, -1 while it doesn't (see CATCH_UP_STALL_MS)
     */
    private long mBufferingAtMs = -1;
    /**
     * Played with a video format and no surface, the player's screen in front (see #onSample)
     */
    private long mNoSurfaceMs;
    /**
     * A format was switched in the player, or its speed changed as it played: the catch-up starts at the next sample (see
     * #onFormatSwitched, #onSpeedChanged)
     */
    private boolean mIsSwitchCatchUpDue;
    /**
     * A format was switched in the player (see #onFormatSwitched): told at the next sample, when (elapsed realtime, -1 for none)
     */
    private boolean mIsSwitchDue;
    private long mSwitchedAtMs = -1;
    /**
     * The video it was switched in: another one's start isn't the switch's wait
     */
    @Nullable
    private String mSwitchedVideoId;
    /**
     * A format was switched in the player and the attempt hasn't changed for it yet (see #onSample): a later change within the switch's
     * wait (e.g. a reload's) is an attempt of its own
     */
    private boolean mIsSwitchAttemptDue;
    /**
     * The position stands still with the picture, and an AudioTrack had played something while it did (see Sample#audioPlayheadMs). Not
     * a playhead at 0: a track made that hasn't played yet. ZZ56RGVF #5 stood 2.66 s after a format pick, the playhead unknown for 2.1 s,
     * then 0, then on: a wait for its audio to start, read as an audio clock that stopped.
     */
    private boolean mClockStillHadAudio;
    /**
     * The clock's freeze just reported (KIND_START_FROZEN with the clock still, or KIND_VIDEO_FROZEN of a stuck clock) had no AudioTrack
     * position: the player waited for its audio to start, not on an audio clock that stopped. The Allwinner box of 9EABRFQF #1, MP0WE4W9
     * #3 and D8W9FGTK #1 stood 2-4.6 s so after a seek, a resume or an audio switch, reported as a start freeze.
     */
    private boolean mIsClockStillWithoutAudio;
    /**
     * The freeze reported as KIND_VIDEO_FROZEN had the position stand still too, and it still did (see #isClockStuck)
     */
    private boolean mIsClockStuck;
    private long mCatchUpEndMs = -1;
    /**
     * The latest the catch-up goes on, still dropping (see CATCH_UP_MAX_MS)
     */
    private long mCatchUpMaxMs = -1;
    private long mCatchUpDropped = -1;
    private long mCatchUpRendered = -1;
    /**
     * Of the last sample that had it: the times the audio clock stopped waiting on a timestamp that didn't advance (see
     * Sample#audioTotalHoldReleases), -1 for none yet
     */
    private long mLastHoldReleases = -1;
    /**
     * The drops' window row of the sample a catch-up ended at (see #isDropsAfterCatchUp), null for none
     */
    @Nullable
    private long[] mCatchUpEndRow;
    /**
     * Of the sample just given: how long the picture had stood still when a pause ended the freeze it reported (see
     * #getPauseFrozenMs), -1 for none
     */
    private long mPauseFrozenMs = -1;
    /**
     * When it was last sent elsewhere, on the samples' clock (see #onSeek), -1 for not since the format was tried
     */
    private long mSeekMs = -1;
    /**
     * It buffered while paused since it last played (see #onBufferingInPause)
     */
    private boolean mBufferedInPause;
    /**
     * {time, rendered, dropped, dropped to a keyframe, new pictures on the screen, played}
     */
    private final ArrayDeque<long[]> mFrames = new ArrayDeque<>();
    /**
     * Of the format tried, by the ticks
     */
    private long mPlayedMs;
    /**
     * Of the format tried (see #isSpeedChangedInPlay)
     */
    private boolean mIsSpeedChangedInPlay;
    private boolean mIsPlaying;
    /**
     * Of the format tried: the sound buffers decoded when it was reported silent, and how long it had played when the sound came
     * back after that (see #takeSoundBackMs), -1 till then
     */
    private long mSoundBuffersSilent = -1;
    private long mSoundBackMs = -1;
    private boolean mIsSoundBackTaken;
    private long mLongestFrozenMs;
    private long mStartFrozenMs;
    private final List<long[]> mStartTrail = new ArrayList<>();
    private boolean mIsStartMeasured;
    @Nullable
    private StartFrames mStartFrames;
    @Nullable
    private String mVideoId;
    /**
     * Of the last sample with the video's counters: {rendered, dropped, dropped to a keyframe}
     */
    @Nullable
    private long[] mLastFrames;
    /**
     * The start's audio clock: what the counts of all the AudioTracks went up by in it, its timestamp's last state and the longest the
     * position waited on one, -1 till a sample has them
     */
    private final Increase mStartFramesMismatches = new Increase();
    private final Increase mStartClockMismatches = new Increase();
    private final Increase mStartHoldReleases = new Increase();
    private final Increase mStartHoldSkips = new Increase();
    private int mStartTimestampState = -1;
    private long mStartLongestHoldMs = -1;
    /**
     * When it last played again after a seek, a pause or buffering, on the samples' clock (see #onResumed): the first seconds from
     * there are sampled closely, as the start's are. -1 when it hasn't since the video started.
     */
    private long mResumedAtMs = -1;
    @Nullable
    private String mResumedBy;
    /**
     * Since it last played, see RESUME_CAUSES
     */
    @Nullable
    private String mInterruption;
    private final List<long[]> mResumeTrail = new ArrayList<>();

    /**
     * Where the player is at
     */
    public static final class Sample {
        public long nowMs;
        /**
         * Of the format tried
         */
        @Nullable
        public String videoId;
        /**
         * The format tried, see FormatAttempts#getAttemptId
         */
        public long attempt;
        public boolean isPlaying;
        /**
         * Not playing as it was told not to (by the user or the app), not buffering
         */
        public boolean isPaused;
        public long positionMs;
        /**
         * Of the video, -1 when not known (e.g. live)
         */
        public long durationMs = -1;
        /**
         * In how long the next frame, decoded and held, is due (see DebugInfoMediaCodecVideoRenderer#getNextFrameDueInMs): -1 when none
         * is, or not known
         */
        public long nextFrameDueInMs = -1;
        /**
         * A video format is played, and the player has a surface to show it on (hasVideo is both)
         */
        public boolean hasVideoFormat;
        public boolean hasSurface;
        /**
         * Of the video format played, -1 when not known
         */
        public float frameRate = -1;
        /**
         * The player's screen is in front, not behind another one or the app in the background (see Plays#isViewInFront)
         */
        public boolean isViewInFront;
        /**
         * A live stream: its window moves, and the position in it with it
         */
        public boolean isLive;
        public boolean hasVideo;
        public boolean hasAudio;
        /**
         * Muted or volume 0: silence is meant
         */
        public boolean isMuted;
        /**
         * Of the video decoder, -1 when unknown
         */
        public long renderedFrames = -1;
        public long droppedFrames = -1;
        /**
         * Times it dropped what it was late for up to a keyframe
         */
        public long droppedToKeyframes = -1;
        /**
         * The screen's refreshes that got a new picture so far, and how many it has a second, -1 when unknown (see
         * DebugInfoMediaCodecVideoRenderer#getNewPictures)
         */
        public long newPictures = -1;
        public float refreshRate = -1;
        /**
         * Samples given to the decoder
         */
        public long inputBuffers = -1;
        /**
         * Of the video track alone: how far past the position its samples are loaded, -1 when unknown. None and nothing given to the
         * decoder is no samples to give it, more is a decoder that doesn't take them.
         */
        public long videoBufferedAheadMs = -1;
        /**
         * How long after it was due this sample was taken (e.g. the main thread was held up), -1 when unknown
         */
        public long tickLateMs = -1;
        /**
         * Of the audio clock (see AudioClockInfo), -1 when unknown
         */
        public int audioTimestampState = -1;
        public long audioPlayheadMs = -1;
        public long audioLatencyMs = -1;
        /**
         * Of the audio clock of the AudioTrack in use (see AudioClockInfo), -1 when unknown: the longest the position waited on a
         * timestamp that didn't advance
         */
        public long audioLongestHoldMs = -1;
        /**
         * Of the audio clock of all the AudioTracks so far (see AudioClockInfo), -1 when unknown: the timestamps rejected for their
         * frames or their time being too far off, and the times the position stopped waiting on one that didn't advance
         */
        public long audioTotalFramesMismatches = -1;
        public long audioTotalClockMismatches = -1;
        public long audioTotalHoldReleases = -1;
        /**
         * Of all the AudioTracks so far (see AudioClockInfo), -1 when unknown: the times the position didn't wait on a timestamp that
         * didn't advance, the device's having stood still before
         */
        public long audioTotalHoldSkips = -1;
        /**
         * A frame of the format tried was shown
         */
        public boolean isVideoRendered;
        public long silentMs;
        /**
         * Decoded with sound in them, so far (see SilenceDetector#getSoundBuffers)
         */
        public long soundBuffers;
        /**
         * A buffer with sound was decoded since the format tried began (soundBuffers went up): its stream has a sound, a silence after a
         * seek is the video's (see #isSilentFromStart)
         */
        public boolean isSoundInAttempt;
        /**
         * Of the format tried (see FormatAttempts)
         */
        public int stalls;
        public long stallMs;
        /**
         * Of the format tried, its stalls that began in its last STALLS_WINDOW_MS of playing, and how long they lasted (see
         * FormatAttempts#getStallsWithin): what the stalls' report goes by
         */
        public int recentStalls;
        public long recentStallMs;
        /**
         * Of the format tried, its longest stall that ended (see FormatAttempts#getLongestStallMs)
         */
        public long longestStallMs;
        /**
         * As longestStallMs, of the stalls with no failure of their own (see FormatAttempts#getLongestUnfailedStallMs)
         */
        public long longestUnfailedStallMs;
        /**
         * Of the format tried (see FormatAttempts)
         */
        public long playedMs;
    }

    /**
     * How the video's first seconds went, for the start's record (see VideoStarts#onFrames)
     */
    public static final class StartFrames {
        @Nullable
        public final String videoId;
        /**
         * Under START_MS when the format tried ended sooner (see #endStart)
         */
        public final long playedMs;
        public final long renderedFrames;
        public final long droppedFrames;
        public final long droppedToKeyframes;
        /**
         * The picture stood still this long, while the position moved or stood still too
         */
        public final long longestFrozenMs;
        /**
         * Null when its samples didn't have it
         */
        @Nullable
        public final StartAudioClock audioClock;

        /**
         * Of all of START_MS: not ended sooner by the next video or a format switched in the player (see #endStart), when they're of
         * the format that played then
         */
        public boolean isWhole() {
            return playedMs >= START_MS;
        }

        StartFrames(@Nullable String videoId, long playedMs, long renderedFrames, long droppedFrames, long droppedToKeyframes,
                    long longestFrozenMs) {
            this(videoId, playedMs, renderedFrames, droppedFrames, droppedToKeyframes, longestFrozenMs, null);
        }

        StartFrames(@Nullable String videoId, long playedMs, long renderedFrames, long droppedFrames, long droppedToKeyframes,
                    long longestFrozenMs, @Nullable StartAudioClock audioClock) {
            this.videoId = videoId;
            this.playedMs = playedMs;
            this.renderedFrames = renderedFrames;
            this.droppedFrames = droppedFrames;
            this.droppedToKeyframes = droppedToKeyframes;
            this.longestFrozenMs = longestFrozenMs;
            this.audioClock = audioClock;
        }
    }

    /**
     * The audio clock over a video's first seconds (see AudioClockInfo): whether it started on a timestamp that didn't advance, and
     * what the position did about it
     */
    public static final class StartAudioClock {
        /**
         * AudioTimestampPoller's, at their end: -1 unknown, 0 initializing, 1 not advancing, 2 advancing, 3 none, 4 rejected
         */
        public final int timestampState;
        /**
         * Timestamps rejected in them for their frames or their time being too far off: the position waited on one that long
         */
        public final long framesMismatches;
        public final long clockMismatches;
        /**
         * Times in them the position stopped waiting on a timestamp that didn't advance, and went by the playhead
         */
        public final long holdReleases;
        /**
         * The longest it waited on one: how far the playhead got past it meanwhile
         */
        public final long longestHoldMs;
        /**
         * Times in them it didn't wait on one, the device's timestamps having stood still before (see AudioClockInfo#holdSkips): -1
         * when unknown
         */
        public final long holdSkips;

        StartAudioClock(int timestampState, long framesMismatches, long clockMismatches, long holdReleases, long longestHoldMs,
                long holdSkips) {
            this.timestampState = timestampState;
            this.framesMismatches = framesMismatches;
            this.clockMismatches = clockMismatches;
            this.holdReleases = holdReleases;
            this.longestHoldMs = longestHoldMs;
            this.holdSkips = holdSkips;
        }
    }

    /**
     * What a counter went up by from the first value given. Another player's starts over from 0.
     */
    private static final class Increase {
        private long mIncrease;
        private long mLast = -1;

        void add(long value) {
            if (value < 0) {
                return;
            }

            if (mLast >= 0) {
                // Under the one before: it started over, all of it is new
                mIncrease += value >= mLast ? value - mLast : value;
            }

            mLast = value;
        }

        boolean isKnown() {
            return mLast >= 0;
        }

        long get() {
            return mIncrease;
        }

        void reset() {
            mIncrease = 0;
            mLast = -1;
        }
    }

    /**
     * Of an audio track's bitrate, in bits a second (0 or less when unknown): too small to carry a sound, its silence is the video's.
     * RF6HBNNH #5, #7, QNXREAK6 #1-#3: Opus at 3 and 4 kbps of videos with no sound.
     */
    public static boolean isSoundlessBitrate(int bitrate) {
        return bitrate > 0 && bitrate < MIN_SOUND_BITRATE;
    }

    /**
     * Silent for all it played: the stream, not a quiet part of the video. Not once a sound came in the format tried: the silence measured
     * starts over at a seek (see SilenceDetector#flush), and a seek to a silent outro read as silent from the start within the slack.
     * MQF426T1 #1: 1.6 s with sound, a skip to the last 16.6 s, silent, and its Opus was marked failed.
     */
    public static boolean isSilentFromStart(Sample sample) {
        return sample.silentMs >= SILENT_MS && sample.playedMs - sample.silentMs <= SILENT_START_SLACK_MS && !sample.isSoundInAttempt;
    }

    /**
     * Silent for LONG_SILENT_MS that didn't start with the playback, not in the video's last LONG_SILENT_MS: there, the video's own outro
     * or end screen. M9VD87Y0 #1: the last 60.5 s of a 26:15 video were silent, reported 10 s before its end, and it ended and autoplayed
     * as usual.
     */
    private static boolean isLongSilenceOfVideo(Sample sample) {
        boolean isNearEnd = sample.durationMs > 0 && sample.durationMs - sample.positionMs <= LONG_SILENT_MS;

        return sample.silentMs >= LONG_SILENT_MS && !isNearEnd;
    }

    /**
     * The kinds found, once each per format tried
     */
    public List<String> onSample(Sample sample) {
        // For the loads' threads: a crawling response past its session's cuts is ended once more as the video's buffer runs out (see
        // VideoBuffer, the app's CrawlCutDataSource)
        VideoBuffer.onSample(sample.nowMs, sample.videoBufferedAheadMs, sample.isPlaying);

        if (sample.attempt != mAttempt) {
            // The video before ended in its start (e.g. the next one started): what it played of it. So did the start's format when
            // the app switched another in the player (see #onFormatSwitched): its start was of the format it opened with, and the next
            // one's first seconds aren't. HQ5FT4V7 SSWq1bVH_OQ: 1080p60 dropped 109 of 422 frames in its 7 s on a 720p TV and was lowered
            // to 720p60, and the start's record had the 720p's first 10 s instead, 616 rendered and 14 dropped. Another format of the
            // same video by a reload is measured on its own: it's a start of its own.
            boolean isSameVideo = Helpers.equals(sample.videoId, mVideoId);
            // The switch is told before its tracks change the attempt, maybe a sample sooner (see #isSwitchWait)
            boolean isSwitched = mIsSwitchAttemptDue && (mIsSwitchDue || isSwitchWait(sample));
            mIsSwitchAttemptDue = false;
            StartFrames early = !isSameVideo || isSwitched ? endStart() : null;
            // The start played some of the format before, or all of it: the switched-to one's first seconds aren't a start, its catch-up
            // drops among them (see ExoPlayerController#maybeAddSpeedDrops). One switched before anything played is the start's.
            boolean isStartOver = isSameVideo && isSwitched && mIsStartMeasured;
            reset(sample.attempt);
            mStartFrames = early;
            mIsStartMeasured = isStartOver;

            // A prepare's resume was the format's before (see onStarted): this one never played
            if (!isSameVideo || RESUMED_BY_PREPARE.equals(mResumedBy)) {
                endResume();
            }

            // A switch's catch-up still due (it never played after it) is the video before's: another one's start from where the
            // player was has nothing to catch up on, its drops are the codec's (EY23XNK9, see ErrorFixerController#onHealthFailure)
            if (!isSameVideo) {
                mIsSwitchCatchUpDue = false;
            }
        }

        mVideoId = sample.videoId;
        mPauseFrozenMs = -1;

        // A format switched in the player: its catch-up, the frames counted from its end (see #onFormatSwitched). From the first sample
        // that plays, as a seek's is (see #onResumed): begun at the sample after the switch, its time went by in the switch's own
        // rebuffer, and the decoder's catch-up once it played was counted as frame drops. H83C8Z9R #1, #2 and SV499798 #4, #6: 3.1-5.3 s
        // of rebuffer, then 31-52 frames dropped in the half second after "ready", each counted from the first sample that played,
        // and lowered to the display's size; the stick's AVC 1080p60 had played 16 s with none dropped before.
        if (mIsSwitchCatchUpDue && sample.isPlaying) {
            mIsSwitchCatchUpDue = false;
            mFrames.clear();
            startCatchUp(sample.nowMs);
        }

        if (mIsSwitchDue) {
            mIsSwitchDue = false;
            mSwitchedAtMs = sample.nowMs;
            mSwitchedVideoId = sample.videoId;
        }
        boolean isHoldReleased = isHoldReleased(sample);
        addLateSample(sample);

        List<String> result = new ArrayList<>();
        mIsPlaying = sample.isPlaying;
        long elapsedMs = mLastTickMs >= 0 ? Math.max(0, sample.nowMs - mLastTickMs) : 0;
        // Not across a gap in the ticks: the same video opened again 77 s after it was left was "frozen" for those 77 s, with its clock
        // still (CX17FXZW #12). The formats were the same, so the attempt went on (see FormatAttempts#onTracks). Not a sample that was
        // due in time and ran late, the main thread held up: the player went on playing meanwhile. MGVXCBXR #2 had no sample for 6.6 s
        // while its clock ran and its picture stood, taken for a stop and so for no freeze.
        boolean isTickGap = elapsedMs > MAX_TICK_GAP_MS && !isLateTick(sample, elapsedMs);
        boolean wasPlaying = mLastTickMs >= 0 && mLastPositionMs >= 0 && !isTickGap;

        if (isTickGap) {
            mFrozenMs = 0;
            mInputStillMs = 0;
            mClockStillMs = 0;
            mPictureStillMs = 0;
        }

        // A long one that got its own stall failure (the long buffering's) isn't reported again (0A4V80D1 #2, see
        // FormatAttempts#onStallFailure). The count is of the last minutes played (see STALLS_WINDOW_MS).
        if (sample.recentStalls >= STALLS && sample.recentStallMs >= STALLS_MIN_MS || sample.longestUnfailedStallMs >= LONG_STALL_MS) {
            report(result, KIND_STALLS);
        }

        if (!mIsStartMeasured) {
            addStartAudioClock(sample);
        }

        if (!sample.isPlaying) {
            if (sample.isPaused && wasPlaying) {
                checkFreezeAtPause(sample, elapsedMs, result);
            }

            // Paused or buffering: the time between ticks isn't playing time
            mLastTickMs = sample.nowMs;
            mLastPositionMs = -1;
            mFrozenMs = 0;
            mInputStillMs = 0;
            mClockStillMs = 0;
            mPictureStillMs = 0;
            endCrawl();
            return result;
        }

        if (wasPlaying) {
            mPlayedMs += elapsedMs;

            // Back with no seek since the last sample: the audio sink took samples from before the position as a discontinuity, and the
            // picture waits there for the clock (KR3PR5X5 #2: sent to 23:56.5, it played from there, then 23:50.4 half a second later)
            long backMs = mLastPositionMs - sample.positionMs;

            if (backMs >= CLOCK_BACK_MIN_MS && mSeekMs < mLastTickMs && !sample.isLive) {
                mClockBackMs = Math.max(mClockBackMs, backMs);
            }
        }

        // A live stream's position in its window moves with the window as much as with the playing: its crawl isn't told by it
        if (wasPlaying && !sample.isLive) {
            checkCrawl(sample, elapsedMs, result);
        } else {
            endCrawl();
        }

        if (!mIsStartMeasured && sample.hasVideo && sample.renderedFrames >= 0 && sample.droppedFrames >= 0) {
            mLastFrames = new long[]{sample.renderedFrames, sample.droppedFrames, sample.droppedToKeyframes};
        }

        if (sample.hasVideo && sample.renderedFrames >= 0 && mPlayedMs <= START_MS && mStartTrail.size() < MAX_START_TRAIL) {
            mStartTrail.add(toTrailRow(mPlayedMs, sample));
        }

        if (sample.hasVideo && sample.renderedFrames >= 0 && isResuming(sample.nowMs) && mResumeTrail.size() < MAX_START_TRAIL) {
            mResumeTrail.add(toTrailRow(Math.max(0, sample.nowMs - mResumedAtMs), sample));
        }

        // The decoder's count of frames shown went up since the sample before: a picture is shown, whatever the format tried says
        // of its first frame (see Sample#isVideoRendered, which is the attempt's: with none tracked it stays false). KWBGDHPX #89:
        // 146 frames shown and none dropped 7 s into a play, reported as no video.
        boolean isRendering = mLastRendered >= 0 && sample.renderedFrames > mLastRendered;

        if (sample.hasVideo && !sample.isVideoRendered && wasPlaying && isRendering) {
            mNoFrameMs = 0;
        } else if (sample.hasVideo && !sample.isVideoRendered && wasPlaying) {
            mNoFrameMs += elapsedMs;

            if (mNoFrameMs >= NO_VIDEO_MS) {
                report(result, KIND_NO_VIDEO);
            }
        }

        // A video format played with no surface, the player's screen in front: nothing shows it, and the rules above, which need a
        // surface, see nothing. 7ZBXTZ05: 6XaouLDdijk played 2m28s with sound and no picture (and in MGVXCBXR before), unrecorded.
        if (sample.hasVideoFormat && !sample.hasSurface && sample.isViewInFront && wasPlaying) {
            mNoSurfaceMs += elapsedMs;

            if (mNoSurfaceMs >= NO_VIDEO_MS) {
                report(result, KIND_NO_VIDEO);
            }
        } else {
            mNoSurfaceMs = 0;
        }

        // At or past the video's end: its picture stays on its last frame while the audio, longer, plays on. MZX5291X #150: 0:28.5 of a
        // 0:21.7 video, reported frozen, its AVC 720p24 marked failed.
        boolean isPastEnd = sample.durationMs > 0 && sample.positionMs >= sample.durationMs - END_SLACK_MS;

        if (sample.hasVideo && sample.isVideoRendered && sample.renderedFrames >= 0 && wasPlaying && !isPastEnd) {
            boolean hasMoved = sample.positionMs - mLastPositionMs >= elapsedMs / 2;
            boolean isStill = sample.renderedFrames == mLastRendered;
            // Its next frame held for its time while the position moves (see Sample#nextFrameDueInMs): the stream's frame spacing, not
            // a picture that stands still. Not for a clock that stands still: the renderer holds its next frame at the same lead then.
            boolean isFrameDue = sample.nextFrameDueInMs <= 0;
            long frozenMs = mFrozenMs;
            long clockStillMs = mClockStillMs;
            boolean clockStillHadAudio = mClockStillHadAudio;
            boolean isClockStill = !hasMoved && isStill;
            mClockStillHadAudio = isClockStill && (clockStillMs > 0 && mClockStillHadAudio || sample.audioPlayheadMs > 0);
            mFrozenMs = hasMoved && isStill && isFrameDue ? mFrozenMs + elapsedMs : 0;
            mInputStillMs = isStill && sample.inputBuffers >= 0 && sample.inputBuffers == mLastInputBuffers ? mInputStillMs + elapsedMs : 0;
            mLastInputBuffers = sample.inputBuffers;
            mClockStillMs = isClockStill ? mClockStillMs + elapsedMs : 0;
            mPictureStillMs = isStill ? mPictureStillMs + elapsedMs : 0;

            if (isClockStill) {
                if (clockStillMs <= 0 || mClockStillAtMs < 0) {
                    mClockStillDropped = sample.droppedFrames;
                }

                mClockStillAtMs = sample.nowMs;
                mClockStoodMs = mClockStillMs;
            }

            if (mPictureStillMs >= STILL_PICTURE_MS) {
                mPictureStillAtMs = sample.nowMs;
            }
            mLongestFrozenMs = Math.max(mLongestFrozenMs, Math.max(mFrozenMs, mClockStillMs));
            boolean isOfStart = isFreezeOfStart(Math.max(frozenMs, mFrozenMs));

            if (mFrozenMs >= (isOfStart ? getStartStuckMs(sample) : FROZEN_MS)) {
                report(result, KIND_VIDEO_FROZEN);
            } else if (isOfStart && !isStill && frozenMs >= START_FROZEN_MS && !mReported.contains(KIND_VIDEO_FROZEN)) {
                mStartFrozenMs = frozenMs;
                report(result, KIND_START_FROZEN);
                // What it dropped to catch up is this freeze, not frames dropped on top of it
                mFrames.clear();
            } else if (hasMoved && clockStillMs >= START_FROZEN_MS && !clockStillHadAudio && isSwitchWait(sample)) {
                // The clock waited for the audio to start after a format switched in the player, no AudioTrack position yet: the
                // switch's wait, not a freeze. 7FNNYDMQ #1, HYWXH932 #4, 94PWHG3P #1: 2.1 s each, right after the user's pick.
                startCatchUp(sample.nowMs);
            } else if (hasMoved && clockStillMs >= START_FROZEN_MS && isFreezeOfStart(clockStillMs) && !mReported.contains(KIND_VIDEO_FROZEN)) {
                // The clock stood still with the picture, then went on: what it's now late for is dropped from here on
                mStartFrozenMs = clockStillMs;
                mIsStartClockStill = true;
                mIsClockStillWithoutAudio = !clockStillHadAudio;
                report(result, KIND_START_FROZEN);
                startCatchUp(sample.nowMs);
            } else if (!hasMoved && mClockStillMs >= START_STUCK_MS && !mReported.contains(KIND_VIDEO_FROZEN)) {
                // The clock stood still with the picture while it played, and still does: a start freeze is reported only once it
                // goes on (above), so one that never did wasn't (51AQC7FS: 2 frames in 10.4 s after a reload, then on and on)
                mIsClockStuck = true;
                mIsClockStillWithoutAudio = !mClockStillHadAudio;
                report(result, KIND_VIDEO_FROZEN);
            }
        } else {
            // No picture told: whether it stood still isn't known
            mPictureStillMs = 0;
        }

        if (sample.hasVideo && sample.renderedFrames >= 0 && sample.droppedFrames >= 0) {
            if (isHoldReleased) {
                startCatchUp(sample.nowMs);
            }

            checkDrops(sample, result);
        }

        if (sample.hasAudio && !sample.isMuted && (isSilentFromStart(sample) || isLongSilenceOfVideo(sample))) {
            if (mSoundBuffersSilent < 0) {
                mSoundBuffersSilent = sample.soundBuffers;
            }

            report(result, KIND_AUDIO_SILENT);
        } else if (mSoundBuffersSilent >= 0 && mSoundBackMs < 0 && sample.soundBuffers > mSoundBuffersSilent) {
            // A sound was decoded since: the silence reported ended (e.g. a silent intro). Not a seek's: it only empties the count.
            mSoundBackMs = sample.playedMs;
        }

        if (!mIsStartMeasured && mPlayedMs >= START_MS && sample.hasVideo && sample.renderedFrames >= 0 && sample.droppedFrames >= 0) {
            mIsStartMeasured = true;
            mStartFrames = new StartFrames(mVideoId, mPlayedMs, sample.renderedFrames, sample.droppedFrames, sample.droppedToKeyframes,
                    mLongestFrozenMs, getStartAudioClock());
        }

        mLastTickMs = sample.nowMs;
        mLastPositionMs = sample.positionMs;
        mLastRendered = sample.renderedFrames;

        return result;
    }

    private void checkDrops(Sample sample, List<String> result) {
        // A let-go for a hold put off (see #onDropsAtHold): counted again from now
        if (mDropsHoldRearmAtMs >= 0 && sample.nowMs >= mDropsHoldRearmAtMs) {
            countAgainAfterHold(sample.nowMs);
        }

        if (mCatchUpEndMs >= 0) {
            // Till a sample that shows frames and drops none: the ones to come are counted from there. Not one that does neither, its
            // decoder hasn't put out a frame yet: MD8RQZM2 #1, a start resumed at 0:02, showed none and dropped none in its first
            // 571 ms, then dropped 75 of 83 by 1.6 s, counted as frame drops.
            boolean isCaughtUp = mCatchUpDropped >= 0 && sample.droppedFrames <= mCatchUpDropped
                    && sample.renderedFrames > mCatchUpRendered;
            // Past its time, still dropping: still catching up, for a while (see CATCH_UP_MAX_MS)
            boolean isStillDropping = mCatchUpDropped >= 0 && sample.droppedFrames > mCatchUpDropped && sample.nowMs < mCatchUpMaxMs;
            // Nothing put out yet: it decodes from the keyframe to the position, and drops what it's late for once it's there. 769BGYCD
            // #1-#3: the picture turned on 3.8 s into a segment, no frame for 2.0 s, then 34 of 36 and 158 of 170 dropped, and the
            // format was lowered for the rest of the video.
            boolean isYetToShow = mCatchUpDropped >= 0 && sample.droppedFrames == mCatchUpDropped
                    && sample.renderedFrames == mCatchUpRendered && sample.nowMs < mCatchUpMaxMs;
            // Its decoder's first count: no sample before it to tell what it drops now. 88RS45A5 #1: the picture turned on, the first
            // count came 5 ms past the catch-up's time (2 shown, 14 dropped), 67 of 80 dropped half a second later were counted as frame
            // drops, and the format was lowered.
            boolean isFirstCount = mCatchUpDropped < 0 && sample.nowMs < mCatchUpMaxMs;
            boolean isCatchingUp = !isCaughtUp && (sample.nowMs < mCatchUpEndMs || isStillDropping || isYetToShow || isFirstCount);
            mCatchUpDropped = sample.droppedFrames;
            mCatchUpRendered = sample.renderedFrames;
            mCatchUpEndMs = isCatchingUp ? mCatchUpEndMs : -1;
            mFrames.clear();
            long[] row = toFramesRow(sample);
            mFrames.addLast(row);
            mCatchUpEndRow = isCatchingUp ? null : row;
            return;
        }

        long[] last = mFrames.peekLast();

        // The decoder was reset (e.g. the engine restarted, a codec changed): counting starts over, from its catch-up's end. Its new
        // decoder catches up to the position as a seek's does: 671PQG5E #2 dropped 125 of 154 frames in the 2 s after a reset mid-play,
        // reported as frame drops.
        if (last != null && (sample.renderedFrames < last[1] || sample.droppedFrames < last[2])) {
            mFrames.clear();
            startCatchUp(sample.nowMs);
            checkDrops(sample, result);
            return;
        }

        mFrames.addLast(toFramesRow(sample));

        while (mFrames.size() > 1 && sample.nowMs - mFrames.peekFirst()[0] > DROPS_WINDOW_MS) {
            mFrames.removeFirst();
        }

        long[] first = mFrames.peekFirst();
        long dropped = sample.droppedFrames - first[2];
        long rendered = sample.renderedFrames - first[1];

        // A freeze of the start going on: reported as that when it ends
        boolean isFrozen = mFrozenMs >= START_FROZEN_MS && isFreezeOfStart(mFrozenMs);

        // Faster than 1x, once it's known what the screen shows of them: the fix goes by it (see FrameThinning)
        boolean isScreenDue = mSpeed > 1 && sample.newPictures >= 0 && getNewPicturesPerSecond() < 0;

        if (!isFrozen && !isScreenDue && dropped >= DROPS_MIN && dropped >= DROPS_RATIO * (dropped + rendered)) {
            report(result, KIND_FRAME_DROPS);
        }
    }

    /**
     * How long a freeze of the start goes before it's taken for one that doesn't end by itself: START_NO_INPUT_MS when its decoder has
     * taken nothing that long with START_NO_INPUT_BUFFERED_MS loaded, START_STUCK_MS else (a renderer waiting for its next keyframe
     * takes its samples)
     */
    private long getStartStuckMs(Sample sample) {
        return mInputStillMs >= START_NO_INPUT_MS && sample.videoBufferedAheadMs >= START_NO_INPUT_BUFFERED_MS ? START_NO_INPUT_MS
                : START_STUCK_MS;
    }

    /**
     * Paused while the picture stood still and the position went on: the freeze didn't end by itself, the pause ended it. Reported first,
     * as one that ends, or goes on, while it plays is (see #onSample): H5B64KBE 11-21 12:00:57, still 5.2 s at the start and then paused,
     * had none, and a freeze not reported never reaches its fix (see TunnelingFallback).
     */
    private void checkFreezeAtPause(Sample sample, long elapsedMs, List<String> result) {
        // A seek since: not the picture it was
        if (!sample.hasVideo || !sample.isVideoRendered || sample.renderedFrames < 0 || mSeekMs > mLastTickMs) {
            return;
        }

        // Still till the pause, it played on from the sample before. A frame shown since ended it by itself, as one whose picture goes on.
        boolean isStill = sample.renderedFrames == mLastRendered;
        long frozenMs = isStill ? mFrozenMs + Math.min(elapsedMs, Math.max(0, sample.positionMs - mLastPositionMs)) : mFrozenMs;
        boolean isOfStart = isFreezeOfStart(mFrozenMs);
        String kind;

        if (isStill && frozenMs >= (isOfStart ? START_STUCK_MS : FROZEN_MS)) {
            kind = KIND_VIDEO_FROZEN;
        } else if (isOfStart && frozenMs >= START_FROZEN_MS && !mReported.contains(KIND_VIDEO_FROZEN)) {
            kind = KIND_START_FROZEN;
        } else {
            return;
        }

        if (mReported.contains(kind)) {
            return;
        }

        mLongestFrozenMs = Math.max(mLongestFrozenMs, frozenMs);
        mPauseFrozenMs = isStill ? frozenMs : -1;
        report(result, kind);

        if (KIND_START_FROZEN.equals(kind)) {
            mStartFrozenMs = frozenMs;
            // What it dropped while still is this freeze, not frames dropped on top of it
            mFrames.clear();
        }
    }

    /**
     * The position moved less than CRAWL_RATIO of the time played since the sample before, at the playback's speed: the clock crawls.
     * Reported once it did for CRAWL_MS, unless it barely moved with the picture standing still all along: that's a clock that stands
     * still with the picture, which the freeze rules tell (see #onSample). Without a picture shown (no surface, no frame yet) they don't
     * see it at all: MGVXCBXR's 6XaouLDdijk sat 31.7 s at 0:00.0 with no surface, K0FLqPxlooc moved 0.8 s in 18.4 s.<br/>
     * FIX: nor when the frames of that time were shown, which follow the same clock: 151 of a 30 fps video in 5.0 s that "moved" 2.4 s
     * (E4BHS0RP #46, a sample 3 s late), 560 at 60 fps in 9.3 s and 167 at 30 fps in 5.6 s (TSXEVZD3 #17, #20, reloaded for nothing).
     * The one that did crawl showed 12 in 6.0 s (#9).
     */
    private void checkCrawl(Sample sample, long elapsedMs, List<String> result) {
        float speed = mSpeed > 0 ? mSpeed : 1;
        long movedMs = sample.positionMs - mLastPositionMs;
        // Sent elsewhere since the sample before: the position's move isn't the clock's
        boolean isSeek = mSeekMs >= mLastTickMs;

        if (isSeek || elapsedMs <= 0 || movedMs < 0 || movedMs >= elapsedMs * speed * CRAWL_RATIO) {
            endCrawl();
            return;
        }

        if (mCrawlMs == 0) {
            // From the sample before: the frames it had shown are where the crawl's begin
            mCrawlStartRendered = mLastRendered;
            mIsCrawlShown = true;
        }

        mCrawlMs += elapsedMs;
        mCrawlMovedMs += movedMs;
        mIsCrawlShown = mIsCrawlShown && sample.hasVideo && sample.isVideoRendered && sample.renderedFrames >= 0;

        if (mCrawlMs < CRAWL_MS || mReported.contains(KIND_CLOCK_CRAWL)) {
            return;
        }

        long frames = mIsCrawlShown && mCrawlStartRendered >= 0 && sample.renderedFrames >= mCrawlStartRendered
                ? sample.renderedFrames - mCrawlStartRendered : -1;

        if (mIsCrawlShown && frames == 0 && mCrawlMovedMs < mCrawlMs * speed * CRAWL_MIN_RATIO) {
            return;
        }

        if (sample.frameRate > 0 && frames >= mCrawlMs / 1_000d * sample.frameRate * speed * CRAWL_ON_TIME_RATIO) {
            endCrawl();
            return;
        }

        mCrawlFrames = frames;
        report(result, KIND_CLOCK_CRAWL);
    }

    private void endCrawl() {
        mCrawlMs = 0;
        mCrawlMovedMs = 0;
        mCrawlStartRendered = -1;
        mIsCrawlShown = false;
    }

    /**
     * Of the main thread, kept for DROPS_WINDOW_MS (see #getLongestLateMs, #isDropsAtStillOrLate)
     */
    private void addLateSample(Sample sample) {
        if (sample.tickLateMs >= 0) {
            mLateSamples.addLast(new long[]{sample.nowMs, sample.tickLateMs});
        }

        while (!mLateSamples.isEmpty() && sample.nowMs - mLateSamples.peekFirst()[0] > DROPS_WINDOW_MS) {
            mLateSamples.removeFirst();
        }
    }

    /**
     * The sample was due within MAX_TICK_GAP_MS of the one before and ran late, the main thread held: a gap of the sampling, not of the
     * playing (see #onSample). A player stopped meanwhile (e.g. released, then the video opened again) asked for its first sample anew,
     * which isn't late.
     */
    private static boolean isLateTick(Sample sample, long elapsedMs) {
        return sample.tickLateMs >= 0 && sample.tickLateMs <= MAX_LATE_TICK_MS && elapsedMs - sample.tickLateMs <= MAX_TICK_GAP_MS;
    }

    private long[] toFramesRow(Sample sample) {
        return new long[]{sample.nowMs, sample.renderedFrames, sample.droppedFrames, sample.droppedToKeyframes, sample.newPictures,
                mPlayedMs};
    }

    private boolean isFreezeOfStart(long frozenMs) {
        return mPlayedMs - frozenMs < START_MS;
    }

    /**
     * {played, position, rendered, dropped, given to the decoder, dropped to a keyframe, audio timestamp state, audio playhead, audio
     * latency, video buffered ahead, sampled late by}. The last two tell a decoder given nothing for seconds that had nothing to take from
     * one that took nothing, and a gap between rows from a main thread held up: T26RECBZ #1 had no row for 2.1 s while its decoder took
     * no input, and neither could be told.
     */
    private static long[] toTrailRow(long playedMs, Sample sample) {
        return new long[]{playedMs, sample.positionMs, sample.renderedFrames, sample.droppedFrames, sample.inputBuffers,
                sample.droppedToKeyframes, sample.audioTimestampState, sample.audioPlayheadMs, sample.audioLatencyMs,
                sample.videoBufferedAheadMs, sample.tickLateMs};
    }

    private void addStartAudioClock(Sample sample) {
        if (sample.audioTotalHoldReleases < 0) {
            return;
        }

        mStartFramesMismatches.add(sample.audioTotalFramesMismatches);
        mStartClockMismatches.add(sample.audioTotalClockMismatches);
        mStartHoldReleases.add(sample.audioTotalHoldReleases);
        mStartHoldSkips.add(sample.audioTotalHoldSkips);
        mStartTimestampState = sample.audioTimestampState;
        mStartLongestHoldMs = Math.max(mStartLongestHoldMs, sample.audioLongestHoldMs);
    }

    @Nullable
    private StartAudioClock getStartAudioClock() {
        if (!mStartHoldReleases.isKnown()) {
            return null;
        }

        return new StartAudioClock(mStartTimestampState, mStartFramesMismatches.get(), mStartClockMismatches.get(), mStartHoldReleases.get(),
                mStartLongestHoldMs, mStartHoldSkips.isKnown() ? mStartHoldSkips.get() : -1);
    }

    /**
     * It buffers to play (see #onInterrupted): how long is told at its resume (see CATCH_UP_STALL_MS)
     */
    public void onBuffering(long nowMs) {
        if (mBufferingAtMs < 0) {
            mBufferingAtMs = nowMs;
        }

        onInterrupted(RESUMED_BY_BUFFERING);
    }

    /**
     * It stopped playing: one of the RESUMED_BY_ kinds. Till it plays again, the one more likely to have started the audio clock over
     * is kept.
     */
    public void onInterrupted(String cause) {
        if (RESUME_CAUSES.indexOf(cause) > RESUME_CAUSES.indexOf(mInterruption)) {
            mInterruption = cause;
        }
    }

    /**
     * The player was prepared with a source (e.g. the video opened again, a reload): the next sample is its first. The time since the
     * last one, of the player before, isn't this one's. Its frame counters start over too.
     */
    public void onPrepare() {
        mLastTickMs = -1;
        mLastPositionMs = -1;
        mLastRendered = -1;
        mNoFrameMs = 0;
        mNoSurfaceMs = 0;
        mFrozenMs = 0;
        mInputStillMs = 0;
        mLastInputBuffers = -1;
        mClockStillMs = 0;
        mPictureStillMs = 0;
        endCrawl();
        // The seeks and the catch up of the source before. Not when the format tried changes (see #reset): its first sample may come
        // after the start's seek, or after it played.
        mSeekMs = -1;
        mBufferedInPause = false;
        mBufferingAtMs = -1;
        mCatchUpEndMs = -1;
        mCatchUpDropped = -1;
        mCatchUpRendered = -1;
    }

    /**
     * It plays for the first time since the player was prepared: the start (see #getStartTrail). Sent to a position before (e.g. a
     * resume, see VideoStateController#restorePosition), its decoder catches up to it as after a seek's resume (see #onResumed):
     * YHN2G3G9 dropped 124 of 136 frames in the first 0.8 s of a start resumed at 20:20, none after. Not one sent where it was (see
     * #onSeek): it has nothing to catch up on, the frames it drops are ones it couldn't decode in time.
     * <p>
     * The format tried played past its start before (e.g. the video opened again where it was left, the same format): its seconds from
     * here are sampled as a resume's, after RESUMED_BY_PREPARE. H5B64KBE #1 froze 1 s into such a play, 816 s into the format's, and had
     * neither trail.
     *
     * @return whether they are: a sample now is the resume trail's first
     */
    public boolean onStarted(long nowMs) {
        mInterruption = null;
        mBufferingAtMs = -1;
        mBufferedInPause = false;
        endResume();

        if (mSeekMs >= 0) {
            startCatchUp(nowMs);
        }

        if (mPlayedMs <= START_MS) {
            return false;
        }

        mResumedAtMs = nowMs;
        mResumedBy = RESUMED_BY_PREPARE;

        return true;
    }

    /**
     * It plays again since the player was prepared, after a seek, a pause or buffering: the seconds from here are sampled closely,
     * as the start's are (see #getResumeTrail). A sample now is the trail's first.
     */
    public void onResumed(long nowMs) {
        mResumedAtMs = nowMs;
        mResumedBy = mInterruption;
        mInterruption = null;
        mResumeTrail.clear();

        // Its decoder catches up from the new position: what the renderer drops meanwhile isn't frames it can't keep up with. 1440p60
        // VP9 dropped 44 of 76 frames in the 1.35 s after a seek's resume, 12 in the 47 s before. So does one that buffered while
        // paused: its renderers weren't ready, and start again from where they are. FC57NGEA #1: 74 frames dropped in the 0.5 s after
        // a 2 s pause with buffering in it, 14 in the 5847 rendered before; reported, and a second such report lowers the format. And
        // one after a long stall (see CATCH_UP_STALL_MS).
        if (mSeekMs >= 0 && nowMs - mSeekMs <= SEEK_RESUME_MS || mBufferedInPause
                || mBufferingAtMs >= 0 && nowMs - mBufferingAtMs >= CATCH_UP_STALL_MS) {
            startCatchUp(nowMs);
        }

        mBufferedInPause = false;
        mBufferingAtMs = -1;
    }

    /**
     * It buffers while paused: its renderers aren't ready, and its resume is a catch-up (see #onResumed)
     */
    public void onBufferingInPause() {
        mBufferedInPause = true;
    }

    /**
     * The audio clock stopped waiting on a timestamp that didn't advance since the sample before (see
     * AudioTrackPositionTracker#MAX_TIMESTAMP_HOLD_US): the position jumped by the time it waited, and the picture drops what it's late
     * for to catch up, as after a seek (see #startCatchUp). 5DATRWDH #1, #2: a SHIELD's 4K60 start and a resume each held 496 ms, then
     * dropped 36 and 33 frames within the second, reported as frame drops; its 4K60 had played 67 times with none. The counts are of the
     * player's AudioTracks: a new player's start over.
     */
    private boolean isHoldReleased(Sample sample) {
        if (sample.audioTotalHoldReleases < 0) {
            return false;
        }

        boolean isReleased = mLastHoldReleases >= 0 && sample.audioTotalHoldReleases > mLastHoldReleases;
        mLastHoldReleases = sample.audioTotalHoldReleases;

        return isReleased;
    }

    private void startCatchUp(long nowMs) {
        mCatchUpEndMs = nowMs + CATCH_UP_MS;
        mCatchUpMaxMs = nowMs + CATCH_UP_MAX_MS;
        mCatchUpDropped = -1;
        mCatchUpRendered = -1;
    }

    /**
     * Sent elsewhere (a seek of any kind): it stopped playing for it (see #onInterrupted), and the drops of its resume are its decoder
     * catching up (see #onResumed). Not sent to where it was: ExoPlayer does nothing for that (see ExoPlayerImplInternal#seekToInternal),
     * and VideoStateController#restorePosition makes one to 0:00 at the start of every video over 6 min with no position saved. Those
     * starts' first-second drops were let go as a catch-up, the same of a 0:40 video, with no seek, were reported (EY23XNK9 #1).
     *
     * @param fromMs where it was, -1 when unknown
     * @param toMs where it's sent
     */
    public void onSeek(long nowMs, long fromMs, long toMs) {
        if (fromMs >= 0 && fromMs == toMs) {
            return;
        }

        onInterrupted(RESUMED_BY_SEEK);
        mSeekMs = nowMs;
    }

    /**
     * The clock stood still with the picture while it played, within the drops' window: the device held (its main thread, or all of it),
     * not the decoder, and the drops are its catch-up after. CQ4YADYT #1: the position stood still for 0.5 s, then 0.9 s with a sample
     * 422 ms late, 31 frames were dropped catching up, and the video was lowered to the display's size with a 5.2 s engine restart.
     */
    public boolean isDropsAfterStillClock(long nowMs) {
        return mClockStillAtMs >= 0 && nowMs - mClockStillAtMs <= DROPS_WINDOW_MS;
    }

    /**
     * Within the drops' window (see #getDropsWindow), a sample came HOLD_LATE_MS late or more (the main thread was held), the picture
     * stood still STILL_PICTURE_MS or more, or the clock stood still with it (see #isDropsAfterStillClock): the drops are the device's
     * catch-up after it held, not the decoder's (see ExoPlayerController#recordHealthFailure). A82ZMX0Z #9-#12, MGVXCBXR #2-#3 and the
     * Proeletronic box's start drops went to FrameDropCodecs as the codec's.
     */
    public boolean isDropsAtStillOrLate(long nowMs) {
        return isDropsAtStillOrLate(nowMs, 0);
    }

    /**
     * @param framesPerSecond the video's, at the playback's speed: the drops are weighed against how long the hold was with it (see
     *                        #isMoreThanHold), 0 or less when unknown
     */
    public boolean isDropsAtStillOrLate(long nowMs, float framesPerSecond) {
        long fromMs = nowMs - getDropsWindowMs(nowMs);
        long dropped = getDroppedInWindow();

        for (long[] late : mLateSamples) {
            if (late[0] >= fromMs && late[1] >= HOLD_LATE_MS && !isDropsBefore(late[0])
                    && !isMoreThanHold(dropped, late[1], framesPerSecond)) {
                return true;
            }
        }

        // A still picture with the renderer skipping to a keyframe again and again is a decoder too slow for the format, not a hold: it
        // falls behind, skips, and shows nothing till the next keyframe each time. A hold is caught up with one skip.
        boolean isPictureStillAtHold = mPictureStillAtMs >= 0 && mPictureStillAtMs >= fromMs && !isDropsRepeatedSkips()
                && !isDropsBefore(mPictureStillAtMs);

        if (isPictureStillAtHold) {
            return true;
        }

        // Since the clock stood, not in the window alone: it begins where a catch-up ended. 66RYAMN4 #1: 181 of 209 frames dropped in the
        // 5.8 s after a stand of 0.5 s at the start, 35 of them in the window, let go as the stand's; the format it couldn't play was
        // lowered 22 s and 650 frames later.
        long[] last = mFrames.peekLast();
        long droppedSince = last != null && mClockStillDropped >= 0 ? Math.max(dropped, last[2] - mClockStillDropped) : dropped;

        return isDropsAfterStillClock(nowMs) && !isDropsBefore(mClockStillAtMs)
                && !isMoreThanHold(droppedSince, mClockStoodMs, framesPerSecond);
    }

    /**
     * The frames dropped in the window (see #getDropsWindow)
     */
    public long getDroppedInWindow() {
        long[] first = mFrames.peekFirst();
        long[] last = mFrames.peekLast();

        return first != null && last != null ? last[2] - first[2] : 0;
    }

    /**
     * More frames were dropped than a hold this long can have made late, with HOLD_CATCH_UP_MS to catch up: they went on after it, and
     * are the decoder's own. False when the video's rate isn't known.
     */
    public static boolean isMoreThanHold(long dropped, long holdMs, float framesPerSecond) {
        return framesPerSecond > 0 && dropped > (Math.max(0, holdMs) + HOLD_CATCH_UP_MS) * framesPerSecond / 1_000;
    }

    /**
     * The window's samples before the time dropped enough to be reported on their own (see DROPS_MIN, DROPS_RATIO): drops that went on
     * before a hold there, not its catch-up. 0PH4WF62 #3: AV1 1080p60 at 2x dropped 572 of 763 frames over 5.3 s at a steady rate, then a
     * sample ran 1079 ms late, and the window was let go as the hold's.
     */
    public boolean isDropsBefore(long atMs) {
        long[] first = mFrames.peekFirst();
        long[] before = null;

        for (long[] row : mFrames) {
            if (row[0] >= atMs) {
                break;
            }

            before = row;
        }

        if (first == null || before == null || before == first) {
            return false;
        }

        long dropped = before[2] - first[2];
        long rendered = before[1] - first[1];

        return dropped >= DROPS_MIN && dropped >= DROPS_RATIO * (dropped + rendered);
    }

    /**
     * The frames dropped in the window (see #getDropsWindow) went with two drops up to a keyframe or more (see #isDropsOneSkip)
     */
    private boolean isDropsRepeatedSkips() {
        long[] first = mFrames.peekFirst();
        long[] last = mFrames.peekLast();

        return first != null && last != null && first[3] >= 0 && last[3] - first[3] >= 2;
    }

    /**
     * How far back the drops' window goes (see #getDropsWindow): from its first sample, DROPS_WINDOW_MS when it has none
     */
    public long getDropsWindowMs(long nowMs) {
        long[] first = mFrames.peekFirst();

        return first != null ? Math.max(0, nowMs - first[0]) : DROPS_WINDOW_MS;
    }

    /**
     * Of the samples in the last DROPS_WINDOW_MS, how late the latest of them to run was (the main thread held): -1 when none told. A
     * late sample is a gap in the trails and the drops' window, not a player that stopped (MGVXCBXR #1-#3: 16 s, 6.6 s and 4 s without
     * a row, no surface or no sample, couldn't be told apart).
     */
    public long getLongestLateMs(long nowMs) {
        long result = -1;

        for (long[] late : mLateSamples) {
            if (nowMs - late[0] <= DROPS_WINDOW_MS) {
                result = Math.max(result, late[1]);
            }
        }

        return result;
    }

    /**
     * Of the crawl just reported (see KIND_CLOCK_CRAWL): the time it played crawling, and how far the position moved in it
     */
    public long getCrawlMs() {
        return mCrawlMs;
    }

    public long getCrawlMovedMs() {
        return mCrawlMovedMs;
    }

    /**
     * Of the crawl just reported: the frames shown in it, -1 when unknown (e.g. no picture shown all along)
     */
    public long getCrawlFrames() {
        return mCrawlFrames;
    }

    /**
     * The crawl just reported had a picture shown all along: else no surface, or no frame of it yet
     */
    public boolean isCrawlShown() {
        return mIsCrawlShown;
    }

    /**
     * Frame drops reported were let go for a hold of the device in their window (see ExoPlayerController#isDropsAtHold): counted again
     * from now, the hold behind, and reported again if they go on, once for the format tried. 6XHEW4RN #1: a 2.56 s hold, then AVC
     * 1080p50 at 1.5x dropped 50 frames in 2 s; let go as the hold's, no drops of that format would have been reported again.
     */
    public void onDropsAtHold(long nowMs) {
        // Not more than once a window: another let-go sooner is put off till then (see #checkDrops), not dropped. Once a format before,
        // QERERR7C #1-#2: let go twice 1.1 s apart for the start's catch-up after a hold, and the 45,214 frames AV1 1440p dropped at
        // 2x after it, 72% of them, were never reported.
        if (mDropsAtHoldAtMs >= 0 && nowMs - mDropsAtHoldAtMs < DROPS_WINDOW_MS) {
            mDropsHoldRearmAtMs = mDropsAtHoldAtMs + DROPS_WINDOW_MS;
            return;
        }

        countAgainAfterHold(nowMs);
    }

    private void countAgainAfterHold(long nowMs) {
        mDropsAtHoldAtMs = nowMs;
        mDropsHoldRearmAtMs = -1;
        mReported.remove(KIND_FRAME_DROPS);
        mFrames.clear();
    }

    /**
     * Frame drops reported got no fix (e.g. the first video of its kind, see ErrorFixerController#onHealthFailure): counted again
     * from now, once for the format tried, and reported again if they go on (see #isDropsReportedAgain). A kind is reported once a
     * format, so drops left alone went on to the video's end with nothing more said or done: VW3JXSR4 #1 (160 more in 7.7 s),
     * 28DKREDG #1 (3067 in 48 s), 0MN3HFCF #1 (205 of 761 in 10 s till the user changed the format by hand).
     */
    public void onDropsUnfixed() {
        onDropsUnfixed(-1, false);
    }

    /**
     * @param nowMs -1 when not known
     * @param isOneSkip they were one skip to a keyframe (see #isDropsOneSkip), another moment's than the last report's: drops that go
     *                  on after it are still to be told, however many reports came before
     */
    public void onDropsUnfixed(long nowMs, boolean isOneSkip) {
        boolean isAnotherMoment = isOneSkip && getDropsAgainMs(nowMs) > DROPS_AGAIN_MS;

        if (mDropsUnfixedRetries >= MAX_DROPS_UNFIXED_RETRIES && !isAnotherMoment) {
            return;
        }

        mDropsUnfixedAtMs = nowMs;
        mDropsUnfixedRetries = isAnotherMoment ? MAX_DROPS_UNFIXED_RETRIES : mDropsUnfixedRetries + 1;
        mReported.remove(KIND_FRAME_DROPS);
        mFrames.clear();
    }

    /**
     * Fewer of the frames are decoded from now on for the drops (see FrameThinning): counted again once the decoder has caught up, and
     * reported again if they go on
     */
    public void onFramesThinned(long nowMs) {
        mDropsUnfixedRetries = 0;
        mReported.remove(KIND_FRAME_DROPS);
        mFrames.clear();
        startCatchUp(nowMs);
    }

    /**
     * The drops' window (see #getDropsWindow) has this many frames dropped or more, and this share of its frames
     */
    public boolean isDropping(int minFrames, double minRatio) {
        long[] first = mFrames.peekFirst();
        long[] last = mFrames.peekLast();

        if (first == null || last == null) {
            return false;
        }

        long dropped = last[2] - first[2];
        long rendered = last[1] - first[1];

        return dropped >= minFrames && dropped >= minRatio * (dropped + rendered);
    }

    /**
     * The new pictures the screen gets a second, as it goes on in the drops' window (see #getDropsWindow), of the time played: what the
     * user sees of the drops. The middle one of its samples' (the better of two), not their average: held once for 0.45 s, a Fire TV
     * Stick 4K that shows 60 fell under 50 over 2 s, and went on with 60.
     *
     * @return -1 when unknown, or the window is shorter than NEW_PICTURES_MS
     */
    public float getNewPicturesPerSecond() {
        long[] first = mFrames.peekFirst();
        long[] last = mFrames.peekLast();

        if (first == null || last == null || last[5] - first[5] < NEW_PICTURES_MS) {
            return -1;
        }

        List<Float> rates = new ArrayList<>();
        long[] from = first;

        for (long[] row : mFrames) {
            if (from[4] < 0 || row[4] < from[4]) {
                return -1;
            }

            if (row[5] - from[5] >= NEW_PICTURES_STRETCH_MS) {
                rates.add((row[4] - from[4]) * 1_000f / (row[5] - from[5]));
                from = row;
            }
        }

        if (rates.size() < 2) {
            return -1;
        }

        Collections.sort(rates);

        return rates.get(rates.size() / 2);
    }

    /**
     * The frame drops are reported again after a report that got no fix (see #onDropsUnfixed): they went on in the same play
     */
    public boolean isDropsReportedAgain() {
        return mDropsUnfixedRetries > 0;
    }

    /**
     * How long after the last report with no fix (see DROPS_AGAIN_MS), -1 for none or not known
     */
    public long getDropsAgainMs(long nowMs) {
        return mDropsUnfixedRetries > 0 && mDropsUnfixedAtMs >= 0 && nowMs >= 0 ? Math.max(0, nowMs - mDropsUnfixedAtMs) : -1;
    }

    /**
     * The decoder of the picture just reported frozen was flushed (see ErrorFixerController#applyDecoderFlush): a freeze from now on is
     * reported again, once more for the format tried, counted from here. The flush's seek keeps the format, and a freeze is reported
     * once a format: a decoder that stood again after it got nothing more, said or done (see
     * ErrorFixerController#applyFlushedDecoderRestart).
     */
    public void onDecoderFlushed() {
        mReported.remove(KIND_VIDEO_FROZEN);
        mFrozenMs = 0;
        mInputStillMs = 0;
    }

    /**
     * The app switched a format in the player that plays (e.g. a lowering, or the user's pick in the player). A video one's decoder
     * catches up to the position, as after a seek (see #startCatchUp), from the next sample: MRPMC1GV #3 dropped 54 of 80 frames in the
     * 1.1 s after a switch to 720p60, reported as frame drops. Either one's audio clock waits for its track to start (see isSwitchWait).
     *
     * @param isVideo a video format's
     */
    public void onFormatSwitched(boolean isVideo) {
        mIsSwitchCatchUpDue |= isVideo;
        mIsSwitchDue = true;
        mIsSwitchAttemptDue = true;
    }

    /**
     * A format was switched in the player within START_MS (see #onFormatSwitched): its audio clock starts over
     */
    private boolean isSwitchWait(Sample sample) {
        return mSwitchedAtMs >= 0 && sample.nowMs - mSwitchedAtMs <= START_MS && Helpers.equals(sample.videoId, mSwitchedVideoId);
    }

    /**
     * The drops reported are of the start: the window of the drops covers about all it played (see #getDropsWindowMs), from its first
     * frames on
     */
    public boolean isDropsOfStart(long nowMs) {
        // Less the time the window's first sample ran late: the main thread held before it, and the window began that much later into
        // the play. M9VD87Y0 #2: a 527 ms hold made the first sample 710 ms late, 1201 ms into the play, and the drops after it weren't
        // the start's.
        return mPlayedMs - getDropsWindowMs(nowMs) - getDropsWindowLateMs() <= START_TICK_MS * 2;
    }

    /**
     * How late the first sample of the drops' window ran (see #getDropsWindow), the main thread held before it: the hold ended in the
     * time before the window, which its drops may be the catch-up of. 0 when it ran in time, or it isn't known.
     */
    public long getDropsWindowLateMs() {
        long[] first = mFrames.peekFirst();

        if (first == null) {
            return 0;
        }

        for (long[] late : mLateSamples) {
            if (late[0] == first[0]) {
                return Math.max(0, late[1]);
            }
        }

        return 0;
    }

    /**
     * The playback's speed changed: its decoder decodes another number of frames a second from now on, and its drops are of another kind
     * (see FrameDropCodecs). They're reported again, counted from here. FBHSKBXY #1: reported at 2.05x, then 26,998 frames dropped over
     * 41 min at 2.15x with no report, and so no fix.
     * <p>
     * Changed while it plays, the decoder catches up to the new pace first, as after a seek: a Fire TV Stick 4K (AFTKRT) dropped 40-114
     * frames in the 2-3 s after each change from 1x to 2x, then 0-4 a second of the 120. Taken for the codec's (94 of 300 in one
     * sample), VP9 1080p120 was kept as dropping there for 30 days, and the next change to 2x on VP9 left it for another format.
     *
     * @return whether it's another speed than the one told before (e.g. not a change of the pitch alone)
     */
    public boolean onSpeedChanged(float speed) {
        if (speed == mSpeed) {
            return false;
        }

        mSpeed = speed;
        mReported.remove(KIND_FRAME_DROPS);
        // The drops before were at the speed before
        mFrames.clear();

        // From the next sample, as a switched format's (see #onSample). Set as a video starts, there's nothing to catch up on: its drops
        // are the codec's.
        mIsSwitchCatchUpDue |= mPlayedMs > 0;
        // Before the first tick of it too
        mIsSpeedChangedInPlay |= mIsPlaying || mPlayedMs > 0;

        return true;
    }

    /**
     * The speed changed since the format tried began to play: its start's frames are of two speeds, with the catch-up after the change
     * (see #onSpeedChanged) in them. Not told by the time since the change: a pause in the start makes it longer than the start played.
     */
    public boolean isSpeedChangedInPlay() {
        return mIsSpeedChangedInPlay;
    }

    private boolean isResuming(long nowMs) {
        return mResumedAtMs >= 0 && nowMs - mResumedAtMs <= START_MS;
    }

    /**
     * Till the next sample
     */
    public long getTickMs() {
        // Paused in it (for hours maybe) there's nothing to watch closely
        return (mPlayedMs < START_MS || isResuming(mLastTickMs)) && (mIsPlaying || mPlayedMs == 0) ? START_TICK_MS : TICK_MS;
    }

    /**
     * How long the freeze just reported as KIND_START_FROZEN was
     */
    public long getStartFrozenMs() {
        return mStartFrozenMs;
    }

    /**
     * The freeze just reported as KIND_START_FROZEN had the position stand still too: the clock's, not the renderer's
     */
    public boolean isStartClockStill() {
        return mIsStartClockStill;
    }

    /**
     * The clock's freeze just reported (see #isStartClockStill, #isClockStuck) had no AudioTrack position past 0 while it stood still: its
     * audio hadn't started
     */
    public boolean isClockStillWithoutAudio() {
        return mIsClockStillWithoutAudio;
    }

    /**
     * The freeze reported as KIND_VIDEO_FROZEN is the position's too, standing still while it plays: the clock's (e.g. the audio's
     * timestamp), not the video stream's
     */
    public boolean isClockStuck() {
        return mIsClockStuck;
    }

    /**
     * How long the position and the frames have stood still while it plays
     */
    public long getClockStillMs() {
        return mClockStillMs;
    }

    /**
     * Each sample of the start, oldest first: {played, position, rendered, dropped, given to the decoder, dropped to a keyframe, audio
     * timestamp state, audio playhead, audio latency, video buffered ahead, sampled late by} (see Sample). Empty past it: it doesn't tell
     * about what happens later.
     */
    public List<long[]> getStartTrail() {
        return mPlayedMs <= START_MS ? mStartTrail : new ArrayList<>();
    }

    /**
     * The samples the frame drops were counted over (see DROPS_WINDOW_MS), oldest first: {ms before now, rendered, dropped, dropped to
     * a keyframe}
     */
    public List<long[]> getDropsWindow(long nowMs) {
        List<long[]> result = new ArrayList<>();

        for (long[] row : mFrames) {
            result.add(new long[]{nowMs - row[0], row[1], row[2], row[3]});
        }

        return result;
    }

    /**
     * The frames dropped in the window (see #getDropsWindow) went with one drop up to a keyframe: the renderer was late by more than half
     * a second once and skipped to the next keyframe (see MediaCodecVideoRenderer#shouldDropBuffersToKeyframe), a jump in the picture,
     * not drops that go on (PQTQ5DCK: 102 of 5570 frames, one such skip).<br/>
     * Not when the samples around the skip's dropped enough to be reported without it (see DROPS_MIN, DROPS_RATIO): those went on, and
     * the skip is one more of them. 6QD5CYSK #1, ZKVH81BK #1: AVC 1080p60 on a 720p TV dropped 20-58 frames in each half second from its
     * first (185 of 304, then 166 of 218), the tenth sample had a skip, and read as one skip it got no fix: 3420 dropped in 13 min, and
     * the next one left after 37 s. The same format with no skip in its window was lowered to the display's size at once (5V8MA9ZF #2).
     */
    public boolean isDropsOneSkip() {
        long[] first = mFrames.peekFirst();
        long[] last = mFrames.peekLast();

        if (first == null || last == null || first[3] < 0 || last[3] - first[3] != 1) {
            return false;
        }

        // A window of the skip's sample alone (two rows) says nothing of the samples around it: not one skip. 0PH4WF62 #1: AV1 1440p60
        // at 2x, 228 dropped in the 2 s of a window that began at a speed change, read as one skip, and 28,007 dropped in the next 6 min
        // with no fix.
        if (mFrames.size() < 3) {
            return false;
        }

        // Of the sample the skip came in: its frames are the skip's, however many
        long skipDropped = 0;
        long skipRendered = 0;
        long[] before = null;

        for (long[] row : mFrames) {
            if (before != null && row[3] > before[3]) {
                skipDropped = row[2] - before[2];
                skipRendered = row[1] - before[1];
                break;
            }

            before = row;
        }

        long dropped = last[2] - first[2] - skipDropped;
        long rendered = last[1] - first[1] - skipRendered;

        return dropped < DROPS_MIN || dropped < DROPS_RATIO * (dropped + rendered);
    }

    /**
     * The frames dropped in the window (see #getDropsWindow) were counted from where a catch-up ended: a start's or a resume's decoder
     * catching up to its position (see #onStarted, #onResumed), or a start's after its clock stood still. They went on past it.
     */
    public boolean isDropsAfterCatchUp() {
        long[] first = mFrames.peekFirst();

        return first != null && first == mCatchUpEndRow;
    }

    /**
     * The farthest the position went back between two samples while it played, with no seek between them, since the format was tried:
     * its audio clock started over from earlier media. 0 for none.
     */
    public long getClockBackMs() {
        return mClockBackMs;
    }

    /**
     * Of the freeze just reported as KIND_START_FROZEN or KIND_VIDEO_FROZEN: how long the picture had stood still when a pause ended it,
     * -1 when it wasn't a pause
     */
    public long getPauseFrozenMs() {
        return mPauseFrozenMs;
    }

    /**
     * Of the freeze just reported as the kind: how long the picture or the position had stood still
     */
    public long getFreezeMs(String kind) {
        return KIND_START_FROZEN.equals(kind) ? mStartFrozenMs : Math.max(Math.max(mFrozenMs, mClockStillMs), mPauseFrozenMs);
    }

    /**
     * Each sample of the seconds since it last played again after a seek, a pause or buffering (see #onResumed), oldest first, as the
     * start's (see #getStartTrail) but its first is the time since then. Empty past them.
     */
    public List<long[]> getResumeTrail() {
        return isResuming(mLastTickMs) ? mResumeTrail : new ArrayList<>();
    }

    /**
     * What it last played again after (see #getResumeTrail): one of the RESUMED_BY_ kinds, null when unknown
     */
    @Nullable
    public String getResumedBy() {
        return mResumedBy;
    }

    /**
     * The format tried ends before its start has played (e.g. the user left): what it played of it, once. Null when nothing of it
     * played, or its start was measured.
     */
    @Nullable
    public StartFrames endStart() {
        if (mIsStartMeasured || mPlayedMs <= 0 || mLastFrames == null) {
            return null;
        }

        mIsStartMeasured = true;

        return new StartFrames(mVideoId, mPlayedMs, mLastFrames[0], mLastFrames[1], mLastFrames[2], mLongestFrozenMs, getStartAudioClock());
    }

    /**
     * Once per format tried that was reported silent (see KIND_AUDIO_SILENT), when its sound came back: how long it had played then.
     * -1 till then, and after it was taken.
     */
    public long takeSoundBackMs() {
        if (mSoundBackMs < 0 || mIsSoundBackTaken) {
            return -1;
        }

        mIsSoundBackTaken = true;

        return mSoundBackMs;
    }

    /**
     * Once per format tried, when its start has played or the one before ended in its own: null till then
     */
    @Nullable
    public StartFrames takeStartFrames() {
        StartFrames result = mStartFrames;
        mStartFrames = null;

        return result;
    }

    private void report(List<String> result, String kind) {
        if (mReported.add(kind)) {
            result.add(kind);
        }
    }

    private void reset(long attempt) {
        mAttempt = attempt;
        mReported.clear();
        mDropsAtHoldAtMs = -1;
        mDropsHoldRearmAtMs = -1;
        mDropsUnfixedRetries = 0;
        mDropsUnfixedAtMs = -1;
        mClockStillAtMs = -1;
        mClockStoodMs = 0;
        mClockStillDropped = -1;
        mPictureStillAtMs = -1;
        mPictureStillMs = 0;
        endCrawl();
        mCrawlFrames = -1;
        mLastTickMs = -1;
        mLastPositionMs = -1;
        mLastRendered = -1;
        mNoFrameMs = 0;
        mNoSurfaceMs = 0;
        mFrozenMs = 0;
        mInputStillMs = 0;
        mLastInputBuffers = -1;
        mClockStillMs = 0;
        mClockBackMs = 0;
        mIsStartClockStill = false;
        mClockStillHadAudio = false;
        mIsClockStillWithoutAudio = false;
        mIsClockStuck = false;
        mFrames.clear();
        mCatchUpEndRow = null;
        mPlayedMs = 0;
        mIsSpeedChangedInPlay = false;
        mSoundBuffersSilent = -1;
        mSoundBackMs = -1;
        mIsSoundBackTaken = false;
        mLongestFrozenMs = 0;
        mStartFrozenMs = 0;
        mStartTrail.clear();
        mIsStartMeasured = false;
        mStartFrames = null;
        mLastFrames = null;
        mStartFramesMismatches.reset();
        mStartClockMismatches.reset();
        mStartHoldReleases.reset();
        mStartHoldSkips.reset();
        mStartTimestampState = -1;
        mStartLongestHoldMs = -1;
        // Of the player's clock, not of a format: another one switched to (e.g. another quality) goes on with it
    }

    private void endResume() {
        mResumedAtMs = -1;
        mResumedBy = null;
        mResumeTrail.clear();
    }
}
