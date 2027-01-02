package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Build.VERSION;
import android.os.SystemClock;
import android.view.Surface;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.video.VideoFrameRateHint;
import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.PlaybackParameters;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.StartPlaybackCheck;
import com.google.android.exoplayer2.Timeline;
import com.google.android.exoplayer2.analytics.AnalyticsListener;
import com.google.android.exoplayer2.audio.AudioClockInfo;
import com.google.android.exoplayer2.decoder.DecoderCounters;
import com.google.android.exoplayer2.source.MediaSourceEventListener.LoadEventInfo;
import com.google.android.exoplayer2.source.MediaSourceEventListener.MediaLoadData;
import com.google.android.exoplayer2.source.MediaSource;
import com.google.android.exoplayer2.source.MergingMediaSource;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.source.dash.DashMediaSource;
import com.google.android.exoplayer2.text.Subtitle;
import com.google.android.exoplayer2.source.sabr.DefaultSabrChunkSource;
import com.google.android.exoplayer2.source.sabr.SabrInitParts;
import com.google.android.exoplayer2.source.sabr.SabrMediaSource;
import com.google.android.exoplayer2.source.sabr.SabrSegmentTimes;
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifest;
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifestParser;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrProtocolError;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.trackselection.TrackSelection;
import com.google.android.exoplayer2.trackselection.TrackSelectionArray;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.BuildConfig;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.LiveEdge;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AudioTracksSinceBoot;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Connections;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DecoderTypes;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DeviceCapabilities;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.HeapContents;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.InitResends;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LastState;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadErrors;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.MainThreadHolds;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackHealth;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackSpeed;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackThreadHolds;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SurfaceChanges;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerCommands;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.RendererWaits;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SilenceDetector;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Plays;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SilentVideos;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.StartClock;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SubtitleLoads;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SoundCodecs;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoDecoderState;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.ExoMediaSourceFactory;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.errors.LiveSegmentsGone;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.errors.TrackErrorFixer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.AudioKeepAlive;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.CensoredWords.Range;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameDropCodecs;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameThinning;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameRateMeter;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameStepper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.HlsMergeTimes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.KeyframeResume;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.RangeMuter;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SentenceSubtitles;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.StartBuffer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TunneledKinds;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.selector.RestoreTrackSelector;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.TunnelingFallback;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.VolumeBooster;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.DisplayLimit;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.QualityBadges;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackInfoFormatter2;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.VideoTrack;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.ExoUtils;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.DebugInfoMediaCodecVideoRenderer;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;

public class ExoPlayerController implements Player.EventListener {
    private static final String TAG = ExoPlayerController.class.getSimpleName();
    /**
     * A main-thread hold this long in the window of frame drops: they're the device's catch-up after it (see #isDropsAtHold). The
     * Proeletronic box's start drops each came with a 0.5-1.1 s hold.
     */
    private static final long DROPS_HOLD_MS = 500;
    /**
     * Before the drops' window of a start, a hold this long before it counts too (see #isDropsAtHold)
     */
    private static final long START_HOLD_LOOKBACK_MS = 1_000;
    /**
     * A playback-thread hold this long in the window of frame drops: the renderers stood, and the drops are their catch-up (see
     * #isDropsAtHold). MJVAAQGF #3: 466 ms, 31 of 42 drops in the window's last 0.5 s. Below the main thread's DROPS_HOLD_MS: the
     * renderers feed the decoder on it, so a hold there makes the frames late directly.
     */
    private static final long DROPS_PLAYBACK_HOLD_MS = 400;
    /**
     * Of a freeze's report, the playback thread's holds from this long before the picture stood still too: what stopped it, and the
     * health sample that found it is up to a second late (see #getHoldsWindowMs)
     */
    private static final long HOLDS_BEFORE_MS = 2_000;
    /**
     * A shorter hold than those counts when the frames dropped are no more than were due while it lasted, and this much more (see
     * #isDropsAtHold)
     */
    private static final long DROPS_WEIGHED_HOLD_MS = 200;
    private static final float DROPS_WEIGHED_HOLD_RATIO = 1.25f;
    /**
     * As the video plays (a start, a seek, a stall's end), what an edge is made to cache far ahead of it waits this long, for the
     * decoder and the playback thread to have the CPU (see DefaultSabrChunkSource#holdCacheWarming): 10J0G11F #1 dropped 31 of its first
     * 81 frames and none after. While it drops CATCH_UP_DROPS_PER_S or more too.
     */
    private static final long PLAY_WARMING_HOLD_MS = 3_000;
    private static final long CATCH_UP_WARMING_HOLD_MS = 2_000;
    private static final int CATCH_UP_DROPS_PER_S = 3;
    /**
     * Of a start's first 10 s faster than 1x, the frames dropped that count it against its kind (see #maybeAddSpeedDrops): under a
     * frame_drops report's quarter of the frames, over what a kind that keeps up drops (VP9 1080p75 on the Sansui: 9 of 808)
     */
    private static final double START_SPEED_DROPS_RATIO = 0.05;
    private static final int START_SPEED_DROPS_MIN = 20;
    /**
     * Of a start's first 10 s, hardly a frame dropped: a kind that keeps up (see #maybeForgiveDrops). And the frames shown of those the
     * video has in them: one that showed few dropped few.
     */
    private static final double START_CLEAN_DROPS_RATIO = 0.03;
    private static final double START_CLEAN_SHOWN_RATIO = 0.8;
    private final Context mContext;
    private final ExoMediaSourceFactory mMediaSourceFactory;
    private final TrackSelectorManager mTrackSelectorManager;
    private final TrackInfoFormatter2 mTrackFormatter;
    private final TrackErrorFixer mTrackErrorFixer;
    private final FrameStepper mFrameStepper;
    private final RangeMuter mRangeMuter;
    private boolean mOnSourceChanged;
    private WeakReference<Video> mVideo;
    /**
     * Of the source playing, the last subtitle file loaded: its languages and format, e.g. English autogenerated to Slovak (vtt) (see
     * SubtitleLoads#describeFile), and its track's format, to tell it's the one shown (see #getLoadedSubtitles). Null for none.
     */
    @Nullable
    private String mLoadedSubtitles;
    @Nullable
    private Format mLoadedSubtitlesFormat;
    private final PlayerEventListener mEventListener;
    private SimpleExoPlayer mPlayer;
    private PlayerView mPlayerView;
    private VolumeBooster mVolumeBooster;
    private boolean mIsEnded;
    private Runnable mOnVideoLoaded;
    // The volume set, kept while the range muter has the sound off
    private float mVolume = 1f;
    private boolean mIsMuted;
    /**
     * The speed last asked of this player (see #setSpeed), -1 for none
     */
    private float mRequestedSpeed = -1;
    /**
     * The player's, for its tunneling (see #applyTunnelingForSpeed), null before it's set
     */
    @Nullable
    private DefaultTrackSelector mTrackSelector;
    /**
     * The video is in a TextureView, which can't show it tunneled (see #setTextureView)
     */
    private boolean mIsTextureView;
    private final PlaybackHealth mHealth = new PlaybackHealth();
    private final StartClock mStartClock = new StartClock();
    @Nullable
    private AudioClockInfo mAudioClockInfo;
    private final Runnable mHealthCheck = this::checkHealth;
    /**
     * When the next check of the playback is due ({@link SystemClock#elapsedRealtime()}), -1 for none: one that runs later tells how
     * late (see #postHealthCheck)
     */
    private long mHealthCheckDueMs = -1;
    /**
     * Where the player was when the seeks going on began (see AnalyticsListener#onSeekStarted), -1 when unknown. Main thread only.
     */
    private long mSeekFromMs = -1;
    /**
     * It played since the player was prepared with its source: playing again is a resume (see PlaybackHealth#onResumed), not the start
     */
    private boolean mHasPlayedSource;
    /**
     * Of the SABR source prepared, null for another source: its streams can be fetched again (see refreshSabr)
     */
    @Nullable
    private SabrManifest mSabrManifest;
    /**
     * The video has a surface to be shown on. Without one (e.g. the sound plays on in the background) no frame is rendered.
     */
    private boolean mHasSurface;
    /**
     * Since the source was prepared, the times the surface was lost (see #onSurfaceSizeChanged) and when it last was; when the surface
     * went, -1 while it has one or it's not known (none since the player was set). Main thread only.
     */
    private int mSurfaceLosses;
    private long mLastSurfaceLossMs = -1;
    /**
     * When it last came back after a loss, -1 for never since the source was prepared
     */
    private long mLastSurfaceBackMs = -1;
    private long mSurfaceLostAtMs = -1;
    /**
     * The video decoder's counters, from its enabling (see AnalyticsListener#onDecoderEnabled), and the frames dropped told of them so
     * far: the rest is told at a release (see #flushDroppedFrames). Null for none. Main thread only.
     */
    @Nullable
    private DecoderCounters mDropCounters;
    private long mToldDrops;
    /**
     * The video whose sound is watched (see #checkSilentVideo), the sound buffers decoded before the first sample of its source (more
     * since, it had a sound), whether it was known silent then (see SilentVideos), and whether this play found it so. Main thread only.
     */
    @Nullable
    private String mSoundVideoId;
    private long mSoundBuffersAtVideo;
    private boolean mIsKnownSilent;
    /**
     * The format tried the sound buffers are counted from (see PlaybackHealth.Sample#isSoundInAttempt), their count when it began and at
     * the last sample. Main thread only.
     */
    private long mSoundAttempt = -1;
    private long mSoundBuffersAtAttempt;
    private long mLastSoundBuffers = -1;
    private boolean mIsFoundSilent;
    /**
     * Of the player set (see setVideoRenderer): the frames it decoded to reach a position
     */
    @Nullable
    private DebugInfoMediaCodecVideoRenderer mVideoRenderer;
    /**
     * Of the player set (see setSentenceSubtitles): its text renderer's decoders
     */
    @Nullable
    private SentenceSubtitles mSentenceSubtitles;
    /**
     * Shown under the first subtitles (see #setSecondSubtitles), kept for the players created after
     */
    @Nullable
    private Subtitle mSecondSubtitles;
    /**
     * What the video surface tells the display (see #setVideoFrameRateHint), till the player is released
     */
    private boolean mHasFrameRateHint;
    /**
     * The next reset releases the video decoder (see #releaseVideoDecoderOnReset)
     */
    private boolean mIsVideoDecoderReleaseAsked;
    @Nullable
    private VideoFrameRateHint mFrameRateHint;
    /**
     * Of the resume going on (see #setResumePositionMs), till it goes back to its keyframe or another seek is made: -1 for none.
     * Main thread only.
     */
    private long mResumePositionMs = -1;
    /**
     * Where a seek sent the source before it first played, not a resume's (e.g. a timecode's start, see
     * VideoStateController#restorePendingPosition), till its keyframe is told: tunneled, it goes back to it as a tunneled resume does
     * (see #maybeResumeFromKeyframe). -1 for none. Main thread only.
     */
    private long mStartSeekMs = -1;
    /**
     * Where the source being opened begins (see #setStartPositionMs), -1 for not told. Main thread only.
     */
    private long mStartPositionMs = -1;
    private boolean mIsStartResume;
    /**
     * Where the source opened began (see #placeStart), -1 for 0:00, or once it was sent elsewhere. Main thread only.
     */
    private long mPlacedStartMs = -1;
    private boolean mIsPlacedStartPending;
    /**
     * An audio segment finished loading since the resume's seek, or a start's (see #maybeResumeFromKeyframe). Main thread only.
     */
    private boolean mIsAudioLoadedSinceResume;
    /**
     * How long the last audio segment took to load, -1 for none yet. Main thread only.
     */
    private long mLastAudioLoadMs = -1;
    /**
     * The keyframe a resume didn't go back to while its audio loaded (see #maybeResumeFromKeyframe), and the resume's position: gone
     * back to once the audio is in, if the decoder is still short of the position. -1 for none. Main thread only.
     */
    private long mPendingKeyframeMs = -1;
    private long mPendingKeyframeResumeMs = -1;
    /**
     * The keyframe a resume didn't go back to, the decoder told to get to the position sooner, and the resume's position: asked again
     * once that time is up (see #recheckKeyframe). -1 for none. Main thread only.
     */
    private long mRecheckKeyframeMs = -1;
    private long mRecheckResumeMs = -1;
    /**
     * Of the resume going on, how many times it was asked again (see KeyframeResume#MAX_RECHECKS), and the decision told last (see
     * VideoStarts#onKeyframeResume): a re-check's says it after it
     */
    private int mKeyframeRechecks;
    /**
     * The keyframe was found worth going back to because the video isn't loaded to the position (see #isKeyframeWorthGoingBack)
     */
    private boolean mIsKeyframeMediaShort;
    @Nullable
    private String mKeyframeDecision;
    /**
     * Of the resume going on, as its keyframe was last asked about (see #isKeyframeWorthGoingBack): the frames its decoder had decoded
     * on the way to the position, how long since the first of them, and when that one was (SystemClock#elapsedRealtime, -1 for none).
     * Told with each decision (see #tellKeyframeDecision): read after the seek back, they'd be the renderer's new ones.
     */
    private int mKeyframeDecodedFrames;
    private long mKeyframeDecodingMs;
    private long mKeyframeSkipStartMs = -1;
    /**
     * The keyframe of the resume going on was told by a tunneled decoder, as it was given it (see #maybeResumeFromKeyframe), and how
     * far before the position it is. Main thread only.
     */
    private boolean mIsTunneledKeyframe;
    private long mTunneledKeyframeBehindMs;
    private final Runnable mKeyframeRecheck = this::recheckKeyframe;
    /**
     * A live stream's segments answer 404 on both tracks, none loaded since (see #onHttpError). Main thread only.
     */
    private final LiveSegmentsGone mLiveSegmentsGone = new LiveSegmentsGone();
    /**
     * How the formats tried do (see FormatAttempts): a frame shown means the video works, plus the decoders, the frames dropped
     * and the throughput of the segments
     */
    private final AnalyticsListener mDiagnosticsListener = new AnalyticsListener() {
        @Override
        public void onRenderedFirstFrame(EventTime eventTime, @Nullable Surface surface) {
            FormatAttempts.onVideoRendered();
            VideoStarts.onFirstFrame(getFirstFrame());
            mEventListener.onVideoFrameRendered();
        }

        @Override
        public void onSurfaceSizeChanged(EventTime eventTime, int width, int height) {
            // 0x0 is none. A surface of a size not known yet is -1x-1.
            boolean hasSurface = width != 0 || height != 0;
            long nowMs = SystemClock.elapsedRealtime();
            // Told with a renderer's error in a surface change (see ErrorFixerController#onEngineError). Not a card preview's.
            if (!mIsEmbed) {
                SurfaceChanges.onChanged(width, height, nowMs);
            }

            // Lost: told with the health failures (see #addSamplingDetails)
            if (mHasSurface && !hasSurface) {
                mSurfaceLosses++;
                mSurfaceLostAtMs = nowMs;
                mLastSurfaceLossMs = nowMs;
            } else if (hasSurface) {
                if (!mHasSurface && mLastSurfaceLossMs >= 0) {
                    mLastSurfaceBackMs = nowMs;
                }

                mSurfaceLostAtMs = -1;
            }

            mHasSurface = hasSurface;
        }

        @Override
        public void onDecoderInputFormatChanged(EventTime eventTime, int trackType, Format format) {
            // What the decoder plays, when the tracks didn't tell it (see FormatAttempts#onTracks)
            if (trackType == C.TRACK_TYPE_VIDEO) {
                FormatAttempts.onVideoFormat(format);

                // The decoder it had before is given this source's format: kept, unless one is made after (see onDecoderInitialized)
                if (!mIsEmbed) {
                    VideoStarts.onVideoFormat(FormatAttempts.getKeptVideoDecoder(format));
                }
            } else if (trackType == C.TRACK_TYPE_AUDIO) {
                updateAudioKeepAlive();
            }
        }

        @Override
        public void onDecoderInitialized(EventTime eventTime, int trackType, String decoderName, long initializationDurationMs) {
            if (trackType == C.TRACK_TYPE_VIDEO || trackType == C.TRACK_TYPE_AUDIO) {
                boolean isVideo = trackType == C.TRACK_TYPE_VIDEO;
                // A decoder of another type than its track's: the player's mistake (see DecoderTypes)
                Format format = mPlayer == null ? null : isVideo ? mPlayer.getVideoFormat() : mPlayer.getAudioFormat();
                String wrongType = DecoderTypes.getWrongType(decoderName, format != null ? format.sampleMimeType : null);
                FormatAttempts.onDecoder(isVideo, decoderName, wrongType);
                VideoStarts.onDecoder(isVideo, decoderName, initializationDurationMs, wrongType);
            }
        }

        /**
         * The video decoder's counters, from its enabling: its drops are told from them (see #onDroppedVideoFrames, #flushDroppedFrames)
         */
        @Override
        public void onDecoderEnabled(EventTime eventTime, int trackType, DecoderCounters decoderCounters) {
            if (trackType == C.TRACK_TYPE_VIDEO) {
                mDropCounters = decoderCounters;
                mToldDrops = 0;
            }
        }

        @Override
        public void onDecoderDisabled(EventTime eventTime, int trackType, DecoderCounters decoderCounters) {
            if (trackType == C.TRACK_TYPE_AUDIO) {
                // The player still has the audio's format here (see SimpleExoPlayer#getAudioFormat): not read
                AudioKeepAlive.onPlayerState(ExoPlayerController.this, false);
            }
        }

        /**
         * Told every 50 frames dropped (see DefaultRenderersFactory#MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY), or as the renderer stops
         */
        @Override
        public void onDroppedVideoFrames(EventTime eventTime, int droppedFrames, long elapsedMs) {
            mToldDrops += droppedFrames;
            FormatAttempts.onDroppedFrames(droppedFrames);

            if (droppedFrames * 1_000L >= elapsedMs * CATCH_UP_DROPS_PER_S) {
                DefaultSabrChunkSource.holdCacheWarming(CATCH_UP_WARMING_HOLD_MS);
            }
        }

        /**
         * Before the seek's discontinuity (see #onPositionDiscontinuity), once till it's processed: a seek made meanwhile is from here
         * too
         */
        @Override
        public void onSeekStarted(EventTime eventTime) {
            VideoStarts.onLoadCanceller(VideoStarts.CANCELLED_BY_SEEK);
            mSeekFromMs = eventTime.currentPlaybackPositionMs;
        }

        @Override
        public void onLoadStarted(EventTime eventTime, LoadEventInfo loadEventInfo, MediaLoadData mediaLoadData) {
            // Asked of, here: one that never answers has a server too. Not the subtitles': their server isn't the video's.
            if (isTimedLoad(mediaLoadData) && (isVideoLoad(mediaLoadData) || mediaLoadData.trackType == C.TRACK_TYPE_AUDIO)) {
                FormatAttempts.onRequest(loadEventInfo.uri != null ? loadEventInfo.uri.getHost() : null);
            }

            if (isTimedLoad(mediaLoadData)) {
                VideoStarts.onLoadStarted(mediaLoadData.dataType == C.DATA_TYPE_MEDIA_INITIALIZATION, isVideoLoad(mediaLoadData),
                        mediaLoadData.trackType == C.TRACK_TYPE_AUDIO, loadEventInfo.elapsedRealtimeMs, getMediaStartMs(mediaLoadData));
            }

            if (isSubtitleFile(mediaLoadData)) {
                VideoStarts.onSubtitleLoadStarted(loadEventInfo.elapsedRealtimeMs);
            }
        }

        @Override
        public void onLoadCompleted(EventTime eventTime, LoadEventInfo loadEventInfo, MediaLoadData mediaLoadData) {
            LoadErrors.onLoadCompleted(loadEventInfo.uri);

            // Muxed (e.g. the URL list's) has the audio too
            if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA
                    && (mediaLoadData.trackType == C.TRACK_TYPE_AUDIO || mediaLoadData.trackType == C.TRACK_TYPE_DEFAULT)) {
                mIsAudioLoadedSinceResume = true;
                mLastAudioLoadMs = loadEventInfo.loadDurationMs;
                maybeResumeFromPendingKeyframe();
            }

            // A SABR segment's start, as its media header said (the chunk's own was guessed when asked for), -1 when none came. Taken once:
            // for the formats tried and the start's record.
            long segmentStartMs = isTimedLoad(mediaLoadData) ? SabrSegmentTimes.take(loadEventInfo.dataSpec.uri.toString()) : -1;

            // What a SABR init response held, for the start's row of an init asked for again (see SabrInitParts). Taken once.
            if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA_INITIALIZATION) {
                String initParts = SabrInitParts.take(loadEventInfo.dataSpec.uri.toString());

                if (isTimedLoad(mediaLoadData)) {
                    VideoStarts.onInitParts(isVideoLoad(mediaLoadData), mediaLoadData.trackType == C.TRACK_TYPE_AUDIO, initParts);
                }
            }

            if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA) {
                boolean isVideo = isVideoLoad(mediaLoadData);
                boolean isAudio = mediaLoadData.trackType == C.TRACK_TYPE_AUDIO;
                // A SABR answer for a track that brought no segment brought no media: a live stream's head wait (see
                // DefaultSabrChunkSource#maybeWaitForLiveSegment), its bounds only its request's guess (6BX0H5B1 kdzde6WEifE: "loaded 5000
                // ahead" on both tracks, 0 video input buffers)
                boolean isSabr = mSabrManifest != null;
                boolean hasMedia = !isSabr || !(isVideo || isAudio) || segmentStartMs >= 0;
                FormatAttempts.onLoad(loadEventInfo.bytesLoaded, loadEventInfo.loadDurationMs, isVideo, isAudio,
                        getLoadStartMs(mediaLoadData, segmentStartMs), getLoadEndMs(mediaLoadData, segmentStartMs), hasMedia);

                // The track's 404s before it were the live edge's. Muxed has the audio too.
                if (isVideoLoad(mediaLoadData)) {
                    mLiveSegmentsGone.onLoaded(true);
                }

                if (mediaLoadData.trackType == C.TRACK_TYPE_AUDIO || mediaLoadData.trackType == C.TRACK_TYPE_DEFAULT) {
                    mLiveSegmentsGone.onLoaded(false);
                }

                // A subtitle file came: told with the subtitle failures, whether YouTube's translations worked before (#214)
                if (mediaLoadData.trackType == C.TRACK_TYPE_TEXT) {
                    SubtitleLoads.onLoaded(SubtitleLoads.isTranslated(loadEventInfo.dataSpec.uri));
                    // For the stats overlay (see DebugInfoManager#appendSubtitles)
                    Format format = mediaLoadData.trackFormat;
                    mLoadedSubtitles = SubtitleLoads.describeFile(loadEventInfo.dataSpec.uri,
                            format != null ? Helpers.firstNonNull(format.sampleMimeType, format.containerMimeType) : null);
                    mLoadedSubtitlesFormat = format;
                }
            }

            if (isTimedLoad(mediaLoadData)) {
                VideoStarts.onLoad(mediaLoadData.dataType == C.DATA_TYPE_MEDIA_INITIALIZATION, isVideoLoad(mediaLoadData),
                        mediaLoadData.trackType == C.TRACK_TYPE_AUDIO, loadEventInfo.elapsedRealtimeMs - loadEventInfo.loadDurationMs,
                        loadEventInfo.elapsedRealtimeMs, loadEventInfo.bytesLoaded,
                        segmentStartMs >= 0 ? segmentStartMs : getMediaStartMs(mediaLoadData), segmentStartMs >= 0);
            }

            if (mediaLoadData.dataType == C.DATA_TYPE_MANIFEST) {
                VideoStarts.onManifestLoaded(loadEventInfo.elapsedRealtimeMs - loadEventInfo.loadDurationMs,
                        loadEventInfo.elapsedRealtimeMs, loadEventInfo.bytesLoaded, getHost(loadEventInfo));
            }

            onSubtitleLoadEnded(loadEventInfo, mediaLoadData, false, false);
        }

        /**
         * A load cut off while the video starts, e.g. by a seek: the start's row for it (2M1DY5CD -BwLZBMKW4g: nothing was recorded
         * loading between a live start's init chunks and its third jump to the live end, whose media loads then needed new connections)
         */
        @Override
        public void onLoadCanceled(EventTime eventTime, LoadEventInfo loadEventInfo, MediaLoadData mediaLoadData) {
            if (isTimedLoad(mediaLoadData)) {
                VideoStarts.onLoadCanceled(mediaLoadData.dataType == C.DATA_TYPE_MEDIA_INITIALIZATION, isVideoLoad(mediaLoadData),
                        mediaLoadData.trackType == C.TRACK_TYPE_AUDIO, loadEventInfo.elapsedRealtimeMs - loadEventInfo.loadDurationMs,
                        loadEventInfo.elapsedRealtimeMs, loadEventInfo.bytesLoaded);
            }

            onSubtitleLoadEnded(loadEventInfo, mediaLoadData, true, false);
        }

        /**
         * The player tries it again after a wait, or fails: either is a gap in the start without it (see LoadErrors)
         */
        @Override
        public void onLoadError(EventTime eventTime, LoadEventInfo loadEventInfo, MediaLoadData mediaLoadData, IOException error,
                                boolean wasCanceled) {
            LoadErrors.onLoadError(loadEventInfo.elapsedRealtimeMs - loadEventInfo.loadDurationMs, loadEventInfo.elapsedRealtimeMs,
                    mediaLoadData.dataType, mediaLoadData.trackType, error, loadEventInfo.uri);
            onSubtitleLoadEnded(loadEventInfo, mediaLoadData, false, true);

            // Its fix is made ready now, not once the buffer has played out (see ErrorFixerController#onSabrRefused)
            if (error != null && error.getCause() instanceof SabrProtocolError && ((SabrProtocolError) error.getCause()).isFinal()) {
                mEventListener.onSabrRefused((SabrProtocolError) error.getCause());
            }
        }

        private boolean isSubtitleFile(MediaLoadData mediaLoadData) {
            return mediaLoadData.dataType == C.DATA_TYPE_MEDIA && mediaLoadData.trackType == C.TRACK_TYPE_TEXT;
        }

        /**
         * A subtitle file's load ended: how, for the start it's in (see VideoStarts#onSubtitleLoadEnded)
         */
        private void onSubtitleLoadEnded(LoadEventInfo loadEventInfo, MediaLoadData mediaLoadData, boolean isCancelled, boolean isFailed) {
            if (isSubtitleFile(mediaLoadData)) {
                VideoStarts.onSubtitleLoadEnded(loadEventInfo.elapsedRealtimeMs - loadEventInfo.loadDurationMs,
                        loadEventInfo.elapsedRealtimeMs, loadEventInfo.bytesLoaded, getHost(loadEventInfo), isCancelled, isFailed);
            }
        }

        @Nullable
        private String getHost(LoadEventInfo loadEventInfo) {
            return loadEventInfo.uri != null ? loadEventInfo.uri.getHost() : null;
        }

        /**
         * A segment of the media or its initialization (see VideoStarts)
         */
        private boolean isTimedLoad(MediaLoadData mediaLoadData) {
            return mediaLoadData.dataType == C.DATA_TYPE_MEDIA || mediaLoadData.dataType == C.DATA_TYPE_MEDIA_INITIALIZATION;
        }

        /**
         * Where in the media the load's segment begins, -1 for not known
         */
        private long getMediaStartMs(MediaLoadData mediaLoadData) {
            return mediaLoadData.mediaStartTimeMs != C.TIME_UNSET && mediaLoadData.mediaStartTimeMs >= 0
                    ? mediaLoadData.mediaStartTimeMs : -1;
        }

        /**
         * Where a media load begins in the video, for the formats tried (see FormatAttempts#onLoad): a SABR segment's where its header
         * said (see SabrSegmentTimes), as the start's record has it, else where its request guessed. Negative when unknown.
         */
        private long getLoadStartMs(MediaLoadData mediaLoadData, long segmentStartMs) {
            return segmentStartMs >= 0 ? segmentStartMs : mediaLoadData.mediaStartTimeMs;
        }

        /**
         * Where it ends: of a SABR segment whose header told its start, the length its request guessed (a segment's) from there. MN33MSW2
         * #5's last video load "ended" 2.8 s behind a position already played (videoLoadedAheadMs -2766), where its request had guessed
         * it, while the load in flight ran at 37.8 Mbps. A response may bring more segments: where its last ends isn't told (see
         * SabrSegmentTimes). Negative when unknown.
         */
        private long getLoadEndMs(MediaLoadData mediaLoadData, long segmentStartMs) {
            long startMs = mediaLoadData.mediaStartTimeMs;
            long endMs = mediaLoadData.mediaEndTimeMs;

            if (segmentStartMs < 0 || startMs == C.TIME_UNSET || endMs == C.TIME_UNSET || endMs <= startMs) {
                return endMs;
            }

            return segmentStartMs + (endMs - startMs);
        }

        /**
         * Muxed (e.g. the URL list's) is video too
         */
        private boolean isVideoLoad(MediaLoadData mediaLoadData) {
            return mediaLoadData.trackType == C.TRACK_TYPE_VIDEO || mediaLoadData.trackType == C.TRACK_TYPE_DEFAULT;
        }
    };

    /**
     * The player is a card's preview (see EmbedPlayerView), not the one the user watches: told in its failures
     */
    private boolean mIsEmbed;
    /**
     * A card's preview's (see setPreviewView), null for none
     */
    @Nullable
    private PreviewView mPreviewView;

    /**
     * The source playing has no video the device decodes, and the listener was told (see PlayerEngineEventListener#onNoPlayableVideo)
     */
    private boolean mIsNoPlayableVideoTold;

    /**
     * The view a card's preview plays in, for a preview that has no surface (see checkHealth)
     */
    public interface PreviewView {
        /**
         * Its card has the focus, in a window that has it too: the user looks at it
         */
        boolean isWatched();

        /**
         * E.g. "0x0, not laid out, attached, window visible, surface view 0x0 visible"
         */
        String describe();
    }

    public void setPreviewView(@Nullable PreviewView previewView) {
        mPreviewView = previewView;
    }

    /**
     * Of the embed player's controller, right after it's made
     */
    public void setEmbed(boolean isEmbed) {
        mIsEmbed = isEmbed;

        // A card's preview is its video, not audio only (see PlayerData#setVideoOff): the video off was picked in the constructor
        PlayerData playerData = PlayerData.instance(mContext);

        if (isEmbed && playerData.isVideoOff()) {
            mTrackSelectorManager.selectTrack(FormatItem.toMediaTrack(playerData.getSavedVideoFormat()));
        }
    }

    public ExoPlayerController(Context context, PlayerEventListener eventListener) {
        PlayerTweaksData playerTweaksData = PlayerTweaksData.instance(context);
        mContext = context.getApplicationContext();
        mMediaSourceFactory = new ExoMediaSourceFactory(context);
        mTrackSelectorManager = new TrackSelectorManager(context);
        mTrackFormatter = new TrackInfoFormatter2();
        mTrackFormatter.enableBitrate(PlayerTweaksData.instance(context).isQualityInfoBitrateEnabled());
        mTrackErrorFixer = new TrackErrorFixer(mTrackSelectorManager);
        mTrackErrorFixer.setOnHttpError(this::onHttpError);
        mTrackErrorFixer.setLiveCheck(() -> {
            // Held weakly: read once
            Video video = getVideo();
            return video != null && video.isLive;
        });
        mFrameStepper = new FrameStepper(this::onFramePositionChanged);
        mRangeMuter = new RangeMuter(this::onMuteChanged);

        mMediaSourceFactory.setTrackErrorFixer(mTrackErrorFixer);
        mEventListener = eventListener;
        // A SABR stream's new session, swapped in while it plays: its formats' streams expire later
        mMediaSourceFactory.setStreamsRefreshListener(mEventListener::onStreamsRefreshed);

        applyShield720pFix();
        VideoTrack.sIsAltPresetsEnabled = playerTweaksData.isAltPresetsEnabled();
        MediaTrack.setAvcOverVp9Preferred(playerTweaksData.isAvcOverVp9Preferred());
        TrackSelectorUtil.setVoiceBoostMark(context.getString(R.string.audio_voice_boost));
        TrackSelectorUtil.setDrcMark(context.getString(R.string.audio_stable_volume));
        TrackSelectorUtil.setUpscaledMark(context.getString(R.string.video_ai_upscaled));
    }

    /**
     * Of a media request refused with 401 or 403: refusedUrl, {itag, poToken (whether the URL carried a PO token: its pot parameter)},
     * of a format's own URL only (one with its itag): a SABR request's token goes in its body, its URL would say "none" for a token sent.
     * With it, how old the formats were (formatsAgeMs, see FormatAttempts#addFormatsAge). Never the token, nor any other part of the
     * query. 2APHBAMF #1-#3, 6NBS9ZSE #1-#3: VISIONOS DASH's media was refused ~1 min into the play on URLs fetched just before, signed
     * in, where DC36KVQY's VISIONOS played 37 min, and nothing told whether those URLs carried a token.
     */
    private static void addRefusedUrlDetails(PlayerFailure failure, @Nullable Uri uri) {
        FormatAttempts.addFormatsAge(failure);

        if (uri == null || uri.getQuery() == null) {
            return;
        }

        try {
            String itag = uri.getQueryParameter("itag");

            if (itag == null) {
                return;
            }

            JSONObject refused = new JSONObject();
            refused.put("itag", itag);
            refused.put("poToken", uri.getQueryParameter("pot") != null);
            failure.detail("refusedUrl", refused);
        } catch (JSONException | UnsupportedOperationException e) {
            // Not a hierarchical URL: told without it
        }
    }

    /**
     * To the player failure log: ExoPlayer retries the segment, a fatal one comes again as an engine error
     */
    private void onHttpError(int responseCode, String track, @Nullable String host, @Nullable Format failed, @Nullable Uri uri,
                             boolean switched) {
        boolean isText = PlayerFailure.TRACK_TEXT.equals(track);

        // Each request refused, the retries too (see SubtitleLoads): before the failure tells the counts
        if (isText) {
            SubtitleLoads.onRefused(SubtitleLoads.isTranslated(uri), responseCode);
        }

        // Where the formats came from, as for the other failures: a SABR stream's HTTP 401s told neither (CX17FXZW #1-#4). Of subtitles,
        // which ones (e.g. "en asr to sk": YouTube's translation): #214's refusals told none.
        PlayerFailure failure = PlayerFailure.create(mContext, PlayerFailure.KIND_TRACK_LOAD_ERROR)
                .video(getVideo())
                .embed(mIsEmbed)
                .source(FormatAttempts.getClient(), FormatAttempts.getProtocol())
                .http(responseCode, track, host, failed, isText ? SubtitleLoads.describe(uri) : null);

        if (mPlayer != null) {
            failure.position(mPlayer.getCurrentPosition(), mPlayer.getDuration())
                    .formats(getVideoFormat(), getAudioFormat());
        }

        // How old the subtitles' URL was, and whether any subtitles worked on this network before (#214)
        if (isText) {
            FormatAttempts.addFormatsAge(failure);
            SubtitleLoads.addDetails(failure);
        }

        // A track's media refused: what the refused URL was, and how old the formats were (see addRefusedUrlDetails)
        if (!isText && (responseCode == 401 || responseCode == 403)) {
            addRefusedUrlDetails(failure, uri);
        }

        // A card's preview refused: how old its formats were, whether cached, and its fetch's answers (3FE9JHPQ, see FormatAttempts)
        if (mIsEmbed && (responseCode == 401 || responseCode == 403)) {
            Video video = getVideo();
            FormatAttempts.addRefusedPreviewDetails(failure, video != null ? video.videoId : FormatAttempts.getVideoId());
        }

        if (switched) {
            failure.action("select_other_codec");

            // Given up on: ExoPlayer retries the segments of one it hasn't
            if (PlayerFailure.TRACK_AUDIO.equals(track) || PlayerFailure.TRACK_VIDEO.equals(track)) {
                FormatAttempts.onStreamFailed(PlayerFailure.TRACK_VIDEO.equals(track));
            }
        }

        long goneMs = getLiveSegmentsGoneMs(responseCode, track);

        try {
            if (goneMs >= 0) {
                // A fix, with its actions recorded (see ErrorFixerController#onLiveSegmentsGone)
                failure.detail("liveSegmentsGoneMs", goneMs);
                mEventListener.onLiveSegmentsGone(failure);
            } else if (PlayerFailure.TRACK_TEXT.equals(track) && isServerRefusal(responseCode)) {
                // A fix when it happens, with its actions recorded (see ErrorFixerController#onSubtitleLoadError): ExoPlayer retries the
                // subtitle every 5.4 s till a seek or a pick makes it fatal (EQ82C19S: 219 requests; 5BNBH1NN: 108, 5 reloads). With its
                // URL: its server's host for the user (the failure keeps only its domain, see PlayerFailure#describeHost).
                mEventListener.onSubtitleLoadError(failure, responseCode, uri);
            } else if ((responseCode == 401 || responseCode == 403) && !switched
                    && (PlayerFailure.TRACK_AUDIO.equals(track) || PlayerFailure.TRACK_VIDEO.equals(track))) {
                // Final (see DashDefaultLoadErrorHandlingPolicy): the fix is picked now, its actions recorded, not once the buffer
                // has played out (see ErrorFixerController#onMediaRefused)
                mEventListener.onMediaRefused(failure);
            }
        } finally {
            failure.record();
        }
    }

    /**
     * Too many requests, or the server's error: it answers the same when asked again soon (see #onHttpError)
     */
    private static boolean isServerRefusal(int responseCode) {
        return responseCode == 429 || responseCode == 500 || responseCode == 502 || responseCode == 503 || responseCode == 504;
    }

    /**
     * Of a live stream's 404 on its audio or video: how long the segments of both tracks have been gone (see LiveSegmentsGone), -1
     * when they aren't
     */
    private long getLiveSegmentsGoneMs(int responseCode, String track) {
        Video video = getVideo();
        boolean isVideo = PlayerFailure.TRACK_VIDEO.equals(track);

        if (responseCode != 404 || video == null || !video.isLive || !isVideo && !PlayerFailure.TRACK_AUDIO.equals(track)) {
            return -1;
        }

        return mLiveSegmentsGone.onNotFound(video.videoId, isVideo, SystemClock.elapsedRealtime());
    }

    /**
     * The failures that throw no error (see PlaybackHealth): the video never shows or freezes, frames drop, it stalls again and
     * again, the sound is silent
     */
    private void checkHealth() {
        if (mPlayer == null) {
            return;
        }

        try {
            PlaybackHealth.Sample sample = new PlaybackHealth.Sample();
            sample.nowMs = SystemClock.elapsedRealtime();
            sample.tickLateMs = mHealthCheckDueMs >= 0 ? Math.max(0, sample.nowMs - mHealthCheckDueMs) : -1;
            sample.attempt = FormatAttempts.getAttemptId();
            sample.videoId = FormatAttempts.getVideoId();
            sample.isPlaying = mPlayer.getPlayWhenReady() && mPlayer.getPlaybackState() == Player.STATE_READY;
            // Not buffering: a freeze it ends is the user's doing, or the app's (see PlaybackHealth#onSample)
            sample.isPaused = !mPlayer.getPlayWhenReady() && mPlayer.getPlaybackState() == Player.STATE_READY;
            sample.positionMs = mPlayer.getCurrentPosition();
            Video video = getVideo();
            sample.isLive = video != null && video.isLive || mPlayer.isCurrentWindowDynamic();
            // Not shown, the video isn't checked
            sample.hasVideo = mPlayer.getVideoFormat() != null && mHasSurface;
            sample.hasVideoFormat = mPlayer.getVideoFormat() != null;
            sample.frameRate = mPlayer.getVideoFormat() != null ? mPlayer.getVideoFormat().frameRate : Format.NO_VALUE;
            sample.hasSurface = mHasSurface;
            sample.isViewInFront = Plays.isViewInFront();
            sample.hasAudio = mPlayer.getAudioFormat() != null;
            sample.isMuted = mIsMuted || mPlayer.getVolume() == 0;
            sample.silentMs = SilenceDetector.getSilentMs();
            sample.soundBuffers = SilenceDetector.getSoundBuffers();

            // The sound buffers of the format tried go from where they were before it began
            if (sample.attempt != mSoundAttempt) {
                mSoundAttempt = sample.attempt;
                mSoundBuffersAtAttempt = mLastSoundBuffers >= 0 ? mLastSoundBuffers : sample.soundBuffers;
            }

            mLastSoundBuffers = sample.soundBuffers;
            sample.isSoundInAttempt = sample.soundBuffers > mSoundBuffersAtAttempt;
            sample.stalls = FormatAttempts.getStalls();
            sample.stallMs = FormatAttempts.getStallMs();
            // What the stalls' report goes by: the ones of the last minutes played, not all since the format began
            sample.recentStalls = FormatAttempts.getStallsWithin(PlaybackHealth.STALLS_WINDOW_MS);
            sample.recentStallMs = FormatAttempts.getStallMsWithin(PlaybackHealth.STALLS_WINDOW_MS);
            sample.longestStallMs = FormatAttempts.getLongestStallMs();
            sample.longestUnfailedStallMs = FormatAttempts.getLongestUnfailedStallMs();
            sample.playedMs = FormatAttempts.getPlayedMs();

            if (mAudioClockInfo != null) {
                sample.audioTimestampState = mAudioClockInfo.timestampState;
                sample.audioPlayheadMs = mAudioClockInfo.playheadMs;
                sample.audioLatencyMs = mAudioClockInfo.latencyMs;
                sample.audioLongestHoldMs = mAudioClockInfo.longestHoldMs;
                sample.audioTotalFramesMismatches = mAudioClockInfo.totalFramesMismatches;
                sample.audioTotalClockMismatches = mAudioClockInfo.totalClockMismatches;
                sample.audioTotalHoldReleases = mAudioClockInfo.totalHoldReleases;
                sample.audioTotalHoldSkips = mAudioClockInfo.totalHoldSkips;
            }

            DecoderCounters counters = mPlayer.getVideoDecoderCounters();

            if (counters != null) {
                counters.ensureUpdated();

                // Unknown, not none: a tunneled decoder that doesn't report each frame it shows (see isRenderedCountKnown)
                if (mVideoRenderer == null || mVideoRenderer.isRenderedCountKnown()) {
                    sample.renderedFrames = counters.renderedOutputBufferCount;
                    sample.droppedFrames = counters.droppedBufferCount;
                    sample.droppedToKeyframes = counters.droppedToKeyframeCount;
                }

                sample.inputBuffers = counters.inputBufferCount;
            }

            if (mVideoRenderer != null) {
                // Of the mode now: the auto frame rate switches it
                sample.refreshRate = DeviceCapabilities.getRefreshRate(mContext);
                mVideoRenderer.setRefreshRate(sample.refreshRate);
                sample.newPictures = mVideoRenderer.getNewPictures();
            }

            // For the failures recorded elsewhere and the fixes that depend on it (e.g. a long stall's, see ErrorFixerController)
            DebugInfoMediaCodecVideoRenderer renderer = mVideoRenderer;
            sample.videoBufferedAheadMs = getVideoBufferedAheadMs(renderer, sample.positionMs);
            sample.nextFrameDueInMs = renderer != null ? renderer.getNextFrameDueInMs() : -1;
            long durationMs = mPlayer.getDuration();
            sample.durationMs = durationMs != C.TIME_UNSET && !sample.isLive ? durationMs : -1;
            boolean isTunneling = renderer != null && renderer.isTunneling();
            // What came out of the decoder, the frames decoded only to reach a position too: one that stands with its input taken
            // gives nothing out, one on its way to a position does (see VideoDecoderState#getNoOutputMs)
            long outputBuffers = counters != null
                    ? (long) counters.renderedOutputBufferCount + counters.skippedOutputBufferCount + counters.droppedBufferCount : -1;
            VideoDecoderState.onSample(sample.inputBuffers, sample.renderedFrames, outputBuffers, sample.videoBufferedAheadMs, isTunneling,
                    renderer != null ? renderer.getTunneledFrames() : null);

            // The renderer goes on with the same video when only the audio is switched: its first frame isn't rendered again.
            // Its counters start over each time it's enabled, so frames rendered are of the format tried.
            if (sample.hasVideo && sample.renderedFrames > 0 && !FormatAttempts.isVideoRendered()) {
                FormatAttempts.onVideoRendered();
            }

            sample.isVideoRendered = FormatAttempts.isVideoRendered();
            checkSilentVideo(sample);

            List<String> kinds = mHealth.onSample(sample);

            for (String kind : kinds) {
                // A card's preview playing into no surface: nothing shows its picture, the user sees none of it, and no fix is made for
                // it (see ErrorFixerController#onHealthFailure). 3DHY646B #1: a preview resumed at 0:05.3 after the user went back,
                // its clock still for 5.2 s, recorded as a clock_crawl. The player's own screen with no surface is still told (MGVXCBXR:
                // 6XaouLDdijk sat 31.7 s at 0:00.0), and so is a preview whose card the user looks at (6VVX64KF #1: 6.4 s of sound and
                // no picture, and nothing told why it had no surface: a SurfaceView makes none till it's laid out).
                if (mIsEmbed && !mHasSurface && isPictureKind(kind) && (mPreviewView == null || !mPreviewView.isWatched())) {
                    Log.d(TAG, "A preview with no surface: %s not recorded", kind);
                    continue;
                }

                // Its stream has no sound, as plays of it before found (see SilentVideos): not the format's failure, nor one to fix.
                // 6BX0H5B1's O_UiaNLmAqQ wrote 40 of them, its AAC (the only audio offered) marked failed on every start.
                if (PlaybackHealth.KIND_AUDIO_SILENT.equals(kind) && mIsKnownSilent) {
                    Log.d(TAG, "Silent as it's known to be: %s", sample.videoId);
                    continue;
                }

                // Another audio track it offers is too small to carry a sound: the video has none, whichever plays. Known from now on.
                // M51GZPTP #1 (mp4a 133k + opus 5k) and V3Z32SFP #1-#2 (mp4a 130k + opus 3k): silent uploads, their AAC marked failed.
                if (PlaybackHealth.KIND_AUDIO_SILENT.equals(kind) && PlaybackHealth.isSilentFromStart(sample) && getSoundlessOfferedKbps() >= 0) {
                    Log.d(TAG, "Silent, a soundless track offered: %s", sample.videoId);
                    SilentVideos.add(mContext, sample.videoId);
                    mIsKnownSilent = true;
                    continue;
                }

                // Reported again on a codec heard with a sound before: known silent from now on (written this once more)
                if (PlaybackHealth.KIND_AUDIO_SILENT.equals(kind) && PlaybackHealth.isSilentFromStart(sample) && isAudioCodecHeard()
                        && SilentVideos.onSilentStart(mContext, sample.videoId)) {
                    mIsKnownSilent = true;
                }

                recordHealthFailure(kind, sample);
            }

            boolean isClockStill = mStartClock.onSample(sample);
            long soundAtMs = mStartClock.takeSoundAtMs();
            long playingSinceMs = StartPlaybackCheck.getPlayingSinceMs();

            if (soundAtMs >= 0 && playingSinceMs >= 0 && !mIsEmbed) {
                Plays.onSoundStarted(Math.max(0, soundAtMs - playingSinceMs), DeviceCapabilities.getMediaOutput(mContext));
            }

            // Not over a failure's own fix
            if (kinds.isEmpty()) {
                maybeThinFrames(sample);

                if (isClockStill) {
                    rebuildSound();
                }
            }

            long soundBackMs = mHealth.takeSoundBackMs();

            if (soundBackMs >= 0) {
                FormatAttempts.onSoundBack(soundBackMs);
            }

            onStartFrames(mHealth.takeStartFrames());
            // For an app exit to tell (see AppExits)
            LastState.onPlayer(mContext, true, sample.isPlaying);
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't check the playback: " + e.getMessage());
        } finally {
            if (mPlayer != null) {
                postHealthCheck(mHealth.getTickMs());
            }
        }
    }

    /**
     * A video whose sound stays silent from its start through a play of SilentVideos#MIN_PLAYED_MS or more, PCM decoded and none of it
     * with a sound, has none (see SilentVideos): its next plays aren't failures of its format. One that has a sound after all (e.g. a
     * silent intro longer than that) is forgotten as soon as a sound is decoded.
     */
    private void checkSilentVideo(PlaybackHealth.Sample sample) {
        String videoId = sample.videoId;

        // Not known: nor its sound
        if (videoId == null) {
            mSoundVideoId = null;
            mIsKnownSilent = false;
            mIsFoundSilent = false;
            return;
        }

        if (!videoId.equals(mSoundVideoId)) {
            mSoundVideoId = videoId;
            mSoundBuffersAtVideo = sample.soundBuffers;
            mIsKnownSilent = SilentVideos.contains(mContext, videoId);
            mIsFoundSilent = false;
            return;
        }

        if (sample.soundBuffers > mSoundBuffersAtVideo) {
            if (mIsKnownSilent || mIsFoundSilent) {
                SilentVideos.remove(mContext, videoId);
                mIsKnownSilent = false;
                mIsFoundSilent = false;
            }

            return;
        }

        // The silence measured (PCM, not passed through) went on for all the format played, from its start (not a quiet part after a
        // reload or a seek), and nothing of this source had a sound (above)
        if (!mIsKnownSilent && !mIsFoundSilent && sample.hasAudio && sample.playedMs >= SilentVideos.MIN_PLAYED_MS
                && sample.silentMs >= SilentVideos.MIN_PLAYED_MS && PlaybackHealth.isSilentFromStart(sample)) {
            SilentVideos.add(mContext, videoId);
            mIsFoundSilent = true;
        }
    }

    /**
     * The next check of the playback (see #checkHealth), in that long: when it's due, for it to tell how late it ran. 500 ms apart at
     * the start, T26RECBZ #1 had no sample for 2.1 s: the main thread was held up, and nothing said so.
     */
    private void postHealthCheck(long delayMs) {
        mHealthCheckDueMs = SystemClock.elapsedRealtime() + delayMs;
        Utils.postDelayed(mHealthCheck, delayMs);
    }

    /**
     * Of the video track alone, how far past the position its samples are loaded (see
     * DebugInfoMediaCodecVideoRenderer#getBufferedAheadUs): the player's buffered position is the least of its tracks. -1 when unknown.
     */
    private long getVideoBufferedAheadMs(@Nullable DebugInfoMediaCodecVideoRenderer renderer, long positionMs) {
        long aheadUs = renderer != null ? renderer.getBufferedAheadUs() : C.TIME_UNSET;

        if (aheadUs == C.TIME_END_OF_SOURCE) {
            // Loaded to its end
            long durationMs = getDurationMs();

            return durationMs >= 0 ? Math.max(0, durationMs - positionMs) : -1;
        }

        // Behind the position is none ahead
        return aheadUs != C.TIME_UNSET ? Math.max(0, aheadUs / 1_000) : -1;
    }

    /**
     * Of what the picture showed (see PlaybackHealth): not the sound's, nor the stalls'
     */
    private static boolean isPictureKind(String kind) {
        return PlaybackHealth.KIND_CLOCK_CRAWL.equals(kind) || PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind)
                || PlaybackHealth.KIND_START_FROZEN.equals(kind) || PlaybackHealth.KIND_NO_VIDEO.equals(kind)
                || PlaybackHealth.KIND_FRAME_DROPS.equals(kind);
    }

    /**
     * How long before a picture kind's report (see #isPictureKind) what it's of began: the playback thread's holds told with it are from
     * there on. As far as they're kept (see PlaybackThreadHolds#SECONDS_KEPT).
     */
    private long getHoldsWindowMs(String kind, PlaybackHealth.Sample sample) {
        switch (kind) {
            case PlaybackHealth.KIND_FRAME_DROPS:
                return mHealth.getDropsWindowMs(sample.nowMs);
            case PlaybackHealth.KIND_CLOCK_CRAWL:
                return Math.max(0, mHealth.getCrawlMs()) + HOLDS_BEFORE_MS;
            case PlaybackHealth.KIND_NO_VIDEO:
                return Math.max(0, sample.playedMs) + HOLDS_BEFORE_MS;
            default:
                return Math.max(0, mHealth.getFreezeMs(kind)) + HOLDS_BEFORE_MS;
        }
    }

    private void recordHealthFailure(String kind, PlaybackHealth.Sample sample) {
        PlayerFailure failure = PlayerFailure.create(mContext, kind)
                .video(getVideo())
                .embed(mIsEmbed)
                .position(sample.positionMs, mPlayer.getDuration())
                .formats(getVideoFormat(), getAudioFormat())
                .source(FormatAttempts.getClient(), FormatAttempts.getProtocol())
                .detail("renderedFrames", sample.renderedFrames)
                .detail("droppedFrames", sample.droppedFrames)
                .detail("droppedToKeyframes", sample.droppedToKeyframes)
                .detail("inputBuffers", sample.inputBuffers)
                .buffered(mPlayer.getBufferedPosition(), sample.positionMs)
                .detail("silentMs", sample.silentMs)
                .detail("stalls", sample.stalls)
                .detail("stallMs", sample.stallMs)
                .detail("longestStallMs", sample.longestStallMs)
                .detail("playedMs", sample.playedMs);

        // What a stalls report went by: the ones of the format's last minutes played (see PlaybackHealth#STALLS_WINDOW_MS), next to
        // all it had since it began above
        if (PlaybackHealth.KIND_STALLS.equals(kind)) {
            failure.detail("recentStalls", sample.recentStalls)
                    .detail("recentStallMs", sample.recentStallMs);
        }

        if (PlaybackHealth.KIND_START_FROZEN.equals(kind)) {
            failure.detail("frozenMs", mHealth.getStartFrozenMs());
            failure.detail("clockStill", mHealth.isStartClockStill());
        }

        if (mIsEmbed && !mHasSurface && mPreviewView != null) {
            failure.detail("previewView", mPreviewView.describe());
        }

        // The start's sound was made again for its clock that stood still, and how long after it the clock moved: -1 when it hasn't
        StartClock.Rebuild rebuild = isPictureKind(kind) ? mStartClock.getRebuild(sample.videoId) : null;

        if (rebuild != null) {
            failure.detail("soundRebuiltAfterMs", rebuild.afterMs);
            failure.detail("clockMovedAfterRebuildMs", rebuild.movedAfterMs);
        }

        // The clock stood still with no AudioTrack position past 0: the player waited for its audio to start (9EABRFQF #1, D8W9FGTK #1)
        if (PlaybackHealth.KIND_START_FROZEN.equals(kind) && mHealth.isStartClockStill()
                || PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) && mHealth.isClockStuck()) {
            failure.detail("noAudioPosition", mHealth.isClockStillWithoutAudio());
        }

        // What held the main thread longest since the source was prepared: a health sample 1.6 s late, its frames dropped after, didn't
        // tell what ran (GBA6VF5G #1, 8NVP9A7A #1)
        MainThreadHolds.addDetails(failure);
        addSamplingDetails(failure, sample);

        // And the playback thread's, with the collections that ran, over the drops' window: a renderer that stood still while a chunk
        // landed on its thread, or the collector, isn't a decoder that can't keep up (8GM3WZN2). Of a picture that stood still too: a
        // held thread stops it as well as a stuck decoder does (F3J3SVVA #17, #20 couldn't tell).
        if (isPictureKind(kind)) {
            PlaybackThreadHolds.addDetails(failure, getHoldsWindowMs(kind, sample));
        }

        // The clock crawled: how long, how far it moved meanwhile and the frames shown (see PlaybackHealth#KIND_CLOCK_CRAWL)
        if (PlaybackHealth.KIND_CLOCK_CRAWL.equals(kind)) {
            long crawlFrames = mHealth.getCrawlFrames();
            failure.detail("crawlMs", mHealth.getCrawlMs());
            failure.detail("crawlMovedMs", mHealth.getCrawlMovedMs());
            failure.detail("crawlFrames", crawlFrames >= 0 ? crawlFrames : null);
            failure.detail("crawlShown", mHealth.isCrawlShown());
        }

        // The position went back with no seek: the audio clock started over from earlier media, and the picture waits for it (KR3PR5X5
        // #2: 23:56.5, then 23:50.4, the picture still for 5.5 s; told only by its trail)
        long clockBackMs = mHealth.getClockBackMs();

        if (clockBackMs > 0 && (PlaybackHealth.KIND_START_FROZEN.equals(kind) || PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind)
                || PlaybackHealth.KIND_FRAME_DROPS.equals(kind))) {
            failure.detail("clockBackMs", clockBackMs);
        }

        // The position stands still with the picture: the clock's, as a start freeze whose clock stood still (see above)
        boolean isClockStuck = PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) && mHealth.isClockStuck();

        if (isClockStuck) {
            failure.detail("frozenMs", mHealth.getClockStillMs());
            failure.detail("clockStill", true);
        }

        // Paused on a picture standing still: it didn't end by itself, the pause ended it (see PlaybackHealth#getPauseFrozenMs)
        long pauseFrozenMs = mHealth.getPauseFrozenMs();

        if (pauseFrozenMs >= 0 && (PlaybackHealth.KIND_START_FROZEN.equals(kind) || PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind))) {
            failure.detail("frozenMs", pauseFrozenMs);
            failure.detail("endedByPause", true);
        }

        // A frozen picture whose clock moved on has them too: 7 freezes of a tunneled decoder had none, nothing told whether the frames
        // after a seek or a codec change were ever shown (CGHFJ3BZ, 18CK8PQ0, 0YX6EKC1). A crawling clock's tell where it went, and what
        // its audio clock did.
        if (PlaybackHealth.KIND_START_FROZEN.equals(kind) || PlaybackHealth.KIND_FRAME_DROPS.equals(kind)
                || PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) || PlaybackHealth.KIND_CLOCK_CRAWL.equals(kind)) {
            JSONArray trail = toJson(mHealth.getStartTrail());

            if (trail.length() > 0) {
                failure.detail("startTrail", trail);
            }

            // Past the start too: the audio clock starts over after a seek, a pause or buffering
            JSONArray resumeTrail = toJson(mHealth.getResumeTrail());

            if (resumeTrail.length() > 0) {
                failure.detail("resumeTrail", resumeTrail);
                failure.detail("resumedBy", mHealth.getResumedBy());
            }

            if (mAudioClockInfo != null) {
                failure.detail("audioFramesMismatches", mAudioClockInfo.framesMismatches);
                failure.detail("audioClockMismatches", mAudioClockInfo.clockMismatches);
                failure.detail("audioBadLatencies", mAudioClockInfo.badLatencies);
                failure.detail("audioHoldReleases", mAudioClockInfo.holdReleases);
                failure.detail("audioLongestHoldMs", mAudioClockInfo.longestHoldMs);
                failure.detail("audioHoldSkips", mAudioClockInfo.holdSkips);
            }
        }

        if (PlaybackHealth.KIND_FRAME_DROPS.equals(kind)) {
            // The drops' window, and whether they're one skip to a keyframe rather than ones that go on (PQTQ5DCK: 1.8% of the frames,
            // all of them one skip)
            failure.detail("oneSkip", mHealth.isDropsOneSkip());
            failure.detail("dropsWindow", toJson(mHealth.getDropsWindow(sample.nowMs)));
            // Counted from where a start's or a resume's decoder caught up to its position: drops that went on past it, not of it
            // (MD8RQZM2 #1: a catch-up ended too soon, its drops were counted)
            failure.detail("afterCatchUp", mHealth.isDropsAfterCatchUp());
            // The clock stood still in the drops' window: the device held, and the drops are its catch-up (CQ4YADYT #1)
            failure.detail("afterStillClock", mHealth.isDropsAfterStillClock(sample.nowMs));
            // What the screen showed of it (see FrameThinning)
            float newPictures = mHealth.getNewPicturesPerSecond();

            if (newPictures >= 0 && sample.refreshRate > 0) {
                failure.detail("newPicturesPerSecond", Math.round(newPictures * 10) / 10d);
            }

            // Of every drops' record: 60 fps shown on a 50 or 30 Hz screen drops whatever the decoder does, and E4BHS0RP's didn't say
            failure.detail("refreshRate", sample.refreshRate > 0 ? Math.round(sample.refreshRate * 100) / 100d : null);

            // The device held in the drops' window, its main thread or all of it: the drops are its catch-up, not the codec's (see
            // ErrorFixerController#onHealthFailure, FrameDropCodecs). A82ZMX0Z #9-#12 and #15, MGVXCBXR #2-#3 and the Proeletronic
            // box's starts counted such bursts against their codec.
            boolean isDropsAtHold = isDropsAtHold(failure, sample.nowMs);
            failure.detail("dropsAtHold", isDropsAtHold);

            // Let go as the hold's: counted again from now, reported again if they go on (see PlaybackHealth#onDropsAtHold)
            if (isDropsAtHold) {
                mHealth.onDropsAtHold(sample.nowMs);
            }

            // Reported once more after a report that got no fix: they went on in the same play (see PlaybackHealth#onDropsUnfixed)
            failure.detail("dropsAgain", mHealth.isDropsReportedAgain() ? true : null);
            long dropsAgainMs = mHealth.getDropsAgainMs(sample.nowMs);
            failure.detail("dropsAgainAfterMs", dropsAgainMs >= 0 ? dropsAgainMs : null);
        }

        // A tunneled decoder shows the frames itself: where it's at against the position (see TunneledFrames)
        VideoDecoderState.addTunnelingDetails(failure);

        // A track too small to carry a sound (see PlaybackHealth#isSoundlessBitrate): the video has none, the stream worked
        int soundlessKbps = PlaybackHealth.KIND_AUDIO_SILENT.equals(kind) ? getSoundlessAudioKbps() : -1;

        // Silent for all it played (the stream's), or for a long stretch of a sound that came (a quiet part: the video's): the fix is of the
        // first (see ErrorFixerController#applySilentAudioFallback)
        if (PlaybackHealth.KIND_AUDIO_SILENT.equals(kind)) {
            failure.detail("silentFromStart", PlaybackHealth.isSilentFromStart(sample));

            if (soundlessKbps >= 0) {
                failure.detail("soundlessAudioKbps", soundlessKbps);
            }
        }

        // The stream that didn't work: frame drops and stalls play, worse. A clock that stands still isn't the video stream's. Nor a
        // soundless track's silence (QNXREAK6 #1-#3: a 35 s Short's Opus at 3 kbps, its audio counted failed each time it was played).
        if (PlaybackHealth.KIND_NO_VIDEO.equals(kind) && mHasSurface || PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) && !isClockStuck) {
            FormatAttempts.onStreamFailed(true);
        } else if (PlaybackHealth.KIND_AUDIO_SILENT.equals(kind) && PlaybackHealth.isSilentFromStart(sample) && soundlessKbps < 0) {
            // Taken back if its sound comes back (see FormatAttempts#onSoundBack): a silent intro is the video's
            FormatAttempts.onAudioSilent();
        }

        try {
            // A fix, with its actions recorded (see ErrorFixerController#onHealthFailure)
            mEventListener.onHealthFailure(kind, failure);

            // Drops that went on past any hold, and nothing was done about them: counted again, and lowered if they go on. One skip to
            // a keyframe too: a jump in the picture is let go, but drops that go on after it are reported again (0PH4WF62 #1: read as
            // one skip, AV1 1440p60 at 2x went on to drop 28,007 frames in 6 min with nothing more said or done).
            if (PlaybackHealth.KIND_FRAME_DROPS.equals(kind) && failure.getActions().isEmpty()) {
                mHealth.onDropsUnfixed(sample.nowMs, Boolean.TRUE.equals(failure.getDetail("oneSkip")));
            }

            // Fewer of its frames decoded in the same play (see ErrorFixerController#applyFrameThinning): counted again from there
            if (PlaybackHealth.KIND_FRAME_DROPS.equals(kind) && failure.getActions().contains("thin_frames:" + FrameThinning.getTarget())) {
                mHealth.onFramesThinned(sample.nowMs);
            }

            // Its decoder flushed: a freeze after it is reported again, its fix the engine's restart (see PlaybackHealth#onDecoderFlushed)
            if (PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) && failure.getActions().contains("flush_decoder")) {
                mHealth.onDecoderFlushed();
            }
        } finally {
            // Recorded as before whatever the fix did
            failure.record();
        }
    }

    /**
     * Where the picture was shown, and how late the samples ran: a gap in a failure's rows is a surface gone, or the main thread held up
     * (a late sample), not a player that stopped. MGVXCBXR #1's 16 s, #2's 6.6 s and #3's 4 s without a drops row couldn't be told apart.
     */
    private void addSamplingDetails(PlayerFailure failure, PlaybackHealth.Sample sample) {
        // No surface: since it went (none told when it never had one since the player was set)
        if (!mHasSurface) {
            failure.detail("hasSurface", false);

            if (mSurfaceLostAtMs >= 0) {
                failure.detail("noSurfaceForMs", Math.max(0, sample.nowMs - mSurfaceLostAtMs));
            }
        }

        // Lost since the source was prepared, whether it's back or not (onSurfaceSizeChanged 0x0)
        if (mSurfaceLosses > 0) {
            failure.detail("surfaceLosses", mSurfaceLosses);
            failure.detail("surfaceLostAgoMs", Math.max(0, sample.nowMs - mLastSurfaceLossMs));
            failure.detail("surfaceBackAgoMs", mLastSurfaceBackMs >= 0 ? Math.max(0, sample.nowMs - mLastSurfaceBackMs) : null);
        }

        failure.detail("sampleLateMs", sample.tickLateMs >= 0 ? sample.tickLateMs : null);
        long longestLateMs = mHealth.getLongestLateMs(sample.nowMs);
        failure.detail("longestSampleLateMs", longestLateMs >= 0 ? longestLateMs : null);
    }

    /**
     * The frame drops reported came with the device held in their window (see PlaybackHealth#getDropsWindow): a main-thread hold of
     * DROPS_HOLD_MS or more (see MainThreadHolds#addDetails, added to the failure before), a playback-thread hold of
     * DROPS_PLAYBACK_HOLD_MS or more (see PlaybackThreadHolds#addDetails, added before too), a surface lost or back in the window, a
     * sample late by a second or more, or the picture standing still (see PlaybackHealth#isDropsAtStillOrLate). Weighed against how
     * long it held: more drops than it can have made late are the decoder's own (see PlaybackHealth#isMoreThanHold), and as few as a
     * shorter hold made late are its (see DROPS_WEIGHED_HOLD_MS).
     */
    private boolean isDropsAtHold(PlayerFailure failure, long nowMs) {
        float framesPerSecond = getPlayedFramesPerSecond();
        long dropped = mHealth.getDroppedInWindow();

        if (mHealth.isDropsAtStillOrLate(nowMs, framesPerSecond)) {
            return true;
        }

        // The playback thread held in the window: the renderers stood, and their frames came late after it. MJVAAQGF #3: 31 of 42 drops
        // in the window's last 0.5 s, right after the user's seeks and three subtitle toggles, the playback thread held 466 ms; taken
        // for the codec's, AVC 720p60 went to VP9 (54 plays of it on that TV, none failed).
        Object playbackHoldMs = failure.getDetail("playbackThreadHoldMs");

        long playbackMs = playbackHoldMs instanceof Number ? ((Number) playbackHoldMs).longValue() : -1;

        if (playbackMs >= DROPS_PLAYBACK_HOLD_MS && !PlaybackHealth.isMoreThanHold(dropped, playbackMs, framesPerSecond)) {
            return true;
        }

        // The start's drops: a hold just before it began to play counts too, its frames late from the first. 3JX6THBE #1 and 7ZBXTZ05 #1:
        // a 577 ms Choreographer frame ended 0.2 s before playing, and the start's burst of 36 of 106 frames was taken for the codec's.
        // The window's first sample ran late too when the main thread held just before it: the hold ended in that gap. M9VD87Y0 #2: a
        // 527 ms hold (layout 483 ms) ended 18 ms before the window, its first sample 710 ms late, and the 40 frames of its catch-up at
        // 1.5x were taken for AV1's: the codec was switched and counted against for 30 days.
        long lookBackMs = mHealth.getDropsWindowMs(nowMs) + (mHealth.isDropsOfStart(nowMs) ? START_HOLD_LOOKBACK_MS : 0)
                + mHealth.getDropsWindowLateMs();

        // The surface was lost in the window: the decoder was handed another when it came back, and its frames caught up after.
        // MJVAAQGF #1: 46 of the window's 53 drops in its last 0.57 s at the end screen, the surface lost 2.7 s before the report; taken
        // for the codec's, the next AVC video was given the VP9 decoder (see MediaCodecRenderer#onInputFormatChanged).
        if (isSurfaceChangedWithin(nowMs, lookBackMs)) {
            return true;
        }

        // Any hold that ended in the window (or goes on): the longest since the prepare, below, misses a shorter one in the window when
        // a longer one came before it
        long mainMs = MainThreadHolds.getLongestHoldSince(nowMs - lookBackMs);

        if (mainMs >= DROPS_HOLD_MS && !PlaybackHealth.isMoreThanHold(dropped, mainMs, framesPerSecond)) {
            return true;
        }

        // A shorter one, of either thread or that a sample was late by, with no more frames dropped than were due while it lasted.
        // 84D5PDKT #1: 33 frames of 60 a second at a start, the main thread held 430 ms and a sample 516 ms late, and the video played
        // its 29.5 minutes at 30 fps.
        long heldMs = Math.max(Math.max(mainMs, playbackMs), mHealth.getLongestLateMs(nowMs));

        if (heldMs >= DROPS_WEIGHED_HOLD_MS && framesPerSecond > 0
                && dropped <= heldMs * framesPerSecond / 1_000 * DROPS_WEIGHED_HOLD_RATIO) {
            return true;
        }

        // The longest hold since the source was prepared, and how long ago it ended (0 for one going on)
        Object holdMs = failure.getDetail("mainThreadHoldMs");
        Object holdAgoMs = failure.getDetail("mainThreadHoldAgoMs");

        if (!(holdMs instanceof Number) || ((Number) holdMs).longValue() < DROPS_HOLD_MS || !(holdAgoMs instanceof Number)
                || ((Number) holdAgoMs).longValue() > lookBackMs
                || PlaybackHealth.isMoreThanHold(dropped, ((Number) holdMs).longValue(), framesPerSecond)) {
            return false;
        }

        // Not when the window dropped enough before the hold began: drops that went on, not its catch-up (see
        // PlaybackHealth#isDropsBefore)
        long holdStartMs = nowMs - ((Number) holdAgoMs).longValue() - ((Number) holdMs).longValue();

        return !mHealth.isDropsBefore(holdStartMs);
    }

    /**
     * The first play since the source was prepared is the start. Past it, a play is after a seek, a pause or buffering: its audio
     * clock started over, the seconds from here are sampled closely as the start's are.
     */
    private void onHealthPlaying() {
        if (!mHasPlayedSource) {
            mHasPlayedSource = true;

            // Another player since a video at another speed starts at 1x and tells no change: the same speed picked in this one would be
            // none (see PlaybackHealth#onSpeedChanged)
            if (mPlayer != null) {
                mHealth.onSpeedChanged(mPlayer.getPlaybackParameters().speed);
            }

            // Prepared again past the start of the format, its seconds from here are a resume's (see PlaybackHealth#onStarted)
            if (!mHealth.onStarted(SystemClock.elapsedRealtime())) {
                return;
            }
        } else {
            mHealth.onResumed(SystemClock.elapsedRealtime());
        }

        if (mPlayer != null) {
            // Where it is as it plays again: the trail's first sample
            Utils.removeCallbacks(mHealthCheck);
            postHealthCheck(0);
        }
    }

    /**
     * The start's clock doesn't move with the media loaded (see StartClock): the sound's AudioTrack is made again, by a seek to the next
     * ms, inside the buffer (one to where it is does nothing, see ExoPlayerImplInternal#seekToInternal; a flush lets the track go, see
     * DefaultAudioSink#flush)
     */
    private void rebuildSound() {
        long positionMs = mPlayer.getCurrentPosition();
        long durationMs = mPlayer.getDuration();

        if (durationMs != C.TIME_UNSET && positionMs + 1 >= durationMs) {
            return;
        }

        Log.d(TAG, "The start's clock stands still at %s ms with its media loaded: the sound is made again", positionMs);
        setPositionMs(positionMs + 1);
    }

    private void onStartFrames(@Nullable PlaybackHealth.StartFrames frames) {
        if (frames != null) {
            VideoStarts.onFrames(frames, mStartClock.getRebuild(frames.videoId));
            maybeAddSpeedDrops(frames);
            maybeForgiveDrops(frames);
            maybeWarnOfSound(frames);
        }
    }

    /**
     * The device is about to refuse to play sound till it's restarted (see AudioTracksSinceBoot#onStartTimestamps): told while there's
     * time, once. The user of 5VFH2DDV's Shield was told only as the sound was gone, in the middle of a video, 1.7 to 11 h later.
     */
    private void maybeWarnOfSound(PlaybackHealth.StartFrames frames) {
        Format audio = mPlayer != null ? mPlayer.getAudioFormat() : null;

        // Surround sound passed through to the receiver has timestamps of its own, or none
        if (audio != null && (MimeTypes.AUDIO_AC3.equals(audio.sampleMimeType) || MimeTypes.AUDIO_E_AC3.equals(audio.sampleMimeType)
                || MimeTypes.AUDIO_E_AC3_JOC.equals(audio.sampleMimeType))) {
            return;
        }

        if (frames.audioClock != null && AudioTracksSinceBoot.onStartTimestamps(frames.playedMs, frames.audioClock.timestampState)) {
            MessageHelpers.showLongMessage(mContext, R.string.msg_device_sound_failing);
        }
    }

    /**
     * Faster than 1x, a start's first 10 s dropped START_SPEED_DROPS_RATIO of its frames or more, the device not held: the kind playing
     * drops at that rate (see FrameDropCodecs), though under what a frame_drops report takes. M9VD87Y0 at 1.5x: AV1 1080p50 was
     * reported and swapped for AVC, which dropped 81 of 802 frames in its first 10 s and 858 over 15 min, never reported, so AVC was
     * never counted, and #applySpeedCodec (ErrorFixerController) never went to the next size down. Not a start that held: a hold of the
     * audio clock (ZDE2XT95's SHIELD dropped 9-44 frames after each 496 ms one), of the main thread or a late sample (M9VD87Y0 #2's 40
     * frames after a 527 ms hold), a still picture, or a skip to a keyframe. Not a card's preview, nor tunneled (its frames aren't all
     * counted). Of a whole 10 s only: one ended sooner by a format switch was of the format before. Nor one whose speed changed in its
     * 10 s: the decoder's catch-up after the change is in them (see PlaybackHealth#onSpeedChanged), and part of them at the speed before.
     */
    private void maybeAddSpeedDrops(PlaybackHealth.StartFrames frames) {
        float speed = PlaybackSpeed.get();
        long total = frames.renderedFrames + frames.droppedFrames;
        PlaybackHealth.StartAudioClock audio = frames.audioClock;

        if (mIsEmbed || mPlayer == null || speed <= 1 || frames.videoId == null || !frames.isWhole() || VideoDecoderState.isTunneling()
                || total <= 0 || frames.droppedFrames < START_SPEED_DROPS_MIN || frames.droppedFrames < START_SPEED_DROPS_RATIO * total
                || frames.droppedToKeyframes > 0 || frames.longestFrozenMs >= DROPS_HOLD_MS || (audio != null && audio.holdReleases > 0)
                || mHealth.isSpeedChangedInPlay()) {
            return;
        }

        long nowMs = SystemClock.elapsedRealtime();

        // Its 10 s and the lookback before them, as #isDropsAtHold's
        if (MainThreadHolds.getLongestHoldSince(nowMs - frames.playedMs - START_HOLD_LOOKBACK_MS) >= DROPS_HOLD_MS
                || mHealth.getLongestLateMs(nowMs) >= DROPS_HOLD_MS) {
            return;
        }

        Format format = mPlayer.getVideoFormat();
        String codec = format != null && format.codecs != null ? TrackSelectorUtil.codecNameShort(format.codecs) : null;
        int size = format != null ? Math.min(format.width, format.height) : -1;

        // Of one thinned, the drops are counted as they come, for what was decoded then (see #maybeThinFrames)
        if (codec == null || size <= 0 || format.frameRate <= 0 || FrameThinning.isThinned(codec, format.frameRate, speed)) {
            return;
        }

        String kind = FrameDropCodecs.kindOf(codec, size, format.frameRate, speed);
        int videos = FrameDropCodecs.add(mContext, kind, frames.videoId);
        Log.d(TAG, "The start dropped %s of %s frames at %sx: %s, on %s videos", frames.droppedFrames, total, speed, kind, videos);
    }

    /**
     * The video's first 10 s dropped hardly a frame at the rate it's decoded at, at any speed: the kind it played on keeps up, and one
     * video that dropped on it counts no more (see FrameDropCodecs#onPlayedClean). Of a whole 10 s at one speed, as #maybeAddSpeedDrops.
     * Not a card's preview, nor tunneled (its frames aren't all counted), nor one thinned (other drops are counted for it, see
     * FrameThinning).
     */
    private void maybeForgiveDrops(PlaybackHealth.StartFrames frames) {
        float speed = PlaybackSpeed.get();
        long total = frames.renderedFrames + frames.droppedFrames;
        Format format = mPlayer != null ? mPlayer.getVideoFormat() : null;

        if (mIsEmbed || format == null || speed <= 0 || frames.videoId == null || !frames.isWhole() || VideoDecoderState.isTunneling()
                || total <= 0 || frames.droppedFrames > START_CLEAN_DROPS_RATIO * total || frames.droppedToKeyframes > 0
                || mHealth.isSpeedChangedInPlay()) {
            return;
        }

        String codec = format.codecs != null ? TrackSelectorUtil.codecNameShort(format.codecs) : null;
        int size = Math.min(format.width, format.height);

        if (codec == null || size <= 0 || format.frameRate <= 0 || FrameThinning.isThinned(codec, format.frameRate, speed)
                || frames.renderedFrames < START_CLEAN_SHOWN_RATIO * format.frameRate * speed * frames.playedMs / 1_000) {
            return;
        }

        FrameDropCodecs.onPlayedClean(mContext, FrameDropCodecs.kindOf(codec, size, format.frameRate, speed), frames.videoId);
    }

    /**
     * Faster than 1x, an AVC video drops frames in the last seconds, as few as #maybeAddSpeedDrops counts, the device not held, and the
     * screen gets fewer new pictures than it would with fewer frames decoded: they are from now on (see FrameThinning#onDropped), in the
     * player that plays, nothing reloaded. Under what a frame_drops report takes: a Sansui's AVC 1080p50 at 1.5x dropped 9-19 % of its
     * first 10 s and got no fix (M9VD87Y0, 1FYC7KC1). The report's own fix does the same (see ErrorFixerController#applyFrameThinning).
     * Not a card's preview, nor tunneled (its frames aren't all counted).
     */
    @VisibleForTesting
    void maybeThinFrames(PlaybackHealth.Sample sample) {
        float speed = PlaybackSpeed.get();
        Format format = mPlayer != null ? mPlayer.getVideoFormat() : null;
        String videoId = sample.videoId;

        if (mIsEmbed || format == null || videoId == null || !sample.isPlaying || VideoDecoderState.isTunneling() || FrameThinning.isSpent()
                || !mHealth.isDropping(START_SPEED_DROPS_MIN, START_SPEED_DROPS_RATIO) || mHealth.isDropsOneSkip()) {
            return;
        }

        String codec = format.codecs != null ? TrackSelectorUtil.codecNameShort(format.codecs) : null;
        int size = Math.min(format.width, format.height);

        if (size <= 0 || !FrameThinning.canThin(codec, format.frameRate, speed) || TrackSelectorUtil.isFrameRateBeyondDecoder(format)
                || isHeldInDropsWindow(sample.nowMs)) {
            return;
        }

        float newPictures = mHealth.getNewPicturesPerSecond();
        int target = FrameThinning.onDropped(mContext, videoId, codec, size, format.frameRate, speed, newPictures, sample.refreshRate);

        if (target > 0) {
            Log.d(TAG, "%sp%s at %sx, %s new pictures a second: %s frames a second decoded from now on", size, format.frameRate, speed,
                    newPictures, target);
            mHealth.onFramesThinned(sample.nowMs);
        }
    }

    /**
     * As #isDropsAtHold, of drops with no failure: the device was held in their window, or just before it
     */
    private boolean isHeldInDropsWindow(long nowMs) {
        long lookBackMs = mHealth.getDropsWindowMs(nowMs) + START_HOLD_LOOKBACK_MS;

        return mHealth.isDropsAtStillOrLate(nowMs) || mHealth.getLongestLateMs(nowMs) >= DROPS_HOLD_MS
                || isSurfaceChangedWithin(nowMs, lookBackMs)
                || MainThreadHolds.getLongestHoldSince(nowMs - lookBackMs) >= DROPS_HOLD_MS
                || PlaybackThreadHolds.getLongestHoldMs(lookBackMs) >= DROPS_PLAYBACK_HOLD_MS;
    }

    /**
     * The surface was lost in the last ms given, or came back in them, however long before it was lost: the decoder begins at the keyframe
     * before the position then, and drops its way up to it. JHX5G8QQ #1: 199 of 247 frames dropped in the 2 s after the picture came
     * back from 12.2 s behind another screen. So does one made as the video was turned on again (769BGYCD #1-#3, see Plays#onVideoOff).
     */
    private boolean isSurfaceChangedWithin(long nowMs, long withinMs) {
        long videoOnAgoMs = mIsEmbed ? -1 : Plays.getVideoOnAgoMs();

        return mLastSurfaceLossMs >= 0 && nowMs - mLastSurfaceLossMs <= withinMs
                || mLastSurfaceBackMs >= 0 && nowMs - mLastSurfaceBackMs <= withinMs
                || videoOnAgoMs >= 0 && videoOnAgoMs <= withinMs;
    }

    /**
     * Of the video played, at its speed: 0 when not known
     */
    private float getPlayedFramesPerSecond() {
        Format format = mPlayer != null ? mPlayer.getVideoFormat() : null;

        return format != null && format.frameRate > 0 ? format.frameRate * mPlayer.getPlaybackParameters().speed : 0;
    }

    private static JSONArray toJson(List<long[]> rows) {
        JSONArray result = new JSONArray();

        for (long[] row : rows) {
            JSONArray item = new JSONArray();

            for (long value : row) {
                item.put(value);
            }

            result.put(item);
        }

        return result;
    }

    private void applyShield720pFix() {
        PlayerData playerData = PlayerData.instance(mContext);
        mTrackSelectorManager.selectTrack(FormatItem.toMediaTrack(playerData.getFormat(FormatItem.TYPE_VIDEO)));
        mTrackSelectorManager.selectTrack(FormatItem.toMediaTrack(playerData.getFormat(FormatItem.TYPE_AUDIO)));
        mTrackSelectorManager.selectTrack(FormatItem.toMediaTrack(playerData.getFormat(FormatItem.TYPE_SUBTITLE)));
    }

    public void openSabr(MediaItemFormatInfo formatInfo) {
        MediaSource mediaSource = buildSource(() -> mMediaSourceFactory.fromSabrFormatInfo(formatInfo));
        openMediaSource(mediaSource);
    }

    /**
     * The streams of the SABR video playing, fetched again before they expire: the source goes on with them (see
     * SabrManifestParser#refresh), its buffer plays on
     *
     * @return whether they were put in use: not when another source plays, or they don't fit it (e.g. other formats)
     */
    public boolean refreshSabr(MediaItemFormatInfo formatInfo) {
        SabrManifest manifest = mSabrManifest;

        return mPlayer != null && manifest != null && SabrManifestParser.refresh(manifest, formatInfo);
    }

    public void openDash(MediaItemFormatInfo formatInfo) {
        MediaSource mediaSource = buildSource(() -> mMediaSourceFactory.fromDashFormatInfo(formatInfo));
        openMediaSource(mediaSource);
    }

    public void openDash(InputStream dashManifest) {
        MediaSource mediaSource = buildSource(() -> mMediaSourceFactory.fromDashManifest(dashManifest));
        openMediaSource(mediaSource);
    }

    public void openDashUrl(String dashManifestUrl) {
        MediaSource mediaSource = buildSource(() -> mMediaSourceFactory.fromDashManifestUrl(dashManifestUrl));
        openMediaSource(mediaSource);
    }

    public void openHlsUrl(String hlsPlaylistUrl) {
        MediaSource mediaSource = buildSource(() -> mMediaSourceFactory.fromHlsPlaylist(hlsPlaylistUrl));
        openMediaSource(mediaSource);
    }

    public void openUrlList(List<String> urlList) {
        MediaSource mediaSource = buildSource(() -> mMediaSourceFactory.fromUrlList(urlList));
        openMediaSource(mediaSource);
    }

    public void openMerged(MediaItemFormatInfo formatInfo, String hlsPlaylistUrl) {
        MediaSource dashMediaSource = buildSource(() -> mMediaSourceFactory.fromDashFormatInfo(formatInfo));
        MediaSource hlsMediaSource = buildSource(() -> mMediaSourceFactory.fromMergedHlsPlaylist(hlsPlaylistUrl));
        openMediaSource(new MergingMediaSource(dashMediaSource, hlsMediaSource));
    }

    public void openMerged(InputStream dashManifest, String hlsPlaylistUrl) {
        MediaSource dashMediaSource = buildSource(() -> mMediaSourceFactory.fromDashManifest(dashManifest));
        MediaSource hlsMediaSource = buildSource(() -> mMediaSourceFactory.fromMergedHlsPlaylist(hlsPlaylistUrl));
        openMediaSource(new MergingMediaSource(dashMediaSource, hlsMediaSource));
    }

    /**
     * What the video buffers before it plays (see StartBuffer): a card's preview, a Short and a live stream start as soon as they can
     */
    @VisibleForTesting
    int getStartBufferMs() {
        Video video = getVideo();

        return mIsEmbed || video == null || video.isLive || video.isShorts ? 0 : PlayerTweaksData.instance(mContext).getStartBufferMs();
    }

    /**
     * Its time, a step of the start's open stage (see VideoStarts#timeOpenValue)
     */
    private static MediaSource buildSource(VideoStarts.Step<MediaSource> build) {
        return VideoStarts.timeOpenValue(VideoStarts.STAGE_MEDIA_SOURCE, null, build);
    }

    private void openMediaSource(MediaSource mediaSource) {
        mResumePositionMs = -1; // the previous source's
        mLoadedSubtitles = null;
        mLoadedSubtitlesFormat = null;
        mStartSeekMs = -1;
        mStartPositionMs = -1;
        mPlacedStartMs = -1;
        mIsPlacedStartPending = false;
        mPendingKeyframeMs = -1;
        cancelKeyframeRecheck();
        mFrameStepper.reset();
        mRangeMuter.reset();
        // Fixes occasional video artifacts and problems with quality switching. The decoders are kept (see #resetPlayerState): their init
        // took 0.6-1.9 s of each start on Q9Z128AF and MGVXCBXR.
        resetPlayerState();
        setQualityInfo("");
        setQualityBadges(Collections.emptyList());

        mTrackSelectorManager.setMergedSource(mediaSource instanceof MergingMediaSource);
        mTrackSelectorManager.invalidate();
        mIsNoPlayableVideoTold = false;
        mOnSourceChanged = true;
        Video video = getVideo();
        // Each controller's part, of those that take long (see PlaybackPresenter#onSourceChanged)
        VideoStarts.timeOpenStep(VideoStarts.STAGE_SOURCE_CHANGED, null, () -> mEventListener.onSourceChanged(video));
        // Not a card's preview's: it may open one meanwhile
        if (!mIsEmbed) {
            HlsMergeTimes.onOpened(mContext, video != null ? video.videoId : null, mediaSource instanceof MergingMediaSource,
                    DeviceCapabilities.getNetworkTransport(mContext));
        }
        // The engine its factory was built with: the settings may give another by now (see ExoMediaSourceFactory#getBuiltEngine)
        VideoStarts.onPrepare(mMediaSourceFactory.getBuiltEngine());
        FormatAttempts.onPrepare();
        // The same video again (a reload) goes on with the loads that failed before it
        LoadErrors.onPrepare(video != null ? video.videoId : null);
        RendererWaits.onPrepare();
        VideoDecoderState.onPrepare();
        Connections.onPrepare();
        InitResends.onPrepare();
        mHealth.onPrepare();
        mStartClock.onPrepare();
        // What holds the main thread while it starts (see MainThreadHolds#addDetails)
        MainThreadHolds.onPrepare();
        // Of this source: one gone now is still told (see #addSamplingDetails)
        mSurfaceLosses = 0;
        mLastSurfaceLossMs = -1;
        mLastSurfaceBackMs = -1;
        // A play of its own: whether the video is known silent is read again (see #checkSilentVideo)
        mSoundVideoId = null;
        mHasPlayedSource = false;
        mSabrManifest = mediaSource instanceof SabrMediaSource ? ((SabrMediaSource) mediaSource).getManifest() : null;
        placeStart(mediaSource);
        // The source before's loads go with it
        VideoStarts.onLoadCanceller(VideoStarts.CANCELLED_BY_SOURCE);
        StartBuffer.onVideo(mPlayer, getStartBufferMs());
        // Its position kept when it was placed, 0:00 else
        mPlayer.prepare(mediaSource, mPlacedStartMs < 0, true);
        // Where its seeks are from till one is told (see AnalyticsListener#onSeekStarted): one of the source before may not be done
        mSeekFromMs = mPlayer.getCurrentPosition();
        // Its first seconds are looked at closely: the check may be 2 s away, past its first frame
        Utils.removeCallbacks(mHealthCheck);
        postHealthCheck(PlaybackHealth.START_TICK_MS);
    }

    /**
     * The source being opened begins there (see PlayerEngine#setStartPositionMs)
     */
    public void setStartPositionMs(long positionMs, boolean isResume) {
        mStartPositionMs = positionMs;
        mIsStartResume = isResume;
    }

    /**
     * The source is sent to where it begins before it's prepared: its first requests are for the media there. Sent there once its tracks
     * were known, it had asked for the media at 0:00 meanwhile, cut off 2-509 ms later (129 starts on 24 devices; ZD2DGF9V, 12 of 34
     * starts on a line that took 2-14 s for its first segments). Only SABR's and the formats' DASH: their manifest says at once how long
     * the video is and where its media is.
     */
    private void placeStart(MediaSource mediaSource) {
        long positionMs = mStartPositionMs;
        mStartPositionMs = -1;

        if (positionMs <= 0 || !(mediaSource instanceof SabrMediaSource || mediaSource instanceof DashMediaSource)) {
            return;
        }

        if (!mPlayer.getCurrentTimeline().isEmpty()) {
            // A source that failed keeps its timeline (only one that didn't is stopped, see #resetPlayerState): the position would be
            // taken as one in it
            mPlayer.stop(true);
        }

        PlayerCommands.onSeek(PlayerCommands.SOURCE_APP, positionMs);
        Video video = getVideo();
        long liveEndMs = video != null && video.isLive ? video.getLiveDurationMs() : -1;
        VideoStarts.onSeek(positionMs, -1, liveEndMs > 0 ? liveEndMs : -1);
        mPlacedStartMs = positionMs;
        mIsPlacedStartPending = true;
        mIsAudioLoadedSinceResume = false;

        // As #setResumePositionMs and #setPositionMs have it for the keyframe
        if (mIsStartResume) {
            mResumePositionMs = positionMs;
            startKeyframeDecision();
        } else {
            mStartSeekMs = positionMs;
        }

        mPlayer.seekTo(positionMs);
    }

    /**
     * The source began there (see #placeStart) and is there still, nothing played yet: sending it there again changes nothing
     */
    private boolean isPlacedAt(long positionMs) {
        return mPlayer != null && mPlacedStartMs >= 0 && !mHasPlayedSource && positionMs == mPlacedStartMs
                && Math.abs(mPlayer.getCurrentPosition() - positionMs) <= 1;
    }

    public long getPositionMs() {
        if (mPlayer == null) {
            return -1;
        }

        long framePositionMs = mFrameStepper.getPositionMs();

        return framePositionMs != -1 ? framePositionMs : mPlayer.getCurrentPosition();
    }

    /**
     * NOTE: Pos gathered from content block data may slightly exceed video duration
     * (e.g. 302200 when duration is 302000).
     */
    public void setPositionMs(long positionMs) {
        if (isPlacedAt(positionMs)) {
            return;
        }

        // Not made: the resume going on and its keyframe stay as they are
        if (isRewindRefused(positionMs)) {
            PlayerCommands.onSeekRefused(PlayerCommands.SOURCE_APP, positionMs);
            return;
        }

        mResumePositionMs = -1; // another seek: the resume's is done with
        mStartSeekMs = -1;
        mPlacedStartMs = -1;
        mIsPlacedStartPending = false;
        mPendingKeyframeMs = -1;
        cancelKeyframeRecheck();

        // Url list videos at load stage has undefined (-1) length. So, we need to remove length check.
        if (canSeekTo(positionMs)) {
            PlayerCommands.onSeek(PlayerCommands.SOURCE_APP, positionMs);
            // A live one's says where it was and the live end, which a jump to the end went by (2M1DY5CD -BwLZBMKW4g): the end as the
            // player's screen gives it (see PlaybackFragment#getDurationMs), the video's live duration for a SABR window longer than a
            // day, not the window's 48 h
            Video video = getVideo();
            boolean isLive = video != null && video.isLive;
            long liveEndMs = -1;

            if (isLive) {
                long durationMs = getDurationMs();
                long liveDurationMs = video.getLiveDurationMs();
                liveEndMs = durationMs > Video.MAX_LIVE_DURATION_MS && liveDurationMs != 0 ? liveDurationMs : durationMs;
            }

            VideoStarts.onSeek(positionMs, isLive ? mPlayer.getCurrentPosition() : -1, liveEndMs,
                    isLive ? getLiveWindowEndAgoMs() : C.TIME_UNSET);

            // Before the source first played: a start sent to a position (see #maybeResumeFromKeyframe). Not SponsorBlock's skips,
            // made while it plays.
            if (!mHasPlayedSource) {
                mStartSeekMs = positionMs;
                mIsAudioLoadedSinceResume = false;
            }

            mPlayer.seekTo(positionMs);
        }
    }

    /**
     * A seek back on a live stream its server plays at one position only (see LiveEdge#isRewindRefused): not made, by this controller
     * or by the player's controls and the media session, which seek without it (see PlaybackFragment). A SABR source's only: the same
     * stream's format URLs gave each segment asked for, back to 24 h.
     *
     * @param positionMs where to, C.TIME_UNSET for the default position (a live stream's live one)
     */
    public boolean isRewindRefused(long positionMs) {
        SabrManifest manifest = mSabrManifest;

        return mPlayer != null && manifest != null && positionMs != C.TIME_UNSET
                && LiveEdge.isRewindRefused(manifest.isPinnedToLiveEdge(), positionMs, mPlayer.getCurrentPosition());
    }

    /**
     * Of a live stream, how long before now the window the player has ends (its manifest's, as the server's clock gave it): C.TIME_UNSET
     * when unknown (e.g. no timeline yet). See VideoStarts#onSeek.
     */
    private long getLiveWindowEndAgoMs() {
        Timeline timeline = mPlayer.getCurrentTimeline();
        int windowIndex = mPlayer.getCurrentWindowIndex();

        if (timeline.isEmpty() || windowIndex >= timeline.getWindowCount()) {
            return C.TIME_UNSET;
        }

        Timeline.Window window = timeline.getWindow(windowIndex, new Timeline.Window());

        if (!window.isDynamic || window.windowStartTimeMs == C.TIME_UNSET || window.durationUs == C.TIME_UNSET) {
            return C.TIME_UNSET;
        }

        return System.currentTimeMillis() - (window.windowStartTimeMs + C.usToMs(window.durationUs));
    }

    /**
     * A resume (see VideoStateController): played from the keyframe before the position, once it's known (see #onDecodedFromKeyframe).
     * Before, every frame from that keyframe to the position was decoded unseen first (AWHPECZK zTkEMVxv6F8: 1661 ms for 210 frames
     * of a 4K stream on a Shield). Its keyframes aren't known before the seek (SABR has no segment index, DASH loads it later), so
     * SeekParameters.PREVIOUS_SYNC can't do it, and a global one would make SponsorBlock skip again and again. Only when the decoder
     * would take longer to get to the position than going back costs (see #maybeResumeFromKeyframe). Tunneled, the decoder shows no
     * frame on its way to the position and the picture stands still meanwhile: gone back to when the keyframe is
     * KeyframeResume#TUNNELED_MIN_GAP_MS or more before it, as a tunneled start sent to a position is (see #mStartSeekMs).
     */
    public void setResumePositionMs(long positionMs) {
        if (isPlacedAt(positionMs)) {
            return;
        }

        // Not made (see #setPositionMs, which says so): no resume begins
        if (isRewindRefused(positionMs)) {
            setPositionMs(positionMs);
            return;
        }

        mIsAudioLoadedSinceResume = false;
        setPositionMs(positionMs);
        mResumePositionMs = canSeekTo(positionMs) ? positionMs : -1;
        // A resume's own decision, not a start's
        mStartSeekMs = -1;
        startKeyframeDecision();
    }

    /**
     * Of a resume, or a tunneled start sent to a position (see #maybeResumeFromKeyframe): nothing told or asked of its keyframe yet
     */
    private void startKeyframeDecision() {
        mKeyframeRechecks = 0;
        mKeyframeDecision = null;
        mKeyframeDecodedFrames = 0;
        mKeyframeDecodingMs = 0;
        mKeyframeSkipStartMs = -1;
        mIsTunneledKeyframe = false;
    }

    /**
     * Where a decoder went against the resume's position, e.g. "148 ms after the resume's"
     */
    private static String describeOffBy(long offMs) {
        return Math.abs(offMs) + (offMs >= 0 ? " ms after the resume's" : " ms before the resume's");
    }

    private boolean canSeekTo(long positionMs) {
        return mPlayer != null && positionMs >= 0 && positionMs <= getDurationMs();
    }

    /**
     * On the playback thread: the decoder started from this keyframe to reach the position (see DebugInfoMediaCodecVideoRenderer)
     *
     * @param isTunneled told as a tunneled decoder was given the keyframe, of every position it's sent to
     */
    private void onDecodedFromKeyframe(long keyframeUs, long positionUs, boolean isTunneled) {
        Utils.post(() -> maybeResumeFromKeyframe(keyframeUs, positionUs, isTunneled));
    }

    /**
     * The resume goes back to the keyframe: its frames are shown from there at once. Inside the buffer: the samples from the keyframe
     * before the position are kept (see ExoPlayerInitializer#createLoadControl).
     * <p>
     * Tunneled, the start tells how far before the position its keyframe is, whatever is made of it (see
     * VideoStarts#onTunneledKeyframe): not of a start from 0:00, which is sent nowhere.
     * <p>
     * A tunneled start sent to a position that isn't a resume (e.g. a timecode's, see #mStartSeekMs) goes back as a tunneled resume
     * does: its picture stood still as the decoder got there unseen, and the freeze turned the user's tunneling off for it. It plays
     * from up to a keyframe interval before the time asked.
     */
    private void maybeResumeFromKeyframe(long keyframeUs, long positionUs, boolean isTunneled) {
        long resumeMs = mResumePositionMs;
        long behindMs = (positionUs - keyframeUs) / 1_000;

        // Not a resume, a tunneled start sent to a position: its keyframe as a resume's
        if (resumeMs < 0 && isTunneledStartKeyframe(isTunneled, mStartSeekMs, positionUs)) {
            resumeMs = mStartSeekMs;
            mStartSeekMs = -1;
            startKeyframeDecision();
        }

        if (resumeMs < 0) {
            // Not a resume's, nor a tunneled start's (e.g. a start that isn't tunneled, which stays exact, a seek once it played, or the
            // keyframe a resume went back to): nothing is made of it
            if (isTunneled && positionUs > 0) {
                VideoStarts.onTunneledKeyframe(behindMs, null);
            }

            return;
        }

        // Decoded to another position: not the resume's (e.g. the video track enabled later, where a resume had none). Its start says
        // so: a resume's decision went to the log only (see VideoStarts#onKeyframeResume).
        if (Math.abs(positionUs / 1_000 - resumeMs) > 1) {
            // By how much, e.g. "decoded to another position, 148 ms after the resume's": 8HZX9306's said nothing more, and its audio
            // delay of 148 ms behind it went unseen
            String decision = VideoStarts.KEYFRAME_OTHER_POSITION + ", " + describeOffBy(positionUs / 1_000 - resumeMs);

            if (isTunneled) {
                VideoStarts.onTunneledKeyframe(behindMs, decision);
            } else {
                VideoStarts.onKeyframeResume(decision);
            }

            return;
        }

        mResumePositionMs = -1;
        mIsTunneledKeyframe = isTunneled;
        mTunneledKeyframeBehindMs = behindMs;
        // At or just past it, in ms: a seek before it would find no keyframe in the buffer, and load the segment again
        long keyframeMs = (keyframeUs + 999) / 1_000;

        if (mPlayer == null || keyframeUs < 0 || resumeMs <= keyframeMs) {
            // At its keyframe: nothing to go back to, said all the same
            if (isTunneled) {
                VideoStarts.onTunneledKeyframe(behindMs, null);
            }

            return;
        }

        if (!isKeyframeWorthGoingBack(resumeMs, keyframeMs, false, false)) {
            return;
        }

        // The audio's first segment still loading: the seek back drops it and asks for the audio again (CX17FXZW 18:04:16: 1.65 s more
        // for it, the start took 4.6 s, where the other resumes played 54-116 ms after their seek). The decoder goes on to the position.
        // A segment's times don't tell where the audio starts: SABR's are of the segment before, or none, till one comes.
        // Not tunneled: its renderer is ready with no frame shown, so the player can play before the audio's load is done, and the wait
        // would end with its picture standing still (see #maybeResumeFromPendingKeyframe, which leaves a player that's ready alone).
        // The audio asked for again costs less than the picture still for the keyframe's distance and the user's tunneling turned off.
        if (!mIsAudioLoadedSinceResume && !mIsTunneledKeyframe) {
            // Gone back to once it's in, if the decoder hasn't reached the position by then (V9H5DRS0 20:21:31: the audio came 333 ms
            // later, then 1.9 s more went to 228 4K frames; F0SVV9N8 18:32:49: 4 ms later, then 1.5 s)
            Log.d(TAG, "Resume at %s ms, not from the keyframe at %s ms yet: its audio is still loading", resumeMs, keyframeMs);
            tellKeyframeDecision(VideoStarts.KEYFRAME_AUDIO_LOADING, false);
            mPendingKeyframeMs = keyframeMs;
            mPendingKeyframeResumeMs = resumeMs;
            return;
        }

        Log.d(TAG, "Resume from the keyframe at %s ms, not %s ms", keyframeMs, resumeMs);
        String decision = withAudioQueue(VideoStarts.KEYFRAME_GONE_BACK);
        PlayerCommands.onSeek(PlayerCommands.SOURCE_APP, keyframeMs);
        VideoStarts.onSeek(keyframeMs);
        mPlayer.seekTo(keyframeMs);
        // After its seek, which ends the decision before
        tellKeyframeDecision(decision, false, true);
    }

    /**
     * The keyframe a tunneled decoder was given is of the start's seek (see #mStartSeekMs): to its position, not to 0:00, which is sent
     * nowhere
     *
     * @param startSeekMs -1 for none
     * @param positionUs where the decoder was sent
     */
    @VisibleForTesting
    static boolean isTunneledStartKeyframe(boolean isTunneled, long startSeekMs, long positionUs) {
        return isTunneled && startSeekMs > 0 && Math.abs(positionUs / 1_000 - startSeekMs) <= 1;
    }

    /**
     * A resume not gone back to its keyframe, the decoder told to get to the position sooner (see #isKeyframeWorthGoingBack): asked
     * again once that time is up, while the decoder is short of the position. Gone back then, when it still saves the time going back
     * costs: an Amlogic box's AV1 decoder took 1.3 s where 408 ms was told (NBFFQG45 G1hi8wvhDjk 17:28:06).
     */
    private void recheckKeyframe() {
        long keyframeMs = mRecheckKeyframeMs;
        long resumeMs = mRecheckResumeMs;
        mRecheckKeyframeMs = -1;
        mRecheckResumeMs = -1;

        if (mPlayer == null || keyframeMs < 0 || mPlayer.getPlaybackState() == Player.STATE_READY
                || Math.abs(mPlayer.getCurrentPosition() - resumeMs) > 1) {
            return;
        }

        mKeyframeRechecks++;

        if (!isKeyframeWorthGoingBack(resumeMs, keyframeMs, false, true)) {
            return;
        }

        // The audio's first segment still loading: gone back to once it's in (see #maybeResumeFromKeyframe)
        if (!mIsAudioLoadedSinceResume) {
            Log.d(TAG, "Resume at %s ms, not from the keyframe at %s ms yet on its re-check: its audio is still loading", resumeMs,
                    keyframeMs);
            tellKeyframeDecision(VideoStarts.KEYFRAME_AUDIO_LOADING, true);
            mPendingKeyframeMs = keyframeMs;
            mPendingKeyframeResumeMs = resumeMs;
            return;
        }

        Log.d(TAG, "Resume from the keyframe at %s ms, not %s ms, on its re-check", keyframeMs, resumeMs);
        String before = mKeyframeDecision;
        String decision = withAudioQueue(mIsKeyframeMediaShort ? VideoStarts.KEYFRAME_GONE_BACK + ", " + VideoStarts.KEYFRAME_MEDIA_SHORT
                : VideoStarts.KEYFRAME_GONE_BACK);
        PlayerCommands.onSeek(PlayerCommands.SOURCE_APP, keyframeMs);
        VideoStarts.onSeek(keyframeMs);
        mPlayer.seekTo(keyframeMs);
        mKeyframeDecision = before;
        tellKeyframeDecision(decision, true, true);
    }

    /**
     * What the audio track holds as the resume goes back, before its seek, which drops it when it begins after the keyframe
     */
    private String withAudioQueue(String decision) {
        long[] rangeUs = mPlayer.getQueuedRangeUs(C.TRACK_TYPE_AUDIO);

        return rangeUs != null ? VideoStarts.describeKeyframeAudio(decision, rangeUs[0] / 1_000, rangeUs[1] / 1_000) : decision;
    }

    /**
     * The audio from the keyframe on isn't loaded, and the seek back asks for it again: a segment's request, as long as the last one
     * took. A server gives the audio segment the position is in, which may begin after the keyframe the video's begins with. 0 for
     * loaded, or not known (e.g. HLS, or a live window, whose times are another).
     */
    private long getKeyframeAudioRequestMs(long keyframeMs) {
        long[] rangeUs = mPlayer.isCurrentWindowDynamic() ? null : mPlayer.getQueuedRangeUs(C.TRACK_TYPE_AUDIO);

        return rangeUs != null && rangeUs[0] > C.msToUs(keyframeMs) ? Math.max(0, mLastAudioLoadMs) : 0;
    }

    private void tellKeyframeDecision(String decision, boolean isRecheck) {
        tellKeyframeDecision(decision, isRecheck, false);
    }

    /**
     * To the start (see VideoStarts#onKeyframeResume): a re-check's after the decision before it, each with the frames the decoder
     * had decoded on the way and how long it had (see VideoStarts#describeKeyframeProgress). A resume told "162 ms to go" that took
     * 608 ms didn't tell what its decoder had done by then (PQY6RA3A). Tunneled, on the start's "tunneled keyframe" rows: no frame on
     * the way is seen.
     *
     * @param isRecheck made again once the time told left was up (see #recheckKeyframe)
     * @param isGoneBack the resume went back to its keyframe, its seek made: the frames decoded before it get their row now (see
     *                   VideoStarts#onKeyframeGoneBack), the first frame's has none of them. A re-check that went back left the seek's
     *                   row alone, the decision before it lost.
     */
    private void tellKeyframeDecision(String decision, boolean isRecheck, boolean isGoneBack) {
        String said = mIsTunneledKeyframe ? decision
                : VideoStarts.describeKeyframeProgress(decision, mKeyframeDecodedFrames, mKeyframeDecodingMs);
        String told = isRecheck ? VideoStarts.describeKeyframeRecheck(mKeyframeDecision, said) : said;
        mKeyframeDecision = told;

        if (mIsTunneledKeyframe) {
            VideoStarts.onTunneledKeyframe(mTunneledKeyframeBehindMs, told);
        } else if (isGoneBack) {
            VideoStarts.onKeyframeGoneBack(told, mKeyframeDecodedFrames, mKeyframeSkipStartMs);
        } else {
            VideoStarts.onKeyframeResume(told);
        }
    }

    private void cancelKeyframeRecheck() {
        mRecheckKeyframeMs = -1;
        mRecheckResumeMs = -1;
        Utils.removeCallbacks(mKeyframeRecheck);
    }

    /**
     * The audio of a resume came in after its keyframe was known (see #maybeResumeFromKeyframe): back to the keyframe, if the decoder is
     * still on its way to the position. Not once the player is ready there: its first frame is up.
     */
    private void maybeResumeFromPendingKeyframe() {
        long keyframeMs = mPendingKeyframeMs;
        long resumeMs = mPendingKeyframeResumeMs;
        mPendingKeyframeMs = -1;
        mPendingKeyframeResumeMs = -1;

        if (mPlayer == null || keyframeMs < 0 || mPlayer.getPlaybackState() == Player.STATE_READY
                || Math.abs(mPlayer.getCurrentPosition() - resumeMs) > 1) {
            return;
        }

        // Asked again now: the decoder went on while the audio loaded, and may be at the position or nearly
        // A re-check's (see #recheckKeyframe) is said after the decision before it
        boolean isRecheck = mKeyframeRechecks > 0;

        if (!isKeyframeWorthGoingBack(resumeMs, keyframeMs, true, isRecheck)) {
            return;
        }

        Log.d(TAG, "Resume from the keyframe at %s ms, not %s ms, its audio in", keyframeMs, resumeMs);
        String before = mKeyframeDecision;
        String decision = withAudioQueue(VideoStarts.describeKeyframeDecision(VideoStarts.KEYFRAME_GONE_BACK, true));
        PlayerCommands.onSeek(PlayerCommands.SOURCE_APP, keyframeMs);
        VideoStarts.onSeek(keyframeMs);
        mPlayer.seekTo(keyframeMs);
        mKeyframeDecision = before;
        tellKeyframeDecision(decision, isRecheck, true);
    }

    /**
     * Going back to the keyframe gets the resume's first frame up sooner than the decoder's way to the position (see KeyframeResume):
     * not once the decoder is there. Why not goes to the start too (see VideoStarts#onKeyframeResume).
     *
     * @param isAfterAudio asked again once the resume's audio came in (see #maybeResumeFromPendingKeyframe)
     * @param isRecheck asked again once the time told left was up (see #recheckKeyframe). Not gone back to, it's asked again then,
     *                  KeyframeResume#MAX_RECHECKS times at most.
     */
    private boolean isKeyframeWorthGoingBack(long resumeMs, long keyframeMs, boolean isAfterAudio, boolean isRecheck) {
        DebugInfoMediaCodecVideoRenderer renderer = mVideoRenderer;
        mIsKeyframeMediaShort = false;

        // This runs after the main thread's other work, and the decoder went on meanwhile: 292 ms later, the 58 frames to the position
        // were decoded and its frame shown. Going back then threw it away, showed 1:19 after 1:20, and played 282 ms later (6EZTNXBF).
        long skipStartMs = renderer != null ? renderer.getSkipStartMs() : -1;
        int decodedFrames = renderer != null ? renderer.getSkippedToPosition() : 0;
        long decodingMs = skipStartMs >= 0 ? SystemClock.elapsedRealtime() - skipStartMs : 0;
        // As it's asked, for its decision's telling (see #tellKeyframeDecision)
        mKeyframeDecodedFrames = decodedFrames;
        mKeyframeDecodingMs = decodingMs;
        mKeyframeSkipStartMs = skipStartMs;

        if (renderer != null && renderer.hasReachedPosition()) {
            Log.d(TAG, "Resume at %s ms, not from the keyframe at %s ms: the decoder is there", resumeMs, keyframeMs);
            tellKeyframeDecision(VideoStarts.describeKeyframeDecision(VideoStarts.KEYFRAME_DECODER_THERE, isAfterAudio), isRecheck);
            return false;
        }

        long gapMs = resumeMs - keyframeMs;

        // Tunneled, the decoder shows the frames itself: none on its way to the position is seen, so no pace tells how long it takes,
        // and the picture stands still meanwhile with the sound on (3ZDV41CQ #1: the keyframe 4.5 s before, 2.5 s still, and tunneling
        // turned off for it). By the distance alone, and not asked again: nothing tells how far it got.
        if (mIsTunneledKeyframe) {
            if (KeyframeResume.isTunneledWorthIt(gapMs)) {
                return true;
            }

            Log.d(TAG, "Tunneled resume at %s ms, not from the keyframe at %s ms: too near", resumeMs, keyframeMs);
            tellKeyframeDecision(VideoStarts.describeKeyframeDecision(VideoStarts.KEYFRAME_NOT_WORTH_IT, isAfterAudio), isRecheck);

            return false;
        }

        // Asked again, and the video isn't loaded to the position: the decoder's way there waits for its media, not for its decoding,
        // and the time left it was told by its pace is wrong each time. Gone back, the start needs the media from the keyframe on, which
        // it loads now; at the position, that and as much again past it. S0Z1AEYR YIkUbtNvSh8: 13.25 s to the position, told "444 ms…
        // 414 ms… 390 ms to go" at its three re-checks, 10 frames in 1.6 s, its video chunks 3.6-4.0 s each on a slow line.
        if (isRecheck && renderer != null && getVideoBufferedAheadMs(renderer, resumeMs) == 0) {
            Log.d(TAG, "Resume at %s ms, its video not loaded to it on a re-check: back to the keyframe at %s ms", resumeMs, keyframeMs);
            mIsKeyframeMediaShort = true;

            return true;
        }

        Format format = mPlayer.getVideoFormat();
        float frameRate = format != null ? format.frameRate : Format.NO_VALUE;
        int height = format != null ? format.height : Format.NO_VALUE;

        // A keyframe the decoder gets to the position from sooner than going back costs isn't gone back to (see KeyframeResume). Asked
        // again once that time is up.
        // Its audio from there isn't loaded: the request for it is part of what going back costs.
        long audioRequestMs = getKeyframeAudioRequestMs(keyframeMs);

        if (!KeyframeResume.isWorthIt(gapMs, frameRate, height, decodedFrames, decodingMs, audioRequestMs)) {
            long remainingMs = KeyframeResume.getRemainingMs(gapMs, frameRate, height, decodedFrames, decodingMs);
            Log.d(TAG, "Resume at %s ms, not from the keyframe at %s ms: the decoder gets there sooner", resumeMs, keyframeMs);
            String decision = VideoStarts.describeKeyframeNotWorthIt(remainingMs, isAfterAudio);
            tellKeyframeDecision(audioRequestMs > 0 ? withAudioQueue(decision) + ", " + audioRequestMs + " ms for its audio" : decision,
                    isRecheck);

            if (mKeyframeRechecks < KeyframeResume.MAX_RECHECKS) {
                Utils.removeCallbacks(mKeyframeRecheck);
                mRecheckKeyframeMs = keyframeMs;
                mRecheckResumeMs = resumeMs;
                Utils.postDelayed(mKeyframeRecheck, KeyframeResume.getRecheckDelayMs(remainingMs));
            }

            return false;
        }

        return true;
    }

    public long getBufferedPositionMs() {
        return mPlayer != null ? mPlayer.getBufferedPosition() : -1;
    }

    public long getDurationMs() {
        if (mPlayer == null) {
            return -1;
        }

        long duration = mPlayer.getDuration();
        return duration != C.TIME_UNSET ? duration : -1;
    }

    public void setPlayWhenReady(boolean play) {
        if (mPlayer != null) {
            if (mPlayer.getPlayWhenReady() != play) {
                // With the app's code that told it (see VideoStarts#describeCommandCaller): a seek's own pause from the user's or the
                // app's pausing
                PlayerCommands.onPlayWhenReady(play, PlayerCommands.SOURCE_APP,
                        VideoStarts.describeCommandCaller(Thread.currentThread().getStackTrace()), mPlayer.getCurrentPosition());
            }

            mPlayer.setPlayWhenReady(play);
        }
    }

    public boolean getPlayWhenReady() {
        if (mPlayer == null) {
            return false;
        }

        return mPlayer.getPlayWhenReady();
    }

    public boolean isPlaying() {
        return ExoUtils.isPlaying(mPlayer);
    }
    
    public boolean isLoading() {
        return ExoUtils.isLoading(mPlayer);
    }

    public boolean isBuffering() {
        return ExoUtils.isBuffering(mPlayer);
    }
    
    public boolean containsMedia() {
        if (mPlayer == null) {
            return false;
        }

        return mPlayer.getPlaybackState() != Player.STATE_IDLE;
    }
    
    public void release() {
        mTrackSelectorManager.release();
        mMediaSourceFactory.release();
        releasePlayer();
        mPlayerView = null;
        // Don't destroy it (needed inside the bridge)!
        //mEventListener = null;
    }
    
    public void setPlayer(SimpleExoPlayer player) {
        mPlayer = player;
        // A new player starts at its default speed
        mRequestedSpeed = -1;
        player.addListener(this);
        // Set by the view after this (see onSurfaceSizeChanged)
        mHasSurface = false;
        mSurfaceLostAtMs = -1;
        // Told by this player's decoder (see AnalyticsListener#onDecoderEnabled)
        mDropCounters = null;
        mToldDrops = 0;
        player.addAnalyticsListener(mDiagnosticsListener);
        postHealthCheck(mHealth.getTickMs());
        mRangeMuter.setPlayer(player);
        // Its playback thread's holds, for frame drops (see PlaybackThreadHolds). Not a card's preview's: the player screen's is watched.
        if (!mIsEmbed) {
            PlaybackThreadHolds.start(player.getPlaybackLooper());
        }
    }

    /**
     * Enables {@link #nextFrame()}. Pass the video renderer of the player set with {@link #setPlayer(SimpleExoPlayer)}.
     */
    public void setVideoRenderer(DebugInfoMediaCodecVideoRenderer renderer) {
        mFrameStepper.setPlayer(mPlayer, renderer);
        mVideoRenderer = renderer;

        if (renderer != null) {
            renderer.setKeyframeListener(this::onDecodedFromKeyframe);
        }

        sendFrameRateHint();
    }

    /**
     * Of the player set (see setVideoRenderer), null when none
     */
    @Nullable
    public DebugInfoMediaCodecVideoRenderer getVideoRenderer() {
        return mVideoRenderer;
    }

    /**
     * The frame rate the video surface tells the display it plays at (see VideoFrameRateHint), null for none: given to the video renderer
     * of the player set, and of one set after, till the player is released
     */
    public void setVideoFrameRateHint(@Nullable VideoFrameRateHint hint) {
        // The same again (e.g. the AFR applied again): the renderer has it, given as it was set (see setVideoRenderer)
        if (mHasFrameRateHint && Helpers.equals(mFrameRateHint, hint)) {
            return;
        }

        mHasFrameRateHint = true;
        mFrameRateHint = hint;
        sendFrameRateHint();
    }

    private void sendFrameRateHint() {
        if (!mHasFrameRateHint || mPlayer == null || mVideoRenderer == null) {
            return;
        }

        mPlayer.createMessage(mVideoRenderer).setType(C.MSG_SET_VIDEO_FRAME_RATE_HINT).setPayload(mFrameRateHint).send();
    }

    /**
     * Where the video starts (e.g. a resume's position) and what with, and the frames decoded first to get there
     */
    private VideoStarts.FirstFrame getFirstFrame() {
        DebugInfoMediaCodecVideoRenderer renderer = mVideoRenderer;

        return VideoStarts.FirstFrame.of(mPlayer != null ? mPlayer.getCurrentPosition() : -1, mPlayer != null ? mPlayer.getVideoFormat() : null,
                renderer != null ? renderer.getSkippedToPosition() : 0, renderer != null ? renderer.getSkipStartMs() : -1);
    }

    /**
     * For the diagnostics (see #checkHealth). Pass the one of the player set with {@link #setPlayer(SimpleExoPlayer)}.
     */
    public void setAudioClockInfo(@Nullable AudioClockInfo audioClockInfo) {
        mAudioClockInfo = audioClockInfo;
    }

    /**
     * The decoders of the text renderer of the player set with {@link #setPlayer(SimpleExoPlayer)} (see
     * CustomOverridesRenderersFactory#getSentenceSubtitles): they show the second subtitles (see #setSecondSubtitles)
     */
    public void setSentenceSubtitles(@Nullable SentenceSubtitles sentenceSubtitles) {
        mSentenceSubtitles = sentenceSubtitles;

        if (sentenceSubtitles != null && mSecondSubtitles != null) {
            sentenceSubtitles.setSecond(mSecondSubtitles);
        }
    }

    /**
     * A second subtitle file shown under the first subtitles, at once (see SecondSubtitles), null for none. Kept for the players
     * created after.
     */
    public void setSecondSubtitles(@Nullable Subtitle subtitle) {
        mSecondSubtitles = subtitle;

        if (mSentenceSubtitles != null) {
            mSentenceSubtitles.setSecond(subtitle);
        }
    }

    /**
     * Pauses (if playing) and shows the next frame. Live streams aren't stepped.
     */
    public void nextFrame() {
        if (getVideo() != null && getVideo().isLive) {
            return;
        }

        mFrameStepper.stepForward();
    }

    //@Override
    //public void setEventListener(PlayerEventListener eventListener) {
    //    mEventListener = eventListener;
    //}
    
    public void setPlayerView(PlayerView playerView) {
        mPlayerView = playerView;
    }
    
    public void setTrackSelector(DefaultTrackSelector trackSelector) {
        mTrackSelectorManager.setTrackSelector(trackSelector);
        mTrackSelector = trackSelector;

        if (mContext != null && trackSelector instanceof RestoreTrackSelector) {
            PlayerTweaksData tweaksData = PlayerTweaksData.instance(mContext);
            ((RestoreTrackSelector) trackSelector).setTunnelingFilter(format -> tweaksData.isTunneled(TunneledKinds.getKind(format)));
        }

        // Not after it froze the picture or stalled the player in this run (see TunnelingFallback)
        if (isTunnelingAllowed()) {
            // Enable tunneling if supported by the current media and device configuration.
            trackSelector.setParameters(trackSelector.buildUponParameters().setTunnelingAudioSessionId(C.generateAudioSessionIdV21(mContext)));
        }
    }

    /**
     * The player's video is in a TextureView (the mirror, a rotation, the "Ambilight ratio fix" setting), not a SurfaceView: set before
     * the track selector (see #isTunnelingAllowed)
     */
    public void setTextureView(boolean isTextureView) {
        mIsTextureView = isTextureView;
    }

    /**
     * The setting is on, and it wasn't turned off in this run (see TunnelingFallback). Not for a video in a TextureView (see
     * #setTextureView): a tunneled decoder shows its frames on a SurfaceView only.
     */
    private boolean isTunnelingAllowed() {
        return mContext != null && mTrackSelector != null && PlayerTweaksData.instance(mContext).isTunneledPlaybackEnabled()
                && !TunnelingFallback.isOff(mContext) && !mIsTextureView;
    }

    /**
     * Tunneled at 1x only, as it is again when 1x is set again: a tunneled decoder shows its frames on the audio's clock, and the audio
     * can't change its speed while tunneled (see DefaultAudioSink, "speed adjustment is not possible while using tunneling").
     * C80HM6HQ #1: 11 s after the user set 0.25x, the tunneled decoder showed no frame for 20 s while the position went on, and
     * tunneling was turned off for the rest of the run (and counted toward suspending it on the device) for a freeze the speed made.
     * The track selector's change takes the renderers through a new configuration: a short buffering, as a track change's.
     */
    private void applyTunnelingForSpeed(float speed) {
        if (!isTunnelingAllowed()) {
            return;
        }

        boolean isTunneled = mTrackSelector.getParameters().tunnelingAudioSessionId != C.AUDIO_SESSION_ID_UNSET;
        boolean isTunneledSpeed = Math.abs(speed - 1f) < 0.001f;

        if (isTunneled != isTunneledSpeed) {
            Log.d(TAG, "Tunneling %s at the speed %s", isTunneledSpeed ? "on" : "off", speed);
            mTrackSelector.setParameters(mTrackSelector.buildUponParameters()
                    .setTunnelingAudioSessionId(isTunneledSpeed ? C.generateAudioSessionIdV21(mContext) : C.AUDIO_SESSION_ID_UNSET));
        }
    }
    
    public void setVideo(Video video) {
        mVideo = new WeakReference<>(video);
    }
    
    public Video getVideo() {
        return mVideo != null ? mVideo.get() : null;
    }
    
    public List<FormatItem> getVideoFormats() {
        return ExoFormatItem.from(mTrackSelectorManager.getVideoTracks());
    }

    public boolean hasHiddenHdrFormats() {
        return mTrackSelectorManager.hasHiddenHdrFormats();
    }

    /**
     * See PlayerEngine#setDisplayLimit
     */
    public void setDisplayLimit(@Nullable DisplayLimit limit) {
        mTrackSelectorManager.setDisplayLimit(limit);
    }
    
    public List<FormatItem> getAudioFormats() {
        return ExoFormatItem.from(mTrackSelectorManager.getAudioTracks());
    }
    
    public List<FormatItem> getSubtitleFormats() {
        return ExoFormatItem.from(mTrackSelectorManager.getSubtitleTracks());
    }
    
    public void selectFormat(FormatItem formatItem) {
        if (formatItem != null && formatItem.getTrack() != null) {
            FormatItem selectedFormatItem = getSelectedFormat(formatItem.getTrack().rendererIndex);
            if (!formatItem.equals(selectedFormatItem)) {
                // The format left's loads are cancelled
                VideoStarts.onLoadCanceller(VideoStarts.CANCELLED_BY_SELECTION);
                mTrackSelectorManager.selectTrack(formatItem.getTrack());
                mEventListener.onTrackSelected(formatItem);

                // Its new decoder catches up to the position: not frame drops; its audio clock starts over (see
                // PlaybackHealth#onFormatSwitched)
                int rendererIndex = formatItem.getTrack().rendererIndex;

                if (rendererIndex == TrackSelectorManager.RENDERER_INDEX_VIDEO || rendererIndex == TrackSelectorManager.RENDERER_INDEX_AUDIO) {
                    mHealth.onFormatSwitched(rendererIndex == TrackSelectorManager.RENDERER_INDEX_VIDEO);
                    FormatAttempts.onFormatPicked();
                }
            }
        }
    }

    public FormatItem getVideoFormat() {
        FormatItem format = getSelectedFormat(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        FrameRateMeter meter = FrameRateMeter.of(mVideoRenderer);

        if (meter != null && format instanceof ExoFormatItem) {
            ((ExoFormatItem) format).setMeasuredFrameRate(meter.getFrameRate(format.getFormatId(), getFormatFrameRate(format)));
        }

        return format;
    }

    /**
     * The format's own frame rate (see Format#frameRate), -1 if not known: FormatItem#getFrameRate takes 30 then
     */
    private static float getFormatFrameRate(FormatItem format) {
        return format.getTrack() != null && format.getTrack().format != null ? format.getTrack().format.frameRate : -1;
    }

    public FormatItem getAudioFormat() {
        return getSelectedFormat(TrackSelectorManager.RENDERER_INDEX_AUDIO);
    }

    /**
     * Of the audio track playing, when it's too small to carry a sound (see PlaybackHealth#isSoundlessBitrate): its bitrate, in kbps as
     * the attempts name it (see PlayerFailure#describeAudio: "opus 3k" was 4 rounded), -1 when it isn't or isn't known
     */
    private int getSoundlessAudioKbps() {
        FormatItem audio = getAudioFormat();
        Format format = audio != null && audio.getTrack() != null ? audio.getTrack().format : null;

        return format != null && PlaybackHealth.isSoundlessBitrate(format.bitrate) ? format.bitrate / 1_000 : -1;
    }

    /**
     * The audio playing is of a codec heard with a sound on the device before (see SoundCodecs): its silence is the stream's
     */
    private boolean isAudioCodecHeard() {
        FormatItem audio = getAudioFormat();
        Format format = audio != null && audio.getTrack() != null ? audio.getTrack().format : null;

        return format != null && SoundCodecs.getHeardAgoMs(mContext, format.sampleMimeType) >= 0;
    }

    /**
     * Of the audio tracks the video offers, one too small to carry a sound (see PlaybackHealth#isSoundlessBitrate): its bitrate in kbps,
     * -1 for none. YouTube encodes a video with no sound as such an Opus beside its AAC (e.g. "mp4a 133k, opus 5k").
     */
    private int getSoundlessOfferedKbps() {
        List<FormatItem> formats = getAudioFormats();

        if (formats == null) {
            return -1;
        }

        for (FormatItem audio : formats) {
            Format format = audio != null && audio.getTrack() != null ? audio.getTrack().format : null;

            if (format != null && PlaybackHealth.isSoundlessBitrate(format.bitrate)) {
                return format.bitrate / 1_000;
            }
        }

        return -1;
    }

    public FormatItem getSubtitleFormat() {
        return getSelectedFormat(TrackSelectorManager.RENDERER_INDEX_SUBTITLE);
    }

    /**
     * The subtitle file of the track shown, as it was loaded: its languages and format, e.g. English autogenerated to Slovak (vtt) (see
     * SubtitleLoads#describeFile). Null till its file loaded, e.g. right after another track was picked.
     *
     * @param shown the format of the text track the player plays
     */
    @Nullable
    public String getLoadedSubtitles(@Nullable Format shown) {
        Format loaded = mLoadedSubtitlesFormat;

        if (shown == null || loaded == null || !Helpers.equals(shown.id, loaded.id) || !Helpers.equals(shown.language, loaded.language)) {
            return null;
        }

        return mLoadedSubtitles;
    }

    private FormatItem getSelectedFormat(int rendererIndex) {
        return ExoFormatItem.from(mTrackSelectorManager.getSelectedTrack(rendererIndex));
    }

    @Override
    public void onTracksChanged(TrackGroupArray trackGroups, TrackSelectionArray trackSelections) {
        Log.d(TAG, "onTracksChanged: start: groups length: " + trackGroups.length);

        if (trackGroups.length == 0) {
            Log.i(TAG, "onTracksChanged: Hmm. Strange. Received empty groups, no selections. Why is this happens only on next/prev videos?");
            return;
        }

        notifyOnVideoLoad();

        // The tracks played now: none of a kind, its badges left out (e.g. audio only)
        Format videoFormat = null;
        Format audioFormat = null;

        for (TrackSelection selection : trackSelections.getAll()) {
            if (selection != null) {
                // EXO: 2.12.1
                //Format format = selection.getSelectedFormat();

                // EXO: 2.13.1
                Format format = selection.getFormat(0);

                mEventListener.onTrackChanged(ExoFormatItem.from(format));

                mTrackFormatter.setFormat(format);

                if (videoFormat == null && TrackSelectorUtil.isVideo(format)) {
                    videoFormat = format;
                } else if (audioFormat == null && TrackSelectorUtil.isAudio(format)) {
                    audioFormat = format;
                }
            }
        }
        
        setQualityInfo(mTrackFormatter.getQualityLabel());
        setQualityBadges(QualityBadges.of(videoFormat, audioFormat));

        // Once a source: its tracks change again with a pick (e.g. of the subtitles)
        if (!mIsNoPlayableVideoTold && mTrackSelectorManager.hasNoPlayableVideo()) {
            mIsNoPlayableVideoTold = true;
            mEventListener.onNoPlayableVideo(mTrackSelectorManager.hasLockedVideoFormats());
        }

        // Manage audio focus. E.g. use Spotify when audio is disabled. (NOT NEEDED!!!)
        //MediaTrack audioTrack = mTrackSelectorManager.getAudioTrack();
        //ExoPlayerInitializer.enableAudioFocus(mPlayer, audioTrack != null && !audioTrack.isEmpty());

        updateAudioKeepAlive();
    }

    private void notifyOnVideoLoad() {
        if (mOnSourceChanged) {
            mOnSourceChanged = false;

            if (!mIsEmbed) {
                HlsMergeTimes.onPrepared(mContext);
            }

            mEventListener.onVideoLoaded(getVideo());

            if (mOnVideoLoaded != null) {
                mOnVideoLoaded.run();
            }

            // Produce thread sync problems
            // Attempt to read from field 'java.util.TreeMap$Node java.util.TreeMap$Node.left' on a null object reference
            //mTrackSelectorManager.fixTracksSelection();
        }
    }

    private void updateAudioKeepAlive() {
        if (mPlayer != null) {
            updateAudioKeepAlive(mPlayer.getPlayWhenReady(), mPlayer.getPlaybackState());
        }
    }

    private void updateAudioKeepAlive(boolean playWhenReady, int playbackState) {
        AudioKeepAlive.onPlayerState(this, Player.STATE_READY == playbackState && playWhenReady && mPlayer != null
                && mPlayer.getAudioFormat() != null);
    }

    @Override
    public void onPlayerError(ExoPlaybackException error) {
        Log.e(TAG, "onPlayerError: " + error);

        // NOTE: Player is released at this point. So, there is no sense to restore the playback here.

        Throwable nested = error.getCause() != null ? error.getCause() : error;

        mEventListener.onEngineError(error.type, error.rendererIndex, nested);
    }

    @Override
    public void onPlayerStateChanged(boolean playWhenReady, int playbackState) {
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "onPlayerStateChanged: " + TrackSelectorUtil.stateToString(playbackState));
        }

        PlayerCommands.onState(playbackState, getPositionMs());
        // Its sound keeps the output awake while it plays: the silence pauses (see AudioKeepAlive)
        updateAudioKeepAlive(playWhenReady, playbackState);
        // Before the start may finish below (see VideoStarts#onPlaying)
        VideoStarts.onPlayerState(Player.STATE_READY == playbackState, playWhenReady);

        if (!mIsEmbed && (Player.STATE_ENDED == playbackState || Player.STATE_IDLE == playbackState)) {
            VideoStarts.onPlayerStopped(Player.STATE_ENDED == playbackState, getPositionMs(), getDurationMs());
        }

        boolean isPlayPressed = Player.STATE_READY == playbackState && playWhenReady;
        boolean isPausePressed = Player.STATE_READY == playbackState && !playWhenReady;
        boolean isPlaybackEnded = Player.STATE_ENDED == playbackState && playWhenReady;
        boolean isBuffering = Player.STATE_BUFFERING == playbackState && playWhenReady;

        // Fix chapters (seek and play) after playback ends
        if (isPlaybackEnded && mIsEnded) {
            return;
        }

        if (playWhenReady) {
            mFrameStepper.onPlay();
        }

        if (isPlayPressed) {
            DefaultSabrChunkSource.holdCacheWarming(PLAY_WARMING_HOLD_MS);
            // Audio only (video off, see PlayerData#setVideoOff): no frame comes, the start is timed to its sound. 0PH4WF62 10:46:44: an
            // audio-only open ready in 3.5 s read as a 24 s start, timed to the first frame after the user turned the video on.
            boolean isAudioOnly = !mIsEmbed && PlayerData.instance(mContext).isVideoOff();
            VideoStarts.onPlaying(mHasSurface && !isAudioOnly, getPositionMs());
            onHealthPlaying();
            mEventListener.onPlay();
        } else if (isPausePressed) {
            mHealth.onInterrupted(PlaybackHealth.RESUMED_BY_PAUSE);
            mEventListener.onPause();
        } else if (isPlaybackEnded) {
            mEventListener.onPlayEnd();
            mIsEnded = true;
        } else if (isBuffering) {
            mHealth.onBuffering(SystemClock.elapsedRealtime());
            mEventListener.onBuffering();
        } else if (Player.STATE_BUFFERING == playbackState) {
            // Paused while it buffers: no pause is told the controllers (see ErrorFixerController#onLongBuffering), the stall going on
            // ends for the formats tried (RFH1606Q #100: its third stall counted on through a pause, 3 stalls of 209 s against 10.5 s)
            FormatAttempts.onPausedInBuffering();
            // Its resume is a catch-up, as a seek's
            mHealth.onBufferingInPause();
        } else if (Player.STATE_IDLE == playbackState && playWhenReady) {
            // Played with no media (e.g. a live stream that ended, stopped at its end, see VideoLoaderController#stopEndedLive): the
            // UI's play, the media keys', a remote's and a media session's all come here, none of them through the UI's listener
            mEventListener.onPlayClicked();
        }

        if (getPositionMs() < getDurationMs()) {
            mIsEnded = false;
        }
    }

    @Override
    public void onPositionDiscontinuity(int reason) {
        Log.e(TAG, "onPositionDiscontinuity");

        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            mFrameStepper.onSeek();
            // Any seek (SponsorBlock, chapters, remote, not only the UI's): its buffering comes before onSeekProcessed and isn't a stall
            FormatAttempts.onSeek();
            // Where it's sent, as the player tells it till the seek is done
            mHealth.onSeek(SystemClock.elapsedRealtime(), mSeekFromMs, mPlayer.getCurrentPosition());
        }

        mRangeMuter.onSeek();

        // Fix video loop on 480p with legacy codes enabled
        if (reason == Player.DISCONTINUITY_REASON_PERIOD_TRANSITION) {
            mPlayer.stop();
            mEventListener.onPlayEnd();
        }
    }

    @Override
    public void onSeekProcessed() {
        if (mIsPlacedStartPending) {
            // Where the source begins (see #placeStart): no seek of the video, its buffering began with the source
            mIsPlacedStartPending = false;
            return;
        }

        mEventListener.onSeekEnd();
    }

    /**
     * Its speed changed (see #setSpeed): the diagnostics' time played goes on at it, and its frame drops are reported again
     */
    @Override
    public void onPlaybackParametersChanged(PlaybackParameters playbackParameters) {
        PlaybackSpeed.onChanged(playbackParameters.speed);
        if (mHealth.onSpeedChanged(playbackParameters.speed)) {
            MainThreadHolds.onSpeedChanged();
        }
    }

    public float getSpeed() {
        if (mPlayer != null) {
            return mPlayer.getPlaybackParameters().speed;
        } else {
            return -1;
        }
    }

    /**
     * Keeps the user's pitch effect (see PlayerData#getPitch): the speed is set again after every seek (see
     * VideoStateController#onBuffering), and without time stretching that put the pitch back to the speed's.
     */
    public void setSpeed(float speed) {
        if (mPlayer != null && speed > 0) {
            mRequestedSpeed = speed;
            applyTunnelingForSpeed(speed);
            mPlayer.setPlaybackParameters(new PlaybackParameters(speed, toPlayerPitch(speed, getPitchEffect(), isTimeStretching())));

            mTrackFormatter.setSpeed(speed);
            setQualityInfo(mTrackFormatter.getQualityLabel());
            mEventListener.onSpeedChanged(speed);
        }
    }

    /**
     * The pitch effect, without the speed's part when the pitch follows the speed (see #toPlayerPitch)
     */
    public float getPitch() {
        if (mPlayer != null) {
            PlaybackParameters parameters = mPlayer.getPlaybackParameters();
            return toPitchEffect(parameters.speed, parameters.pitch, isTimeStretching());
        } else {
            return -1;
        }
    }

    public void setPitch(float pitch) {
        if (mPlayer != null && pitch > 0) {
            // The speed asked for: the player tells its parameters once its playback thread has taken them, so the speed set just
            // before (e.g. at a video's start) would be undone
            float speed = mRequestedSpeed > 0 ? mRequestedSpeed : mPlayer.getPlaybackParameters().speed;
            mPlayer.setPlaybackParameters(new PlaybackParameters(speed, toPlayerPitch(speed, pitch, isTimeStretching())));
        }
    }

    /**
     * The user's pitch effect, 1 for none
     */
    private float getPitchEffect() {
        float pitch = PlayerData.instance(mContext).getPitch();
        return pitch > 0 ? pitch : 1.0f;
    }

    private boolean isTimeStretching() {
        return PlayerTweaksData.instance(mContext).isAudioTimeStretchingEnabled();
    }

    /**
     * The player's pitch for the pitch effect: without time stretching the pitch follows the speed, the effect on top of it
     */
    @VisibleForTesting
    static float toPlayerPitch(float speed, float pitchEffect, boolean isTimeStretching) {
        return isTimeStretching ? pitchEffect : speed * pitchEffect;
    }

    /**
     * The pitch effect of the player's pitch (see #toPlayerPitch)
     */
    @VisibleForTesting
    static float toPitchEffect(float speed, float playerPitch, boolean isTimeStretching) {
        return isTimeStretching || speed <= 0 ? playerPitch : playerPitch / speed;
    }

    public void setVolume(float volume) {
        if (mPlayer != null && volume >= 0) {
            mVolume = Math.min(volume, 1f);
            mPlayer.setVolume(mIsMuted ? 0 : mVolume);

            //applyVolumeBoost(volume);
        }
    }
    
    public float getVolume() {
        if (mPlayer != null) {
            return mIsMuted ? mVolume : mPlayer.getVolume();
        } else {
            return 1;
        }
    }

    /**
     * Mutes the sound during the ranges of the video that's open (see CensoredWords). Opening another video drops them.
     */
    public void setMuteRanges(@Nullable List<Range> ranges) {
        mRangeMuter.setRanges(ranges);
    }

    private void onMuteChanged(boolean muted) {
        if (mPlayer == null) {
            mIsMuted = false;
            return;
        }

        if (muted && !mIsMuted) {
            mVolume = mPlayer.getVolume();
        }

        mIsMuted = muted;
        mPlayer.setVolume(muted ? 0 : mVolume);
    }

    /**
     * Fixes video artifacts when switching to the next video.<br/>
     * Also could help with memory leaks(??)<br/>
     * Without this also you'll have problems with track quality switching(??).
     * <p>
     * Stopped and emptied for the next video (see #containsMedia), its decoders kept. With foreground mode off, a stop resets the renderers
     * (see ExoPlayerImplInternal#stopInternal), and MediaCodecRenderer#onReset releases the codec: every video, every reload made its
     * decoders anew. Q9Z128AF paid 560-1915 ms of video decoder init on 40 of 77 starts, on the playback thread that also hands over the
     * first chunks, MGVXCBXR 623-811 ms on 24 of 29 inits. In foreground mode a stop only disables the renderers: the codec is flushed,
     * and kept when the next format fits it (see MediaCodecVideoRenderer#canKeepCodec), else made anew as before. What still resets them:
     * a change of tunneling (MediaCodecVideoRenderer#onEnabled releases the codec), a renderer's error (stopInternal forces it), the
     * player's release (an engine restart's too, see #releasePlayer). Not a card's preview: its player holds no decoder between previews,
     * the one the user opens may want it.
     */
    public void resetPlayerState() {
        boolean isVideoDecoderReleased = mIsVideoDecoderReleaseAsked;
        mIsVideoDecoderReleaseAsked = false;

        // FIX: the hint is the video before's (see setVideoFrameRateHint): a surface made again before the next video's hint was told the
        // rate of before. The surface there keeps it, not switched back and forth.
        if (mHasFrameRateHint && mPlayer != null && mVideoRenderer != null) {
            mHasFrameRateHint = false;
            mFrameRateHint = null;
            mPlayer.createMessage(mVideoRenderer).setType(C.MSG_FORGET_VIDEO_FRAME_RATE_HINT).send();
        }

        if (containsMedia()) {
            if (mIsEmbed) {
                // Its decoders go with the stop: the next attempt's are made anew, and told (see FormatAttempts#onDecoder)
                FormatAttempts.onDecodersReleased();
            } else {
                // Before the stop, which the playback thread takes after it
                mPlayer.setForegroundMode(true);

                if (isVideoDecoderReleased && mVideoRenderer != null) {
                    // Released as the stop disables it (see DebugInfoMediaCodecVideoRenderer#MSG_RELEASE_CODEC), on the playback thread:
                    // leaving foreground mode would wait for that thread on this one
                    mPlayer.createMessage(mVideoRenderer).setType(DebugInfoMediaCodecVideoRenderer.MSG_RELEASE_CODEC).send();
                    FormatAttempts.onVideoDecoderReleased();
                }
            }

            VideoStarts.onLoadCanceller(VideoStarts.CANCELLED_BY_STOP);
            mPlayer.stop(true);
        }
    }

    /**
     * The next reset releases the video decoder (see #resetPlayerState), the audio's kept: a reload after a stall. The decoder kept
     * from before the stall may be what stalled: YB67TAES #3, the reload kept its AV1 decoder, which took 16 buffers and showed
     * nothing till the engine's restart 10.2 s in. A new one costs 0.1-0.7 s there.
     */
    public void releaseVideoDecoderOnReset() {
        mIsVideoDecoderReleaseAsked = true;
    }
    
    public void setOnVideoLoaded(Runnable onVideoLoaded) {
        mOnVideoLoaded = onVideoLoaded;
    }

    private void onFramePositionChanged(long positionMs) {
        if (mPlayerView != null) {
            mPlayerView.setFramePositionMs(positionMs);
        }
    }

    private void setQualityInfo(String qualityInfoStr) {
        if (mPlayerView != null && qualityInfoStr != null) {
            mPlayerView.setQualityInfo(qualityInfoStr);
        }
    }

    private void setQualityBadges(List<String> badges) {
        if (mPlayerView != null) {
            mPlayerView.setQualityBadges(badges);
        }
    }

    private void applyVolumeBoost(float volume) {
        if (mPlayer == null) {
            return;
        }

        if (mVolumeBooster != null) {
            mPlayer.removeAudioListener(mVolumeBooster);
            mVolumeBooster = null;
        }

        // 5.1 audio cannot be boosted (format isn't supported error)
        // also, other 2.0 tracks in 5.1 group is already too loud. so cancel them too.
        if (volume > 1f && !contains51Audio() && Build.VERSION.SDK_INT >= 19) {
            mVolumeBooster = new VolumeBooster(true, volume, null);
            mPlayer.addAudioListener(mVolumeBooster);
        }
    }
    
    private boolean contains51Audio() {
        if (mTrackSelectorManager == null || mTrackSelectorManager.getAudioTracks() == null) {
            return false;
        }

        for (MediaTrack track : mTrackSelectorManager.getAudioTracks()) {
            if (TrackSelectorUtil.is51Audio(track.format)) {
                return true;
            }
        }

        return false;
    }

    private void releasePlayer() {
        Utils.removeCallbacks(mHealthCheck);
        cancelKeyframeRecheck();
        mSabrManifest = null;
        // Left before its start played: what it played of it
        onStartFrames(mHealth.endStart());
        LastState.onPlayer(mContext, false, false);
        mFrameStepper.setPlayer(null, null);
        mVideoRenderer = null;
        mSentenceSubtitles = null;
        // The next video's is given once it's known: till then the surface keeps the one it has, not switched back and forth
        mHasFrameRateHint = false;
        mFrameRateHint = null;
        VideoDecoderState.reset();
        mRangeMuter.setPlayer(null);
        // The release resets the renderers, whatever the foreground mode (see #resetPlayerState)
        FormatAttempts.onDecodersReleased();
        AudioKeepAlive.onPlayerState(this, false);

        if (mPlayer == null) {
            return;
        }

        // Before its listener goes: the stop tells the rest after it's gone
        flushDroppedFrames();

        try {
            if (!mIsEmbed) {
                PlaybackThreadHolds.stop();
                HlsMergeTimes.onReleased(mContext);
            }

            mPlayer.removeListener(this);
            mPlayer.removeAnalyticsListener(mDiagnosticsListener);
            VideoStarts.onLoadCanceller(VideoStarts.CANCELLED_BY_STOP);
            mPlayer.stop(true); // Cause input lags due to high cpu load?
            mPlayer.clearVideoSurface();
            mPlayer.release();
            HeapContents.onPlayerReleased(mPlayer);
        } catch (ArrayIndexOutOfBoundsException e) { // thrown on stop()
            e.printStackTrace();
        } finally {
            mPlayer = null;
        }
    }

    /**
     * The frames the video decoder dropped and hasn't told yet, to the format tried: it tells them every 50 (see
     * #onDroppedVideoFrames) or as it stops, and the stop of a release (an engine restart's too) comes after the listener is gone.
     * A82ZMX0Z #9 and #10 had 40 and 36 frames dropped in their failures, 0 in their attempts.
     */
    private void flushDroppedFrames() {
        DecoderCounters counters = mDropCounters;

        if (counters == null) {
            return;
        }

        counters.ensureUpdated();
        long untoldDrops = counters.droppedBufferCount - mToldDrops;

        if (untoldDrops > 0) {
            mToldDrops += untoldDrops;
            FormatAttempts.onDroppedFrames((int) untoldDrops);
        }
    }
}
