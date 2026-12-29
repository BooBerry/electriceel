package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;
import android.text.TextUtils;
import android.util.Pair;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.data.ChapterItem;
import com.liskovsoft.mediaserviceinterfaces.data.DislikeData;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.googlecommon.common.helpers.NextExchanges;
import com.liskovsoft.googlecommon.common.helpers.NoAnswerException;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarHeatmap;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarSegment;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.NextRequests;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Plays;
import com.liskovsoft.smartyoutubetv2.common.misc.AiLabelManager;
import com.liskovsoft.smartyoutubetv2.common.misc.BrowseProcessorManager;
import com.liskovsoft.smartyoutubetv2.common.misc.HiddenVideoResolver;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.MembersVideos;
import com.liskovsoft.smartyoutubetv2.common.misc.UnlocalizedTitleManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.AutoChaptersData;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MostReplayedData;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.disposables.Disposable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class SuggestionsController extends BasePlayerController {
    private static final String TAG = SuggestionsController.class.getSimpleName();
    private final List<Disposable> mActions = new ArrayList<>();
    // What AiSList still looks up for the suggestions shown (see HiddenVideoResolver.resolveGroups). Not disposed with the actions: the
    // suggestions of the video before stay till the next ones come. Not of a row's next pages: the row may be another screen's too.
    private final CompositeDisposable mLateLookups = new CompositeDisposable();
    private MediaItemService mMediaItemService;
    private ContentService mContentService;
    private BrowseProcessorManager mBrowseProcessor;
    private Video mNextSectionVideo;
    /**
     * The title of the next video, looked up (see showNextTitle)
     */
    private Disposable mNextTitleAction;
    /**
     * Of the video playing, as its metadata gave them: a video to play instead of the next one the Members setting hides (see getNext)
     */
    private List<MediaGroup> mSuggestions;
    private int mFocusCount;
    private int mNextRetryCount;
    private List<ChapterItem> mChapters;
    /**
     * The video has only the chapters YouTube made by itself, and they're hidden (see AutoChaptersData): mChapters has none
     */
    private boolean mIsAutoChaptersHidden;
    private final Runnable mChapterHandler = this::startChapterNotificationServiceIfNeededInt;
    /**
     * The load of the next page of a Shorts group (see continueShortsGroup): one at a time, of the group in mShortsContinueGroup. A new
     * video doesn't dispose it: the next Shorts play on with that page.
     */
    private Disposable mShortsContinueAction;
    private VideoGroup mShortsContinueGroup;
    /**
     * Waits for the next Short of mNextShortVideo, run once its group's next page has it (see loadNextShort)
     */
    private Runnable mNextShortCallback;
    private Video mNextShortVideo;
    private static final int MAX_PLAYLIST_CONTINUATIONS = 20;
    private static final int CHAPTER_NOTIFICATION_Id = 565;
    /**
     * At most this many cards after the Short playing in its group, the group's next page is loaded ahead (see
     * continueShortsGroupIfNeeded)
     */
    private static final int SHORTS_CONTINUE_AHEAD = 5;
    /**
     * A failed load of the video's metadata (YouTube's /next, which says what plays next) is asked again after these, one after
     * another: its one load failing on a proxy left the end of the video waiting for it for good, the last frame up and Next doing
     * nothing (YFYMBQ6A, electriceel#157). The next video waited for asks a round of its own (see requestMetadata).
     */
    @VisibleForTesting
    static final long[] METADATA_RETRY_MS = {2_000, 5_000, 15_000};
    /**
     * In place of METADATA_RETRY_MS after a load refused as automated queries (Google's "Sorry" page, see
     * NextExchanges#REFUSED_AS_AUTOMATED). ECARW981 2026-12-19 (a VPN): 114 of 117 /next refused in 70 min, each held 5-10 s, and a
     * round of METADATA_RETRY_MS kept the end of each video waiting 84 s for an answer that never came. One is kept: PEXG2QKG had a
     * plain retry 11 s after a refusal pass.
     */
    @VisibleForTesting
    static final long[] METADATA_RETRY_REFUSED_MS = {15_000};
    /**
     * Between two rows of the suggestions (see appendSuggestionRow): the player's frames and the keys pressed go in between
     */
    private static final long ROW_PERIOD_MS = 30;
    /**
     * Of the last load of the metadata (see loadSuggestions): going on, failed or asked again soon
     */
    @Nullable
    private String mMetadataVideoId;
    private String mAiLabelNoticeVideoId; // the video the AI label was said of (see showAiLabelNotice)
    private String mHeatmapVideoId; // the video the most replayed graph on the seek bar is of (see applyHeatmap)
    private boolean mIsMetadataLoading;
    private boolean mIsMetadataRetryDue;
    /**
     * Of mMetadataVideoId, since its last load that answered, or the last round asked (see requestMetadata)
     */
    private int mMetadataFailures;
    /**
     * Why the last load of mMetadataVideoId failed, null when it answered
     */
    @Nullable
    private String mMetadataError;
    private final Runnable mRetryMetadata = () -> {
        mIsMetadataRetryDue = false;
        Video video = getVideo();

        if (video != null && Helpers.equals(video.videoId, mMetadataVideoId) && !video.isSynced) {
            loadSuggestions(video, Plays.METADATA_RETRY);
        }
    };

    private interface OnVideoGroup {
        void onVideoGroup(VideoGroup group);
    }

    private interface OnMetadata {
        void onMetadata(MediaItemMetadata metadata);
    }

    @Override
    public void onInit() {
        mBrowseProcessor = new BrowseProcessorManager(getContext(), PlaybackPresenter.instance(getContext())::syncItem);
        mMediaItemService = YouTubeServiceManager.instance().getMediaItemService();
        mContentService = YouTubeServiceManager.instance().getContentService();
    }

    @Override
    public void onNewVideo(Video video) {
        // Remote control fix. Slow network fix. Suggestions may still be loading.
        // This could lead to changing current video info (title, id etc) to wrong one.
        disposeActions();

        // Another video's graph. A reload of the same video keeps it till its metadata comes again (see applyHeatmap).
        if (video == null || !Helpers.equals(video.videoId, mHeatmapVideoId)) {
            mHeatmapVideoId = null;

            if (getPlayer() != null) {
                getPlayer().setSeekBarHeatmap(null);
            }
        }
        //mCurrentGroup = video.getGroup(); // disable garbage collected
        //appendNextSectionVideoIfNeeded(video); // ConcurrentModificationException error
    }

    /**
     * Improve video load time by running a fetch after load event
     */
    @Override
    public void onVideoLoaded(Video item) {
        loadSuggestions(item, Plays.METADATA_START);
        continueShortsGroupIfNeeded(item);
    }

    // Could make negative impact on the video load time.
    //@Override
    //public void onSourceChanged(Video item) {
    //    loadSuggestions(item);
    //}

    @Override
    public void onEngineReleased() {
        disposeActions();
        disposeShortsActions();
    }

    @Override
    public void onFinish() {
        disposeActions();
        mLateLookups.clear();
        disposeShortsActions();
    }

    @Override
    public void onScrollEnd(Video item) {
        if (item == null) {
            Log.e(TAG, "Can't scroll. Video is null.");
            return;
        }

        VideoGroup group = item.getGroup();

        continueGroup(group);
    }

    @Override
    public void onScrollNearEnd(Video item) {
        if (item == null) {
            Log.e(TAG, "Can't scroll. Video is null.");
            return;
        }

        continueGroup(item.getGroup(), false);
    }

    @Override
    public void onSuggestionItemClicked(Video item) {
        markAsQueueIfNeeded(item);
    }

    @Override
    public void onControlsShown(boolean shown) {
        if (shown) {
            focusCurrentChapter();
        } else {
            startChapterNotificationServiceIfNeeded();
        }
    }

    @Override
    public void onSeekEnd() {
        if (getPlayer() == null) {
            return;
        }

        if (getPlayer().isControlsShown()) {
            focusCurrentChapter();
        } else {
            startChapterNotificationServiceIfNeeded();
        }
    }

    @Override
    public void onSeekPositionChanged(long positionMs) {
        if (getPlayer() != null && getPlayer().isControlsShown()) {
            updateSeekPreviewTitle(positionMs);
        }
    }

    /**
     * To the next chapter's start, or to the end of the video after the last one (or when it has none). Nowhere while the video's
     * chapters are hidden: nothing tells that it has some, its end would come by surprise.
     */
    public void onNextChapter() {
        if (getPlayer() == null || mIsAutoChaptersHidden) {
            return;
        }

        ChapterItem nextChapter = getNextChapter();
        getPlayer().setPositionMs(nextChapter != null ? nextChapter.getStartTimeMs() : getPlayer().getDurationMs());
        if (nextChapter != null) {
            MessageHelpers.showMessage(getContext(), nextChapter.getTitle());
        }
    }

    @Override
    public void onTickle() {
        updateLiveDescription();
    }

    private void updateLiveDescription() {
        if (getPlayer() == null || !getPlayer().isPlaying()) {
            return;
        }

        Video video = getVideo();

        if (video == null || !video.isLive || RxHelper.isAnyActionRunning(mActions)) {
            return;
        }

        loadMetadata(video, null, metadata -> syncCurrentVideo(metadata, video));
    }

    private void continueGroup(VideoGroup group) {
        continueGroup(group, null, true);
    }

    private void continueGroup(VideoGroup group, boolean showLoading) {
        continueGroup(group, null, showLoading);
    }

    private void continueGroup(VideoGroup group, OnVideoGroup callback, boolean showLoading) {
        if (getPlayer() == null || group == null) {
            Log.e(TAG, "Can't continue group. The group is null.");
            return;
        }

        Log.d(TAG, "continueGroup: start continue group: " + group.getTitle());

        if (showLoading) {
            getPlayer().showProgressBar(true);
        }

        MediaGroup mediaGroup = group.getMediaGroup();

        Observable<MediaGroup> page = mContentService.continueGroupObserve(mediaGroup);
        // Read on for the video playing or the next one, page after page: not held for the titles, its cards get them after
        Observable<MediaGroup> resolved = callback != null ?
                HiddenVideoResolver.resolveGroupWithoutTitles(getContext(), page, group.getSection(), null) :
                HiddenVideoResolver.resolveGroup(getContext(), page, group.getSection());

        Disposable continueAction = resolved
                .subscribe(
                        continueMediaGroup -> {
                            getPlayer().showProgressBar(false);

                            VideoGroup videoGroup = VideoGroup.from(group, continueMediaGroup);
                            getPlayer().updateSuggestions(videoGroup);
                            mBrowseProcessor.process(videoGroup);

                            mergeUserAndRemoteQueue(videoGroup);

                            if (callback != null) {
                                callback.onVideoGroup(videoGroup);
                            } else {
                                continueGroupIfNeeded(videoGroup);
                            }
                        },
                        error -> {
                            Log.e(TAG, "continueGroup error: %s", error.getMessage());
                            if (getPlayer() != null) {
                                getPlayer().showProgressBar(false);
                            }
                        },
                        () -> {
                            if (getPlayer() != null) {
                                getPlayer().showProgressBar(false);
                            }
                        }
                );

        mActions.add(continueAction);
    }

    /**
     * @return false when the video isn't played on (see skipMembersVideo): its suggestions aren't added
     */
    private boolean syncCurrentVideo(MediaItemMetadata mediaItemMetadata, Video video) {
        if (getPlayer() == null) {
            return false;
        }

        video.sync(mediaItemMetadata);
        getPlayer().setVideo(video);

        // Its own badge says it, not its card (e.g. YouTube's next one): a member account plays it, unless the Members setting hides it
        if (video.membersLabel != null) {
            MembersVideos.add(video.videoId);
        }

        VideoLoaderController loader = getController(VideoLoaderController.class);

        // Or it was skipped before this said what's next (its formats failed first, see VideoLoaderController.skipMembersVideo)
        if (loader != null && (MembersVideos.isHidden(getContext(), video) || loader.isMembersSkipPending(video))
                && loader.skipMembersVideo(video)) {
            return false;
        }

        showNextTitle(getNext());

        appendDislikes(video);

        return true;
    }

    /**
     * With the Unlocalized video titles option, as its channel wrote it (see UnlocalizedTitleManager): YouTube's next video isn't a card
     * that had it looked up. It's known then by the time the video plays.
     */
    void showNextTitle(@Nullable Video next) {
        RxHelper.disposeActions(mNextTitleAction);

        if (getPlayer() == null) {
            return;
        }

        UnlocalizedTitleManager.addKnownTitle(next);
        getPlayer().setNextTitle(next);

        if (next == null || getContext() == null) {
            return;
        }

        mNextTitleAction = UnlocalizedTitleManager.instance(getContext()).followFirst(next).subscribe(
                video -> {
                    if (getPlayer() != null) {
                        getPlayer().setNextTitle(video);
                    }
                },
                error -> Log.e(TAG, "Can't show the unlocalized title: %s", error.getMessage()));
    }

    public void loadSuggestions(Video video) {
        loadSuggestions(video, Plays.METADATA_OTHER);
    }

    /**
     * @param trigger what asked for it, one of the Plays.METADATA_ triggers
     */
    private void loadSuggestions(Video video, String trigger) {
        if (isEmbedPlayer()) {
            return;
        }

        clearSuggestionsIfNeeded(video);
        loadMetadata(video, trigger, metadata -> updateSuggestions(metadata, video));
    }

    /**
     * The video playing waits for what plays next (its end, the Next button, see VideoLoaderController#waitMetadataSync): its
     * metadata, which says it, is asked now, unless a load of it goes on. A round of loads of its own: asked again after a failure
     * (see METADATA_RETRY_MS) till none is due (see isMetadataPending).
     *
     * @param trigger Plays.METADATA_END or Plays.METADATA_NEXT
     */
    public void requestMetadata(Video video, String trigger) {
        if (video == null || isMetadataLoading(video)) {
            return;
        }

        if (Helpers.equals(video.videoId, mMetadataVideoId)) {
            mMetadataFailures = 0;
        }

        loadSuggestions(video, trigger);
    }

    /**
     * A load of the metadata of the video playing goes on, or one is due after a failure (see METADATA_RETRY_MS)
     */
    public boolean isMetadataPending() {
        Video video = getVideo();

        return video != null && Helpers.equals(video.videoId, mMetadataVideoId) && (mIsMetadataLoading || mIsMetadataRetryDue);
    }

    /**
     * Why the last load of the metadata of the video playing failed, and the host of the server it failed with (see
     * describeMetadataError), e.g. "HTTP 429 (www.youtube.com)" or "timed out (www.youtube.com)". Null when it answered, or none was
     * made.
     */
    @Nullable
    public String getMetadataError() {
        Video video = getVideo();

        return video != null && Helpers.equals(video.videoId, mMetadataVideoId) ? mMetadataError : null;
    }

    /**
     * Tells why an action that needs the metadata of the video playing (its comments, its description, ...) can't be done yet: why its
     * load failed, with the host of the server it failed with (see getMetadataError), else that it's loading. "Please wait while data is
     * loading…" alone was said for good while every load of it was refused (ECARW981, electriceel#228).
     *
     * @param controller the player's, null when there's none: it's loading
     */
    public static void showNoMetadataMessage(@Nullable Context context, @Nullable SuggestionsController controller) {
        if (context == null) {
            return;
        }

        String error = controller != null ? controller.getMetadataError() : null;

        if (error != null) {
            MessageHelpers.showLongMessage(context, context.getString(R.string.msg_video_data_failed, error));
        } else {
            MessageHelpers.showMessage(context, R.string.wait_data_loading);
        }
    }

    private boolean isMetadataLoading(Video video) {
        return mIsMetadataLoading && Helpers.equals(video.videoId, mMetadataVideoId);
    }

    /**
     * @param trigger what asked for it (one of the Plays.METADATA_ triggers): its load is tracked, asked again after a failure. Null
     *                for one that isn't (a live video's description, refreshed).
     */
    private void loadMetadata(Video video, @Nullable String trigger, OnMetadata callback) {
        disposeActions();

        if (video == null) {
            Log.e(TAG, "loadSuggestions: video is null");
            return;
        }

        Observable<MediaItemMetadata> observable;

        // NOTE: Load suggestions from mediaItem isn't robust. Because playlistId may be initialized from RemoteControlManager.
        // Video might be loaded from Channels section (has playlistParams)
        // With the click tracking of the tile it was opened from, as YouTube's own app sends it: what YouTube learns which of the
        // feed's videos are watched by. Not with a refresh, which no tap asked for.
        observable = mMediaItemService.getMetadataObserve(video.videoId, video.getPlaylistId(), video.playlistIndex, video.playlistParams,
                trigger != null ? video.clickTrackingParams : null);

        if (trigger != null) {
            onMetadataAsked(video, trigger);
        }

        Disposable metadataAction = observable
                .subscribe(
                        metadata -> {
                            if (trigger != null) {
                                onMetadataLoaded(video);
                            }

                            // The video's own data says whether YouTube labels it as made with AI
                            AiLabelManager.instance(getContext()).onMetadata(metadata);
                            callback.onMetadata(metadata);
                        },
                        error -> {
                            String reason = describeMetadataError(error);
                            Log.e(TAG, "loadSuggestions error: %s", reason);

                            // Usual errors here is something with title parsing. One of the network's or the server's is said when the
                            // next video waits for it (see VideoLoaderController#waitMetadataSync), after it's asked again.
                            if (!isNoAnswer(error) && (trigger == null || mMetadataFailures == 0)) {
                                MessageHelpers.showLongMessage(getContext(), "loadSuggestions error: %s", reason);
                            }

                            if (trigger != null) {
                                onMetadataFailed(video, reason);
                            }

                            error.printStackTrace();
                        }
                );

        mActions.add(metadataAction);
    }

    private void onMetadataAsked(Video video, String trigger) {
        if (!Helpers.equals(video.videoId, mMetadataVideoId)) {
            mMetadataVideoId = video.videoId;
            mMetadataFailures = 0;
            mMetadataError = null;
        }

        mIsMetadataLoading = true;
        Plays.onMetadataAsked(video.videoId, trigger);
    }

    private void onMetadataLoaded(Video video) {
        mIsMetadataLoading = false;
        mMetadataFailures = 0;
        mMetadataError = null;
        Plays.onMetadataDone(video.videoId, Plays.METADATA_OK, null);
    }

    private void onMetadataFailed(Video video, String reason) {
        mIsMetadataLoading = false;
        mMetadataError = reason;
        Plays.onMetadataDone(video.videoId, Plays.METADATA_FAILED, reason);

        long[] retryMs = isRefusedAsAutomated(reason) ? METADATA_RETRY_REFUSED_MS : METADATA_RETRY_MS;

        if (mMetadataFailures < retryMs.length) {
            mIsMetadataRetryDue = true;
            Utils.postDelayed(mRetryMetadata, retryMs[mMetadataFailures]);
        }

        mMetadataFailures++;

        // The buttons that work without it (the rating, Subscribe) are let work, and show what the app knows
        PlayerUIController uiController = getController(PlayerUIController.class);

        if (uiController != null) {
            uiController.onMetadataFailed(video);
        }
    }

    /**
     * Google's "Sorry... automated queries" page (see NextExchanges#REFUSED_AS_AUTOMATED), as describeMetadataError says it: e.g.
     * "HTTP 403 automated queries (www.youtube.com)"
     */
    private static boolean isRefusedAsAutomated(@Nullable String reason) {
        return reason != null && reason.contains(NextExchanges.REFUSED_AS_AUTOMATED);
    }

    /**
     * What the user is told, and the diagnostics have: why, and the host of the server it failed with (see ErrorMessages#describe),
     * e.g. "HTTP 429 (www.youtube.com)" or "timed out (www.youtube.com)", not the IllegalStateException that carries it
     */
    @VisibleForTesting
    static String describeMetadataError(Throwable error) {
        String description = ErrorMessages.describe(error);

        return description != null ? description : error.getClass().getSimpleName();
    }

    /**
     * Got no answer to read: the network failed, the server answered with an error or nothing (see RetrofitHelper#takeNoAnswerReason)
     */
    private static boolean isNoAnswer(Throwable error) {
        return error instanceof NoAnswerException || ConnectionErrors.isConnectionError(error) || error.getCause() instanceof IOException
                || ErrorMessages.isNullResult(error);
    }

    /**
     * The video played next: of the queue, the mix, the section the video was opened from, else YouTube's next one. A Short of the
     * Shorts section or of the Shorts row of Home goes on with its group only: null till the group's next page has the next one (see
     * getShortsGroup). Not one only the channel's members watch, which the Members setting hides (see MembersVideos): the queue's one
     * after it, else the first suggestion. YouTube's next one is only an id and a title: it's known to be such when a card of it was
     * seen (e.g. the suggestions), or once it was tried.
     */
    public Video getNext() {
        if (getPlayer() == null || getVideo() == null) {
            return null;
        }

        Video next = getNextInt();

        if (!MembersVideos.isHidden(getContext(), next)) {
            return next;
        }

        // The queue goes on: a suggestion would end it (see Playlist.add)
        Video queued = next.fromQueue ? findQueuedToPlay() : null;

        return queued != null ? queued : findSuggestionToPlay();
    }

    /**
     * Of the queue after the video playing, the first one not hidden (see MembersVideos)
     */
    @Nullable
    private Video findQueuedToPlay() {
        List<Video> queue = Playlist.instance().getAllAfterCurrent();

        if (queue == null) {
            return null;
        }

        for (Video video : queue) {
            if (!MembersVideos.isHidden(getContext(), video)) {
                video.fromQueue = true;
                return video;
            }
        }

        return null;
    }

    /**
     * The first video of the suggestions, which leave out the ones hidden (see VideoGroup.isHiddenMembers), not the one playing. In a
     * row that has the one playing (e.g. its playlist, its mix), one after it: the playlist goes on, not from its start. Null before
     * they're loaded.
     */
    @Nullable
    private Video findSuggestionToPlay() {
        if (mSuggestions == null || getVideo() == null) {
            return null;
        }

        for (MediaGroup group : mSuggestions) {
            VideoGroup videoGroup = group != null && !group.isEmpty() ? VideoGroup.from(group) : null;
            List<Video> videos = videoGroup != null ? videoGroup.getVideos() : null;

            if (videos == null) {
                continue;
            }

            int start = 0;

            for (int i = 0; i < videos.size(); i++) {
                if (Helpers.equals(videos.get(i).videoId, getVideo().videoId)) {
                    start = i + 1;
                    break;
                }
            }

            for (int i = start; i < videos.size(); i++) {
                Video video = videos.get(i);

                if (video.hasVideo() && !video.isChapter && !video.isUpcoming && !Helpers.equals(video.videoId, getVideo().videoId)
                        && !MembersVideos.isHidden(getContext(), video)) {
                    return video;
                }
            }
        }

        return null;
    }

    private Video getNextInt() {
        Video current = getVideo();
        Video result = null;
        Video next = Playlist.instance().getNext();
        VideoGroup shortsGroup = getShortsGroup(current);
        // YouTube's next video, but the one playing (see isSameVideo)
        boolean hasNextItem = current.nextMediaItem != null && !isSameVideo(current.nextMediaItem.getVideoId(), current);

        if (next != null && !isSameVideo(next.videoId, current)) {
            next.fromQueue = true;
            result = next;
        } else if (shortsGroup != null) {
            result = getNextFromGroup(current, shortsGroup);
        } else if (!current.isShuffled &&
                Helpers.startsWith(current.getPlaylistId(), "RD") &&
                current.hasNextPlaylist() && hasNextItem) {
            result = Video.from(current.nextMediaItem);
        } else if (mNextSectionVideo != null && !current.isShuffled) {
            result = mNextSectionVideo;
        } else if (hasNextItem) {
            result = Video.from(current.nextMediaItem);
        }

        return result;
    }

    /**
     * The video playing again: the next video is never it, which played it again with Repeat off. YouTube's next one is it when a
     * playlist has it twice in a row; the cards of a row and the queue are told apart by the video (see Video#equals), checked anyway.
     */
    private static boolean isSameVideo(@Nullable String videoId, @Nullable Video current) {
        return videoId != null && current != null && videoId.equals(current.videoId);
    }

    /**
     * The group of a Short of the Shorts section or of the Shorts row of Home (see Video.belongsToShortsGroup): the next video is its next
     * one, as the previous one is (see getPreviousFromGroup), never YouTube's next video (SmartTube #6490), whatever the section playlist
     * setting. Null for another video, or one its group doesn't have.
     */
    @Nullable
    private static VideoGroup getShortsGroup(@Nullable Video video) {
        if (video == null || !video.belongsToShortsGroup()) {
            return null;
        }

        VideoGroup group = video.getGroup(); // read once: a weak reference

        return group != null && group.indexOf(video) >= 0 ? group : null;
    }

    /**
     * The video playing is a Short that goes on with its group (see getShortsGroup)
     */
    public boolean isShortsGroupPlaying() {
        return getShortsGroup(getVideo()) != null;
    }

    /**
     * In its group, the first video after it that plays: not one the Members setting hides (see MembersVideos), nor it again (see
     * isSameVideo). Null when the cards of the group have none (yet).
     */
    @Nullable
    private Video getNextFromGroup(Video current, VideoGroup group) {
        boolean found = false;

        for (Video item : group.getVideos()) {
            if (found && item.hasVideo() && !item.isUpcoming && !isSameVideo(item.videoId, current)
                    && !MembersVideos.isHidden(getContext(), item)) {
                return item;
            }

            if (item.equals(current)) {
                found = true;
            }
        }

        return null;
    }

    /**
     * Asked for the next Short (see getNext) when the Short playing is the last of its group's cards (see getShortsGroup): the group's
     * next page is loaded, or the load ahead of it waited for (see continueShortsGroupIfNeeded). The callback runs once the page has the
     * next Short, while that Short still plays. Asked again meanwhile, only the last callback runs. Without a next Short in the page, the
     * Short stays and it says why: there are no more Shorts, or the page didn't load (asked again, it's loaded again).
     */
    public void loadNextShort(Runnable onNextShort) {
        Video video = getVideo();
        VideoGroup group = getShortsGroup(video);

        if (group == null) {
            return;
        }

        mNextShortVideo = video;
        mNextShortCallback = onNextShort;
        MessageHelpers.showMessage(getContext(), R.string.wait_data_loading);
        continueShortsGroup(group);
    }

    /**
     * A few Shorts before the end of its group's cards (see SHORTS_CONTINUE_AHEAD), the group's next page is loaded ahead: the next Short
     * is there when it's asked for (see loadNextShort). Not when there's none to load.
     */
    private void continueShortsGroupIfNeeded(Video video) {
        VideoGroup group = getShortsGroup(video);
        MediaGroup mediaGroup = group != null ? group.getMediaGroup() : null;

        if (mediaGroup == null || mediaGroup.getNextPageKey() == null) {
            return;
        }

        if (group.getSize() - 1 - group.indexOf(video) <= SHORTS_CONTINUE_AHEAD) {
            continueShortsGroup(group);
        }
    }

    /**
     * The group's next page, added to it: one load at a time
     */
    private void continueShortsGroup(VideoGroup group) {
        if (mShortsContinueGroup == group && RxHelper.isAnyActionRunning(mShortsContinueAction)) {
            return;
        }

        RxHelper.disposeActions(mShortsContinueAction);
        mShortsContinueGroup = group;

        Log.d(TAG, "continueShortsGroup: %s", group.getTitle());

        // Not held for the titles: the next Short may be waited for, and gets its own as it plays
        mShortsContinueAction = HiddenVideoResolver.resolveGroupWithoutTitles(getContext(),
                        mContentService.continueGroupObserve(group.getMediaGroup()), group.getSection(), null)
                .subscribe(
                        page -> onShortsPage(group, page),
                        error -> {
                            Log.e(TAG, "continueShortsGroup error: %s", error.getMessage());
                            answerNextShort(group);
                        },
                        () -> answerNextShort(group) // without a page: the callback still waits
                );
    }

    private void onShortsPage(VideoGroup group, MediaGroup page) {
        VideoGroup videoGroup = VideoGroup.from(group, page); // added to the group
        mBrowseProcessor.process(videoGroup);
        Video video = getVideo();

        if (getPlayer() != null && video != null && getShortsGroup(video) == group) {
            if (video.isSectionPlaylistEnabled(getContext())) {
                getPlayer().updateSuggestions(videoGroup); // its row (see appendSectionPlaylistIfNeeded)
            }

            showNextTitle(getNext());
        }

        answerNextShort(group);
    }

    /**
     * Runs the callback waiting for the next Short (see loadNextShort) once the group has it, else says why the Short stays: there are no
     * more Shorts (no next page), or the page didn't load or had none
     */
    private void answerNextShort(VideoGroup group) {
        Runnable callback = mNextShortCallback;
        Video video = mNextShortVideo;
        mNextShortCallback = null;
        mNextShortVideo = null;

        if (callback == null || video != getVideo() || getShortsGroup(video) != group) {
            return;
        }

        if (getNextFromGroup(video, group) != null) {
            callback.run();
            return;
        }

        MediaGroup mediaGroup = group.getMediaGroup();
        boolean isEnd = mediaGroup == null || mediaGroup.getNextPageKey() == null;
        MessageHelpers.showMessage(getContext(), isEnd ? R.string.shorts_no_more : R.string.shorts_not_loaded);
    }

    private void disposeShortsActions() {
        RxHelper.disposeActions(mShortsContinueAction);
        mShortsContinueGroup = null;
        mNextShortCallback = null;
        mNextShortVideo = null;
    }

    public Video getPrevious() {
        if (getPlayer() == null || getVideo() == null) {
            return null;
        }

        Video result = getPreviousFromGroup(getVideo());

        if (result == null) {
            Video previous = Playlist.instance().getPrevious();

            if (previous != null) {
                previous.fromQueue = true;
                result = previous;
            }
        }

        return result;
    }

    private Video getPreviousFromGroup(Video current) {
        Video result = null;

        if (current != null) {
            VideoGroup group = current.getGroup();

            if (group != null && !group.isEmpty()) {
                Video previous = null;

                for (Video item : group.getVideos()) {
                    if (item.equals(current)) {
                        result = previous;
                        break;
                    }

                    if (item.hasVideo() && !item.isUpcoming) {
                        previous = item;
                    }
                }
            }
        }

        return result;
    }

    private void clearSuggestionsIfNeeded(Video video) {
        if (video == null || getPlayer() == null) {
            return;
        }

        // Frees a lot of memory
        if (video.isRemote || !getPlayer().isSuggestionsShown()) {
            getPlayer().clearSuggestions();
        }
    }

    private void updateSuggestions(MediaItemMetadata mediaItemMetadata, Video video) {
        mSuggestions = mediaItemMetadata.getSuggestions();

        if (!syncCurrentVideo(mediaItemMetadata, video)) {
            return;
        }

        showAiLabelNotice(mediaItemMetadata, video);
        applyHeatmap(mediaItemMetadata, video);
        appendSuggestions(video, mediaItemMetadata);

        // After video suggestions
        callListener(mediaItemMetadata);
    }

    /**
     * Says that YouTube labels the video as made with AI, in YouTube's own words (e.g. "Made with AI"), as its TV app does when the
     * video starts. Once per video, while YouTube's AI label is on somewhere (AI filtering) and its toast is turned on (off by default).
     * The paid promotion of a video is said the same way (see VideoLoaderController).
     */
    private void showAiLabelNotice(MediaItemMetadata metadata, Video video) {
        // The suggestions of one video are loaded more than once, e.g. as a playlist goes on
        boolean isSameVideo = Helpers.equals(video.videoId, mAiLabelNoticeVideoId);
        mAiLabelNoticeVideoId = video.videoId;
        String notice = metadata.getAiLabelNotice();
        AiSListFilterData filterData = AiSListFilterData.instance(getContext());

        // Not over a card's preview
        if (isSameVideo || notice == null || isEmbedPlayer()
                || !filterData.isUsed(AiSListFilterData.LIST_YOUTUBE_LABEL) || !filterData.isLabelNoticeEnabled()) {
            return;
        }

        MessageHelpers.showMessage(getContext(), notice);
    }

    /**
     * YouTube's "Most replayed" graph over the seek bar, while it's turned on (Show, Player settings). Before the suggestions: set even
     * while they're open (see appendSuggestions). Taken away for a video without one.
     */
    private void applyHeatmap(MediaItemMetadata metadata, Video video) {
        if (getPlayer() == null) {
            return;
        }

        boolean isShown = MostReplayedData.instance(getContext()).isShowEnabled() && !isEmbedPlayer();
        mHeatmapVideoId = video.videoId;
        getPlayer().setSeekBarHeatmap(isShown ? SeekBarHeatmap.from(metadata.getHeatmap()) : null);
    }

    private void appendSuggestions(Video video, MediaItemMetadata mediaItemMetadata) {
        if (video == null || getPlayer() == null) {
            return;
        }

        if (!video.isRemote && getPlayer().isSuggestionsShown()) {
            Log.d(TAG, "Suggestions is opened. Seems that user want to stay here.");
            return;
        }

        getPlayer().clearSuggestions(); // clear previous videos
        mLateLookups.clear();

        appendChaptersIfNeeded(mediaItemMetadata);

        mergePlaybackAndRemoteQueueIfNeeded(video, mediaItemMetadata);

        appendSectionPlaylistIfNeeded(video);

        List<MediaGroup> suggestions = mediaItemMetadata.getSuggestions();

        if (suggestions == null) {
            String msg = "loadSuggestions: Can't obtain suggestions for video: " + video.getTitle();
            Log.e(TAG, msg);
            return;
        }

        int suggestRows = -1;

        if (GeneralData.instance(getContext()).isChildModeEnabled() || getPlayerTweaksData().isSuggestionsDisabled()) {
            suggestRows = video.hasPlaylist() ? 1 : 0;
        }

        // Only the rows shown
        List<MediaGroup> shown = suggestRows != -1 && suggestRows < suggestions.size() ? new ArrayList<>(suggestions.subList(0, suggestRows)) : suggestions;

        // Held until the channels AiSList hides are known, so their videos never appear (see HiddenVideoResolver).
        // A new video disposes it with the rest.
        mActions.add(HiddenVideoResolver.resolveGroups(getContext(), Observable.just(shown), null, mLateLookups)
                .subscribe(
                        resolved -> appendSuggestionRows(video, resolved),
                        error -> Log.e(TAG, "appendSuggestions error: %s", error.getMessage())
                ));
    }

    private void appendSuggestionRows(Video video, List<MediaGroup> suggestions) {
        appendSuggestionRow(video, suggestions, 0);
    }

    /**
     * FIX: one row at a time, the next one ROW_PERIOD_MS later: all of them in one pass held the main thread for up to 1,515 ms as the
     * video began to play, and frames were dropped with it (MKZ1Q409 #1). A new video drops the rows left (see disposeActions).
     */
    private void appendSuggestionRow(Video video, List<MediaGroup> suggestions, int groupIndex) {
        if (getPlayer() == null || groupIndex >= suggestions.size()) {
            return;
        }

        MediaGroup group = suggestions.get(groupIndex);
        // Remove duplicated playlist
        boolean isDuplicated = groupIndex == 0 && video.isSectionPlaylistEnabled(getContext()) && video.belongsToSamePlaylistGroup();

        if (isDuplicated || group == null || group.isEmpty()) {
            appendSuggestionRow(video, suggestions, groupIndex + 1);
            return;
        }

        // Before the row: what it asks for may end this video's rows (a new video)
        if (groupIndex + 1 < suggestions.size()) {
            mActions.add(Observable.timer(ROW_PERIOD_MS, TimeUnit.MILLISECONDS, AndroidSchedulers.mainThread())
                    .subscribe(
                            time -> appendSuggestionRow(video, suggestions, groupIndex + 1),
                            error -> Log.e(TAG, "appendSuggestionRow error: %s", error.getMessage())
                    ));
        }

        VideoGroup videoGroup = VideoGroup.from(group);

        if (TextUtils.isEmpty(videoGroup.getTitle())) {
            videoGroup.setTitle(getContext().getString(R.string.suggestions));
            if (getPlayerTweaksData().isSuggestionsHorizontallyScrolled()) {
                videoGroup.setId(videoGroup.getTitle().hashCode()); // merge by the id
            }
        }

        getPlayer().updateSuggestions(videoGroup);
        mBrowseProcessor.process(videoGroup);

        if (groupIndex == 0) {
            focusAndContinueIfNeeded(videoGroup);
        } else {
            continueGroupIfNeeded(videoGroup);
        }
    }

    /**
     * Merge remote queue with player's queue (when phone cast just started or user clicked on playlist item)
     */
    private void mergePlaybackAndRemoteQueueIfNeeded(Video video, MediaItemMetadata metadata) {
        // Ensure that the user pressed video thumb on the phone
        if (video.isRemote && video.remotePlaylistId != null) {
            // Create user queue from remote queue

            List<MediaGroup> suggestions = metadata.getSuggestions();

            if (suggestions != null && !suggestions.isEmpty()) {
                MediaGroup remoteRow = suggestions.get(0);

                VideoGroup remoteGroup = VideoGroup.from(remoteRow);

                suggestions.remove(remoteRow);

                appendRemoteQueueIfNeeded(video, remoteGroup);
            }
        } else {
            appendPlaybackQueueIfNeeded();
        }
    }

    private void mergeUserAndRemoteQueue(VideoGroup videoGroup) {
        if (getPlayer() == null || getVideo() == null)
            return;

        Video video = getVideo();
        if (videoGroup.isQueue) {
            videoGroup.stripPlaylistInfo(video.remotePlaylistId);
            markAsQueued(videoGroup.getVideos(), video);
            Playlist.instance().addAll(videoGroup.getVideos());
            Playlist.instance().setCurrent(video);
        }
    }

    /**
     * The phone's queue, but the video playing: Close and Pause after each video go on with it, as with one added to the queue here
     * (see Video#isQueued)
     */
    private static void markAsQueued(List<Video> videos, Video current) {
        for (Video item : videos) {
            if (!item.equals(current)) {
                item.isQueued = true;
            }
        }
    }

    private void appendPlaybackQueueIfNeeded() {
        if (getPlayer() == null)
            return;

        Playlist playlist = Playlist.instance();

        if (playlist.hasNext()) {
            List<Video> queue = playlist.getAllAfterCurrent();

            VideoGroup videoGroup = VideoGroup.from(queue);
            videoGroup.setTitle(getContext().getString(R.string.action_playback_queue));
            videoGroup.setId(videoGroup.getTitle().hashCode());
            videoGroup.setType(MediaGroup.TYPE_PLAYBACK_QUEUE);

            getPlayer().updateSuggestions(videoGroup);
        }
    }

    private void appendRemoteQueueIfNeeded(Video video, VideoGroup remoteGroup) {
        if (getPlayer() == null)
            return;

        remoteGroup.removeAllBefore(video);
        remoteGroup.stripPlaylistInfo(video.remotePlaylistId);

        if (remoteGroup.contains(video)) {
            Playlist playlist = Playlist.instance();
            playlist.removeAllAfterCurrent();
            markAsQueued(remoteGroup.getVideos(), video);
            playlist.addAll(remoteGroup.getVideos());
            playlist.setCurrent(video);
            showNextTitle(getNext());
            Log.d(TAG, "Cast queue refreshed, items including current: %s", remoteGroup.getSize());
        }

        remoteGroup.setTitle(getContext().getString(R.string.action_playback_queue));
        remoteGroup.setId(remoteGroup.getTitle().hashCode());
        remoteGroup.setType(MediaGroup.TYPE_PLAYBACK_QUEUE);
        remoteGroup.isQueue = true;

        remoteGroup.setAction(VideoGroup.ACTION_REPLACE);
        getPlayer().updateSuggestions(remoteGroup);

        if (!remoteGroup.contains(video) && remoteGroup.getSize() < 100) {
            continueGroup(remoteGroup, group -> appendRemoteQueueIfNeeded(video, group), false);
        }
    }

    private void addChapterMarkersIfNeeded() {
        if (getPlayer() == null || mChapters == null) {
            return;
        }

        getPlayer().setSeekBarSegments(toSeekBarSegments(mChapters));
    }

    private void appendChapterSuggestionsIfNeeded() {
        if (getPlayer() == null || mChapters == null) {
            return;
        }

        VideoGroup videoGroup = VideoGroup.fromChapters(mChapters, getContext().getString(R.string.chapters));

        getPlayer().updateSuggestions(videoGroup);
    }

    private void startChapterNotificationServiceIfNeeded() {
        if (getPlayerTweaksData().isChapterNotificationEnabled()) {
            Utils.postDelayed(mChapterHandler, 1_000); // small delay to give a chance to complete dialog transitions
        }
    }

    private void startChapterNotificationServiceIfNeededInt() {
        // Posted with a delay: the player may be gone by then
        if (getPlayer() == null) {
            return;
        }

        Utils.removeCallbacks(mChapterHandler);

        Pair<ChapterItem, Integer> currentChapter = getCurrentChapter();
        showChapterDialog(currentChapter != null ? currentChapter.first : null);

        if (mChapters == null) {
            return;
        }

        long positionMs = getPlayer().getPositionMs();

        ChapterItem chapter = getNextChapter();

        if (chapter != null) {
            Utils.postDelayed(mChapterHandler, (long) ((chapter.getStartTimeMs() - positionMs) * getPlayer().getSpeed()));
        }
    }

    private void appendChaptersIfNeeded(MediaItemMetadata mediaItemMetadata) {
        List<ChapterItem> chapters = mediaItemMetadata.getChapters();
        mIsAutoChaptersHidden = chapters != null && mediaItemMetadata.isAutoChapters() &&
                !AutoChaptersData.instance(getContext()).isShowEnabled();
        mChapters = mIsAutoChaptersHidden ? null : chapters;

        addChapterMarkersIfNeeded();
        appendChapterSuggestionsIfNeeded();
        startChapterNotificationServiceIfNeeded();
        focusCurrentChapter();
    }

    private void appendSectionPlaylistIfNeeded(Video video) {
        if (getPlayer() == null) {
            return;
        }

        if (!video.isSectionPlaylistEnabled(getContext())) {
            // Important fix. Gives priority to playlist or suggestion.
            mNextSectionVideo = null;
            return;
        }

        VideoGroup group = video.getGroup();

        if (group != null) {
            // Make the index consistent with the other sections.
            group.setPosition(-1);
            getPlayer().updateSuggestions(group);

            if (getShortsGroup(video) != null) {
                // A Short goes on with its group without it, which loads the group's next page once (see continueShortsGroup)
                focusAndContinueIfNeeded(group);
            } else {
                focusAndContinueIfNeeded(group, () -> findNextSectionVideoIfNeeded(video));
            }
        }
    }

    private void markAsQueueIfNeeded(Video item) {
        List<Video> afterCurrent = Playlist.instance().getAllAfterCurrent();

        if (afterCurrent != null && afterCurrent.contains(item)) {
            item.fromQueue = true;
        }
    }

    private void focusCurrentChapter() {
        if (getPlayer() == null || !getPlayer().isControlsShown()) {
            return;
        }

        VideoGroup group = getPlayer().getSuggestionsByIndex(0);

        if (group == null || group.isEmpty() || !group.getVideos().get(0).isChapter) {
            return;
        }

        Pair<ChapterItem, Integer> currentChapter = getCurrentChapter();

        if (currentChapter != null) {
            getPlayer().focusSuggestedItem(currentChapter.second);
            getPlayer().setSeekPreviewTitle(currentChapter.first.getTitle());
        }
    }

    private void updateSeekPreviewTitle(long positionMs) {
        if (getPlayer() == null || !getPlayer().isControlsShown()) {
            return;
        }

        Pair<ChapterItem, Integer> currentChapter = getCurrentChapter(positionMs);

        if (currentChapter != null) {
            getPlayer().setSeekPreviewTitle(currentChapter.first.getTitle());
        }
    }

    private List<SeekBarSegment> toSeekBarSegments(List<ChapterItem> chapters) {
        if (chapters == null) {
            return null;
        }

        List<SeekBarSegment> result = new ArrayList<>();
        long markLengthMs = getPlayer().getDurationMs() / 10000;

        for (ChapterItem chapter : chapters) {
            if (chapter.getStartTimeMs() == 0) {
                continue;
            }

            SeekBarSegment seekBarSegment = new SeekBarSegment();
            float startRatio = (float) chapter.getStartTimeMs() / getPlayer().getDurationMs(); // Range: [0, 1]
            float endRatio = (float) (chapter.getStartTimeMs() + markLengthMs) / getPlayer().getDurationMs(); // Range: [0, 1]
            seekBarSegment.startProgress = startRatio;
            seekBarSegment.endProgress = endRatio;
            seekBarSegment.color = ContextCompat.getColor(getContext(), R.color.black);
            result.add(seekBarSegment);
        }

        return result;
    }

    /**
     * Most tiny ui has 8 cards in a row or 24 in grid.
     */
    private void continueGroupIfNeeded(VideoGroup group) {
        if (getPlayer() == null) {
            return;
        }

        if (MediaServiceManager.instance().shouldContinueRowGroup(getContext(), group)) {
            continueGroup(group, getPlayer().isSuggestionsShown());
        }
    }

    private void focusAndContinueIfNeeded(VideoGroup group) {
       focusAndContinueIfNeeded(group, () -> {});
    }

    private void focusAndContinueIfNeeded(VideoGroup group, Runnable onDone) {
        if (getPlayer() == null) {
            return;
        }

        Video video = getVideo();

        if (group == null || group.isEmpty() || video == null || !video.hasVideo()) {
            return;
        }

        int index = group.getVideos().indexOf(video);

        if (index >= 0) { // continuation group starts with zero index
            Log.d(TAG, "Found current video index: %s", index);
            Video found = group.getVideos().get(index);
            if (!found.isMix() || video.isSectionPlaylistEnabled(getContext())) {
                getPlayer().focusSuggestedItem(found);
            }
            mFocusCount = 0; // Stop the continuation loop
            onDone.run();
        } else if (mFocusCount > MAX_PLAYLIST_CONTINUATIONS || !video.hasPlaylist()) {
            // Stop the continuation loop. Maybe the video isn't there.
            mFocusCount = 0;
            onDone.run();
        } else {
            // load more and repeat. Each page is a /next: the report tells how long before each /next the last walk was.
            NextRequests.onPlaylistWalkPage(mFocusCount == 0);
            continueGroup(group, newGroup -> focusAndContinueIfNeeded(newGroup, onDone), getPlayer().isSuggestionsShown());
            mFocusCount++;
        }
    }

    private void findNextSectionVideoIfNeeded(Video video) {
        //if (getPlayerData().getPlaybackMode() == PlayerConstants.PLAYBACK_MODE_SHUFFLE) {
        //    findRandomSectionVideo(video);
        //} else {
        //    findNextSectionVideo(video);
        //}

        findNextSectionVideo(video);
    }

    private void findRandomSectionVideo(Video video) {
        if (getPlayer() == null) {
            return;
        }

        mNextSectionVideo = null;

        VideoGroup group = video.getGroup();

        if (group == null || group.isEmpty()) {
            return;
        }

        int currentIdx = group.indexOf(video);

        int nextIdx = Utils.getRandomIndex(currentIdx, group.getSize());

        mNextSectionVideo = group.get(nextIdx);
        showNextTitle(mNextSectionVideo);
    }

    private void findNextSectionVideo(Video video) {
        if (getPlayer() == null) {
            return;
        }

        mNextSectionVideo = null;

        VideoGroup group = video.getGroup();

        if (group == null || group.isEmpty()) {
            return;
        }

        List<Video> videos = group.getVideos();
        boolean found = false;

        for (Video current : videos) {
            if (found && current.hasVideo() && !current.isUpcoming && !isSameVideo(current.videoId, video)) {
                mNextRetryCount = 0;
                mNextSectionVideo = current;
                showNextTitle(mNextSectionVideo);
                return;
            }

            if (current.equals(video)) {
                found = true;
            }
        }

        if (mNextRetryCount > 0) {
            mNextRetryCount = 0;
        } else {
            continueGroup(group, continuation -> findNextSectionVideoIfNeeded(video), getPlayer().isSuggestionsShown());
            mNextRetryCount++;
        }
    }

    private void showChapterDialog(ChapterItem chapter) {
        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());

        if (dialogPresenter.isDialogShown() && dialogPresenter.getId() != CHAPTER_NOTIFICATION_Id) {
            // Another dialog is opened. Don't distract a user.
            return;
        }

        if (dialogPresenter.isDialogShown() && getPlayer() != null && !getPlayer().isPlaying()) {
            return;
        }

        dialogPresenter.closeDialog(); // remove previous dialog

        if (chapter == null || getPlayer() == null || getPlayer().isOverlayShown() || getPlayer().isInPIPMode() ||
                Utils.isScreenOff(getContext())) {
            return;
        }

        OptionItem acceptOption = UiOptionItem.from(
                chapter.getTitle(),
                option -> {
                    // return to previous dialog or close if no other dialogs in stack
                    dialogPresenter.closeDialog();
                    onNextChapter();
                }
        );

        dialogPresenter.appendSingleButton(acceptOption);

        dialogPresenter.enableTransparent(true);
        dialogPresenter.enableOverlay(true);
        dialogPresenter.enableExpandable(false);
        dialogPresenter.setId(CHAPTER_NOTIFICATION_Id);
        dialogPresenter.showDialog();
    }

    private ChapterItem getNextChapter() {
        if (getPlayer() == null || mChapters == null) {
            return null;
        }

        long positionMs = getPlayer().getPositionMs();
        for (ChapterItem chapter : mChapters) {
            if (chapter.getStartTimeMs() > (positionMs + 3_000)) {
                return chapter;
            }
        }

        return null;
    }

    private Pair<ChapterItem, Integer> getCurrentChapter() {
        if (getPlayer() == null || mChapters == null) {
            return null;
        }

        return getCurrentChapter(getPlayer().getPositionMs());
    }

    private Pair<ChapterItem, Integer> getCurrentChapter(long positionMs) {
        if (mChapters == null) {
            return null;
        }

        ChapterItem currentChapter = null;
        int idx = -1;

        for (ChapterItem chapter : mChapters) {
            if (chapter.getStartTimeMs() > (positionMs + 3_000)) {
                break;
            }
            currentChapter = chapter;
            idx++;
        }

        return currentChapter != null ? new Pair<>(currentChapter, idx) : null;
    }

    private void callListener(MediaItemMetadata mediaItemMetadata) {
        if (mediaItemMetadata != null) {
            getMainController().onMetadata(mediaItemMetadata);
        }
    }

    private void disposeActions() {
        RxHelper.disposeActions(mActions);
        RxHelper.disposeActions(mNextTitleAction);
        Utils.removeCallbacks(mRetryMetadata);
        mIsMetadataRetryDue = false;

        // Dropped: asked again when the next video waits for it (see requestMetadata)
        if (mIsMetadataLoading) {
            mIsMetadataLoading = false;
            Plays.onMetadataDone(mMetadataVideoId, Plays.METADATA_CANCELLED, null);
        }

        mChapters = null;
        mIsAutoChaptersHidden = false;
        mNextSectionVideo = null;
        mSuggestions = null;
        if (mBrowseProcessor != null) {
            mBrowseProcessor.dispose();
        }
    }

    private void appendDislikes(Video video) {
        if (video == null) {
            return;
        }

        if (!getPlayerTweaksData().isLikesCounterEnabled()) {
            video.likeCount = null;
            video.dislikeCount = null;
            getPlayer().setVideo(video);
            return;
        }

        Observable<DislikeData> dislikeDataObserve = mMediaItemService.getDislikeDataObserve(video.videoId);

        Disposable dislikeAction = dislikeDataObserve.subscribe(
                dislikeData -> {
                    video.sync(dislikeData);
                    getPlayer().setVideo(video);
                },
                error -> Log.e(TAG, "Dislike not working...")
        );

        mActions.add(dislikeAction);
    }
}
