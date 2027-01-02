package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;
import android.os.Build.VERSION;
import android.os.SystemClock;
import android.text.TextUtils;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.google.android.exoplayer2.source.sabr.ValidatedNetwork;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo;
import com.liskovsoft.sharedutils.helpers.DateHelper;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.VideoActionPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DeviceCapabilities;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadErrors;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.MediaNetworks;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackHealth;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Plays;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.ProtectionStatuses;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.RunClient;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.StreamRefreshes;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStart;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.NextVideoWarmer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.HlsMergeTimes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoAudio;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoQuality;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.misc.HdrBadges;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.MusicAutoplayManager;
import com.liskovsoft.smartyoutubetv2.common.misc.UnlocalizedTitleManager;
import com.liskovsoft.smartyoutubetv2.common.misc.VideoCategoryManager;
import com.liskovsoft.smartyoutubetv2.common.misc.VideoClientPicks;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.MainFrontHandlerScheduler;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import com.liskovsoft.youtubeapi.videoinfo.V2.ClientAttempts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;
import io.reactivex.observables.ConnectableObservable;

public class VideoLoaderController extends BasePlayerController {
    private static final String TAG = VideoLoaderController.class.getSimpleName();
    private static final Random sRandom = new Random();
    /**
     * A live stream a client answered OK for with nothing to play it from: the clients tried for it, one after another, before it's
     * only reloaded (see processFormatInfo)
     */
    private static final int MAX_LIVE_CLIENT_SWITCHES = 3;
    private static final int EMPTY_FORMATS_RELOAD_MS = 30_000;
    /**
     * The high-bitrate HLS formats aren't merged into a longer video's: each of their playlists names every segment, 0.86 MB an hour
     * of video (4.5 MB for 5.3 h, 22 MB for 26 h), and two are read before it starts. F3J3SVVA: 15-20 s starts of 5 h videos and 52 s of
     * a 26 h one, against 6.7-8.6 s of a 5 min one.
     */
    private static final long HLS_MERGE_MAX_DURATION_MS = 2 * 60 * 60 * 1_000L;
    /**
     * A client whose server refused the video is passed over by its next move this long (see isRefusedForVideo)
     */
    private static final long REFUSED_CLIENT_MS = 10 * 60_000;
    /**
     * A premiere or a live stream that hasn't started: it has no formats yet, and that's no failure (see processFormatInfo)
     */
    private static final String STATUS_LIVE_STREAM_OFFLINE = "LIVE_STREAM_OFFLINE";
    /**
     * The longest wait between the reloads of one that starts later (see getEmptyFormatsReloadMs)
     */
    private static final int MAX_UPCOMING_RELOAD_MS = 10 * 60 * 1_000;
    /**
     * Where a stopped video is left, before its end: its length is whole seconds (lengthSeconds), up to a second past its media
     * (see stopPlayback)
     */
    static final long STOP_BEFORE_END_MS = 1_000;
    /**
     * Of the video's media left to play, when the formats of the one its end opens are fetched (see prefetchNextIfNeeded)
     */
    @VisibleForTesting
    static final long PREFETCH_BEFORE_END_MS = 20_000;
    /**
     * Played this long, the formats of the queue's next video are fetched already (see prefetchQueued)
     */
    private static final long QUEUE_PREFETCH_MS = 3_000;
    /**
     * Played again this close to when its streams expire (YouTube gives them about 6 h), the video's are fetched again first. Resumed
     * 7.6 min before, a video played 8 min and the server stopped it for a reload (FARAJV5R #100). See onPlay.
     */
    @VisibleForTesting
    static final long RESUME_REFRESH_BEFORE_EXPIRY_MS = 30 * 60_000;
    /**
     * While a SABR video plays, this long before its streams expire they're fetched again and played on with, without a reload (see
     * refreshStreamsWhilePlaying). The cached formats are fetched again from then too (see MediaItemFormatInfo#STREAMS_EXPIRE_MARGIN_MS).
     */
    @VisibleForTesting
    static final long STREAMS_REFRESH_BEFORE_EXPIRY_MS = MediaItemFormatInfo.STREAMS_EXPIRE_MARGIN_MS;
    /**
     * Why its formats are fetched, told by the fetch to another that waits for its lock (see MediaServiceManager#getFormatInfoObserveNow):
     * the player's load (a start or a reload), the streams fetched again while it plays, a reload's formats fetched ahead (by whose
     * text MediaServiceCore's FormatInfoWrapper#yieldLock knows it: ended at once for another video's fetch)
     */
    private static final String FETCH_LOAD = "load";
    private static final String FETCH_STREAMS_REFRESH = "streams refresh";
    private static final String FETCH_RELOAD_PREFETCH = "reload prefetch";
    /**
     * Of a card's preview: nobody gets its formats once another video is opened (see FormatInfoWrapper#TRIGGER_PREVIEW)
     */
    private static final String FETCH_PREVIEW = "preview";
    /**
     * A SABR video's formats that came without the poToken (still being made as the video started) are looked at this often, this many
     * times, for the server's asking for it (see refreshMissingToken): it sends about a minute of media without one, then stops. That
     * minute is loaded within seconds, and a seek past it fails at once: one 8.6 s after the formats did, with the token made 11 s
     * before.
     */
    private static final long TOKEN_CHECK_MS = 2_000;
    private static final int MAX_TOKEN_CHECKS = 60;
    /**
     * A video that starts further in waits for its poToken (see tellStartWithoutToken): without one the server gives its first 50 s or
     * so. This leaves 30 s of them for the token to be made in.
     */
    private static final long MAX_START_WITHOUT_TOKEN_MS = 20_000;
    /**
     * With less left, the streams fetched again might come after the ones in use expired: the video is reloaded instead (see onPlay)
     */
    @VisibleForTesting
    static final long MIN_REFRESH_WHILE_PLAYING_MS = 60_000;
    /**
     * What the end of a video does, of the videos (see getEndStep): opens the next one, the previous one, or stays with it (repeats it,
     * stops, closes…)
     */
    private static final int END_NEXT = 0;
    private static final int END_PREVIOUS = 1;
    private static final int END_STAY = 2;
    /**
     * After the user's last key, an engine restart with a reason that the keys put off runs (see deferRestartForKeys)
     */
    @VisibleForTesting
    static final long RESTART_AFTER_KEYS_MS = 1_500;
    /**
     * Of a card, the focus resting on it this long fetches the formats of its video ahead (see #prefetchFocused): not each card the
     * user scrolls past
     */
    public static final long FOCUS_PREFETCH_DWELL_MS = 600;
    /**
     * The fetch ahead of the formats of the focused card's video (see #prefetchFocused): one at a time, never disposed, as the next
     * video's (see mNextPrefetchAction). Its video, and the one focused while it ran, fetched after it. On the main thread.
     */
    @Nullable
    private static Disposable sFocusPrefetchAction;
    @Nullable
    private static String sFocusPrefetchVideoId;
    @Nullable
    private static String sFocusPendingVideoId;
    /**
     * The video the end opens, its formats fetched ahead while this one plays (see prefetchNext): a card's fetch ahead doesn't replace
     * them, one video's are kept fetched ahead (see FormatInfoCache). On the main thread.
     */
    @Nullable
    private static String sNextPrefetchVideoId;
    private final Playlist mPlaylist;
    private Video mPendingVideo;
    private SuggestionsController mSuggestionsController;
    private ErrorFixerController mErrorFixerController;
    private CensoredWordsController mCensoredWordsController;
    private SecondSubtitlesController mSecondSubtitlesController;
    private EndScreenController mEndScreenController;
    private SubtitlesLookupController mSubtitlesLookupController;
    private PlayerUIController mPlayerUIController;
    private VideoStateController mVideoStateController;
    private SponsorBlockController mSponsorBlockController;
    /**
     * Of a premiere or a live stream yet to start, till its formats come (see processFormatInfo)
     */
    private final UpcomingCountdown mUpcomingCountdown = new UpcomingCountdown(this);
    private Disposable mFormatInfoAction;
    /**
     * The fetch a card's preview gets its formats from (see sharePreviewFetch), and its video: ended with the preview, except when
     * it's the preview's own video that is opened (see keepPreviewFetch)
     */
    @Nullable
    private Disposable mPreviewFetch;
    @Nullable
    private String mPreviewFetchVideoId;
    /**
     * The preview's fetch that goes on for the player its video is opened in, ended when that one closes
     */
    @Nullable
    private Disposable mKeptPreviewFetch;
    /**
     * The video opened while a preview plays, told before the preview is closed (see keepPreviewFetch)
     */
    @Nullable
    private String mOpenedVideoId;
    /**
     * The streams of the SABR video playing, fetched again to play on with (see refreshStreams)
     */
    private Disposable mRefreshStreamsAction;
    /**
     * The title of the video playing, looked up (see showUnlocalizedTitle)
     */
    private Disposable mTitleAction;
    /**
     * Fetched while the engine starts (see prefetchFormatInfo), for the video in mPrefetchVideoId
     */
    private Observable<MediaItemFormatInfo> mPrefetchedFormatInfo;
    private String mPrefetchVideoId;
    /**
     * When the prefetch asked for its formats, and when the load asked for the ones it plays (the prefetch's when it took them), on the
     * wall clock: formats made before were cached (see FormatAttempts#onFormatsMade)
     */
    private long mPrefetchAskedMs;
    private long mFormatsAskedMs;
    /**
     * Fetched while the video still plays what it has buffered, for the reload its fix asks for at the stop (see prefetchForReload):
     * of the video in mReloadPrefetchVideoId, asked at mReloadPrefetchAskedMs on the wall clock. Taken by that reload only (see
     * reloadWithPrefetch); any other load of a video drops it.
     */
    @Nullable
    private Observable<MediaItemFormatInfo> mReloadPrefetch;
    @Nullable
    private String mReloadPrefetchVideoId;
    private long mReloadPrefetchAskedMs;
    /**
     * The formats in mPrefetchedFormatInfo were fetched before the start that takes them began (see reloadWithPrefetch): its formats
     * stage begins at its load (see loadFormatInfo)
     */
    private boolean mIsPrefetchBeforeStart;
    /**
     * The fetch of the formats of the video the end opens, ahead of it (see prefetchNext): one at a time, never disposed (that would
     * cancel its request, and its client would be thought to fail). Its video, once per load of the video playing.
     */
    private Disposable mNextPrefetchAction;
    private String mNextPrefetchVideoId;
    /**
     * The queue's next video, whose formats were fetched a few seconds into this one (see prefetchQueued): once per load too
     */
    @Nullable
    private String mQueuedPrefetchVideoId;
    private Disposable mMusicAutoplayAction;
    /**
     * Shuffle (see applyShuffle), of the video in mShuffleVideo, from its metadata (see initShuffle): YouTube's next video, put back when
     * another mode is picked while it plays, and the videos of its playlist when the metadata has them all (see findWholePlaylist). Null
     * till its metadata is there.
     */
    private Video mShuffleVideo;
    private MediaItem mSequentialNext;
    @Nullable
    private List<MediaItem> mWholePlaylist;
    /**
     * The random video of a playlist the metadata has part of only, fetched by its index (see shuffleNext). Not the shared action of
     * MediaServiceManager: switching to Shuffle would cancel another load.
     */
    private Disposable mShuffleAction;
    /**
     * Where the formats in use are from and how they're played (see PlayerFailure#source), of the video in mFormatVideoId
     */
    private String mFormatVideoId;
    private String mFormatClient;
    /**
     * The media networks of the formats that reached the player (see #refetchForReload)
     */
    private Set<String> mFormatNetworks = Collections.emptySet();
    private String mFormatProtocol;
    private boolean mIsFormatWithoutPoToken;
    /**
     * When the streams of the formats in use expire (see MediaItemFormatInfo#getStreamsExpireTimeMs), of the video in mFormatVideoId:
     * 0 when unknown, or once they're being fetched again for it
     */
    private long mStreamsExpireTimeMs;
    /**
     * How long the server gave them, from when they were made: 0 when unknown (see onPlay)
     */
    private long mStreamsLifetimeMs;
    /**
     * The live stream the clients are switched for, and how many times (see MAX_LIVE_CLIENT_SWITCHES)
     */
    private String mLiveSwitchVideoId;
    private int mLiveClientSwitches;
    /**
     * By video and channel: the switches a live stream took in this run (see applyKnownLiveSwitches)
     */
    private final Map<String, Integer> mLiveSwitches = new HashMap<>();
    /**
     * The client picked in the player for the video in mPickedClientVideoId, its formats asked of it first (see pickClient)
     */
    private String mPickedClient;
    private String mPickedClientVideoId;
    /**
     * The stream type picked in the player for the video in mPickedStreamTypeVideoId, PlayerFailure#PROTOCOL_SABR or
     * PlayerFailure#PROTOCOL_DASH: its formats are asked for it (see pickStreamType)
     */
    private String mPickedStreamType;
    private String mPickedStreamTypeVideoId;
    /**
     * The video played another way than the stream type picked, said once (see showPickedStreamTypeFallback)
     */
    private boolean mIsPickedStreamTypeFallbackShown;
    /**
     * The video the client it was moved to before was picked for again (see applyKnownClientPick): once per opening, not on its reloads,
     * where the error fixer may have switched past it
     */
    private String mKnownPickVideoId;
    /**
     * The client remembered for the video in mKnownPickVideoId from a run or an opening before, asked first at this opening (see
     * applyKnownClientPick): null when it had none, or was moved since (see pickNextClientForVideo)
     */
    @Nullable
    private String mKnownPickClient;
    /**
     * The client the video was moved to (see pickNextClientForVideo), remembered for it once it plays there (see confirmClientPick)
     */
    private String mPendingPick;
    private String mPendingPickVideoId;
    /**
     * FIX: the pending pick was for no playable video (see markPickNeedsVideoFrame): its sound alone playing doesn't confirm it, a
     * video frame does (see onVideoFrameRendered)
     */
    private boolean mPendingPickNeedsFrame;
    /**
     * Of the video in mRefusedVideoId, the clients whose servers refused it and when, elapsed realtime (see onClientRefused)
     */
    private final Map<String, Long> mRefusedClients = new HashMap<>();
    @Nullable
    private String mRefusedVideoId;
    /**
     * The formats came from another client than the one picked, said once (see showPickedClientFallback)
     */
    private boolean mIsPickedClientFallbackShown;
    /**
     * The poToken's network failures said this run (see showPoTokenNetworkFailure), e.g. "TLS failed (www.google.com)"
     */
    private static final Set<String> sToldPoTokenFailures = new HashSet<>();
    /**
     * The video openVideoInt started last and how (see VideoStart#TRIGGER_AUTOPLAY): a video only the channel's members watch is skipped
     * when it came next, not when the user opened it (see skipMembersVideo). Null once a video starts another way (see onNewVideo).
     */
    private Video mStartVideo;
    private String mStartTrigger;
    /**
     * The videos skipped in a row for only the channel's members watching them (see skipMembersVideo), till one plays
     */
    private int mMembersSkips;
    /**
     * Skipped before its metadata loaded, which says what's next: the next one plays once it has (see skipMembersVideo)
     */
    private String mMembersSkipVideoId;
    /**
     * In a row, at most: each one skipped asks for its formats first
     */
    private static final int MAX_MEMBERS_SKIPS = 5;
    /**
     * When the reload and the engine restart asked for run (elapsed realtime), -1 for none asked for (see isFixPending)
     */
    private long mReloadDueMs = -1;
    private long mRestartDueMs = -1;
    /**
     * The reload asked for ends a wait for the network or a stalled load (see reloadVideoAfterWait): not needed once the video plays
     */
    private boolean mIsReloadWait;
    /**
     * The reload asked for next is a wait's (see reloadVideoAfterWait), taken by #reloadVideo(int)
     */
    private boolean mIsNextReloadWait;
    /**
     * Why the reload and the engine restart asked for last are done, for their start (see VideoStart#reason): the kind of failure the
     * error fixer acted on, or a VideoStart.REASON_ constant. Null when not told.
     */
    @Nullable
    private String mReloadReason;
    @Nullable
    private String mRestartReason;
    /**
     * The reason told for the reload or restart being asked for (see #reloadVideo(int, String)), taken by the one asked for: one
     * asked for without (see #reloadVideo(int)) has none
     */
    @Nullable
    private String mNextReloadReason;
    @Nullable
    private String mNextRestartReason;
    /**
     * An engine restart with a reason (the error fixer's, see #restartEngine(int, String)) that the user's keys put off (see
     * deferRestartForKeys): when it was due first (elapsed realtime), -1 for none, and how many times it was put off
     */
    private long mRestartFirstDueMs = -1;
    private int mRestartDeferrals;
    private final Runnable mReloadVideo = () -> {
        mReloadDueMs = -1;
        mIsReloadWait = false;
        Video video = getVideo();

        if (video != null) {
            video.fromReload = true;
            VideoStarts.onReload(video.videoId, mReloadReason);
        }

        // A stall's: the video decoder is made anew, not the one kept from before the stall, which may be what stalled (see
        // PlayerManager#releaseVideoDecoderOnReset)
        if (getPlayer() != null && isStallReason(mReloadReason)) {
            getPlayer().releaseVideoDecoderOnReset();
        }

        getMainController().onNewVideo(video);
    };
    private final Runnable mLoadNext = () -> loadNext(VideoStart.TRIGGER_AUTOPLAY);
    private final Runnable mMetadataSync = () -> {
        if (getPlayer() != null) {
            pollNextVideo();
        }
    };
    /**
     * Of the start of the next video, while the end of the video or the Next button waits for it (see waitMetadataSync)
     */
    private String mNextWaitTrigger = VideoStart.TRIGGER_AUTOPLAY;
    private final Runnable mRestartEngine = () -> {
        mRestartDueMs = -1;
        // Put off by the user's keys (see deferRestartForKeys): its start says how long
        long deferredMs = mRestartFirstDueMs >= 0 ? Math.max(0, SystemClock.elapsedRealtime() - mRestartFirstDueMs) : 0;
        int deferrals = mRestartDeferrals;
        mRestartFirstDueMs = -1;
        mRestartDeferrals = 0;

        if (getPlayer() != null) {
            Video video = getVideo();

            if (video != null) {
                VideoStarts.onReload(video.videoId, mRestartReason, deferredMs);
            }

            if (deferrals > 0) {
                Log.d(TAG, "Restarting the engine %s ms late: the user's keys put it off %s times", deferredMs, deferrals);
            }

            getPlayer().restartEngine(); // properly save position of the current track
        }
    };
    /**
     * A live stream that ended, left at its end (see stopPlayback): its player is stopped once the controllers have had the end
     */
    private final Runnable mStopEndedLive = this::stopEndedLive;
    /**
     * The live stream that ended whose player was stopped (see stopEndedLive): a play loads it again. Null for none.
     */
    @Nullable
    private String mStoppedLiveVideoId;
    private final Runnable mOnApplyPlaybackMode = () -> {
        if (getPlayer() != null && getPlayer().getPositionMs() >= getPlayer().getDurationMs()) {
            applyPlaybackMode(getPlaybackMode());
        }
    };
    /**
     * The load's show of the progress bar hasn't run yet (see loadFormatInfo, showQueuedProgressBar)
     */
    private boolean mIsProgressBarQueued;
    private final Runnable mShowProgressBar = () -> {
        mIsProgressBarQueued = false;

        if (getPlayer() != null) {
            getPlayer().showProgressBar(true);
        }
    };
    private final Runnable mPrefetchNext = this::prefetchNextIfNeeded;
    private final Runnable mPrefetchQueued = this::prefetchQueued;
    private final Runnable mRefreshStreams = this::refreshStreamsWhilePlaying;
    private final Runnable mRefreshMissingToken = this::refreshMissingToken;
    /**
     * Of the formats in use (see refreshMissingToken): when they came, in the time of SystemClock#elapsedRealtime, the checks made since,
     * and that they were fetched again for the poToken, once
     */
    private long mFormatsCameMs;
    private int mTokenChecks;
    private boolean mIsTokenRefreshed;

    public VideoLoaderController() {
        mPlaylist = Playlist.instance();
    }

    @Override
    public void onInit() {
        mSuggestionsController = getController(SuggestionsController.class);
        mErrorFixerController = getController(ErrorFixerController.class);
        mCensoredWordsController = getController(CensoredWordsController.class);
        mSecondSubtitlesController = getController(SecondSubtitlesController.class);
        mEndScreenController = getController(EndScreenController.class);
        mVideoStateController = getController(VideoStateController.class);
        mSubtitlesLookupController = getController(SubtitlesLookupController.class);
        mSponsorBlockController = getController(SponsorBlockController.class);
        mPlayerUIController = getController(PlayerUIController.class);
    }

    @Override
    public void onNewVideo(Video item) {
        if (item == null) {
            return;
        }

        // Loaded (again): it has media to play (see stopEndedLive)
        mStoppedLiveVideoId = null;

        // A reload of the one yet to start keeps it till its formats say (see processFormatInfo)
        if (!Helpers.equals(item.videoId, mUpcomingCountdown.getVideoId())) {
            mUpcomingCountdown.stop();
        }

        // Not started by openVideoInt (a card, a link, the queue): it didn't come next. A reload is of the same video.
        if (item != mStartVideo) {
            mStartVideo = null;
            mStartTrigger = null;
        }

        // A reload of the same video too: its metadata, loaded again, picks again (see onMetadata)
        unshuffle(item);
        resetShuffle();

        // FIX: a card's preview isn't a play of it: it added every card the focus rested on to the queue, between the videos the user
        // added (#262). Its fromQueue is left for its play too.
        if (!isEmbedPlayer()) {
            if (!item.fromQueue && !item.belongsToPlaybackQueue()) {
                mPlaylist.add(item);
            } else {
                item.fromQueue = false;
            }

            unqueue(item);
        }

        if (getPlayer() != null && getPlayer().isEngineInitialized()) { // player is initialized
            // Fix improperly resized video after exit from PIP (Device Formuler Z8 Pro)
            loadVideo(item); // force play immediately even the same video
        } else {
            VideoStarts.onEngineWait(item.videoId);
            mPendingVideo = item;
            prefetchFormatInfo(item);
        }
    }

    @Override
    public void onEngineInitialized() {
        if (getPlayer() == null) {
            return;
        }

        VideoStarts.onEngineInitialized();
        loadVideo(Helpers.firstNonNull(mPendingVideo, getVideo()));
        updateRepeatButton();
        mPendingVideo = null;
    }

    @Override
    public void onEngineReleased() {
        takeOverPreviewFetch();
        disposeActions();
        RxHelper.disposeActions(mTitleAction);
        mUpcomingCountdown.stop();
        NextVideoWarmer.stop();
        // The player closed (or restarts): the cards' fetches ahead go on
        sNextPrefetchVideoId = null;
    }

    @Override
    public void onVideoLoaded(Video video) {
        if (getPlayer() == null) {
            return;
        }
        
        updateRepeatButton();
        resolveMusicCategory(video);
        // Can't set title at this point
        //checkSleepTimer();
    }

    @Override
    public boolean onPreviousClicked() {
        loadPrevious();

        return true;
    }

    @Override
    public boolean onNextClicked() {
        if (getGeneralData().isChildModeEnabled()) {
            onPlayEnd();
        } else {
            loadNext();
        }

        return true;
    }

    public void loadPrevious() {
        if (getPlayer() == null) {
            return;
        }

        openVideoInt(mSuggestionsController.getPrevious(), VideoStart.TRIGGER_PREVIOUS);

        if (getPlayerTweaksData().isPlayerUiOnNextEnabled()) {
            getPlayer().showOverlay(true);
        }
    }

    public void loadNext() {
        loadNext(VideoStart.TRIGGER_NEXT);
    }

    /**
     * @param trigger of the start of the next video, see VideoStart#TRIGGER_NEXT
     */
    private void loadNext(String trigger) {
        if (getPlayer() == null || getVideo() == null) {
            return;
        }

        Video next = mSuggestionsController.getNext();

        if (next != null) {
            openVideoInt(next, trigger);
        } else if (mSuggestionsController.isShortsGroupPlaying()) {
            // The last of its group's cards: the group's next page has the next Short, never YouTube's next video (SmartTube #6490)
            mSuggestionsController.loadNextShort(() -> loadNext(trigger));
        } else {
            waitMetadataSync(getVideo(), trigger);
        }

        if (getPlayerTweaksData().isPlayerUiOnNextEnabled()) {
            getPlayer().showOverlay(true);
        }
    }

    /**
     * Played again, e.g. after a long pause: when its streams expire before long, the server would refuse the next segment (SABR
     * asks for the player response again, a URL answers 403). Fetched again: a SABR video's while it plays on, when they haven't
     * expired yet; else first, reloaded from where it is.
     */
    @Override
    public void onPlay() {
        Video video = getVideo();
        confirmClientPick(video, false);
        // Back after hours, the streams go on without a poToken when they began without one
        watchMissingToken();

        // Streams given for no longer than that: the ones fetched again would be as close to expiring, fetched again at their start, and
        // so on. Only their last minutes then, as before.
        long marginMs = mStreamsLifetimeMs > RESUME_REFRESH_BEFORE_EXPIRY_MS
                ? RESUME_REFRESH_BEFORE_EXPIRY_MS : MediaItemFormatInfo.STREAMS_EXPIRE_MARGIN_MS;

        if (getPlayer() == null || video == null || video.isLive || !isFormatOfVideo() || mStreamsExpireTimeMs <= 0
                || System.currentTimeMillis() < mStreamsExpireTimeMs - marginMs) {
            // Not with a reload: its fetch would wait for the prefetch
            prefetchNextIfNeeded();
            return;
        }

        long leftMs = mStreamsExpireTimeMs - System.currentTimeMillis();
        // Once for these formats: the ones fetched have their own time
        mStreamsExpireTimeMs = 0;

        if (PlayerFailure.PROTOCOL_SABR.equals(mFormatProtocol) && leftMs >= MIN_REFRESH_WHILE_PLAYING_MS) {
            Log.d(TAG, "The streams expire in " + leftMs / 1_000 + " s: fetching them again while it plays on");
            StreamRefreshes.onStart(video.videoId, mFormatClient, StreamRefreshes.TRIGGER_RESUME);
            refreshStreams(video, true);
            return;
        }

        Log.d(TAG, "The streams expire: fetching them again before playing on");
        YouTubeServiceManager.instance().reloadPlayerResponse(video.videoId, null);
        reloadVideo(0, VideoStart.REASON_STREAMS_EXPIRED);
    }

    /**
     * Its formats were fetched again as the SABR server asked, or for its requests crawling (see SabrSessionRefresher): the streams in
     * use now expire when theirs do. Played again after a pause, it isn't reloaded for the ones before, and they're fetched again before
     * they expire.
     */
    @Override
    public void onStreamsRefreshed(MediaItemFormatInfo formatInfo) {
        if (isFormatOfVideo() && Helpers.equals(formatInfo.getVideoId(), mFormatVideoId)) {
            setStreamsExpireTime(formatInfo);
            scheduleStreamsRefresh();
            // The fetch cleared the cache (see SabrSessionRefresher#fetchFormatInfo): the next video's formats fetched ahead too, as
            // refreshStreams sees to
            setNextPrefetchVideoId(null);
            prefetchNextIfNeeded();
        }
    }

    /**
     * Before the streams of the SABR video playing expire, they're fetched again and played on with: at their expiry the server
     * would stop it for a reload (6 h after they were fetched, FARAJV5R #100). Not while it's paused: played again, onPlay sees to them.
     */
    private void refreshStreamsWhilePlaying() {
        Video video = getVideo();
        PlaybackView player = getPlayer();

        if (player == null || video == null || !isStreamsToRefresh() || !player.isPlaying()) {
            return;
        }

        Log.d(TAG, "The streams expire soon: fetching them again while it plays");
        StreamRefreshes.onStart(video.videoId, mFormatClient, StreamRefreshes.TRIGGER_EXPIRY);
        refreshStreams(video, false);
    }

    /**
     * Of the formats that reached the player: a SABR video's streams are fetched again before they expire (see
     * refreshStreamsWhilePlaying)
     */
    private void scheduleStreamsRefresh() {
        Utils.removeCallbacks(mRefreshStreams);

        if (!isStreamsToRefresh()) {
            return;
        }

        long delayMs = mStreamsExpireTimeMs - STREAMS_REFRESH_BEFORE_EXPIRY_MS - System.currentTimeMillis();

        // As close to expiring when they came (e.g. streams given for less than that): the ones fetched again would be too, fetched
        // again at once, and so on. Played again, onPlay sees to them.
        if (delayMs <= 0) {
            return;
        }

        Utils.postDelayed(mRefreshStreams, delayMs);
    }

    /**
     * A SABR video's whose streams expire at a known time: a live stream's are fetched again by the player
     */
    private boolean isStreamsToRefresh() {
        Video video = getVideo();

        return video != null && !video.isLive && isFormatOfVideo() && PlayerFailure.PROTOCOL_SABR.equals(mFormatProtocol)
                && mStreamsExpireTimeMs > 0;
    }

    /**
     * The video's streams are fetched again, the cached ones being those in use, and the player plays on with them (see
     * PlayerEngine#refreshSabr)
     *
     * @param reloadOnFailure when they can't be played on with: reloaded (e.g. on a resume, where the video waits anyway), or left to
     *                        the server's ask for a reload when they expire (see ErrorFixerController#applySabrReloadPlayerAction)
     */
    private void refreshStreams(Video video, boolean reloadOnFailure) {
        Utils.removeCallbacks(mRefreshStreams);
        RxHelper.disposeActions(mRefreshStreamsAction);
        String videoId = video.videoId;
        String client = mFormatClient;
        YouTubeServiceManager.instance().reloadPlayerResponse(videoId, null);
        // Only the same client's can be played on with (see onStreamsRefreshed)
        YouTubeServiceManager.instance().refreshWithClient(videoId, client);
        // The cache is cleared: the next video's formats fetched ahead too
        setNextPrefetchVideoId(null);

        mRefreshStreamsAction = fetchStreams(videoId)
                .subscribe(formatInfo -> onStreamsRefreshed(videoId, client, formatInfo, reloadOnFailure),
                           error -> {
                               Log.e(TAG, "The streams weren't fetched again: " + error.getMessage());
                               onStreamsRefreshed(videoId, client, null, reloadOnFailure);
                           });
    }

    private void setStreamsExpireTime(MediaItemFormatInfo formatInfo) {
        mStreamsExpireTimeMs = formatInfo.getStreamsExpireTimeMs();
        mStreamsLifetimeMs = mStreamsExpireTimeMs > 0 && formatInfo.getCreatedTimeMs() > 0
                ? mStreamsExpireTimeMs - formatInfo.getCreatedTimeMs() : 0;
    }

    @VisibleForTesting
    Observable<MediaItemFormatInfo> fetchStreams(String videoId) {
        return getFormatInfoObserve(videoId, FETCH_STREAMS_REFRESH);
    }

    /**
     * @param formatInfo null when they weren't fetched
     */
    private void onStreamsRefreshed(String videoId, @Nullable String client, @Nullable MediaItemFormatInfo formatInfo,
                                    boolean reloadOnFailure) {
        PlaybackView player = getPlayer();

        // Another video, or the formats again (e.g. a reload), came meanwhile
        if (player == null || !isFormatOfVideo() || !videoId.equals(mFormatVideoId) || !PlayerFailure.PROTOCOL_SABR.equals(mFormatProtocol)
                || !Helpers.equals(client, mFormatClient)) {
            return;
        }

        String newClient = formatInfo != null ? getClientName(formatInfo) : null;
        boolean isSameClient = formatInfo != null && Helpers.equals(client, newClient);

        if (isSameClient && player.refreshSabr(formatInfo)) {
            Log.d(TAG, "Playing on with the streams fetched again");
            // Told in the failures after it (see StreamRefreshes#addDetails): 3YX0TGGG #3 couldn't tell whether it had run
            StreamRefreshes.onEnd(videoId, StreamRefreshes.OUTCOME_PLAYED_ON);
            setStreamsExpireTime(formatInfo);
            scheduleStreamsRefresh();
            return;
        }

        StreamRefreshes.onEnd(videoId, formatInfo == null ? StreamRefreshes.OUTCOME_NOT_FETCHED
                : isSameClient ? StreamRefreshes.OUTCOME_REFUSED : StreamRefreshes.OUTCOME_OTHER_CLIENT + ", " + newClient);

        if (formatInfo != null) {
            Log.w(TAG, "The streams fetched again don't fit the ones in use: " + client + " → " + newClient);
        }

        if (reloadOnFailure) {
            reloadVideo(0, VideoStart.REASON_STREAMS_REFRESH_FAILED);
        }
    }

    /**
     * The formats in use are looked at for a poToken the server asks for (see refreshMissingToken), from now on
     */
    private void watchMissingToken() {
        Utils.removeCallbacks(mRefreshMissingToken);
        mTokenChecks = 0;

        if (isMissingTokenToRefresh()) {
            Utils.postDelayed(mRefreshMissingToken, TOKEN_CHECK_MS);
        }
    }

    /**
     * Of a SABR video whose client sends a TV poToken, once for the formats in use. A live stream's session isn't swapped (see
     * SabrManifestParser#refresh).
     */
    private boolean isMissingTokenToRefresh() {
        Video video = getVideo();

        return getPlayer() != null && video != null && !video.isLive && !mIsTokenRefreshed && isFormatOfVideo()
                && PlayerFailure.PROTOCOL_SABR.equals(mFormatProtocol) && isTvPoTokenClient(mFormatClient);
    }

    /**
     * The SABR server asks for a poToken and the streams have none (PENDING_MISSING), and one is made by now: they're fetched again with
     * it and played on with, before the server stops sending media. A start doesn't wait for the token of a run past a second (see
     * PoTokenGate#awaitTvPoToken), and a video resumed after hours began without one (S1TJNCED #1: 48 s played, then a PoTokenError and
     * a reload).
     */
    private void refreshMissingToken() {
        if (!isMissingTokenToRefresh() || ++mTokenChecks > MAX_TOKEN_CHECKS) {
            return;
        }

        Video video = getVideo();
        boolean isAsked = getPlayer().isPlaying() && !VideoStarts.isStartInProgress()
                && ProtectionStatuses.isTokenMissing(video.videoId, mFormatsCameMs);

        if (!isAsked || !YouTubeServiceManager.instance().isPoTokenReady()) {
            Utils.postDelayed(mRefreshMissingToken, TOKEN_CHECK_MS);
            return;
        }

        Log.d(TAG, "The server asks for the poToken, made by now: fetching the streams again while it plays");
        mIsTokenRefreshed = true;
        StreamRefreshes.onStart(video.videoId, mFormatClient, StreamRefreshes.TRIGGER_POTOKEN);
        refreshStreams(video, false);
        // Fetched again long before they expire: when the new ones aren't put in use, the ones playing still do
        scheduleStreamsRefresh();
    }

    static boolean isTvPoTokenClient(@Nullable String client) {
        if (client == null) {
            return false;
        }

        try {
            return AppClient.valueOf(client).isTvPotRequired();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public void onSeekEnd() {
        prefetchNextIfNeeded();
    }

    @Override
    public void onSpeedChanged(float speed) {
        prefetchNextIfNeeded();
    }

    @Override
    public void onPlayEnd() {
        if (getPlayer() == null) {
            return;
        }

        // Stop the playback if the user is browsing options or reading comments
        int playbackMode = getPlaybackMode();
        if (getAppDialogPresenter().isDialogShown() && !getAppDialogPresenter().isOverlay() && playbackMode != PlayerConstants.PLAYBACK_MODE_ONE) {
            getAppDialogPresenter().setOnFinish(mOnApplyPlaybackMode);
        } else {
            applyPlaybackMode(playbackMode);
        }
    }

    @Override
    public void onSuggestionItemClicked(Video item) {
        openVideoInt(item, VideoStart.TRIGGER_SUGGESTION);

        if (getPlayer() != null)
            getPlayer().showControls(false);
    }

    @Override
    public boolean onKeyDown(int keyCode) {
        deferRestartForKeys();

        return false;
    }

    /**
     * The user presses keys while an engine restart waits: one without a reason is cancelled, as upstream does for the user's navigation.
     * The error fixer's (it has one) is put off till the keys stop (RESTART_AFTER_KEYS_MS): cancelled, the fixes that end in
     * restart_engine never ran while the user pressed keys (TZGYENAR #2, D5ZZKPFW #1 and #3, EQ82C19S #1; GJ60PAC4 #2 played on the
     * dropping format 17 min after). Its start says how long it was put off (see VideoStarts#onReload(String, String, long)).
     */
    private void deferRestartForKeys() {
        if (mRestartDueMs < 0) {
            return;
        }

        if (mRestartReason == null) {
            Utils.removeCallbacks(mRestartEngine);
            mRestartDueMs = -1;
            mRestartFirstDueMs = -1;
            mRestartDeferrals = 0;
            return;
        }

        long nowMs = SystemClock.elapsedRealtime();
        long delayMs = Math.max(mRestartDueMs - nowMs, RESTART_AFTER_KEYS_MS);

        if (mRestartFirstDueMs < 0) {
            mRestartFirstDueMs = mRestartDueMs;
        }

        mRestartDeferrals++;
        Utils.postDelayed(mRestartEngine, delayMs);
        mRestartDueMs = nowMs + delayMs;
    }

    /**
     * Force load and play!
     */
    private void loadVideo(Video item) {
        if (getPlayer() != null && item != null) {
            // Not a card's preview: the queue stays where it is (see onNewVideo)
            if (!isEmbedPlayer()) {
                mPlaylist.setCurrent(item);
            }

            PlaybackRules.instance(getContext()).onLoad(item.videoId, item.channelId, item.getAuthor());
            // Before the player picks its format by them
            getPlayerData().readAutoIfReadable();
            // Before the player shows it: e.g. YouTube's next video, a link or a cast has no card that had it looked up
            UnlocalizedTitleManager.addKnownTitle(item);
            getPlayer().setVideo(item);
            showUnlocalizedTitle(item);
            getPlayer().resetPlayerState();

            if (mVideoStateController != null) {
                mVideoStateController.startVolume(item);
            }

            loadFormatInfo(item);
        }
    }

    /**
     * The title as its channel wrote it when it isn't known yet, with the Unlocalized video titles option (see UnlocalizedTitleManager).
     * It's asked before the formats, so it's usually there before the metadata, which has the translated one.
     */
    private void showUnlocalizedTitle(Video item) {
        RxHelper.disposeActions(mTitleAction);

        // A card's preview has no title
        if (isEmbedPlayer() || getContext() == null) {
            return;
        }

        mTitleAction = UnlocalizedTitleManager.instance(getContext()).followFirst(item).subscribe(
                video -> {
                    if (getPlayer() != null && getVideo() == video) {
                        getPlayer().setVideo(video);
                    }
                },
                error -> Log.e(TAG, "Can't show the unlocalized title: %s", error.getMessage()));
    }

    /**
     * Force load suggestions.
     */
    private void loadSuggestions(Video item) {
        if (getPlayer() == null) {
            return;
        }

        if (item != null) {
            mPlaylist.setCurrent(item);
            getPlayer().setVideo(item);
            mSuggestionsController.loadSuggestions(item);
        }
    }

    /**
     * What plays next isn't known yet: the video's metadata says it. Its load is waited for, asked now when none goes on: its one load
     * failing on a proxy (an HTTP error, a refused connection) left the last frame up for good, with "Please wait while data is
     * loading…" and Next doing nothing (YFYMBQ6A, electriceel#157). The user is told why once asking again didn't help (see
     * pollNextVideo).
     *
     * @param trigger of the start of the next video: the Next button's (VideoStart#TRIGGER_NEXT), else the end of the video's
     */
    private void waitMetadataSync(Video current, String trigger) {
        if (current == null) {
            return;
        }

        // As getNext gives it: past a video only the channel's members watch, which the Members setting hides (see MembersVideos). None
        // when YouTube's next one is the video playing (see SuggestionsController#isSameVideo): as when none is known.
        Video next = current.nextMediaItem != null ? mSuggestionsController.getNext() : null;

        if (next != null) {
            openVideoInt(next, trigger);
        } else if (!current.isSynced) { // Maybe there's nothing left. E.g. when casting from phone
            boolean isNextButton = VideoStart.TRIGGER_NEXT.equals(trigger);
            String by = isNextButton ? Plays.METADATA_NEXT : Plays.METADATA_END;
            // Of the load before this one, if it failed
            String error = mSuggestionsController.getMetadataError();

            mSuggestionsController.requestMetadata(current, by);
            Plays.onNextWait(by);
            Context context = getContext();

            if (context != null) {
                MessageHelpers.showMessage(context, error != null ? context.getString(R.string.msg_next_video_retry, error)
                        : context.getString(R.string.wait_data_loading));
            }

            // Short videos next fix (suggestions aren't loaded yet). The Next button's opens it too, once known.
            Utils.removeCallbacks(mMetadataSync);

            if (isNextButton || isAtEnd()) {
                mNextWaitTrigger = trigger;
                Utils.postDelayed(mMetadataSync, 1_000);
            }
        }
    }

    /**
     * Waiting for the next video (see waitMetadataSync): opened once its metadata says what it is, waited for while a load of it goes on
     * or is due, the user told why when none is (asked again till it gave up, see SuggestionsController#onMetadataFailed)
     */
    private void pollNextVideo() {
        Video current = getVideo();

        if (current == null) {
            return;
        }

        Video next = mSuggestionsController.getNext();

        if (next != null) {
            Plays.onNextWaitEnd(Plays.NEXT_WAIT_OPENED);
            openVideoInt(next, mNextWaitTrigger);
        } else if (current.isSynced) {
            // Nothing plays next (e.g. its suggestions are hidden): it stays, as with its metadata loaded before the end
            Plays.onNextWaitEnd(Plays.NEXT_WAIT_NONE);
        } else if (mSuggestionsController.isMetadataPending()) {
            Utils.postDelayed(mMetadataSync, 1_000);
        } else {
            String error = mSuggestionsController.getMetadataError();
            Video ofRow = getNextOfRow(current);

            if (ofRow != null) {
                // What YouTube plays next never came: the card after the video in the row it was opened from plays instead of nothing.
                // YA5NJ51X: every /next refused for two days (Google's "automated queries" page), no autoplay, and Next did nothing.
                Plays.onNextWaitEnd(Plays.NEXT_WAIT_ROW);
                openVideoInt(ofRow, mNextWaitTrigger);
                return;
            }

            Plays.onNextWaitEnd(Plays.NEXT_WAIT_GAVE_UP);
            Context context = getContext();

            if (context != null) {
                MessageHelpers.showLongMessage(context, context.getString(R.string.msg_next_video_failed,
                        error != null ? error : context.getString(R.string.msg_next_video_unknown_error)));
            }
        }
    }

    /**
     * The card after the video in the row it was opened from (see Video#getGroup), a video and not one to come: null for none (e.g. a
     * video opened by a link)
     */
    @Nullable
    private static Video getNextOfRow(Video current) {
        VideoGroup group = current.getGroup();

        if (group == null || group.isEmpty()) {
            return null;
        }

        boolean isFound = false;

        for (Video video : group.getVideos()) {
            if (isFound && video.hasVideo() && !video.isUpcoming && !Helpers.equals(video.videoId, current.videoId)) {
                return video;
            }

            if (video.equals(current)) {
                isFound = true;
            }
        }

        return null;
    }

    /**
     * At the end of the video, or about: the end of a short video can come before its metadata does
     */
    private boolean isAtEnd() {
        return getPlayer() != null && (isEnded() || Math.abs(getPlayer().getDurationMs() - getPlayer().getPositionMs()) < 100);
    }

    private void loadFormatInfo(Video video) {
        if (getPlayer() == null) {
            return;
        }

        resetPickedClient(video);
        resetPickedStreamType(video);
        resetLiveClientSwitch(video);
        applyKnownClientPick(video);
        // Fix no progress on next video (the engine may still buffering a bit)
        //getPlayer().showProgressBar(true);
        mIsProgressBarQueued = true;
        Utils.post(mShowProgressBar);
        disposeActions();
        NextVideoWarmer.stop();
        // Its own next video, or the same one fetched again (e.g. a reload dropped it, see FormatInfoWrapper#invalidateCache)
        setNextPrefetchVideoId(null);

        if (mPrefetchedFormatInfo == null || !Helpers.equals(video.videoId, mPrefetchVideoId)) {
            VideoStarts.onFetch(video.videoId); // a prefetch was timed when it started
            mFormatsAskedMs = System.currentTimeMillis();
        } else {
            mFormatsAskedMs = mPrefetchAskedMs;
        }

        // Fetched before this start began (see reloadWithPrefetch): its formats stage begins here, and says how old they are (see
        // VideoStarts#onFormats). Without it the start would have no formats stage at all.
        if (mIsPrefetchBeforeStart) {
            mIsPrefetchBeforeStart = false;
            VideoStarts.onFetch(video.videoId);
        }

        // Not taken by the reload they were fetched for (another one came first, or another video): whoever is asked may have changed
        mReloadPrefetch = null;
        mReloadPrefetchVideoId = null;

        // Whose plain files are refused is asked last, when it's those that play (see acceptAdaptiveFormats)
        YouTubeServiceManager.instance().setPlainFilePlayed(getPlayerData().isLegacyCodecsForced());

        // Not with formats fetched ahead from a client that refused the videos before
        if (mErrorFixerController != null) {
            for (String client : mErrorFixerController.getRefusingClients()) {
                YouTubeServiceManager.instance().dropOldFormats(client);
            }
        }

        dropFailedLiveFormats(video);
        tellStartWithoutToken(video);

        mFormatInfoAction = takeFormatInfoObserve(video)
                .subscribe(this::processFormatInfo,
                           error -> {
                               if (getPlayer() != null) {
                                   getPlayer().showProgressBar(false);
                               }
                               showPoTokenNetworkFailure();
                               mErrorFixerController.runFormatErrorAction(error);
                           });
    }

    /**
     * The formats are fetched while the engine starts, rather than after: the load of the video gets them (see takeFormatInfoObserve)
     */
    private void prefetchFormatInfo(Video video) {
        if (video.videoId == null) {
            return;
        }

        resetPickedClient(video);
        resetPickedStreamType(video);
        resetLiveClientSwitch(video);
        applyKnownClientPick(video);
        dropFailedLiveFormats(video);
        tellStartWithoutToken(video);

        // Its WebView runs on the main thread mostly: the player screen comes up first, the load of the video fetches them
        if (YouTubeServiceManager.instance().isPoTokenToMake()) {
            return;
        }

        VideoStarts.onFetch(video.videoId);
        mPrefetchAskedMs = System.currentTimeMillis();
        // Cached: its fetch isn't disposed with the load, which waits for it rather than fetching again. Given on the fetch's thread:
        // the load brings them to the main thread (see takeFormatInfoObserve)
        mPrefetchedFormatInfo = fetchFormatInfo(video.videoId).cache();
        mPrefetchVideoId = video.videoId;
        RxHelper.execute(mPrefetchedFormatInfo, error -> {}); // the load handles the error
    }

    /**
     * A live stream opened again, or reloaded, after its media server gave it nothing (see LoadErrors#isServerFailing): not on the
     * formats kept from that start, which name the same server. 8SZW6VFJ: opened twice more in 90 s on the same answer, with the server
     * that had hung every segment. Not a video's: its other servers are asked by the player itself (see GoogleVideoFallback).
     */
    private void dropFailedLiveFormats(Video video) {
        if (video.isLive && LoadErrors.isServerFailing(video.videoId)) {
            Log.d(TAG, "The live stream's server gave it nothing: its formats are fetched again");
            YouTubeServiceManager.instance().invalidateFormatCache();
        }
    }

    /**
     * Whether its formats may come without a poToken that takes a while to make (see ServiceManager#setStartWithoutPoToken)
     */
    private void tellStartWithoutToken(Video video) {
        boolean isNearBeginning = !video.isLive && mVideoStateController != null
                && mVideoStateController.getExpectedStartMs(video) <= MAX_START_WITHOUT_TOKEN_MS;

        YouTubeServiceManager.instance().setStartWithoutPoToken(isNearBeginning ? video.videoId : null);
        // Whose formats are asked of the clients with DASH for it first, when that's preferred
        YouTubeServiceManager.instance().setLiveVideo(video.isLive ? video.videoId : null);
    }

    /**
     * The formats of the video playing are fetched now, while it plays what it has buffered, for the reload its fix asks for once that
     * has played out (see ErrorFixerController#onMediaRefused, reloadWithPrefetch). Asked after the fix picked who's asked (the next
     * client, a pick dropped), which dropped the formats kept (see FormatInfoWrapper#invalidateCache). 901AMFKK #3: the reload after a
     * 403's stop spent 7.0 s on the next client's formats (a sign-in asked, a poToken made, the request, the decipher), 18.5 s after
     * the segment was refused. The player and its source aren't touched.
     */
    void prefetchForReload() {
        Video video = getVideo();

        if (video == null || video.videoId == null || getPlayer() == null) {
            return;
        }

        mReloadPrefetchAskedMs = System.currentTimeMillis();
        // Cached: the reload waits for it rather than fetching again (see prefetchFormatInfo)
        mReloadPrefetch = getFormatInfoObserve(video.videoId, FETCH_RELOAD_PREFETCH).cache();
        mReloadPrefetchVideoId = video.videoId;
        RxHelper.execute(mReloadPrefetch, VideoLoaderController::askHeldStart, error -> {}); // the load handles the error
    }

    /**
     * The video's formats are fetched anew beside its loads, which go on, for a reload with them (see #reloadWithPrefetch)
     *
     * @param onFetched on the main thread once they came, unless another reload, or another video, took their place. Not when they
     *                  didn't: the loads go on.
     */
    void refetchForReload(OnRefetched onFetched) {
        YouTubeServiceManager.instance().invalidateFormatCache();
        prefetchForReload();
        Observable<MediaItemFormatInfo> formats = mReloadPrefetch;

        if (formats == null) {
            return;
        }

        RxHelper.execute(formats, formatInfo -> {
            if (mReloadPrefetch == formats && getPlayer() != null) {
                Set<String> networks = getMediaNetworks(formatInfo);
                onFetched.onRefetched(!networks.isEmpty() && mFormatNetworks.containsAll(networks));
            }
        }, error -> Log.e(TAG, "The formats weren't fetched again beside the loads: %s", error.getMessage()));
    }

    interface OnRefetched {
        /**
         * @param isSameServers they name no media network the ones playing don't
         */
        void onRefetched(boolean isSameServers);
    }

    /**
     * The media networks the formats' streams are on: the SABR URL's, or their first URL's (they're all of the same servers)
     */
    private static Set<String> getMediaNetworks(MediaItemFormatInfo formatInfo) {
        String url = formatInfo.getServerAbrStreamingUrl();

        if (url == null && formatInfo.getAdaptiveFormats() != null) {
            for (MediaFormat format : formatInfo.getAdaptiveFormats()) {
                if (format.getUrl() != null) {
                    url = format.getUrl();
                    break;
                }
            }
        }

        return GoogleVideoHosts.getNetworks(url);
    }

    /**
     * The video is reloaded at once with the formats fetched ahead for it (see prefetchForReload), or the ones still being fetched:
     * its load takes them as a start takes the ones fetched while its engine started (see takeFormatInfoObserve).
     *
     * @param reason why, for the start it makes (see #reloadVideo(int, String))
     * @return false when none were fetched ahead for the video playing: reloaded all the same, its formats fetched then
     */
    boolean reloadWithPrefetch(@Nullable String reason) {
        Video video = getVideo();
        boolean isPrefetched = video != null && mReloadPrefetch != null && Helpers.equals(video.videoId, mReloadPrefetchVideoId);

        if (isPrefetched) {
            mPrefetchedFormatInfo = mReloadPrefetch;
            mPrefetchVideoId = mReloadPrefetchVideoId;
            mPrefetchAskedMs = mReloadPrefetchAskedMs;
            mIsPrefetchBeforeStart = true;
        }

        mReloadPrefetch = null;
        mReloadPrefetchVideoId = null;
        reloadVideo(0, reason);

        return isPrefetched;
    }

    /**
     * The formats fetched while the engine started, once. A reload of the video fetches them again.
     */
    private Observable<MediaItemFormatInfo> takeFormatInfoObserve(Video video) {
        Observable<MediaItemFormatInfo> prefetched = Helpers.equals(video.videoId, mPrefetchVideoId) ? mPrefetchedFormatInfo : null;

        mPrefetchedFormatInfo = null;
        mPrefetchVideoId = null;

        Observable<MediaItemFormatInfo> formats = prefetched != null ? prefetched : fetchFormatInfo(video.videoId);

        if (prefetched == null && isEmbedPlayer()) {
            formats = sharePreviewFetch(video, formats);
        }

        // Delivered after the load returns, like a fetch: a prefetch that's done (e.g. its formats were cached) would otherwise reach
        // the player inside onEngineInitialized, before the other controllers have had theirs. At the front of the main thread's
        // queue: the message going on (the screen's start and resume, the controllers' onEngineInitialized) returns, and they're
        // next. At the queue's end the ready formats of an open that starts the player screen waited behind the screen's first
        // frames, 8-13 messages and 120-250 ms after the engine was up, on every device (XZ10DNFN 7 opens, HSF08C05 87). A fetch's,
        // and a prefetch's still on its way, come straight from the fetch's thread (see fetchFormatInfo), not through the end first.
        return formats.observeOn(MainFrontHandlerScheduler.instance())
                .doOnNext(formatInfo -> showQueuedProgressBar())
                .doOnError(error -> showQueuedProgressBar());
    }

    /**
     * A preview's fetch runs apart from the load that waits for it, so that it can go on without the preview (see keepPreviewFetch)
     */
    private Observable<MediaItemFormatInfo> sharePreviewFetch(Video video, Observable<MediaItemFormatInfo> formats) {
        ConnectableObservable<MediaItemFormatInfo> fetch = formats.replay(1);

        mPreviewFetch = fetch.connect();
        mPreviewFetchVideoId = video.videoId;

        return fetch;
    }

    /**
     * The video is opened, and the preview that may play closed for it: a preview of the same video leaves its fetch running, and the
     * opened video's waits for it (see FormatInfoWrapper#yieldLock), rather than ask the same clients the same thing again. Four
     * starts of ETV8H0XQ, E2QP8JY9 and E4BHS0RP threw away a fetch 64-324 ms in.
     */
    public void keepPreviewFetch(@Nullable String openedVideoId) {
        mOpenedVideoId = openedVideoId;
    }

    /**
     * The player closes. The fetch of a preview whose video is opened isn't ended with the preview's other actions, and the one left
     * by an earlier preview ends: the player it was left for is the one that closes.
     */
    private void takeOverPreviewFetch() {
        RxHelper.disposeActions(mKeptPreviewFetch);
        mKeptPreviewFetch = null;

        if (mOpenedVideoId != null && mOpenedVideoId.equals(mPreviewFetchVideoId)) {
            mKeptPreviewFetch = mPreviewFetch;
            mPreviewFetch = null;
            mPreviewFetchVideoId = null;
        }

        mOpenedVideoId = null;
    }

    /**
     * The progress bar's show queued by the load (see loadFormatInfo) runs now: formats brought at the queue's front come ahead of
     * it, and it would show the bar again over what they hide it for (an unplayable video's reason, a failed fetch). Not when it ran
     * already (formats that took a while): the bar isn't shown again over a hide since (e.g. at the end of the suggestions' load).
     */
    private void showQueuedProgressBar() {
        if (!mIsProgressBarQueued) {
            return;
        }

        Utils.removeCallbacks(mShowProgressBar);
        mShowProgressBar.run();
    }

    /**
     * The formats of the video the player opens, given on the fetch's own thread: the load brings them to the front of the main
     * thread's queue (see takeFormatInfoObserve), rather than through its end
     */
    @VisibleForTesting
    Observable<MediaItemFormatInfo> fetchFormatInfo(String videoId) {
        return MediaServiceManager.getFormatInfoObserveNow(videoId, null, isEmbedPlayer() ? FETCH_PREVIEW : FETCH_LOAD);
    }

    /**
     * The player waits for them: not queued behind the pool's other tasks (see MediaServiceManager#getFormatInfoObserveNow)
     */
    private static Observable<MediaItemFormatInfo> getFormatInfoObserve(String videoId, String trigger) {
        return MediaServiceManager.getFormatInfoObserveNow(videoId, AndroidSchedulers.mainThread(), trigger);
    }

    private void processFormatInfo(MediaItemFormatInfo formatInfo) {
        PlaybackView player = getPlayer();

        if (player == null || getVideo() == null) {
            return;
        }

        String bgImageUrl = null;

        VideoStarts.onFormats(getVideo().videoId, getClientName(formatInfo), formatInfo.getCreatedTimeMs());
        VideoStarts.onSignedIn(getVideo().videoId, formatInfo.isSignedIn());
        // Before the video takes its formats' live state (see Video#sync): whether it was listed live
        VideoStarts.onLiveState(getVideo().videoId, VideoStarts.describeLiveState(formatInfo, getVideo().isLive));
        VideoStarts.onClientReason(getVideo().videoId, describeClientReason(getVideo().videoId, getClientName(formatInfo), formatInfo));
        getVideo().sync(formatInfo);
        // FIX (fork): before anything asks for the formats to play
        PlaybackRules.instance(getContext()).setVideo(getVideo().videoId,
                formatInfo.getChannelId() != null ? formatInfo.getChannelId() : getVideo().channelId,
                formatInfo.getAuthor() != null ? formatInfo.getAuthor() : getVideo().getAuthor());

        if (mErrorFixerController != null) {
            mErrorFixerController.onChannelKnown();
        }

        HdrBadges.onFormats(getContext(), getVideo().videoId, formatInfo);
        // Started, or not upcoming: no countdown. Still to start: counted down again below, in the same turn (nothing drawn between).
        mUpcomingCountdown.stop();

        // Of the formats before, the same video's (e.g. a reload's) or another's
        String previousClient = getFormatClient();
        mFormatVideoId = getVideo().videoId;
        mFormatClient = getClientName(formatInfo);
        mFormatNetworks = getMediaNetworks(formatInfo);
        VideoStarts.onMediaNetworks(mFormatVideoId, mFormatNetworks);
        forgetFailedClientPick(getVideo(), previousClient, mFormatClient);
        noteUnplayableClients(getVideo().videoId);
        setFormatProtocol(null, formatInfo);
        mFormatsCameMs = SystemClock.elapsedRealtime();
        mIsTokenRefreshed = false;
        setStreamsExpireTime(formatInfo);
        showPickedClientFallback(formatInfo);
        showPoTokenNetworkFailure();
        // Fetched again from another client: the start goes on (see VideoStarts#onFetch)
        boolean isRefetched = false;

        Video video = getVideo();
        // Before the others read the subtitles: the ones another client was asked for when the client's answer had none
        mSubtitlesLookupController.onFormatInfo(video, formatInfo, mFormatClient);
        // The "Original language" subtitle row's language (see PlayerUIController#addOriginalOption)
        if (mPlayerUIController != null) {
            mPlayerUIController.onFormatInfo(video, formatInfo);
        }
        VideoStarts.timeOpenStep(VideoStarts.STAGE_CENSORED_WORDS, null, () -> mCensoredWordsController.onFormatInfo(video, formatInfo));
        mSecondSubtitlesController.onFormatInfo(video, formatInfo);
        VideoStarts.timeOpenStep(VideoStarts.STAGE_END_SCREEN, null, () -> mEndScreenController.onFormatInfo(video, formatInfo));

        // Fix stretched video for a couple milliseconds (before the onVideoSizeChanged gets called)
        applyAspectRatio(formatInfo);

        showPaidContent(formatInfo);

        // Protected (DRM) in every format its answer has: stopped here, told, before any client, format or reload is tried for it (see
        // ErrorFixerController#stopProtectedMedia). NSY5ACZ7 slSgbbS1XCo: VISIONOS's formats were all protected, and three clients and
        // five reloads went by before the player said so.
        if (formatInfo.isProtected() && mErrorFixerController != null) {
            PlayerFailure failure = newFailure(PlayerFailure.KIND_UNPLAYABLE, formatInfo).detail("protected", true);
            mErrorFixerController.stopProtectedMedia(failure);
            failure.record();
            VideoStarts.onProtocol(null); // none: the video isn't played

            if (!isEmbedPlayer()) {
                // As an unplayable video's: the player isn't given the formats, so its suggestions don't load with it (see
                // SuggestionsController#onVideoLoaded), and the video before stays on the screen behind the title
                mSuggestionsController.loadSuggestions(video);
                player.showBackground(video.getBackgroundUrl());
            }

            return;
        }

        // Before it's opened: the player begins where the video goes on (see VideoStateController#placeStart)
        if (mVideoStateController != null) {
            mVideoStateController.setMediaDurationMs(video.videoId, formatInfo.getMediaDurationMs());
            mVideoStateController.setSubtitles(video.videoId, formatInfo.getSubtitles());
        }

        if (formatInfo.isUnplayable()) {
            PlayerFailure failure = newFailure(PlayerFailure.KIND_UNPLAYABLE, formatInfo);

            if (isEmbedPlayer()) {
                failure.action("finish_embed").record();
                player.finish();
                return;
            }

            failure.action("load_next_video").record();

            player.setTitle(formatInfo.getPlayabilityReason());
            player.showProgressBar(false);
            mSuggestionsController.loadSuggestions(getVideo());
            bgImageUrl = getVideo().getBackgroundUrl();

            // 18+ video or the video is hidden/removed
            player.showOverlay(true);
            loadNextVideo(5_000);

            //if (formatInfo.isUnknownError()) { // the bot error or the video not available
            //    scheduleRebootAppTimer(5_000);
            //} else { // 18+ video or the video is hidden/removed
            //    scheduleNextVideoTimer(5_000);
            //}
        } else if (isSabrPicked() && acceptAdaptiveFormats(formatInfo) && formatInfo.containsSabrFormats()) {
            // Its formats have URLs and SABR's besides, which plays it as picked (see pickStreamType)
            Log.d(TAG, "Loading video in sabr format, picked in the player...");
            setFormatProtocol(PlayerFailure.PROTOCOL_SABR, formatInfo);
            player.openSabr(formatInfo);
        } else if (acceptAdaptiveFormats(formatInfo) && formatInfo.containsDashFormats()) {
            Log.d(TAG, "Loading regular video in dash format...");

            if (isHlsMergeWanted(getPlayerTweaksData().isHighBitrateFormatsEnabled(), formatInfo.hasExtendedHlsFormats(),
                    isHlsMergeAllowed(), formatInfo.getAdaptiveFormats())
                    && isHlsMergeWorthIt(formatInfo)) {
                setFormatProtocol(PlayerFailure.PROTOCOL_DASH + "+" + PlayerFailure.PROTOCOL_HLS, formatInfo);
                player.openMerged(formatInfo, formatInfo.getHlsManifestUrl());
            } else {
                setFormatProtocol(PlayerFailure.PROTOCOL_DASH, formatInfo);
                player.openDash(formatInfo);
            }
        } else if (isDashPicked() && acceptDashLive(formatInfo)) {
            // Its formats are SABR's, and the live stream has a DASH manifest besides, which plays it as picked (see pickStreamType)
            Log.d(TAG, "Loading live video in dash format, picked in the player...");
            setFormatProtocol(PlayerFailure.PROTOCOL_DASH_LIVE, formatInfo);
            player.openDashUrl(formatInfo.getDashManifestUrl());
        } else if (acceptAdaptiveFormats(formatInfo) && formatInfo.containsSabrFormats()) {
            Log.d(TAG, "Loading video in sabr format...");
            setFormatProtocol(PlayerFailure.PROTOCOL_SABR, formatInfo);
            player.openSabr(formatInfo);
        } else if (acceptDashLive(formatInfo)) {
            Log.d(TAG, "Loading live video (current or past live stream) in dash format...");
            setFormatProtocol(PlayerFailure.PROTOCOL_DASH_LIVE, formatInfo);
            player.openDashUrl(formatInfo.getDashManifestUrl());
        } else if (formatInfo.isLive() && formatInfo.containsHlsUrl()) {
            Log.d(TAG, "Loading live video (current or past live stream) in hls format...");
            setFormatProtocol(PlayerFailure.PROTOCOL_HLS, formatInfo);
            player.openHlsUrl(formatInfo.getHlsManifestUrl());
        } else if (formatInfo.containsUrlFormats()) {
            Log.d(TAG, "Loading url list video. This is always LQ...");
            setFormatProtocol(PlayerFailure.PROTOCOL_URL_LIST, formatInfo);
            player.openUrlList(formatInfo.createUrlList());
        } else {
            Log.d(TAG, "Empty format info received. Seems future live translation. No video data to pass to the player.");
            PlayerFailure failure = newFailure(PlayerFailure.KIND_EMPTY_FORMATS, formatInfo);
            addMediaDetails(failure, formatInfo);
            String headFailure = getLiveHeadFailure(formatInfo);

            if (isLiveClientToSwitch(formatInfo)) {
                // The client says the live stream plays and has nothing to play it from (e.g. TV for some music channels): the same
                // client again would say the same. Or the probe of its head got no answer from its server in time, so its formats
                // can't be played (VCKH1W13 #1, Z16EV9TS #1): told as that, with the server, not as a client with nothing to play.
                // Another client's stream is on other servers.
                failure.action("switch_next_client_now").action("reload_video").record();
                MessageHelpers.showLongMessage(getContext(), headFailure != null
                        ? getContext().getString(R.string.msg_live_head_switch, headFailure)
                        : getContext().getString(R.string.msg_live_no_media, mFormatClient != null ? mFormatClient : "YouTube"));
                YouTubeServiceManager.instance().switchNextClientNow();
                reloadVideo(0, failure.getKind());
                isRefetched = true;
            } else {
                // Not started yet: a reload when it does is all there is to do
                if (!isUpcoming(formatInfo)) {
                    failure.action("reload_video").record();
                } else {
                    VideoStarts.onUpcoming(getVideo().videoId);
                    startCountdown(formatInfo);
                }

                String reason = formatInfo.getPlayabilityReason();
                player.setTitle(reason != null ? reason : getContext().getString(R.string.msg_no_media_retry));
                player.showProgressBar(false);
                mSuggestionsController.loadSuggestions(getVideo());
                bgImageUrl = getVideo().getBackgroundUrl();
                player.showOverlay(true);
                reloadVideo(getEmptyFormatsReloadMs(formatInfo, System.currentTimeMillis()), failure.getKind());
            }
        }

        if (!isRefetched) {
            VideoStarts.onProtocol(mFormatProtocol); // none: the video isn't played
            showPickedStreamTypeFallback(formatInfo);
        }

        scheduleStreamsRefresh();

        mIsFormatWithoutPoToken = formatInfo.getPoToken() == null;

        if (mIsFormatWithoutPoToken) {
            watchMissingToken();
        }

        if (mFormatProtocol != null) {
            mMembersSkips = 0; // one plays: the next run of members' videos is skipped again
        }

        // Their average bitrates, before the player's tracks are known (see FormatAttempts#onTracks)
        FormatAttempts.onFormats(mFormatProtocol != null ? formatInfo.getAdaptiveFormats() : null);
        FormatAttempts.onSource(mFormatClient, mFormatProtocol, formatInfo.isSignedIn());
        FormatAttempts.onFormatsMade(formatInfo.getCreatedTimeMs(), mFormatsAskedMs);
        player.showBackground(bgImageUrl); // remove bg (if video playing) or set another bg
    }

    /**
     * What the formats are played as, told before the source is opened. And where a live stream's segments begin, for the place it's
     * joined at (see VideoStateController#setLiveSegmentDurationUs): the manifest made of the formats (SABR's, or DASH's) has one every
     * segment duration from the start of its timeline. A DASH or HLS URL's isn't known.
     *
     * @param protocol null for none yet, or nothing to play
     */
    private void setFormatProtocol(@Nullable String protocol, MediaItemFormatInfo formatInfo) {
        mFormatProtocol = protocol;

        if (mVideoStateController != null) {
            boolean isMadeOfFormats = PlayerFailure.PROTOCOL_SABR.equals(protocol) || PlayerFailure.PROTOCOL_DASH.equals(protocol);
            long segmentDurationUs = formatInfo.isLive() && isMadeOfFormats ? formatInfo.getSegmentDurationUs() : -1;
            mVideoStateController.setLiveSegmentDurationUs(getVideo().videoId, segmentDurationUs);
            LiveEdge.setLatency(VideoStarts.describeLatencyClass(formatInfo.getLiveLatencyClass()), segmentDurationUs / 1_000);
        }
    }

    /**
     * Why the video's formats came from another client than the order's first (see VideoStarts#onClientReason), null when they came from
     * it
     */
    @Nullable
    private String describeClientReason(@Nullable String videoId, @Nullable String client, MediaItemFormatInfo formatInfo) {
        List<String> order = MediaServiceData.instance().getClientOrder();

        if (videoId == null || client == null || order.isEmpty() || client.equals(order.get(0))) {
            return null;
        }

        if (client.equals(getPickedClient())) {
            return "picked in the player";
        }

        String pickedStreamType = getPickedStreamType();

        // Its answer has the type: not one the fetch fell back to, nor one the error fixer moved to past the pick (see pickStreamType)
        if (pickedStreamType != null && hasStreamType(formatInfo, pickedStreamType)) {
            return describeStreamType(pickedStreamType) + " picked in the player";
        }

        if (videoId.equals(mPendingPickVideoId) && client.equals(mPendingPick)) {
            return "moved for the video";
        }

        // Moved for the video to another client, whose fetch gave nothing: which, and what it answered. KZT4NKF7 #14, V621CS34 #2: moved
        // to VISIONOS, the reload ran TV_SAMSUNG, and nothing said why not VISIONOS.
        if (videoId.equals(mPendingPickVideoId) && mPendingPick != null) {
            return "moved for the video to " + describeClientAttempt(videoId, mPendingPick);
        }

        if (client.equals(VideoClientPicks.get(getContext(), videoId))) {
            return "remembered for the video";
        }

        // Tried after others: why those gave nothing
        List<String> failed = new ArrayList<>();

        for (ClientAttempts.Attempt attempt : ClientAttempts.get(videoId)) {
            if (!client.equals(attempt.client) && !ClientAttempts.RESULT_OK.equals(attempt.result) && failed.size() < 4) {
                failed.add(attempt.client + " " + attempt.result);
            }
        }

        // Not asked at all: their servers refused its media (see onClientRefused)
        for (String refused : order.subList(0, Math.max(0, order.indexOf(client)))) {
            if (failed.isEmpty() && isRefusedForVideo(videoId, refused)) {
                return "after " + refused + " refused its media";
            }
        }

        // Since when and how it is the run's: its failure is found by them. With the clients YouTube's bot check put after the others
        // (see ServiceManager#describeClientsAtBotCheck): PQ34S8DM and GSBC0QCD read "the run's client" on VISIONOS and WEB, nothing
        // telling that TV was at the bot check.
        String botCheck = failed.isEmpty() ? YouTubeServiceManager.instance().describeClientsAtBotCheck() : null;
        String runClient = "the run's client" + RunClient.describe() + (botCheck != null ? " (" + botCheck + ")" : "");

        return failed.isEmpty() ? runClient : "after " + TextUtils.join(", ", failed);
    }

    /**
     * The high-bitrate HLS formats are merged into the DASH ones (dash+hls) on a client the order or the user chose, not on one a fault
     * moved the video or the run to (see ErrorFixerController): TV_SAMSUNG's dash+hls played 0 of 6 starts on 20TP218P and 2M97DBJ5,
     * reached by a client switch each time, where its plain DASH played. 20TP218P's were held by the load control (see
     * TimedLoadControl#shouldContinueLoading), 2M97DBJ5's had a load that never opened.
     */
    /**
     * FIX (fork): not when the DASH formats carry YouTube's own Premium ones (see TrackSelectorUtil#isHighBitrateITag): nothing for the
     * HLS merge to add then. Only one the device plays: an AV1 one without its decoder left it with no Premium at all.
     */
    @VisibleForTesting
    static boolean isHlsMergeWanted(boolean isHighBitrateEnabled, boolean hasExtendedHls, boolean isMergeAllowed,
                                    @Nullable List<MediaFormat> adaptiveFormats) {
        return isHighBitrateEnabled && hasExtendedHls && isMergeAllowed && !hasNativePremiumFormats(adaptiveFormats);
    }

    private static boolean hasNativePremiumFormats(@Nullable List<MediaFormat> adaptiveFormats) {
        if (adaptiveFormats == null) {
            return false;
        }

        List<MediaFormat> premium = new ArrayList<>();

        // Only these are checked against the decoders: one or two of a video's 20-30 formats
        for (MediaFormat format : adaptiveFormats) {
            if (format != null && TrackSelectorUtil.isHighBitrateITag(format.getITag())) {
                premium.add(format);
            }
        }

        return !getPlayableVideoTracks(premium).isEmpty();
    }

    /**
     * The high-bitrate HLS formats are worth merging in only when the player may pick one of them: not when AV1 is asked for (the video
     * format's setting), which they don't have, and the DASH formats have it at their top size. An HLS source loads its first segments
     * to tell its tracks before any DASH init is asked for (see TimedLoadControl#shouldContinueLoading), and the player then played
     * the DASH format anyway. DC36KVQY: seven dash+hls starts took 2.0-3.7 s (three left before they played) against 0.9-2.2 s for
     * plain DASH, ~1.3-1.8 s of HLS segments first; CLh2ACdXNbc played AV1 1080p30, the user asking for 8K AV1.<br/>
     * Nor for a very long video, whose HLS playlists are as long (see HLS_MERGE_MAX_DURATION_MS), nor where the HLS formats were slow
     * to prepare (see HlsMergeTimes).
     */
    private boolean isHlsMergeWorthIt(MediaItemFormatInfo formatInfo) {
        if (formatInfo.getMediaDurationMs() > HLS_MERGE_MAX_DURATION_MS || HlsMergeTimes.isSlow(getContext(), formatInfo.getVideoId(),
                getContext() != null ? DeviceCapabilities.getNetworkTransport(getContext()) : null)) {
            return false;
        }

        FormatItem requested = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        Format track = requested != null && requested.getTrack() != null ? requested.getTrack().format : null;
        String codec = track != null && track.codecs != null ? TrackSelectorUtil.codecNameShort(track.codecs) : null;
        List<MediaFormat> formats = formatInfo.getAdaptiveFormats();

        // FIX (fork): the Auto preset plays AV1 too, and has no codec of its own to tell it by
        if (AutoQuality.isAuto(requested)) {
            return !isAutoAv1Certain(formats);
        }

        if (!TrackSelectorUtil.isAv1Codec(codec) || formats == null) {
            return true;
        }

        int topHeight = 0;
        boolean isAv1AtTop = false;

        for (MediaFormat format : formats) {
            String mimeType = format.getMimeType();

            if (mimeType == null || !mimeType.startsWith("video/")) {
                continue;
            }

            boolean isAv1 = TrackSelectorUtil.isAv1Codec(TrackSelectorUtil.codecNameShort(mimeType));

            if (format.getHeight() > topHeight) {
                topHeight = format.getHeight();
                isAv1AtTop = isAv1;
            } else if (format.getHeight() == topHeight && isAv1) {
                isAv1AtTop = true;
            }
        }

        return !isAv1AtTop;
    }

    /**
     * The Auto preset plays the AV1 of these DASH formats, with the high-bitrate HLS ones merged in or not (see AutoQuality)
     */
    @VisibleForTesting
    boolean isAutoAv1Certain(@Nullable List<MediaFormat> formats) {
        Context context = getContext();

        return context != null && AutoQuality.isAv1Certain(AutoQuality.withoutNightHdr(context, getPlayableVideoTracks(formats)), AutoQuality.getMaxSize(context),
                AutoQuality.isHdrPreferred(context), getPlayerData().getAutoCodecOrder(), getPlayerData().getAutoHdrCodecOrder());
    }

    /**
     * The video formats the device plays, as the Auto preset has them to pick from (see TrackSelectorManager#findAutoQuality)
     */
    @VisibleForTesting
    static List<MediaTrack> getPlayableVideoTracks(@Nullable List<MediaFormat> formats) {
        List<MediaTrack> result = new ArrayList<>();

        if (formats == null) {
            return result;
        }

        for (MediaFormat format : formats) {
            String mimeType = format != null ? format.getMimeType() : null;

            if (mimeType == null || !mimeType.startsWith("video/")) {
                continue;
            }

            String codecs = TrackSelectorUtil.getCodecs(mimeType);
            MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
            track.format = Format.createVideoSampleFormat(format.getITag(), MimeTypes.getVideoMediaMimeType(codecs), codecs,
                    Helpers.parseInt(format.getBitrate()), Format.NO_VALUE, format.getWidth(), format.getHeight(),
                    Helpers.parseFloat(format.getFps()), null, null, format.isSr());

            if (!TrackSelectorManager.hasPlaybackGlitch(track) && !TrackSelectorUtil.hasNoDecoder(track.format)
                    && Utils.isFormatSupported(track)) {
                result.add(track);
            }
        }

        return result;
    }

    private boolean isHlsMergeAllowed() {
        String client = mFormatClient;
        List<String> order = MediaServiceData.instance().getClientOrder();

        return client == null || order.isEmpty() || client.equals(order.get(0)) || client.equals(getPickedClient());
    }

    /**
     * Of the video playing (or failing to): null when it has none yet
     */
    public String getFormatClient() {
        return isFormatOfVideo() ? mFormatClient : null;
    }

    /**
     * See PlayerFailure.PROTOCOL_ constants. Of the video playing (or failing to): null when it has none yet.
     */
    public String getFormatProtocol() {
        return isFormatOfVideo() ? mFormatProtocol : null;
    }

    /**
     * The formats of the video playing came without a poToken (e.g. VISIONOS's)
     */
    boolean isWithoutPoToken() {
        return isFormatOfVideo() && mIsFormatWithoutPoToken;
    }

    /**
     * The formats the player has are of the video: they reached the player (see processFormatInfo). The video before's until then.
     */
    public boolean isFormatOfVideo() {
        return getVideo() != null && mFormatVideoId != null && mFormatVideoId.equals(getVideo().videoId);
    }

    /**
     * The YouTube client's name, e.g. TV
     */
    private static String getClientName(MediaItemFormatInfo formatInfo) {
        MediaItemFormatInfo.ClientInfo client = formatInfo.getClientInfo();

        if (client == null) {
            return null;
        }

        return client instanceof Enum ? ((Enum<?>) client).name() : client.getClientName();
    }

    /**
     * How far off the start of the premiere or live stream is, before the video's second line, till its formats come. None when its start
     * isn't told: YouTube's reason alone then, as the title. None over a card's preview: it has no second line to show it in.
     */
    private void startCountdown(MediaItemFormatInfo formatInfo) {
        long startMs = DateHelper.toUnixTimeMs(formatInfo.getStartTimestamp());

        if (startMs > 0 && !isEmbedPlayer() && getVideo() != null && getVideo().videoId != null) {
            mUpcomingCountdown.start(getVideo().videoId, startMs);
        }
    }

    /**
     * A premiere or a live stream that hasn't started (e.g. "Premieres in 88 minutes")
     */
    @VisibleForTesting
    static boolean isUpcoming(MediaItemFormatInfo formatInfo) {
        return STATUS_LIVE_STREAM_OFFLINE.equals(formatInfo.getPlayabilityStatus());
    }

    /**
     * Of one with no formats: every 30 s. Of a premiere or a live stream that starts later, half the time till it's to start, between
     * 30 s and 10 min, so the reload after it starts comes 30 s after at most (E3RZYG50: "Premieres in 88 minutes" was reloaded every
     * 30 s, ~176 times).
     */
    @VisibleForTesting
    static int getEmptyFormatsReloadMs(MediaItemFormatInfo formatInfo, long nowMs) {
        long startMs = isUpcoming(formatInfo) ? DateHelper.toUnixTimeMs(formatInfo.getStartTimestamp()) : 0;

        if (startMs <= nowMs) {
            return EMPTY_FORMATS_RELOAD_MS;
        }

        return (int) Math.max(EMPTY_FORMATS_RELOAD_MS, Math.min(MAX_UPCOMING_RELOAD_MS, (startMs - nowMs) / 2));
    }

    /**
     * A live stream the client says plays (not one that's yet to start), for the first few times: another client may have it
     */
    private boolean isLiveClientToSwitch(MediaItemFormatInfo formatInfo) {
        Video video = getVideo();

        if (video == null || !formatInfo.isLive() || !"OK".equals(formatInfo.getPlayabilityStatus())) {
            return false;
        }

        if (!Helpers.equals(video.videoId, mLiveSwitchVideoId)) {
            mLiveSwitchVideoId = video.videoId;
            mLiveClientSwitches = 0;
        }

        boolean isToSwitch = ++mLiveClientSwitches <= MAX_LIVE_CLIENT_SWITCHES;
        rememberLiveSwitches(video.videoId, isToSwitch);

        // Not for the channel's other streams when its head's server didn't answer (see getLiveHeadFailure): the network's failure, not
        // a client with nothing for the channel, which would send them past the first client without a probe
        if (getLiveHeadFailure(formatInfo) == null) {
            rememberLiveSwitches(formatInfo.getChannelId(), isToSwitch);
        }

        return isToSwitch;
    }

    /**
     * Of a live stream the client says plays, whose formats can't be played for want of its head: why, when the probe of the head got
     * no answer from its server in time, with that server, e.g. "timed out (rr5---sn-4g5e6nzl.googlevideo.com)" (see
     * MediaItemFormatInfo#getLiveHeadFailure). Null for another answer with nothing to play.
     */
    @VisibleForTesting
    @Nullable
    static String getLiveHeadFailure(MediaItemFormatInfo formatInfo) {
        return formatInfo.isLive() && "OK".equals(formatInfo.getPlayabilityStatus()) ? formatInfo.getLiveHeadFailure() : null;
    }

    private void rememberLiveSwitches(@Nullable String id, boolean isToSwitch) {
        if (id == null) {
            return;
        }

        if (isToSwitch) {
            mLiveSwitches.put(id, mLiveClientSwitches);
        } else {
            mLiveSwitches.remove(id); // none of them had it
        }
    }

    /**
     * What the formats had, of the ones the player plays from: a live stream's answer may have none of them
     */
    private static void addMediaDetails(PlayerFailure failure, MediaItemFormatInfo formatInfo) {
        failure.detail("live", formatInfo.isLive())
                .detail("liveContent", formatInfo.isLiveContent())
                .detail("startTimeMs", formatInfo.getStartTimeMs())
                .detail("sabrFormats", formatInfo.containsSabrFormats())
                .detail("dashFormats", formatInfo.containsDashFormats())
                .detail("hlsManifest", formatInfo.containsHlsUrl())
                .detail("dashManifest", formatInfo.containsDashUrl())
                .detail("urlFormats", formatInfo.containsUrlFormats())
                .detail("serverAbrUrl", formatInfo.getServerAbrStreamingUrl() != null);

        String headProbe = describeHeadProbe(formatInfo.getLiveHeadFailure(), formatInfo.isLiveHeadProbed());

        if (headProbe != null) {
            failure.detail("headProbe", headProbe);
        }
    }

    /**
     * Of a failure's formats with no live head (see addMediaDetails): why its probe got none, with its server, e.g. "timed out
     * (rr5---sn-4g5e6nzl.googlevideo.com)"; "not asked: timed out (rr5---sn-4g5e6nzl.googlevideo.com)" for a probe left out because
     * that server had just timed out before. Null when the probe didn't time out: the formats' kinds alone read as a client with
     * nothing to play (VCKH1W13 #1, Z16EV9TS #1).
     */
    @VisibleForTesting
    @Nullable
    static String describeHeadProbe(@Nullable String headFailure, boolean isProbed) {
        if (headFailure == null) {
            return null;
        }

        return isProbed ? headFailure : "not asked: " + headFailure;
    }

    /**
     * Of the video playing: its formats are fetched again, asked of the client first and of the order's others after it, and it plays
     * on from where it is. For this video only: another one plays on the order of the settings (see resetPickedClient).
     *
     * @param client e.g. WEB, one of the order's (see MediaServiceData#getClientOrder)
     */
    public void pickClient(String client) {
        Video video = getVideo();

        if (getPlayer() == null || video == null || video.videoId == null || client == null) {
            return;
        }

        // Its answer plays, whatever its stream type: the one picked before isn't asked for (see pickStreamType)
        clearPickedStreamType();
        mPickedClient = client;
        mPickedClientVideoId = video.videoId;
        mIsPickedClientFallbackShown = false;
        YouTubeServiceManager.instance().pickClient(video.videoId, client);
        reloadOnceFetched(VideoStart.REASON_PICK_CLIENT, true);
    }

    /**
     * Of the video playing: its formats are fetched again for the stream type, and it plays on from where it is. A client's answer without
     * formats of that type is passed over for the next client's, and the video plays the other way only when no client has them (see
     * VideoInfoService#isStreamTypeWanted, showPickedStreamTypeFallback). For this video only: another one plays as the app picks (see
     * resetPickedStreamType). A client picked for it before is dropped: its answer may not have them.
     *
     * @param streamType PlayerFailure#PROTOCOL_SABR or PlayerFailure#PROTOCOL_DASH: another changes nothing
     */
    public void pickStreamType(String streamType) {
        Video video = getVideo();
        int type = toServiceStreamType(streamType);

        if (getPlayer() == null || video == null || video.videoId == null || type == 0) {
            return;
        }

        if (getPickedClient() != null) {
            mPickedClient = null;
            mPickedClientVideoId = null;
            YouTubeServiceManager.instance().clearPickedClient();
        }

        mPickedStreamType = streamType;
        mPickedStreamTypeVideoId = video.videoId;
        mIsPickedStreamTypeFallbackShown = false;
        YouTubeServiceManager.instance().pickStreamType(video.videoId, type);
        reloadOnceFetched(VideoStart.REASON_PICK_STREAM_TYPE, true);
    }

    /**
     * The user, or a fix, picked who's asked for the video playing: it plays on till their formats came, or failed to, then it's reloaded
     * with them. QWCHB5R3: reloaded at once, a pick of TV left the screen black for 3.9 s while its poToken was made. One that doesn't
     * play has nothing to play on. Another reload meanwhile, or another video, takes its place (see loadFormatInfo).
     *
     * @param reason see #reloadVideo(int, String)
     * @param isProgressShown over the video that plays on: the user's pick was taken
     */
    private void reloadOnceFetched(String reason, boolean isProgressShown) {
        PlaybackView player = getPlayer();

        if (player == null || !player.isPlaying()) {
            reloadVideo(0, reason);
            return;
        }

        prefetchForReload();
        Observable<MediaItemFormatInfo> formats = mReloadPrefetch;

        if (formats == null) {
            reloadVideo(0, reason);
            return;
        }

        if (isProgressShown) {
            player.showProgressBar(true);
        }

        Runnable reload = () -> {
            // Not taken by another reload, nor asked anew since (e.g. another pick)
            if (mReloadPrefetch == formats && getPlayer() != null) {
                reloadWithPrefetch(reason);
            }
        };
        RxHelper.execute(formats, formatInfo -> reload.run(), error -> reload.run());
    }

    /**
     * Picked for the video playing (see pickStreamType): PlayerFailure#PROTOCOL_SABR or PlayerFailure#PROTOCOL_DASH, null for none
     */
    @Nullable
    public String getPickedStreamType() {
        Video video = getVideo();

        return video != null && Helpers.equals(video.videoId, mPickedStreamTypeVideoId) ? mPickedStreamType : null;
    }

    /**
     * The stream type a protocol plays the video with, as the player picks it (see pickStreamType): PlayerFailure#PROTOCOL_SABR, or
     * PlayerFailure#PROTOCOL_DASH for the formats' DASH, with HLS merged too, and a DASH manifest's. Null for another (e.g. HLS). The one
     * checked in the player's Stream type (see HQDialogController#onStreamTypeClicked).
     */
    @Nullable
    static String toStreamType(@Nullable String protocol) {
        if (PlayerFailure.PROTOCOL_SABR.equals(protocol)) {
            return PlayerFailure.PROTOCOL_SABR;
        }

        if (protocol != null && (protocol.equals(PlayerFailure.PROTOCOL_DASH) || protocol.startsWith(PlayerFailure.PROTOCOL_DASH + "+")
                || protocol.equals(PlayerFailure.PROTOCOL_DASH_LIVE))) {
            return PlayerFailure.PROTOCOL_DASH;
        }

        return null;
    }

    /**
     * As the fetch asks for it (see ServiceManager#pickStreamType), 0 for another
     */
    @VisibleForTesting
    static int toServiceStreamType(@Nullable String streamType) {
        if (PlayerFailure.PROTOCOL_SABR.equals(streamType)) {
            return ServiceManager.STREAM_TYPE_SABR;
        }

        return PlayerFailure.PROTOCOL_DASH.equals(streamType) ? ServiceManager.STREAM_TYPE_DASH : 0;
    }

    /**
     * Its name as the user sees it, e.g. SABR, DASH or HLS (see toStreamType)
     */
    @VisibleForTesting
    static String describeStreamType(String protocol) {
        String streamType = toStreamType(protocol);

        if (streamType != null) {
            return streamType.toUpperCase(Locale.US);
        }

        return PlayerFailure.PROTOCOL_URL_LIST.equals(protocol) ? "URL list" : protocol.toUpperCase(Locale.US);
    }

    private boolean isSabrPicked() {
        return PlayerFailure.PROTOCOL_SABR.equals(getPickedStreamType());
    }

    private boolean isDashPicked() {
        return PlayerFailure.PROTOCOL_DASH.equals(getPickedStreamType());
    }

    /**
     * Its answer has formats of the stream type (see pickStreamType), or a live stream's DASH manifest for DASH, played so or not
     */
    private static boolean hasStreamType(MediaItemFormatInfo formatInfo, String streamType) {
        if (PlayerFailure.PROTOCOL_SABR.equals(streamType)) {
            return formatInfo.containsSabrFormats();
        }

        return formatInfo.containsDashFormats() || (formatInfo.isLive() && formatInfo.containsDashUrl());
    }

    /**
     * The video plays another way than the stream type picked for it, its answer without that type: no client had it, or its client
     * failed and the error fixer moved past it. Said once, with the way it plays. Not when its answer has it and a setting plays it
     * otherwise (e.g. HLS forced, see acceptAdaptiveFormats), nor when it isn't played: the player's title says why.
     */
    private void showPickedStreamTypeFallback(MediaItemFormatInfo formatInfo) {
        String picked = getPickedStreamType();

        if (picked == null || mFormatProtocol == null || picked.equals(toStreamType(mFormatProtocol)) || mIsPickedStreamTypeFallbackShown
                || hasStreamType(formatInfo, picked)) {
            return;
        }

        mIsPickedStreamTypeFallbackShown = true;
        MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.msg_stream_type_fallback,
                describeStreamType(picked), describeStreamType(mFormatProtocol)));
    }

    /**
     * The video plays as the app picks again (see pickStreamType)
     */
    private void clearPickedStreamType() {
        if (mPickedStreamTypeVideoId == null) {
            return;
        }

        mPickedStreamType = null;
        mPickedStreamTypeVideoId = null;
        YouTubeServiceManager.instance().clearPickedStreamType();
    }

    /**
     * Another video than the one a stream type was picked for: it plays as the app picks
     */
    private void resetPickedStreamType(Video video) {
        if (mPickedStreamTypeVideoId == null || Helpers.equals(video.videoId, mPickedStreamTypeVideoId)) {
            return;
        }

        clearPickedStreamType();
    }

    /**
     * The video playing is refused by the client its formats came from (e.g. TV's SABR, see ErrorFixerController): its formats are
     * asked of the client the order has after that one, for this video only, and remembered for when it's opened again once it plays
     * there (see VideoClientPicks, confirmClientPick). The other videos play on the order's first client. The caller reloads it.
     *
     * @return the client picked, null with no other one to pick (e.g. the order has one client)
     */
    @Nullable
    public String pickNextClientForVideo() {
        return pickNextClientForVideo(client -> false, false);
    }

    /**
     * As pickNextClientForVideo, a client by its name: one the video left for a reason that's gone (see
     * ErrorFixerController#applyTokenClientReturn)
     *
     * @return false when it isn't one of the order's
     */
    boolean pickClientForVideo(String client) {
        Video video = getVideo();

        if (video == null || video.videoId == null || !MediaServiceData.instance().getClientOrder().contains(client)) {
            return false;
        }

        if (video.videoId.equals(mRefusedVideoId)) {
            mRefusedClients.remove(client);
        }

        mPendingPick = client;
        mPendingPickVideoId = video.videoId;
        YouTubeServiceManager.instance().pickClient(video.videoId, client);
        mKnownPickVideoId = video.videoId;
        mKnownPickClient = null;

        return true;
    }

    /**
     * As pickClientForVideo, and the video is reloaded there: it plays what it has buffered till the client's formats came (see
     * reloadOnceFetched). For a stream its own client doesn't get the media of (see ErrorFixerController#applyAdHold).
     *
     * @param reason see #reloadVideo(int, String)
     * @return false when nothing was done: it isn't one of the order's, the video plays there already, or a move passes over it (see
     * isPassedOver)
     */
    boolean moveToClientForVideo(String client, String reason) {
        Video video = getVideo();

        if (getPlayer() == null || video == null || video.videoId == null || client.equals(getFormatClient())
                || isPassedOver(video.videoId, client) || !pickClientForVideo(client)) {
            return false;
        }

        reloadOnceFetched(reason, false);

        return true;
    }

    /**
     * As pickNextClientForVideo, past the clients that need a poToken for their media, and past IOS, whose sessions without one are
     * refused: none is made on a device with no WebView (see ErrorFixerController#applyAttestationWallSwitch)
     *
     * @return null when every other one needs it, refused the video or couldn't play it
     */
    @Nullable
    String pickClientWithoutPoTokenForVideo() {
        return pickNextClientForVideo(VideoLoaderController::isPoTokenNeeded, true);
    }

    private static boolean isPoTokenNeeded(String client) {
        try {
            AppClient appClient = AppClient.valueOf(client);

            return appClient.isWebPotRequired() || appClient.isTvPotRequired() || appClient == AppClient.IOS;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * @param leftOut passed over, as those of isPassedOver
     * @param isStrict none is picked when every other one is passed over, else the next one
     */
    @Nullable
    private String pickNextClientForVideo(BotCheck leftOut, boolean isStrict) {
        Video video = getVideo();

        if (video == null || video.videoId == null) {
            return null;
        }

        List<String> order = MediaServiceData.instance().getClientOrder();
        int index = order.indexOf(getFormatClient());

        if (order.size() < 2 || index < 0) {
            return null;
        }

        BotCheck passedOver = client -> leftOut.isAt(client) || isPassedOver(video.videoId, client);

        if (isStrict && !hasClientLeft(order, index, passedOver)) {
            return null;
        }

        String next = getNextClient(order, index, passedOver);
        mPendingPick = next;
        mPendingPickVideoId = video.videoId;
        mPendingPickNeedsFrame = false;
        YouTubeServiceManager.instance().pickClient(video.videoId, next);
        mKnownPickVideoId = video.videoId;
        mKnownPickClient = null;

        return next;
    }

    /**
     * The client the video's formats came from is one a fix moved it to in this opening (see pickNextClientForVideo), not yet played
     * there: the error fixer goes on from it for this video (see ErrorFixerController#applyAttestationWallSwitch)
     */
    boolean isMovedForVideo() {
        Video video = getVideo();
        String client = getFormatClient();

        return video != null && client != null && client.equals(mPendingPick) && Helpers.equals(video.videoId, mPendingPickVideoId);
    }

    /**
     * The client the video's formats came from was asked only because the ones before it gave nothing for this video (see
     * describeClientReason: "after TV unplayable OK post_live_sabr_only"), not because the run moved to it. Its failure is the video's,
     * and moves the video on (see ErrorFixerController#applyFallbackClientPick), not the run: the run's client plays the other videos.
     * K420W0RT #1: a live stream that had just ended went to VISIONOS's DASH after TV's answer, VISIONOS's segments answered 403 at
     * 34 s, and the client switch moved the next four videos, which TV's SABR had been playing, to TV_SAMSUNG.
     */
    boolean isFallbackForVideo() {
        Video video = getVideo();
        String client = getFormatClient();

        if (video == null || video.videoId == null || client == null) {
            return false;
        }

        for (ClientAttempts.Attempt attempt : ClientAttempts.get(video.videoId)) {
            if (client.equals(attempt.client)) {
                return false;
            }

            if (!ClientAttempts.RESULT_OK.equals(attempt.result)) {
                return true;
            }
        }

        return false;
    }

    /**
     * The client the video's formats came from is the video's own, not the order's first: picked for it in the player (see pickClient),
     * or remembered from a run or an opening before and asked first at this one (see applyKnownClientPick). It failed the video (see
     * ErrorFixerController#applyClientPickDrop): the pick is dropped, and its next formats are asked of the order's clients, from the
     * run's first. One picked in the player stays the one picked, so the user is told which client played it instead (see
     * showPickedClientFallback). Not one a fix moved it to in this opening (see isMovedForVideo): the error fixer goes on from that.
     * The caller reloads it.
     *
     * @return the client dropped, null when the formats' client isn't such a pick
     */
    @Nullable
    String dropClientPick() {
        Video video = getVideo();
        String client = getFormatClient();

        if (video == null || video.videoId == null || client == null) {
            return null;
        }

        List<String> order = MediaServiceData.instance().getClientOrder();

        // The order's first is the run's as much as the video's
        if (!order.isEmpty() && client.equals(order.get(0))) {
            return null;
        }

        boolean isPickedInPlayer = client.equals(getPickedClient());
        boolean isRemembered = client.equals(mKnownPickClient) && video.videoId.equals(mKnownPickVideoId);

        if (!isPickedInPlayer && !isRemembered) {
            return null;
        }

        Log.d(TAG, "%s failed on %s, the video's own client: asked of the order's clients again", video.videoId, client);
        mKnownPickClient = null;
        VideoClientPicks.forget(getContext(), video.videoId);
        YouTubeServiceManager.instance().clearPickedClient();
        // The formats kept are the dropped client's, and the reload would take them again (the service drops them when a client is
        // picked, see FormatInfoWrapper#pickClient, not when the pick is cleared): the same client, the same failure, and its fix the
        // run's
        YouTubeServiceManager.instance().invalidateFormatCache();

        return client;
    }

    /**
     * The video's stream was refused by the client's server (HTTP 401/403, see ErrorFixerController): that client isn't the next one for
     * it for a while (see isRefusedForVideo), whatever moves it next. So is a client the video stopped on at the attestation wall, or
     * whose SABR session was refused for it (see ErrorFixerController#countWallSwitch, #countSabrRefusal): a client of its own lap.
     * 901AMFKK #5-#13: WEB, WEB_SAFARI and MWEB each stopped the video at the wall, then VISIONOS's 403 moved it to WEB again, the
     * order's next, for 6.7 s more of the same wall.
     */
    public void onClientRefused(@Nullable String client) {
        Video video = getVideo();

        if (video == null || video.videoId == null || client == null) {
            return;
        }

        markRefused(video.videoId, client);
        // Nor the one its fetch comes back to, walking the order past a client that can't play it (FH9JT01X #7-#12: VISIONOS again, three
        // times)
        YouTubeServiceManager.instance().onMediaRefused(video.videoId, client,
                isFormatOfVideo() && PlayerFailure.PROTOCOL_URL_LIST.equals(mFormatProtocol));
    }

    private void markRefused(String videoId, String client) {
        if (!videoId.equals(mRefusedVideoId)) {
            mRefusedVideoId = videoId;
            mRefusedClients.clear();
        }

        mRefusedClients.put(client, SystemClock.elapsedRealtime());
    }

    /**
     * The video's formats came, and its fetch asked clients on the way that said they can't play it (see
     * ClientAttempts#RESULT_UNPLAYABLE): passed over by its next moves as one that refused its stream is (see isRefusedForVideo).
     * Picked, each would say so again, and the fetch would go on along the order to whichever client follows, one of the video's own
     * lap perhaps. 901AMFKK #6, #8: WEB_EMBED and GEO said the video isn't available, and its fetches went on to WEB_SAFARI and MWEB,
     * which stopped it at the wall. The attempts are of one fetch (see ClientAttempts#clear): kept here across the video's fetches.
     */
    private void noteUnplayableClients(@Nullable String videoId) {
        if (videoId == null) {
            return;
        }

        for (ClientAttempts.Attempt attempt : ClientAttempts.get(videoId)) {
            if (ClientAttempts.RESULT_UNPLAYABLE.equals(attempt.result) && attempt.client != null) {
                markRefused(videoId, attempt.client);
            }
        }
    }

    /**
     * The client's server refused the video in the last REFUSED_CLIENT_MS (see onClientRefused): a move of the video to the next client
     * passes over it. D4F2MAZ4 #7, #11, #14: VISIONOS's live DASH answered 403 and the user's pick of it was dropped, then a 503 of TV's
     * HLS 46 s later moved the video to VISIONOS again, which answered 403 again, 32 s on.
     */
    private boolean isRefusedForVideo(String videoId, String client) {
        Long refusedMs = videoId.equals(mRefusedVideoId) ? mRefusedClients.get(client) : null;

        return refusedMs != null && SystemClock.elapsedRealtime() - refusedMs <= REFUSED_CLIENT_MS;
    }

    /**
     * A move of the video to the next client passes over this one: it's at YouTube's bot check (see ServiceManager#isClientAtBotCheck),
     * or it refused the video or couldn't play it lately (see isRefusedForVideo)
     */
    private boolean isPassedOver(String videoId, String client) {
        return YouTubeServiceManager.instance().isClientAtBotCheck(client) || isRefusedForVideo(videoId, client);
    }

    /**
     * Of the video playing: every other client of the order is passed over by a move of it (see isPassedOver). There's none left to
     * move it to: the next one would be one that failed it already (see getNextClient). For the error fixer, which stops a video at
     * the attestation wall there rather than going round once more (see ErrorFixerController#applyWallLapEnd). False with no other
     * client in the order, or when the formats' client isn't one of it: nothing is known of the others then.
     */
    boolean isNoClientLeftForVideo() {
        Video video = getVideo();

        if (video == null || video.videoId == null) {
            return false;
        }

        List<String> order = MediaServiceData.instance().getClientOrder();
        int index = order.indexOf(getFormatClient());

        return order.size() >= 2 && index >= 0 && !hasClientLeft(order, index, client -> isPassedOver(video.videoId, client));
    }

    /**
     * One of the order's clients other than the one at the index isn't passed over (see getNextClient, which gives the next one all
     * the same when none is)
     */
    @VisibleForTesting
    static boolean hasClientLeft(List<String> order, int index, BotCheck botCheck) {
        for (int step = 1; step < order.size(); step++) {
            if (!botCheck.isAt(order.get((index + step) % order.size()))) {
                return true;
            }
        }

        return false;
    }

    /**
     * The order's client after the one at the index, past those at YouTube's bot check (see ServiceManager#isClientAtBotCheck): one would
     * ask for a sign-in, and the fetch would go on to the next anyway (N888ND4C #9-#15: TV_SAMSUNG's streams answered 403, each video was
     * moved to VISIONOS, which asked for a sign-in every time, and TV_DOWNGRADED played). Past those that refused the video lately too
     * (see isRefusedForVideo). The next one when every other one is.
     */
    @VisibleForTesting
    static String getNextClient(List<String> order, int index, BotCheck botCheck) {
        for (int step = 1; step < order.size(); step++) {
            String client = order.get((index + step) % order.size());

            if (!botCheck.isAt(client)) {
                return client;
            }
        }

        return order.get((index + 1) % order.size());
    }

    /**
     * Of a client: it's passed over (see ServiceManager#isClientAtBotCheck, isRefusedForVideo)
     */
    @VisibleForTesting
    interface BotCheck {
        boolean isAt(String client);
    }

    /**
     * The video plays on the client it was moved to (see pickNextClientForVideo): remembered for it now, not as it was picked, when it
     * may fail it too (H8ZP1GPV: TV_SAMSUNG answered 503 to every segment, and was asked first again when the video was reopened)
     */
    private void confirmClientPick(@Nullable Video video, boolean isVideoFrame) {
        if (video == null || mPendingPick == null || !Helpers.equals(video.videoId, mPendingPickVideoId)
                || !mPendingPick.equals(getFormatClient()) || (mPendingPickNeedsFrame && !isVideoFrame)) {
            return;
        }

        VideoClientPicks.remember(getContext(), video.videoId, mPendingPick);
        mPendingPick = null;
        mPendingPickVideoId = null;
        mPendingPickNeedsFrame = false;
    }

    /**
     * The pick just made (see pickNextClientForVideo) is for no playable video (see ErrorFixerController#onNoPlayableVideo): the
     * client may give sound alone (no video tracks at all), which plays and isn't told of. Confirmed by a video frame only.
     */
    void markPickNeedsVideoFrame() {
        if (mPendingPick != null) {
            mPendingPickNeedsFrame = true;
        }
    }

    /**
     * A video frame shown, of the formats the player has (see getFormatClient). Only a pick for no playable video waits for it: the
     * others are confirmed as the video plays (see onPlay), not by a frame shown paused or buffering.
     */
    @Override
    public void onVideoFrameRendered() {
        if (mPendingPickNeedsFrame) {
            confirmClientPick(getVideo(), true);
        }
    }

    /**
     * The video stopped at the attestation wall on the client its formats came from (see ErrorFixerController#countWallSwitch): what it
     * played there was the server's grace period, not the client playing it. Not remembered for it, nor confirmed when it plays there
     * again. A remembered pick the error fixer moves on from is forgotten when the next formats come (see forgetFailedClientPick), but
     * stopped at the wall, none come: it would be asked first for a week, signed in too (97Z1YWD3).
     */
    void forgetWallClientPick() {
        Video video = getVideo();
        String client = getFormatClient();

        if (video == null || video.videoId == null || client == null) {
            return;
        }

        if (client.equals(mPendingPick) && video.videoId.equals(mPendingPickVideoId)) {
            mPendingPick = null;
            mPendingPickVideoId = null;
            mPendingPickNeedsFrame = false;
        }

        if (client.equals(VideoClientPicks.get(getContext(), video.videoId))) {
            Log.d(TAG, "%s stopped at the attestation wall on %s: not asked first again", video.videoId, client);
            VideoClientPicks.forget(getContext(), video.videoId);
        }
    }

    /**
     * The client remembered for the video (see VideoClientPicks) failed it, and isn't asked first again: asked, it didn't give the
     * formats (it refused it, or gave none), or the video played on it and its formats are another client's now (its segments failed,
     * and the error fixer moved on). Not when the user picked the client for it, nor for formats of another client it wasn't asked for
     * (e.g. fetched ahead as the next video).
     *
     * @param previousClient of the formats before, the video's when it's reloaded (see getFormatClient)
     */
    private void forgetFailedClientPick(Video video, @Nullable String previousClient, @Nullable String client) {
        if (video.videoId == null || client == null || video.videoId.equals(mPickedClientVideoId)) {
            return;
        }

        String remembered = VideoClientPicks.get(getContext(), video.videoId);

        if (remembered == null || remembered.equals(client)) {
            return;
        }

        if (remembered.equals(previousClient) || hasFailedOn(video.videoId, remembered)) {
            Log.d(TAG, "%s was moved to %s before, which failed it: asked of the order's clients again", video.videoId, remembered);
            VideoClientPicks.forget(getContext(), video.videoId);
        }
    }

    /**
     * The fetch of the video's formats asked the client, which didn't give them (see ClientAttempts)
     */
    private static boolean hasFailedOn(String videoId, String client) {
        List<ClientAttempts.Attempt> attempts = ClientAttempts.get(videoId);

        if (attempts == null) {
            return false;
        }

        for (ClientAttempts.Attempt attempt : attempts) {
            if (client.equals(attempt.client) && !ClientAttempts.RESULT_OK.equals(attempt.result)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Opened again, a video moved to another client before (see pickNextClientForVideo): asked of that one first, without a refusal
     * first. Not over the client the user picked for it, nor on its reloads (the error fixer may have switched past it since).
     */
    private void applyKnownClientPick(Video video) {
        if (video.videoId == null || video.videoId.equals(mKnownPickVideoId)) {
            return;
        }

        mKnownPickVideoId = video.videoId;
        mKnownPickClient = null;

        if (video.videoId.equals(mPickedClientVideoId)) {
            return;
        }

        String client = VideoClientPicks.get(getContext(), video.videoId);

        if (client != null && MediaServiceData.instance().getClientOrder().contains(client)) {
            Log.d(TAG, "%s was moved to %s before: asked of it first", video.videoId, client);
            YouTubeServiceManager.instance().pickClient(video.videoId, client);
            mKnownPickClient = client;
        }
    }

    /**
     * Picked for the video playing (see pickClient), null for none
     */
    @Nullable
    public String getPickedClient() {
        Video video = getVideo();

        return video != null && Helpers.equals(video.videoId, mPickedClientVideoId) ? mPickedClient : null;
    }

    /**
     * Another video than the one a client was picked for: the order's clients again, from the next one
     */
    private void resetPickedClient(Video video) {
        if (mPickedClientVideoId == null || Helpers.equals(video.videoId, mPickedClientVideoId)) {
            return;
        }

        mPickedClient = null;
        mPickedClientVideoId = null;
        YouTubeServiceManager.instance().clearPickedClient();
    }

    /**
     * The client picked for the video didn't give the formats (it can't play it, or failed and was switched past): said once, with the
     * one that did. Not when none could: the player's title says why (see processFormatInfo).
     */
    private void showPickedClientFallback(MediaItemFormatInfo formatInfo) {
        String picked = getPickedClient();

        if (picked == null || picked.equals(mFormatClient) || formatInfo.isUnplayable() || mIsPickedClientFallbackShown) {
            return;
        }

        mIsPickedClientFallbackShown = true;
        MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.msg_client_fallback, picked,
                mFormatClient != null ? mFormatClient : "YouTube"));
    }

    /**
     * A poToken's make couldn't connect, e.g. "TLS failed (www.google.com)" (see ServiceManager#takePoTokenNetworkFailure): said once a
     * run for each failure, the fetch or its warm-up's. N888ND4C: BotGuard's interpreter, from www.google.com, failed TLS for 5 days, each
     * start waited for it, and only the starts' timings said so. It isn't made again for a while (see PoTokenBackoff).
     */
    private void showPoTokenNetworkFailure() {
        String failure = YouTubeServiceManager.instance().takePoTokenNetworkFailure();

        if (failure == null || getContext() == null || !sToldPoTokenFailures.add(failure)) {
            return;
        }

        MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.msg_potoken_network_failure, failure));
        // Told in the start's record too (see VideoStarts#onNotice)
        Video video = getVideo();
        VideoStarts.onNotice(video != null ? video.videoId : null, "poToken: " + failure);
    }

    /**
     * Another video than the live stream the client was switched for: the first client again, or the switch would stay for all that's
     * played till the app restarts, without what that client has (e.g. being signed in)
     */
    private void resetLiveClientSwitch(Video video) {
        if (mLiveSwitchVideoId != null && !Helpers.equals(video.videoId, mLiveSwitchVideoId)) {
            mLiveSwitchVideoId = null;
            mLiveClientSwitches = 0;
            YouTubeServiceManager.instance().resetClient();
        }

        if (mLiveSwitchVideoId == null) {
            applyKnownLiveSwitches(video);
        }
    }

    /**
     * A live stream, or one of a channel, the first client had nothing for in this run: straight to the client that came after, without
     * the fetch and the message. Only for those: the first client has what others don't (e.g. being signed in).
     */
    private void applyKnownLiveSwitches(Video video) {
        Integer switches = mLiveSwitches.get(video.videoId);

        if (switches == null && video.isLive && video.channelId != null) {
            switches = mLiveSwitches.get(video.channelId);
        }

        if (switches == null) {
            return;
        }

        mLiveSwitchVideoId = video.videoId;
        mLiveClientSwitches = switches;

        for (int i = 0; i < switches; i++) {
            YouTubeServiceManager.instance().switchNextClientNow();
        }
    }

    /**
     * Of a video that has no formats to play
     */
    private PlayerFailure newFailure(String kind, MediaItemFormatInfo formatInfo) {
        Video video = getVideo();

        return addPickedClient(PlayerFailure.create(getContext(), kind)
                .video(video)
                .embed(isEmbedPlayer())
                .source(mFormatClient, null)
                .playability(formatInfo.getPlayabilityStatus(), formatInfo.getPlayabilityReason())
                .clientAttempts(video != null ? ClientAttempts.get(video.videoId) : null));
    }

    /**
     * The client picked in the player for the video, when there's one (see pickClient): its attempt comes first, not the order's
     */
    PlayerFailure addPickedClient(PlayerFailure failure) {
        String picked = getPickedClient();

        if (picked != null) {
            failure.detail("pickedClient", picked);
        }

        // Moved for the video to a client that didn't run (its fetch gave nothing): which, and what it answered, e.g. "VISIONOS http_403"
        // (KZT4NKF7 #14, V621CS34 #2: the failures after the move were TV_SAMSUNG's, and nothing said why not VISIONOS)
        Video video = getVideo();

        if (video != null && video.videoId != null && video.videoId.equals(mPendingPickVideoId) && mPendingPick != null
                && isFormatOfVideo() && !mPendingPick.equals(mFormatClient)) {
            failure.detail("movedClientFailed", describeClientAttempt(video.videoId, mPendingPick));
        }

        return failure;
    }

    /**
     * The client's last attempt at the video, e.g. "VISIONOS http_403", "VISIONOS unplayable LOGIN_REQUIRED: Sign in to confirm
     * you're not a bot", "VISIONOS exception: timed out", "VISIONOS not asked" for none
     */
    private static String describeClientAttempt(String videoId, String client) {
        return describeClientAttempt(client, ClientAttempts.get(videoId));
    }

    /**
     * With the status and the reason of an unplayable answer, and why a request couldn't connect (see ClientAttempts.Attempt#describe):
     * "VISIONOS unplayable" didn't tell a bot check from a stream the client doesn't have (CVA62TES #3, #4)
     */
    @VisibleForTesting
    static String describeClientAttempt(String client, List<ClientAttempts.Attempt> attempts) {
        String result = null;

        for (ClientAttempts.Attempt attempt : attempts) {
            if (client.equals(attempt.client)) {
                result = attempt.describe();
            }
        }

        return client + " " + (result != null ? result : "not asked");
    }

    /**
     * @param reason why, for the start it makes (see VideoStart#reason): e.g. the kind of failure the error fixer acted on
     */
    public void reloadVideo(int delayMs, @Nullable String reason) {
        mNextReloadReason = reason;
        reloadVideo(delayMs);
    }

    /**
     * A reload's reason (see #reloadVideo(int, String)) is a stall's: one long stall, or stalls again and again
     */
    @VisibleForTesting
    static boolean isStallReason(@Nullable String reason) {
        return PlayerFailure.KIND_STALL.equals(reason) || PlaybackHealth.KIND_STALLS.equals(reason);
    }

    /**
     * How #leaveCrawlingServer left the server: its network is skipped, so the reload's stream starts on its next host; or the formats
     * kept were dropped as well, so the reload asks for them again and the server assigns its hosts anew
     */
    static final String LEFT_BY_NEXT_HOST = "next_host";
    static final String LEFT_BY_REFETCH = "refetch_formats";
    /**
     * The video last reloaded off a server (see #leaveCrawlingServer), and that server's host: null for none
     */
    @Nullable
    private String mLeftServerVideoId;
    @Nullable
    private String mLeftServerHost;

    /**
     * Before a reload for a stall whose loads crawled, or hung on a server that answers its other track (see ErrorFixerController's
     * stall fixes): the reload doesn't go to the server the video's last segments were asked of. A reload opens from the formats kept
     * (see FormatInfoWrapper), whose stream starts on its first host again: F5D7BVNY's 20 stall reloads all did, the 14 on TV on the
     * same first server, at 83-640 kbps (#2, #45, #54-#57), where another client's server gave 8-39 Mbps the same minute.<br/>
     * The server's media network is skipped for a while, as one that didn't answer (see GoogleVideoHosts#markNetworkFailed): the
     * reload's stream starts on its next host (see SabrCdnSelector, GoogleVideoFallback#resolve). When that can't move it (the video
     * was asked of another server already, so this one is its next host, a redirect's, or a reload's; or this one was skipped
     * already and is asked again, every host having failed; or the video was reloaded off this very server before and came back to
     * it, its URL naming no other), the formats kept are dropped instead, and the reload's are fetched again: the server assigns its
     * hosts anew, with a new session.
     *
     * @return how it was left (see LEFT_BY_NEXT_HOST), null when it wasn't: no segment asked yet, or not of a media server
     */
    @Nullable
    String leaveCrawlingServer() {
        String host = FormatAttempts.getLastHost();
        Video video = getVideo();

        if (host == null || GoogleVideoHosts.getNetwork(host) == null) {
            return null;
        }

        String url = "https://" + host + "/";
        String videoId = video != null ? video.videoId : null;
        boolean isLeftBefore = videoId != null && videoId.equals(mLeftServerVideoId) && host.equalsIgnoreCase(mLeftServerHost);
        boolean isLastResort = FormatAttempts.getHostCount() > 1 || GoogleVideoHosts.isNetworkFailed(url) || isLeftBefore;
        mLeftServerVideoId = videoId;
        mLeftServerHost = host;

        if (!isLastResort) {
            GoogleVideoHosts.markNetworkFailed(url);
            Log.d(TAG, "The video's loads crawled on %s: its reload starts on its next host", host);
            return LEFT_BY_NEXT_HOST;
        }

        // Not marked: with its other host marked too (e.g. by a crawl cut's move), every host of the URL would be, and the next stream
        // would forget them all and start on the first (see SabrCdnSelector#forgetFailuresIfAllFailed). Avoided instead, for a few
        // minutes: the new formats' stream isn't started on it for a redirect remembered, nor moved onto it by SABR's redirect when
        // the redirect's URL names another network (see GoogleVideoHosts#markNetworkAvoided). PEXQ65WF #18, #19: both reloads went
        // straight back to the server that crawled. Told on the start's rows (see MediaNetworks#describe: "left for a crawl").
        Log.d(TAG, "The video's loads crawled on %s, not its first server: its reload fetches the formats again", host);
        GoogleVideoHosts.markNetworkAvoided(url);
        MediaNetworks.onLeft(host);
        YouTubeServiceManager.instance().invalidateFormatCache();

        return LEFT_BY_REFETCH;
    }

    /**
     * With the reason told for it (see #reloadVideo(int, String)), none otherwise
     */
    public void reloadVideo(int delayMs) {
        String reason = mNextReloadReason;
        mNextReloadReason = null;
        // Another reload asked for takes its place (see Utils#postDelayed): a wait's only when asked as one, and posted
        boolean isWait = mIsNextReloadWait;
        mIsNextReloadWait = false;
        mIsReloadWait = false;

        if (getPlayer() == null) {
            return;
        }

        if (getPlayer().isEngineInitialized()) {
            Log.d(TAG, "Reloading the video...");
            mReloadReason = reason;
            Utils.postDelayed(mReloadVideo, delayMs);

            if (delayMs >= 0) { // posted (see Utils#postDelayed)
                mReloadDueMs = SystemClock.elapsedRealtime() + delayMs;
                mIsReloadWait = isWait;
            }
        }
    }

    private void loadNextVideo(int delayMs) {
        if (getPlayer() == null) {
            return;
        }

        if (getPlayer().isEngineInitialized()) {
            Log.d(TAG, "Starting the next video...");
            Utils.postDelayed(mLoadNext, delayMs);
        }
    }

    /**
     * @param delayMs e.g. longer each time a restart didn't help (see ErrorFixerController)
     * @param reason why, for the start it makes (see VideoStart#reason): e.g. the kind of failure the error fixer acted on
     */
    void restartEngine(int delayMs, @Nullable String reason) {
        mNextRestartReason = reason;
        restartEngine(delayMs);
    }

    /**
     * With the reason told for it (see #restartEngine(int, String)), none otherwise
     */
    void restartEngine(int delayMs) {
        String reason = mNextRestartReason;
        mNextRestartReason = null;

        if (getPlayer() != null) {
            Log.d(TAG, "Restarting the engine...");
            mRestartReason = reason;
            // Asked for again: the one the keys put off before is this one now
            mRestartFirstDueMs = -1;
            mRestartDeferrals = 0;
            Utils.postDelayed(mRestartEngine, delayMs);

            if (delayMs >= 0) { // posted (see Utils#postDelayed)
                mRestartDueMs = SystemClock.elapsedRealtime() + delayMs;
            }
        }
    }

    /**
     * A reload of the video or a restart of the engine was asked for and hasn't run yet: the player it replaces may still fail on its
     * way out (see ErrorFixerController#runEngineErrorAction)
     */
    boolean isFixPending() {
        long nowMs = SystemClock.elapsedRealtime();

        return mReloadDueMs >= 0 && nowMs < mReloadDueMs || mRestartDueMs >= 0 && nowMs < mRestartDueMs;
    }

    /**
     * A reload at the end of a wait for the network or for a stalled load to go on (see ErrorFixerController#reloadLater): dropped when
     * the video plays before it (see cancelWaitReload)
     */
    void reloadVideoAfterWait(int delayMs, @Nullable String reason) {
        mIsNextReloadWait = true;
        reloadVideo(delayMs, reason);
    }

    /**
     * The video plays: the reload asked for at the end of a wait (see reloadVideoAfterWait) would only start it over. DQCZYZHS #47: a
     * 30 s wait's reload ran 14 s after the video played again, and restarted it.
     *
     * @return whether one was dropped
     */
    boolean cancelWaitReload() {
        if (!mIsReloadWait || mReloadDueMs < 0) {
            return false;
        }

        Utils.removeCallbacks(mReloadVideo);
        mReloadDueMs = -1;
        mIsReloadWait = false;

        return true;
    }

    /**
     * A reload asked for later (e.g. a network wait's, see ErrorFixerController#onNetworkReturned) runs now, its reason kept
     *
     * @return whether one was waiting
     */
    boolean runPendingReloadNow() {
        return runPendingReloadIn(0);
    }

    /**
     * As #runPendingReloadNow, but that long from now, or when it was due if that's sooner
     */
    boolean runPendingReloadIn(long delayMs) {
        long nowMs = SystemClock.elapsedRealtime();

        if (mReloadDueMs < 0 || nowMs >= mReloadDueMs) {
            return false;
        }

        long dueMs = Math.min(mReloadDueMs, nowMs + delayMs);
        Utils.postDelayed(mReloadVideo, dueMs - nowMs);
        mReloadDueMs = dueMs;

        return true;
    }

    /**
     * What a reload or an engine restart asked for would reload isn't there any more (e.g. the live stream it was for ended, see
     * ErrorFixerController#checkLiveEnd): not run
     */
    void cancelPendingFixes() {
        Utils.removeCallbacks(mReloadVideo, mRestartEngine);
        mReloadDueMs = -1;
        mIsReloadWait = false;
        mRestartDueMs = -1;
        mRestartFirstDueMs = -1;
        mRestartDeferrals = 0;
    }

    /**
     * @param trigger of the start of the video, see VideoStart#TRIGGER_NEXT
     */
    private void openVideoInt(Video item, String trigger) {
        if (item == null) {
            return;
        }

        disposeActions();

        if (item.hasVideo()) {
            mStartVideo = item;
            mStartTrigger = trigger;

            if (!isEmbedPlayer()) { // a card's preview isn't timed
                VideoStarts.start(item.videoId, trigger);
            }

            // NOTE: Next clicked: instant playback even a mix
            // NOTE: Bypass PIP fullscreen on next caused by startView
            getMainController().onNewVideo(item);
            //getPlayer().showOverlay(true);
        } else {
            VideoActionPresenter.instance(getContext()).apply(item);
        }
    }

    /**
     * Not played: only the channel's members watch it, and the account can't (its formats) or the Members setting hides it (its
     * metadata). Started by autoplay or the Next button, the next one plays, as autoplay goes on, past the ones known to be such (see
     * MembersVideos). Opened by the user (a card, a link, the phone), it stays, with the reason. At most MAX_MEMBERS_SKIPS in a row.
     * Its formats failed before its metadata loaded (that loads once a video plays, see SuggestionsController.onVideoLoaded): what's
     * next isn't known, its metadata is loaded first, then the next one plays (see SuggestionsController.syncCurrentVideo).
     *
     * @return whether the next one is played, now or once its metadata loaded
     */
    public boolean skipMembersVideo(Video video) {
        boolean isStartedAsNext = video != null && mStartVideo != null && Helpers.equals(video.videoId, mStartVideo.videoId)
                && Helpers.equalsAny(mStartTrigger, VideoStart.TRIGGER_AUTOPLAY, VideoStart.TRIGGER_NEXT);

        if (getPlayer() == null || !isStartedAsNext) {
            return false;
        }

        // Skipped already, before its metadata said what's next: it has now
        boolean isPending = isMembersSkipPending(video);
        mMembersSkipVideoId = null;

        if (!isPending && mMembersSkips >= MAX_MEMBERS_SKIPS) {
            return false;
        }

        boolean hasNext = mSuggestionsController.getNext() != null;

        // Nothing to play instead (e.g. its suggestions are hidden too): it stays
        if (!hasNext && (isPending || video.isSynced)) {
            return false;
        }

        if (!isPending) {
            mMembersSkips++;
        }

        if (hasNext) {
            loadNext(VideoStart.TRIGGER_AUTOPLAY);
        } else {
            mMembersSkipVideoId = video.videoId;
            mSuggestionsController.loadSuggestions(video);
        }

        return true;
    }

    /**
     * Skipped before its metadata loaded, which says what's next (see skipMembersVideo)
     */
    public boolean isMembersSkipPending(@Nullable Video video) {
        return video != null && mMembersSkipVideoId != null && mMembersSkipVideoId.equals(video.videoId);
    }

    private boolean isActionsRunning() {
        return RxHelper.isAnyActionRunning(mFormatInfoAction);
    }

    private void disposeActions() {
        MediaServiceManager.instance().disposeActions();
        RxHelper.disposeActions(mFormatInfoAction, mPreviewFetch, mMusicAutoplayAction, mRefreshStreamsAction);
        mPreviewFetch = null;
        mPreviewFetchVideoId = null;
        Utils.removeCallbacks(mReloadVideo, mLoadNext, mRestartEngine, mMetadataSync, mPrefetchNext, mPrefetchQueued, mRefreshStreams,
                mRefreshMissingToken, mStopEndedLive);
        mReloadDueMs = -1;
        mIsReloadWait = false;
        mRestartDueMs = -1;
        mRestartFirstDueMs = -1;
        mRestartDeferrals = 0;
    }

    public void restartEngine() {
        restartEngine((String) null);
    }

    public void restartEngine(@Nullable String reason) {
        restartEngine(1_000, reason);
    }

    public void reloadVideo() {
        reloadVideo((String) null);
    }

    public void reloadVideo(@Nullable String reason) {
        reloadVideo(1_000, reason);
    }

    private void applyPlaybackMode(int playbackMode) {
        if (getPlayer() == null) {
            return;
        }

        Video video = getVideo();
        // Fix simultaneous videos loading (e.g. when playback ends and user opens new video)
        if (video == null || isActionsRunning()) {
            return;
        }

        if (isEmbedPlayer()) {
            playbackMode = PlayerConstants.PLAYBACK_MODE_CLOSE;
        } else if (isSleepTimerAtEnd() && isNearEnd(video)) {
            stopPlayback();
            getController(SleepTimerController.class).onVideoStopped();
            return;
        } else if (isNextVideoMode(video, playbackMode) && MusicAutoplayManager.isMusicVideo(getContext(), video)) {
            applyMusicPlaybackMode(video, playbackMode);
            return;
        }

        applyPlaybackModeInt(video, playbackMode);
    }

    /**
     * FIX (fork): this video is the last one
     */
    private boolean isSleepTimerAtEnd() {
        SleepTimerController sleepTimer = getController(SleepTimerController.class);

        return sleepTimer != null && sleepTimer.isEndOfVideo();
    }

    /**
     * Not the Next button of the child mode (see onNextClicked)
     */
    private boolean isNearEnd(Video video) {
        return video.isLive || getPlayer().getDurationMs() - getPlayer().getPositionMs() < 2_000;
    }

    private void applyPlaybackModeInt(Video video, int playbackMode) {
        int step = getEndStep(video, playbackMode);

        if (step == END_NEXT) {
            loadNext(VideoStart.TRIGGER_AUTOPLAY);
            return;
        }

        if (step == END_PREVIOUS) {
            onPreviousClicked();
            return;
        }

        switch (playbackMode) {
            case PlayerConstants.PLAYBACK_MODE_REVERSE_LIST:
                // The first video of its list or channel: stops after it
                break;
            case PlayerConstants.PLAYBACK_MODE_ONE:
                if (VERSION.SDK_INT <= 19) {
                    // Fix frozen image on Android 4
                    restartEngine(VideoStart.REASON_REPEAT);
                } else if (!getPlayer().containsMedia()) {
                    // An error ended it (see ErrorFixerController): a seek doesn't play an idle player. Reloaded from its start.
                    getStateService().save(getStateService().createUntoldState(video, 0, getPlayer().getDurationMs(),
                            getPlayer().getSpeed()));
                    reloadVideo(VideoStart.REASON_REPEAT);
                } else {
                    getPlayer().setPositionMs(0);
                }
                break;
            case PlayerConstants.PLAYBACK_MODE_CLOSE:
                // Close player if suggestions not shown
                AppDialogPresenter dialog = getAppDialogPresenter();
                if (!getPlayer().isSuggestionsShown() && (!dialog.isDialogShown() || dialog.isOverlay())) {
                    dialog.closeDialog();
                    getPlayer().finishReally();
                }
                break;
            case PlayerConstants.PLAYBACK_MODE_PAUSE:
                // Stop player after each video.
                stopPlayback();
                break;
            case PlayerConstants.PLAYBACK_MODE_LIST:
                // The end of the playlist
                //restartPlaylistIfNeeded();
                stopPlayback();
                break;
            default:
                Log.e(TAG, "Undetected repeat mode " + playbackMode);
                break;
        }
    }

    /**
     * Whether the end of the video in the mode opens another video (see applyPlaybackModeInt): END_NEXT, END_PREVIOUS, or END_STAY
     * for what the mode does with this one (repeats it, stops, closes…). A card's preview opens none: the queue's next video isn't its
     * next one (see onNewVideo), and would play in the card.
     */
    private int getEndStep(Video video, int playbackMode) {
        if (isEmbedPlayer()) {
            return END_STAY;
        }

        switch (playbackMode) {
            case PlayerConstants.PLAYBACK_MODE_REVERSE_LIST:
                if (video.hasPlaylist() || video.belongsToChannelUploads() || video.belongsToChannel()) {
                    VideoGroup group = video.getGroup();
                    // stop after first
                    return group != null && group.indexOf(video) != 0 ? END_PREVIOUS : END_STAY;
                }
                return END_NEXT;
            case PlayerConstants.PLAYBACK_MODE_ALL:
            case PlayerConstants.PLAYBACK_MODE_SHUFFLE:
                return END_NEXT;
            case PlayerConstants.PLAYBACK_MODE_CLOSE:
            case PlayerConstants.PLAYBACK_MODE_PAUSE:
                // Except when playing from queue
                return hasQueuedNext() && !getPlayerTweaksData().isQueueRespectsPlaybackMode() ? END_NEXT : END_STAY;
            case PlayerConstants.PLAYBACK_MODE_LIST:
                // if video has a playlist load next
                return video.hasNextPlaylist() || mPlaylist.getNext() != null ? END_NEXT : END_STAY;
            default:
                return END_STAY;
        }
    }

    /**
     * The video played next (the queue's first, see SuggestionsController#getNext) is of the queue after this one, added to it and not
     * played yet (see Video#isQueued). The queue keeps the videos played too: after Previous, its next one is the video played after it,
     * and Close and Pause after each video played it on.
     */
    private boolean hasQueuedNext() {
        Video next = mSuggestionsController != null ? mSuggestionsController.getNext() : null;
        return next != null && next.isQueued && mPlaylist.containsAfterCurrent(next);
    }

    /**
     * The video is played: of the videos played before now, no longer one waiting in the queue (see Video#isQueued). The queue's own
     * object too, when another of the same video was opened (e.g. its card in the suggestions).
     */
    private void unqueue(Video item) {
        item.isQueued = false;

        for (Video video : mPlaylist.getAll()) {
            if (video.isQueued && video.equals(item)) {
                video.isQueued = false;
            }
        }
    }

    /**
     * A music video goes on to the next one only when it's music too, the playback mode of the other videos decides otherwise
     * (e.g. a mix whose next video is a vlog stops with Pause after each video).<br/>
     * Waits for the category of the next video when it isn't known yet: it's usually looked up with the metadata (see resolveMusicCategory).
     * A video still unknown after that isn't music.
     */
    private void applyMusicPlaybackMode(Video video, int playbackMode) {
        Video next = mSuggestionsController.getNext();
        // Not ended when it's the Next button of the child mode (see onNextClicked)
        boolean isEnded = isEnded();

        RxHelper.disposeActions(mMusicAutoplayAction);
        mMusicAutoplayAction = RxHelper.execute(
                VideoCategoryManager.instance(getContext()).resolveVideos(Collections.singletonList(next != null ? next.videoId : null)),
                error -> onNextVideoResolved(video, isEnded, playbackMode),
                () -> onNextVideoResolved(video, isEnded, playbackMode));
    }

    private void onNextVideoResolved(Video video, boolean isEnded, int playbackMode) {
        // Another video was opened, or the user went on with this one meanwhile
        if (getPlayer() == null || video != getVideo() || (isEnded && !isEnded())) {
            return;
        }

        // The next video may have changed meanwhile (e.g. added to the queue)
        if (!isNextMusic()) {
            Log.d(TAG, "Music autoplay: the next video isn't music, the playback mode of the other videos applies");
            playbackMode = getPlayerData().getPlaybackMode();
        }

        applyPlaybackModeInt(video, playbackMode);
    }

    /**
     * The category of the next video is known, and it's music (see applyMusicPlaybackMode)
     */
    private boolean isNextMusic() {
        Video next = mSuggestionsController.getNext();

        return next != null && VideoCategoryManager.instance(getContext()).isMusic(next.videoId);
    }

    /**
     * The video the end of this one opens by itself, as applyPlaybackMode decides it now: null for none (e.g. it repeats, stops after
     * it, or nothing's known to come next yet). A music video with Music autoplay goes on in the mode of the music videos only to
     * music, with the category of the next video known by now (see resolveMusicCategory). Not an embed's: it's a card's preview.
     */
    @Nullable
    private Video getVideoAtEnd() {
        Video video = getVideo();

        if (video == null || isEmbedPlayer() || isSleepTimerAtEnd()) {
            return null;
        }

        int playbackMode = getPlaybackMode();

        if (isNextVideoMode(video, playbackMode) && MusicAutoplayManager.isMusicVideo(getContext(), video) && !isNextMusic()) {
            playbackMode = getPlayerData().getPlaybackMode();
        }

        switch (getEndStep(video, playbackMode)) {
            case END_NEXT:
                return mSuggestionsController.getNext();
            case END_PREVIOUS:
                return mSuggestionsController.getPrevious();
            default:
                return null;
        }
    }

    /**
     * About 20 s of the video before its end (in real time, at its speed), the formats of the one the end opens are fetched: that video
     * starts without a fetch (see FormatInfoWrapper#prefetchFormatInfo). Looked at again when the time left changes (it plays again, a
     * seek, the speed), and when the next video may have (the metadata, the category of the next video). Only while it plays: not over
     * a video that starts or buffers.
     */
    private void prefetchNextIfNeeded() {
        Utils.removeCallbacks(mPrefetchNext, mPrefetchQueued);

        PlaybackView player = getPlayer();
        Video video = getVideo();

        if (player == null || video == null || video.isLive || !player.isPlaying()) {
            return;
        }

        long durationMs = player.getDurationMs();

        if (durationMs <= 0) {
            return;
        }

        float speed = player.getSpeed() > 0 ? player.getSpeed() : 1.0f;
        long positionMs = player.getPositionMs();
        long endMs = durationMs;
        // A skip that runs to the end ends the video where it begins (SponsorBlock's outro, its credits): the lead is of that. BPK85E69
        // _WGVY3EIX2M: the video before skipped from 27:45 to 28:05.5 of 28:05.6, past the point 20 s before its end, so the prefetch
        // began 0.1 s before it ended, and the autoplay waited 1.1 s for it.
        long skipFromMs = mSponsorBlockController != null ? mSponsorBlockController.getSkipToEndStartMs() : -1;

        if (skipFromMs >= 0) {
            endMs = Math.min(endMs, Math.max(skipFromMs, positionMs));
        }

        long untilMs = (long) ((endMs - positionMs - PREFETCH_BEFORE_END_MS) / speed);

        if (untilMs > 0) {
            Utils.postDelayed(mPrefetchNext, untilMs);
            Utils.postDelayed(mPrefetchQueued, QUEUE_PREFETCH_MS);
            return;
        }

        Video next = getVideoAtEnd();
        prefetchNext(next);
        warmNext(next);
    }

    /**
     * Where the video ends changed (e.g. SponsorBlock's segments came, see SponsorBlockController#getSkipToEndStartMs): when to fetch the
     * next video's formats is looked at again
     */
    public void onVideoEndChanged() {
        prefetchNextIfNeeded();
    }

    /**
     * One at a time: when it's done, the video at the end is looked at again, it may have changed meanwhile (e.g. one added to the
     * queue). Once per video while this one plays: one that failed is fetched by its start, as without it.
     * Not while offline, nor when a poToken would be made: its WebView runs on the main thread mostly, the start of the video makes it.
     */
    private void prefetchNext(@Nullable Video next) {
        Video video = getVideo();

        if (next == null || next.videoId == null || !next.hasVideo() || next.isLive || next.isUpcoming || video == null
                || next.videoId.equals(video.videoId) || next.videoId.equals(mNextPrefetchVideoId)
                || RxHelper.isAnyActionRunning(mNextPrefetchAction) || !isPrefetchAllowed()) {
            return;
        }

        Log.d(TAG, "Fetching the formats of the video the end opens: %s", next.videoId);
        setNextPrefetchVideoId(next.videoId);
        mNextPrefetchAction = RxHelper.execute(getPrefetchObserve(next.videoId),
                error -> Log.e(TAG, "Can't fetch the formats of the next video: %s", error.getMessage()),
                () -> {
                    askPrefetchedHeldStart(next.videoId);
                    prefetchNextIfNeeded();
                });
    }

    /**
     * Once the formats of the video the end opens came, its servers fetch its beginning into their caches (see NextVideoWarmer)
     */
    private void warmNext(@Nullable Video next) {
        PlaybackView player = getPlayer();
        MediaItemFormatInfo formatInfo = next != null && next.videoId != null && next.videoId.equals(mNextPrefetchVideoId)
                ? YouTubeServiceManager.instance().getPrefetchedFormatInfo(next.videoId) : null;

        if (player == null || formatInfo == null || isEmbedPlayer()) {
            return;
        }

        FormatItem wanted = getLikelyVideo(getPlayerData().getFormat(FormatItem.TYPE_VIDEO), player.getVideoFormat(), player.getVideoFormats());

        FormatItem wantedAudio = getPlayerData().getFormat(FormatItem.TYPE_AUDIO);

        // FIX (fork): Automatic doesn't say which copy it plays: as the one before it
        NextVideoWarmer.warm(formatInfo, getFormat(wanted), getFormat(player.getAudioFormat()),
                AutoAudio.isAuto(wantedAudio) ? null : getFormat(wantedAudio));
    }

    /**
     * What the next video is likely played in at most
     */
    @VisibleForTesting
    @Nullable
    static FormatItem getLikelyVideo(@Nullable FormatItem wanted, @Nullable FormatItem playing, @Nullable List<FormatItem> formats) {
        // FIX (fork): the Auto preset has no size or codec of its own to look for: as what it plays now
        if (AutoQuality.isAuto(wanted)) {
            return playing;
        }

        // Lower than this video has within the wanted one's bounds (e.g. for the display, or a slow line): the next one plays lower too
        if (getFormat(playing) != null && (getFormat(wanted) == null || isBiggerAvailable(formats, wanted, playing))) {
            return playing;
        }

        return wanted;
    }

    private static boolean isBiggerAvailable(@Nullable List<FormatItem> formats, FormatItem wanted, FormatItem playing) {
        if (formats == null) {
            return false;
        }

        for (FormatItem format : formats) {
            if (getFormat(format) != null && format.getHeight() > playing.getHeight()
                    && wanted.getTrack().inBounds(format.getTrack()) >= 0) {
                return true;
            }
        }

        return false;
    }

    @Nullable
    private static Format getFormat(@Nullable FormatItem item) {
        return item != null && item.getTrack() != null ? item.getTrack().format : null;
    }

    /**
     * The video plays from the queue, which has another after it: that one's formats are fetched a few seconds into this one, not only
     * near its end. RR8299Q4: 80 videos opened from the queue one after another, most left after a few seconds, and 78 of them asked for
     * their formats at the click, 0.4-1.0 s each. Only its formats, apart from the end's prefetch, which finds them kept: a card focused
     * meanwhile may take their place (see startFocusPrefetch).
     */
    private void prefetchQueued() {
        Video video = getVideo();
        boolean isPlaying = getPlayer() != null && getPlayer().isPlaying();
        Video next = isPlaying && mSuggestionsController != null ? mSuggestionsController.getNext() : null;

        if (video == null || next == null || !next.fromQueue || next.videoId == null || !next.hasVideo() || next.isLive || next.isUpcoming
                || next.videoId.equals(video.videoId) || next.videoId.equals(mQueuedPrefetchVideoId) || isEmbedPlayer()
                || RxHelper.isAnyActionRunning(mNextPrefetchAction) || !isPrefetchAllowed()) {
            return;
        }

        Log.d(TAG, "Fetching the formats of the queue's next video: %s", next.videoId);
        mQueuedPrefetchVideoId = next.videoId;
        mNextPrefetchAction = RxHelper.execute(getPrefetchObserve(next.videoId),
                error -> Log.e(TAG, "Can't fetch the formats of the queue's next video: %s", error.getMessage()),
                () -> {
                    askPrefetchedHeldStart(next.videoId);
                    prefetchNextIfNeeded(); // the end may have come near meanwhile
                });
    }

    private void setNextPrefetchVideoId(@Nullable String videoId) {
        mNextPrefetchVideoId = videoId;
        sNextPrefetchVideoId = videoId;

        if (videoId == null) {
            mQueuedPrefetchVideoId = null;
        }
    }

    @VisibleForTesting
    boolean isPrefetchAllowed() {
        return isPrefetchAllowedNow();
    }

    /**
     * Online, and no poToken would be made: its WebView runs on the main thread mostly, the start of the video makes it
     */
    private static boolean isPrefetchAllowedNow() {
        return ValidatedNetwork.isAvailable() && !YouTubeServiceManager.instance().isPoTokenToMake();
    }

    @VisibleForTesting
    Observable<Void> getPrefetchObserve(String videoId) {
        return YouTubeServiceManager.instance().getMediaItemService().prefetchFormatInfoObserve(videoId);
    }

    /**
     * The focus rested on the video's card (see FOCUS_PREFETCH_DWELL_MS): its formats are fetched ahead, apart from the ones of a video
     * playing, and its start then takes them without a request (see FormatInfoWrapper#prefetchFormatInfo). A start's formats stage
     * took 0.6-0.75 s at its median, against about 0.1 s cached (4A6ZHHRE: 25 of its 30 slow starts would drop under 2 s; X1VT1GQG;
     * AX3FKJJ1). One at a time: the card focused while a fetch runs is fetched after it. As the next video's (see #prefetchNext): not a
     * live stream nor one yet to begin, not offline nor when a poToken would be made, and not while a video starts, whose fetch would
     * wait for this one.
     */
    public static void prefetchFocused(@Nullable Video video) {
        if (video == null || video.videoId == null || !video.hasVideo() || video.isLive || video.isUpcoming) {
            return;
        }

        if (RxHelper.isAnyActionRunning(sFocusPrefetchAction)) {
            sFocusPendingVideoId = video.videoId.equals(sFocusPrefetchVideoId) ? null : video.videoId;
            return;
        }

        startFocusPrefetch(video.videoId);
    }

    /**
     * The focus left the video's card: not fetched after the fetch running (see #prefetchFocused)
     */
    public static void onFocusLeft(@Nullable Video video) {
        if (video != null && video.videoId != null && video.videoId.equals(sFocusPendingVideoId)) {
            sFocusPendingVideoId = null;
        }
    }

    private static void startFocusPrefetch(String videoId) {
        sFocusPendingVideoId = null;

        if (!isPrefetchAllowedNow() || VideoStarts.isStartInProgress()) {
            return;
        }

        // The next video's, fetched ahead near the end of the one playing, stay for its autoplay (e.g. a suggestion's card rested on):
        // the cache keeps one video's fetched ahead (see FormatInfoCache). Here, for the card fetched after the one running too.
        if (sNextPrefetchVideoId != null && !sNextPrefetchVideoId.equals(videoId)) {
            return;
        }

        Log.d(TAG, "Fetching the formats of the focused video: %s", videoId);
        sFocusPrefetchVideoId = videoId;
        // Named as the focused card's in a start's lock wait (see FormatInfoWrapper#LOCK_FOCUS_PREFETCH in MediaServiceCore)
        Observable<Void> prefetch = YouTubeServiceManager.instance().getMediaItemService().prefetchFocusedFormatInfoObserve(videoId);
        sFocusPrefetchAction = RxHelper.execute(prefetch,
                error -> {
                    Log.e(TAG, "Can't fetch the formats of the focused video: %s", error.getMessage());
                    onFocusPrefetchEnded();
                },
                () -> {
                    // The card's "HDR" chip (see HdrBadges): of the formats fetched, no request of its own
                    HdrBadges.onFormats(null, videoId, YouTubeServiceManager.instance().getMediaItemService().peekFormatInfo(videoId));
                    askPrefetchedHeldStart(videoId);
                    onFocusPrefetchEnded();
                });
    }

    /**
     * Of the formats just fetched ahead: the server may hold their stream's start (see NextVideoWarmer#askHeldStart)
     */
    private static void askPrefetchedHeldStart(String videoId) {
        askHeldStart(YouTubeServiceManager.instance().getPrefetchedFormatInfo(videoId));
    }

    private static void askHeldStart(@Nullable MediaItemFormatInfo formatInfo) {
        if (formatInfo != null) {
            NextVideoWarmer.askHeldStart(formatInfo, getClientName(formatInfo));
        }
    }

    private static void onFocusPrefetchEnded() {
        String pending = sFocusPendingVideoId;
        sFocusPrefetchVideoId = null;

        if (pending != null) {
            startFocusPrefetch(pending);
        }
    }

    /**
     * The mode goes on to the next video (the queue aside). The reverse order is the next video too outside a playlist or a channel.
     */
    private boolean isNextVideoMode(Video video, int playbackMode) {
        return playbackMode == PlayerConstants.PLAYBACK_MODE_ALL || playbackMode == PlayerConstants.PLAYBACK_MODE_SHUFFLE ||
                (playbackMode == PlayerConstants.PLAYBACK_MODE_LIST && video.hasNextPlaylist()) ||
                (playbackMode == PlayerConstants.PLAYBACK_MODE_REVERSE_LIST &&
                        !(video.hasPlaylist() || video.belongsToChannelUploads() || video.belongsToChannel()));
    }

    private boolean isEnded() {
        return getPlayer() != null && getPlayer().getPositionMs() >= getPlayer().getDurationMs();
    }

    /**
     * Music autoplay: the current video is looked up when it's loaded, the next one with the metadata. The player button shows the mode
     * of the music videos once the current one is known to be music, and the end of the video doesn't wait for the next one.
     */
    private void resolveMusicCategory(Video item) {
        Video current = getVideo();

        if (item == null || current == null || !MusicAutoplayManager.isEnabled(getContext())) {
            return;
        }

        // Not disposed with the video: the categories are kept for later
        RxHelper.execute(VideoCategoryManager.instance(getContext()).resolveVideos(Collections.singletonList(item.videoId)),
                () -> {
                    if (current != getVideo()) {
                        return;
                    }

                    updateRepeatButton();
                    // The mode that applies at its end may be another one now
                    prefetchNextIfNeeded();

                    // The metadata came before the video was known to be music, with another mode (see onMetadata)
                    if (Helpers.equals(item.videoId, current.videoId)) {
                        applyShuffle();
                    }
                });
    }

    /**
     * The playback mode of the video: a music video has its own with Music autoplay on (see MusicAutoplayManager)
     */
    private void updateRepeatButton() {
        Video video = getVideo();

        if (getPlayer() == null || video == null) {
            return;
        }

        getPlayer().setButtonState(R.id.action_repeat, video.finishOnEnded ? PlayerConstants.PLAYBACK_MODE_CLOSE :
                MusicAutoplayManager.getPlaybackMode(getContext(), video));
    }

    private void stopPlayback() {
        if (getPlayer() == null) {
            return;
        }

        Video video = getVideo();

        // A live stream that ended (see ErrorFixerController#checkLiveEnd): sent to its live end and left prepared, its loader went on
        // asking for the segments past it, and their 404s and SABR backoffs were recorded as failures, with actions, after the end
        // (RFH1606Q #10-#12, #81, #110). Nothing is left to load: its player is stopped.
        if (video != null && video.isLive && video.isLiveEnd) {
            getPlayer().setPlayWhenReady(false);
            getPlayer().showSuggestions(true);
            // After the other controllers have had the end (e.g. its position saved, see VideoStateController#onPlayEnd)
            Utils.post(mStopEndedLive);
            return;
        }

        getPlayer().setPositionMs(getStopPositionMs());
        getPlayer().setPlayWhenReady(false);
        getPlayer().showSuggestions(true);
    }

    /**
     * The live stream that ended is left at its end with nothing loading (see stopPlayback). Not once it plays again.
     */
    private void stopEndedLive() {
        Video video = getVideo();

        if (getPlayer() == null || video == null || !video.isLive || !video.isLiveEnd || getPlayer().getPlayWhenReady()) {
            return;
        }

        Log.d(TAG, "The live stream ended: its player is stopped, nothing more to load: %s", video.videoId);
        mStoppedLiveVideoId = video.videoId;
        getPlayer().resetPlayerState();
    }

    /**
     * Of a live stream that ended, stopped at its end (see stopEndedLive): its player has no media to play, a play loads it again, as
     * what the server has of it now
     */
    @Override
    public void onPlayClicked() {
        Video video = getVideo();

        if (getPlayer() == null || video == null || mStoppedLiveVideoId == null || !mStoppedLiveVideoId.equals(video.videoId)
                || getPlayer().containsMedia()) {
            return;
        }

        mStoppedLiveVideoId = null;
        reloadVideo(0);
    }

    /**
     * A second before the end of a video. At its length the player is past the media (e.g. 1972 s of 9lKpEOEbr0U's 1971.719 s)
     * and over DASH never gets ready there: the stall check reloaded the video, from 0:00. A live stream is left at its end
     */
    private long getStopPositionMs() {
        long durationMs = getPlayer().getDurationMs();
        Video video = getVideo();

        if ((video != null && video.isLive) || durationMs <= STOP_BEFORE_END_MS) {
            return durationMs;
        }

        return durationMs - STOP_BEFORE_END_MS;
    }

    private void restartPlaylistIfNeeded() {
        if (getPlayer() == null || getVideo() == null) {
            return;
        }
        
        VideoGroup group = getVideo().getGroup(); // Get the VideoGroup (playlist)

        if (group != null && !group.isEmpty() && getVideo().belongsToSamePlaylistGroup()) {
            openVideoInt(group.get(0), VideoStart.TRIGGER_AUTOPLAY);
        } else {
            Log.e(TAG, "VideoGroup is null or empty. Can't restart playlist.");
            stopPlayback();
        }
    }

    private boolean acceptAdaptiveFormats(MediaItemFormatInfo formatInfo) {
        if (getPlayerData().isLegacyCodecsForced() && formatInfo.containsUrlFormats()) {
            return false;
        }

        if (getPlayerTweaksData().isHlsStreamsForced() && formatInfo.isLive() && formatInfo.containsHlsUrl()) {
            return false;
        }

        // Not enough info for full length live streams
        if (formatInfo.isLive() && formatInfo.getStartTimeMs() == 0) {
            return false;
        }

        // Live dash url doesn't work with None buffer
        //if (formatInfo.isLive() && (getPlayerTweaksData().isDashUrlStreamsForced() || getPlayerData().getVideoBufferType() == PlayerData.BUFFER_NONE)) {
        if (formatInfo.isLive() && getPlayerTweaksData().isDashUrlStreamsForced() && formatInfo.containsDashUrl()) {
            return false;
        }

        if (formatInfo.isLive() && getPlayerTweaksData().isHlsStreamsForced() && formatInfo.containsHlsUrl()) {
            return false;
        }

        return true;
    }

    private boolean acceptDashLive(MediaItemFormatInfo formatInfo) {
        if (getPlayerTweaksData().isHlsStreamsForced() && formatInfo.isLive() && formatInfo.containsHlsUrl()) {
            return false;
        }

        return formatInfo.isLive() && formatInfo.containsDashUrl();
    }

    @Override
    public void onMetadata(MediaItemMetadata metadata) {
        initShuffle(metadata);
        resolveMusicCategory(mSuggestionsController.getNext());
        prefetchNextIfNeeded();
    }

    /**
     * The playback mode was changed in the player (its button, its dialog) while the video plays: Shuffle picks the next video now,
     * another mode goes back to YouTube's next one (see applyShuffle)
     */
    public void onPlaybackModeChanged() {
        applyShuffle();
    }

    /**
     * The metadata of the video playing was just synced (see SuggestionsController.syncCurrentVideo): its next video is YouTube's
     */
    private void initShuffle(MediaItemMetadata metadata) {
        Video current = getVideo();

        resetShuffle();

        if (current == null) {
            return;
        }

        current.isShuffled = false;
        mShuffleVideo = current;
        mSequentialNext = current.nextMediaItem;
        PlaylistInfo playlistInfo = current.playlistInfo;

        if (playlistInfo != null) {
            mWholePlaylist = findWholePlaylist(metadata.getSuggestions(), getShufflePlaylistId(current), current.videoId,
                    playlistInfo.getSize());
        }

        applyShuffle();
    }

    /**
     * Shuffle: the next video is a random one of the playlist of the video playing, never the one playing. Another mode goes on with
     * YouTube's next one. Only a playlist that has a size: YouTube gives none (-1) for a mix or another list it makes, which it orders
     * itself. The queue and a group of Shorts still come first (see SuggestionsController.getNextInt).<br/>
     * Applied once the video's metadata is there (see initShuffle).
     */
    private void applyShuffle() {
        Video current = getVideo();

        if (getPlayer() == null || current == null || current != mShuffleVideo) {
            return;
        }

        if (MusicAutoplayManager.getPlaybackMode(getContext(), current) != PlayerConstants.PLAYBACK_MODE_SHUFFLE) {
            RxHelper.disposeActions(mShuffleAction);

            if (current.isShuffled) {
                unshuffle(current);
                onNextChanged();
            }
        } else if (!current.isShuffled && !RxHelper.isAnyActionRunning(mShuffleAction)) {
            shuffleNext(current);
        }
    }

    /**
     * The random video is of the playlist's videos when the metadata has them all, without another request. Of a bigger one, fetched by
     * its index: the metadata has only about 20 videos of the playlist around the one playing (e.g. from the 10th of 11, the last 7).
     */
    private void shuffleNext(Video current) {
        PlaylistInfo playlistInfo = current.playlistInfo;

        if (playlistInfo == null || playlistInfo.getSize() <= 1) {
            return;
        }

        if (mWholePlaylist != null) {
            MediaItem next = pickRandomOther(mWholePlaylist, current.videoId, sRandom);

            if (next != null) {
                setShuffledNext(current, next);
            }

            return;
        }

        String playlistId = getShufflePlaylistId(current);
        int index = pickRandomIndex(playlistInfo.getCurrentIndex(), playlistInfo.getSize(), sRandom);

        if (playlistId == null || index < 0) {
            return;
        }

        mShuffleAction = RxHelper.execute(getShuffleObserve(playlistId, index),
                metadata -> {
                    // Another video or another mode meanwhile (its metadata loaded again disposes it, see initShuffle)
                    if (current != getVideo() || current != mShuffleVideo || current.isShuffled ||
                            MusicAutoplayManager.getPlaybackMode(getContext(), current) != PlayerConstants.PLAYBACK_MODE_SHUFFLE) {
                        return;
                    }

                    // Not the playlist's, or the one playing (its index unknown)
                    if (metadata.getNextVideo() == null || metadata.getVideoId() == null ||
                            metadata.getVideoId().equals(current.videoId)) {
                        return;
                    }

                    setShuffledNext(current, SimpleMediaItem.from(metadata));
                },
                error -> Log.e(TAG, "Can't fetch the random video of the playlist: %s", error.getMessage()));
    }

    /**
     * The video of the playlist at the index, which YouTube honours without the video's id (e.g. 2000 of 4779 uploads)
     */
    @VisibleForTesting
    Observable<MediaItemMetadata> getShuffleObserve(String playlistId, int index) {
        return YouTubeServiceManager.instance().getMediaItemService().getMetadataObserve(null, playlistId, index, null);
    }

    private void setShuffledNext(Video current, MediaItem next) {
        current.nextMediaItem = next;
        current.isShuffled = true;
        onNextChanged();
    }

    /**
     * YouTube's next video is the next one again, of a video Shuffle picked another one for (see applyShuffle)
     */
    private void unshuffle(Video video) {
        if (video.isShuffled && video == mShuffleVideo) {
            video.nextMediaItem = mSequentialNext;
        }

        video.isShuffled = false;
    }

    private void resetShuffle() {
        RxHelper.disposeActions(mShuffleAction);
        mShuffleVideo = null;
        mSequentialNext = null;
        mWholePlaylist = null;
    }

    private void onNextChanged() {
        if (getPlayer() == null) {
            return;
        }

        mSuggestionsController.showNextTitle(mSuggestionsController.getNext());
        prefetchNextIfNeeded();
    }

    /**
     * Of the playlist YouTube says the video is in, whose size and index its metadata gives
     */
    @Nullable
    private static String getShufflePlaylistId(Video video) {
        String playlistId = video.playlistInfo != null ? video.playlistInfo.getPlaylistId() : null;

        return playlistId != null ? playlistId : video.getPlaylistId();
    }

    /**
     * The videos of the playlist, when a group of the suggestions has them all: the group of the videos of the playlist that has the one
     * playing (not by its position: the chapters or the queue may come first). The first group of YouTube's is a window of about 20 videos
     * of the playlist around the one playing, the whole playlist for a short one only. Null when the group has part of it only.
     *
     * @param playlistSize as YouTube gives it (see PlaylistInfo.getSize), -1 for none
     */
    @VisibleForTesting
    @Nullable
    static List<MediaItem> findWholePlaylist(@Nullable List<MediaGroup> groups, @Nullable String playlistId, @Nullable String videoId,
                                             int playlistSize) {
        if (groups == null || playlistId == null || videoId == null || playlistSize <= 1) {
            return null;
        }

        for (MediaGroup group : groups) {
            List<MediaItem> items = group != null ? group.getMediaItems() : null;

            if (items == null) {
                continue;
            }

            List<MediaItem> playlist = new ArrayList<>();
            boolean hasCurrent = false;

            for (MediaItem item : items) {
                if (item != null && item.getVideoId() != null && playlistId.equals(item.getPlaylistId())) {
                    playlist.add(item);
                    hasCurrent |= videoId.equals(item.getVideoId());
                }
            }

            if (hasCurrent) {
                return playlist.size() >= playlistSize ? playlist : null;
            }
        }

        return null;
    }

    /**
     * A random one of the videos, never the one playing (nor its other entries, in the playlist twice) nor one that's yet to start. Null
     * when there's no other.
     */
    @VisibleForTesting
    @Nullable
    static MediaItem pickRandomOther(List<MediaItem> items, @Nullable String videoId, Random random) {
        List<MediaItem> others = new ArrayList<>();

        for (MediaItem item : items) {
            if (!Helpers.equals(item.getVideoId(), videoId) && !item.isUpcoming()) {
                others.add(item);
            }
        }

        return others.isEmpty() ? null : others.get(random.nextInt(others.size()));
    }

    /**
     * A random index of the playlist, never the one playing: -1 for a playlist of one video, or of no known size. Any index when the
     * current one isn't known.
     */
    @VisibleForTesting
    static int pickRandomIndex(int currentIndex, int playlistSize, Random random) {
        if (playlistSize <= 1) {
            return -1;
        }

        if (currentIndex < 0 || currentIndex >= playlistSize) {
            return random.nextInt(playlistSize);
        }

        int index = random.nextInt(playlistSize - 1);

        return index >= currentIndex ? index + 1 : index;
    }

    /**
     * Loop Shorts repeats any Short, wherever its card is (Subscriptions, Search, a channel…), not only one of a Shorts group (see
     * Video#belongsToShortsGroup, issue #134). Only isShorts tells it: a Short played as a regular video (issue #133) has to be one
     * without it, to play by the playback mode.
     */
    private int getPlaybackMode() {
        Video video = getVideo();
        int playbackMode = MusicAutoplayManager.getPlaybackMode(getContext(), video);

        if (video != null && video.finishOnEnded) {
            playbackMode = PlayerConstants.PLAYBACK_MODE_CLOSE;
        } else if (video != null && video.isShorts && getPlayerTweaksData().isLoopShortsEnabled()) {
            playbackMode = PlayerConstants.PLAYBACK_MODE_ONE;
        }
        return playbackMode;
    }

    /**
     * The video has a paid promotion. Not said for a card's preview (#262): it's said once the video is opened.
     */
    private void showPaidContent(MediaItemFormatInfo formatInfo) {
        if (formatInfo.getPaidContentText() != null && getSponsorBlockData().isPaidContentNotificationEnabled() && !isEmbedPlayer()) {
            MessageHelpers.showMessage(getContext(), formatInfo.getPaidContentText());
        }
    }

    /**
     * Fix stretched video for a couple milliseconds (before the onVideoSizeChanged gets called)
     */
    private void applyAspectRatio(MediaItemFormatInfo formatInfo) {
        if (getPlayer() == null) {
            return;
        }

        // Fix stretched video for a couple milliseconds (before the onVideoSizeChanged gets called)
        if (formatInfo.containsDashFormats()) {
            MediaFormat format = formatInfo.getAdaptiveFormats().get(0);
            int width = format.getWidth();
            int height = format.getHeight();
            boolean isShorts = width < height;
            if (width > 0 && height > 0 && (getPlayerData().getAspectRatio() == PlayerData.ASPECT_RATIO_DEFAULT || isShorts)) {
                getPlayer().setAspectRatio((float) width / height);
            } else {
                getPlayer().setAspectRatio(getPlayerData().getAspectRatio());
            }
        }
    }
}
