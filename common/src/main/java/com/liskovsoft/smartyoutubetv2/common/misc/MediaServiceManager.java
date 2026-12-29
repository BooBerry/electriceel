package com.liskovsoft.smartyoutubetv2.common.misc;

import com.liskovsoft.smartyoutubetv2.common.prefs.HomeScreenPlaylistsData;
import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.NotificationsService;
import com.liskovsoft.mediaserviceinterfaces.SignInService;
import android.os.SystemClock;

import com.liskovsoft.mediaserviceinterfaces.SignInService.OnAccountChange;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.mediaserviceinterfaces.data.NotificationState;
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelUploadsPresenter;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.utils.LoadingManager;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import io.reactivex.Observable;
import io.reactivex.Scheduler;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.disposables.Disposable;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

public class MediaServiceManager implements OnAccountChange {
    public static final int RESET_POSITION_SEC = 3; // the least the player tells (see VideoStateController.updateHistory)
    private static final String TAG = MediaServiceManager.class.getSimpleName();
    private static final long WARM_UP_AGAIN_MS = 10 * 60 * 1_000;
    private static MediaServiceManager sInstance;
    private final MediaItemService mItemService;
    private final ContentService mContentService;
    private final SignInService mSignInService;
    private final NotificationsService mNotificationsService;
    private Disposable mMetadataAction;
    private Disposable mUploadsAction;
    private Disposable mRowsAction;
    private Disposable mSubscribedChannelsAction;
    private Disposable mFormatInfoAction;
    private Disposable mPlaylistGroupAction;
    private Disposable mPlaylistInfosAction;
    private Disposable mHistoryAction;
    /**
     * Waits for the watch position being sent (see runAfterHistoryUpdate)
     */
    private Runnable mAfterHistoryUpdate;
    private final Runnable mHistoryUpdateEnded = () -> runAfterHistoryUpdate();
    /**
     * Sent once the one being sent is, by the video's id, the last one of each. Only while a reset is sent or waits.
     */
    private final Map<String, HistoryWrite> mHistoryWaiting = new LinkedHashMap<>();
    private boolean mIsHistoryReset;
    private long mHistoryWaitEndMs;
    /**
     * The longest wait for it: a slow network doesn't hold up what waits
     */
    private static final long HISTORY_UPDATE_TIMEOUT_MS = 1_500;
    /**
     * Of all the positions waiting (see mHistoryWaiting)
     */
    private static final long HISTORY_UPDATES_TIMEOUT_MS = 4_000;
    private static final int MIN_GRID_GROUP_SIZE = 13;
    private static final int MIN_ROW_GROUP_SIZE = 5;
    private static final int MIN_SCALED_GRID_GROUP_SIZE = 35;
    private static final int MIN_SCALED_ROW_GROUP_SIZE = 10;
    private final GroupFiller mGroupFiller = new GroupFiller();
    private final List<AccountChangeListener> mAccountListeners = new CopyOnWriteArrayList<>();
    private boolean mIsPlaybackWarmedUp;
    /**
     * By the first section's load, before its videos were shown (see #warmUpPlaybackOnLoad)
     */
    private boolean mIsPlaybackWarmUpStarted;
    private long mWarmUpTimeMs;

    public interface OnMetadata {
        void onMetadata(MediaItemMetadata metadata);
    }

    public interface OnMediaGroup {
        void onMediaGroup(MediaGroup group);
    }

    public interface OnMediaGroupList {
        void onMediaGroupList(List<MediaGroup> groupList);
    }

    public interface OnFormatInfo {
        void onFormatInfo(MediaItemFormatInfo formatInfo);
    }

    public interface OnAccountList {
        void onAccountList(List<Account> accountList);
    }

    public interface OnPlaylistInfos {
        void onPlaylistInfos(List<PlaylistInfo> playlistInfos);
    }

    public interface AccountChangeListener {
        void onAccountChanged(Account account);
    }

    public interface OnError {
        void onError(Throwable error);
    }

    public interface OnComplete {
        void onComplete();
    }

    private MediaServiceManager() {
        ServiceManager service = YouTubeServiceManager.instance();
        mItemService = service.getMediaItemService();
        mContentService = service.getContentService();
        mSignInService = service.getSignInService();
        mNotificationsService = service.getNotificationsService();

        mSignInService.addOnAccountChange(this);
    }

    public static MediaServiceManager instance() {
        if (sInstance == null) {
            sInstance = new MediaServiceManager();
        }

        return sInstance;
    }

    public void loadMetadata(MediaItem mediaItem, OnMetadata onMetadata) {
        loadMetadata(mediaItem, onMetadata, null, null);
    }

    /**
     * NOTE: Load suggestions from MediaItem isn't robust. Because playlistId may be initialized from RemoteControlManager.
     */
    public void loadMetadata(MediaItem mediaItem, OnMetadata onMetadata, OnError onError, OnComplete onComplete) {
        loadMetadata(Video.from(mediaItem), onMetadata, onError, onComplete);
    }

    public void loadMetadata(Video video, OnMetadata onMetadata) {
        loadMetadata(video, onMetadata, null, null);
    }

    public void loadMetadata(Video video, OnMetadata onMetadata, OnError onError, OnComplete onComplete) {
        if (video == null) {
            return;
        }

        RxHelper.disposeActions(mMetadataAction);

        Observable<MediaItemMetadata> observable;

        // NOTE: Load suggestions from mediaItem isn't robust. Because playlistId may be initialized from RemoteControlManager.
        // Video might be loaded from Channels section (has playlistParams)
        if (video.mediaItem != null) {
            // Use additional data like playlist id
            observable = mItemService.getMetadataObserve(video.mediaItem);
        } else {
            // Simply load
            observable = mItemService.getMetadataObserve(video.videoId, video.getPlaylistId(), video.playlistIndex, video.playlistParams);
        }

        mMetadataAction = observable
                .subscribe(
                        metadata -> {
                            Context context = GlobalPreferences.context();

                            // The video's own data says whether YouTube labels it as made with AI
                            if (context != null) {
                                AiLabelManager.instance(context).onMetadata(metadata);
                            }

                            onMetadata.onMetadata(metadata);
                        },
                        error -> {
                            Log.e(TAG, "loadMetadata error: %s", error.getMessage());
                            if (onError != null) {
                                onError.onError(error);
                            }
                        },
                        () -> {
                            if (onComplete != null) {
                                onComplete.onComplete();
                            }
                        }
                );
    }

    public void loadChannelUploads(Video item, OnMediaGroup onMediaGroup) {
        if (item == null) {
            return;
        }

        loadChannelUploads(item.mediaItem, onMediaGroup);
    }

    public void loadChannelUploads(MediaItem item, OnMediaGroup onMediaGroup) {
        if (item == null) {
            return;
        }

        RxHelper.disposeActions(mUploadsAction);

        Observable<MediaGroup> observable = mContentService.getGroupObserve(item);

        mUploadsAction = observable
                .subscribe(
                        onMediaGroup::onMediaGroup,
                        error -> {
                            onMediaGroup.onMediaGroup(null);
                            Log.e(TAG, "loadChannelUploads error: %s", error.getMessage());
                        }
                );
    }

    public void loadSubscribedChannels(OnMediaGroup onMediaGroup) {
        RxHelper.disposeActions(mSubscribedChannelsAction);

        Observable<MediaGroup> observable = mContentService.getSubscribedChannelsByNewContentObserve();

        mSubscribedChannelsAction = observable
                .subscribe(
                        onMediaGroup::onMediaGroup,
                        error -> Log.e(TAG, "loadSubscribedChannels error: %s", error.getMessage())
                );
    }

    /**
     * @param isShown the rows are shown (see loadChannelPresenter): the page of a playlist with the Videos/Shorts toggle tells its shorts,
     *                which waits for YouTube's answers (see ContentService.markShortsObserve). Not for a look-up of the playlist's id.
     * @param lateLookups what AiSList still looks up for the rows (see HiddenVideoResolver.resolveGroups)
     */
    private void loadChannelRows(Video item, OnMediaGroupList onMediaGroupList, OnError onError, OnComplete onComplete, boolean isShown,
                                 CompositeDisposable lateLookups) {
        if (item == null) {
            return;
        }

        RxHelper.disposeActions(mRowsAction);

        Observable<List<MediaGroup>> channel = item.mediaItem != null ?
                mContentService.getChannelObserve(item.mediaItem) : mContentService.getChannelObserve(item.channelId);
        // A playlist opened as a channel, e.g. a card of the Playlists section
        Observable<List<MediaGroup>> observable = PlaylistOrderKeeper.beforeLoad(GlobalPreferences.context(), item.findPlaylistId(), channel);

        // A playlist with the Videos/Shorts toggle: its page tells its shorts as its next pages do (see ChannelUploadsPresenter.markShorts)
        if (isShown && PlaylistSearch.getSearchablePlaylistId(item) != null) {
            observable = observable.concatMap(groups -> groups.isEmpty() || groups.get(0) == null ? Observable.just(groups) :
                    mContentService.markShortsObserve(groups.get(0)).map(marked -> groups));
        }

        // The rows are built without sidebar section (see ChannelPresenter, ChannelUploadsPresenter)
        Observable<List<MediaGroup>> resolved = isShown ?
                HiddenVideoResolver.resolveGroups(GlobalPreferences.context(), observable, null, lateLookups) :
                HiddenVideoResolver.resolveGroupsWithoutTitles(GlobalPreferences.context(), observable, null, lateLookups, null);

        mRowsAction = resolved
                .subscribe(
                        onMediaGroupList::onMediaGroupList,
                        error -> {
                            Log.e(TAG, "loadChannelRows error: %s", error.getMessage());
                            if (onError != null) {
                                onError.onError(error);
                            }
                        },
                        () -> {
                            if (onComplete != null) {
                                onComplete.onComplete();
                            }
                        }
                );
    }

    public void loadChannelPlaylist(Video item, OnMediaGroup callback) {
        CompositeDisposable lateLookups = new CompositeDisposable();

        loadChannelRows(
                item,
                mediaGroupList -> {
                    // Its cards aren't shown
                    lateLookups.dispose();
                    callback.onMediaGroup(mediaGroupList.get(0));
                },
                null,
                null,
                false,
                lateLookups
        );
    }

    /**
     * Once per run and account, when the first section begins to load: what the formats of the run's first video wait for is got ready
     * meanwhile (see ServiceManager#warmUpPlayback), not once its videos are shown. On a slow device (a Realtek box) a new player's
     * load ran longer than the section's, and a video opened meanwhile was given up 15 s in. The videos shown then check the languages
     * that subtitles translate to (see #warmUpPlaybackIfNeeded).
     */
    public void warmUpPlaybackOnLoad() {
        if (mIsPlaybackWarmUpStarted || mIsPlaybackWarmedUp) {
            return;
        }

        mIsPlaybackWarmUpStarted = true;
        mWarmUpTimeMs = SystemClock.elapsedRealtime();
        YouTubeServiceManager.instance().warmUpPlayback(null);
    }

    /**
     * Once per run and account, as a link opens a video (see SplashPresenter): the warm-up starts as the link comes, not once the player
     * screen's fetch waits for it. A link that opens the app cold has no section load before it to start one (see warmUpPlaybackOnLoad).
     * 27P3799C: five cold links of 11-35 s on a 1.4 GB TV, "Warm-up: none ran before it", each start waiting 4.0-9.0 s for the TV poToken
     * made at the click, behind a player screen that took up to 5 s to come.
     */
    public void warmUpPlaybackForLink(String videoId) {
        if (mIsPlaybackWarmUpStarted || mIsPlaybackWarmedUp) {
            return;
        }

        mIsPlaybackWarmUpStarted = true;
        mWarmUpTimeMs = SystemClock.elapsedRealtime();
        YouTubeServiceManager.instance().warmUpPlayback(videoId);
    }

    /**
     * Once per run and account, when the first videos are shown: the first one opened needn't wait for what the formats of the run's first
     * video wait for (see ServiceManager#warmUpPlayback). With the one started by the section's load still running, only the video's
     * subtitle languages are checked.
     */
    public void warmUpPlaybackIfNeeded(VideoGroup group) {
        if (mIsPlaybackWarmedUp || group == null || group.isEmpty()) {
            return;
        }

        // For the languages that subtitles translate to: a live stream may have none
        Video video = Helpers.findFirst(group.getVideos(), item -> item.videoId != null && !item.isLive && !item.isUpcoming);

        if (video == null) {
            return;
        }

        mIsPlaybackWarmedUp = true;
        mWarmUpTimeMs = SystemClock.elapsedRealtime();
        YouTubeServiceManager.instance().warmUpPlayback(video.videoId);
    }

    /**
     * Back after a long time (the poToken lives some hours, and is only made again by a fetch; the player's data is refreshed by a
     * fetch too): the next video needn't wait for them. As the browse screen or the player comes back (YBVDMEDF 15:36:02: a video opened
     * after 41 h waited 1.6 s for its TV poToken, made at the click). Not sooner than WARM_UP_AGAIN_MS after the last time: it may fail again, and the
     * poToken's runs on the main thread mostly. At once when the last one didn't even try, the app being in the background then: FY4E2RGY
     * signed in with another app in front, both warm-ups after it made no poToken, and the click 5 min later waited 2.5 s for one.
     */
    public void warmUpPlaybackIfExpired() {
        long nowMs = SystemClock.elapsedRealtime();
        ServiceManager service = YouTubeServiceManager.instance();

        boolean isTooSoon = nowMs - mWarmUpTimeMs < WARM_UP_AGAIN_MS && !service.isPoTokenRefusedInBackground();

        if (!mIsPlaybackWarmedUp && !mIsPlaybackWarmUpStarted || isTooSoon
                || !service.isPoTokenToMake() && !service.isPlayerDataToRefresh()) {
            // No warm-up now: one that expires soon (or BotGuard's cooldown is up) is made again in the background, as after a fetch (see
            // ServiceManager#refreshPoTokenIfDue), not by the next video's fetch. Not with a warm-up, which makes one itself.
            service.refreshPoTokenIfDue();
            return;
        }

        mWarmUpTimeMs = nowMs;
        YouTubeServiceManager.instance().warmUpPlayback(null);
    }

    /**
     * The formats of a video to play. In Child mode they're fetched without the account, so a video only a signed in adult may watch
     * (18+) isn't played (see ServiceManager#allowRestrictedVideos).
     */
    public static Observable<MediaItemFormatInfo> getFormatInfoObserve(String videoId) {
        ServiceManager service = YouTubeServiceManager.instance();
        Context context = GlobalPreferences.context();

        service.allowRestrictedVideos(context == null || !GeneralData.instance(context).isChildModeEnabled());

        return service.getMediaItemService().getFormatInfoObserve(videoId);
    }

    /**
     * As {@link #getFormatInfoObserve}, for the video the player opens: fetched on a thread of its own, not after the tasks queued in
     * the pool (see RxHelper#fromCallableNow). Disposed, the fetch gives up once it gets the lock, not fetching (see FormatInfoWrapper).
     */
    public static Observable<MediaItemFormatInfo> getFormatInfoObserveNow(String videoId) {
        return getFormatInfoObserveNow(videoId, AndroidSchedulers.mainThread());
    }

    /**
     * @param deliverOn where they're given, null: on the fetch's thread (see RxHelper#fromCallableNow(Callable, Scheduler))
     */
    public static Observable<MediaItemFormatInfo> getFormatInfoObserveNow(String videoId, @Nullable Scheduler deliverOn) {
        return getFormatInfoObserveNow(videoId, deliverOn, null);
    }

    /**
     * @param trigger why it's fetched, e.g. "load", "streams refresh": told by the fetch to another that waits for its lock (see
     *                YouTubeServiceManager#setFormatFetchTrigger). Null for none told.
     */
    public static Observable<MediaItemFormatInfo> getFormatInfoObserveNow(String videoId, @Nullable Scheduler deliverOn,
                                                                          @Nullable String trigger) {
        ServiceManager service = YouTubeServiceManager.instance();
        Context context = GlobalPreferences.context();

        service.allowRestrictedVideos(context == null || !GeneralData.instance(context).isChildModeEnabled());
        MediaItemService itemService = service.getMediaItemService();

        return RxHelper.fromCallableNow(() -> {
            // A long queue says whether it waited for its thread or on it (see VideoStarts#getQueueDetail)
            VideoStarts.onFetchRunning(videoId);
            YouTubeServiceManager.instance().setFormatFetchTrigger(videoId, trigger);
            return itemService.getFormatInfo(videoId);
        }, deliverOn);
    }

    /**
     * Why the next fetch of the video's formats is made, when it's fetched by another way than #getFormatInfoObserveNow (see
     * YouTubeServiceManager#setFormatFetchTrigger)
     */
    public static void setFormatFetchTrigger(String videoId, String trigger) {
        YouTubeServiceManager.instance().setFormatFetchTrigger(videoId, trigger);
    }

    public void loadFormatInfo(Video item, OnFormatInfo onFormatInfo) {
        if (item == null) {
            return;
        }

        RxHelper.disposeActions(mFormatInfoAction);

        Observable<MediaItemFormatInfo> observable = getFormatInfoObserve(item.videoId);

        mFormatInfoAction = observable
                .subscribe(
                        onFormatInfo::onFormatInfo,
                        error -> Log.e(TAG, "loadFormatInfo error: %s", error.getMessage())
                );
    }

    public void loadPlaylists(Video item, OnMediaGroup onPlaylistGroup) {
        if (item == null) {
            return;
        }

        RxHelper.disposeActions(mPlaylistGroupAction);

        Observable<MediaGroup> observable = mContentService.getPlaylistsObserve();

        mPlaylistGroupAction = observable
                .subscribe(
                        onPlaylistGroup::onMediaGroup,
                        error -> Log.e(TAG, "loadPlaylists error: %s", error.getMessage())
                );
    }

    public void getPlaylistInfos(OnPlaylistInfos onPlaylistInfos) {
        RxHelper.disposeActions(mPlaylistInfosAction);

        Observable<List<PlaylistInfo>> observable = mItemService.getPlaylistsInfoObserve(null);

        mPlaylistInfosAction = observable
                .subscribe(
                        onPlaylistInfos::onPlaylistInfos,
                        error -> Log.e(TAG, "getPlaylistInfos error: %s", error.getMessage())
                );
    }

    public void loadAccounts(OnAccountList onAccountList) {
        onAccountList.onAccountList(mSignInService.getAccounts());
    }

    public void authCheck(Runnable onSuccess, Runnable onError) {
        if (onSuccess == null && onError == null) {
            return;
        }

        if (mSignInService.isSigned()) {
            if (onSuccess != null) {
                onSuccess.run();
            }
        } else {
            if (onError != null) {
                onError.run();
            }
        }
    }

    public void disposeActions() {
        RxHelper.disposeActions(mMetadataAction, mUploadsAction, mRowsAction, mSubscribedChannelsAction);
    }

    /**
     * Most tiny ui has 8 cards in a row or 24 in grid.
     */
    public boolean shouldContinueGridGroup(Context context, VideoGroup group) {
        return shouldContinueTheGroup(context, group, true);
    }

    public boolean shouldContinueRowGroup(Context context, VideoGroup group) {
        return shouldContinueTheGroup(context, group,false);
    }

    /**
     * Most tiny ui has 8 cards in a row or 24 in grid.
     */
    public boolean shouldContinueTheGroup(Context context, VideoGroup group, boolean isGrid) {
        return mGroupFiller.shouldContinue(group, getMinGroupSize(context, isGrid));
    }

    /**
     * As shouldContinueTheGroup, for a grid the user took cards out of (see GroupFiller.restart)
     */
    public boolean shouldRefillGridGroup(Context context, VideoGroup group) {
        mGroupFiller.restart(group);

        return shouldContinueGridGroup(context, group);
    }

    /**
     * Emits the rows once the short ones have their next pages, so they are shown complete
     */
    public Observable<List<VideoGroup>> fillRowGroups(Context context, List<VideoGroup> groups, GroupFiller.Continuation continuation) {
        return mGroupFiller.fill(groups, getMinGroupSize(context, false), continuation);
    }

    private static int getMinGroupSize(Context context, boolean isGrid) {
        MainUIData mainUIData = MainUIData.instance(context);

        boolean isScaledUIEnabled = mainUIData.getUIScale() < 0.8f || mainUIData.getVideoGridScale() < 0.8f;

        if (isScaledUIEnabled) {
            return isGrid ? MIN_SCALED_GRID_GROUP_SIZE : MIN_SCALED_ROW_GROUP_SIZE;
        }

        return isGrid ? MIN_GRID_GROUP_SIZE : MIN_ROW_GROUP_SIZE;
    }

    /**
     * The only place the account's history is resumed or paused: when the user picks it, never on launch or an account switch
     */
    public void applyHistoryState(Context context, int historyState) {
        GeneralData generalData = GeneralData.instance(context);
        generalData.setHistoryState(historyState);

        if (generalData.isHistoryPaused()) {
            mHistoryWaiting.clear(); // FIX (fork): not sent anymore, whatever is picked before their turn
        }

        if (historyState == GeneralData.HISTORY_ENABLED || historyState == GeneralData.HISTORY_PAUSED) {
            RxHelper.runAsyncUser(() -> mContentService.enableHistory(historyState == GeneralData.HISTORY_ENABLED));
        }
    }

    public void clearHistory(Context context, Runnable onFinish) {
        RxHelper.runAsyncUser(mContentService::clearHistory, onFinish);
        VideoStateService.instance(context).clear(); // even for the logged users this needed too
        HomeScreenProgress.remove(context, null);
    }

    public void clearSearchHistory() {
        RxHelper.runAsyncUser(mContentService::clearSearchHistory);
    }

    public void removeSearchTag(String tag) {
        RxHelper.runAsyncUser(() -> mContentService.removeSearchTag(tag));
    }

    public void updateHistory(Video video, long positionMs) {
        if (video == null) {
            return;
        }

        HistoryWrite write = new HistoryWrite(video.mediaItem, video.videoId, positionMs / 1_000f, false, null, getHistoryAccountId());

        if (!RxHelper.isAnyActionRunning(mHistoryAction)) {
            sendHistory(write);
        } else if (mIsHistoryReset || !mHistoryWaiting.isEmpty()) {
            // FIX (fork): not dropped for a reset (see resetHistoryPosition): after it, or instead of the video's own still waiting
            addHistoryWaiting(write);
        }
    }

    private void addHistoryWaiting(HistoryWrite write) {
        mHistoryWaiting.remove(write.videoId); // last in the order
        mHistoryWaiting.put(write.videoId, write);
    }

    private void sendHistory(HistoryWrite write) {
        mIsHistoryReset = write.isReset;

        Observable<Void> historyObservable;

        if (write.mediaItem != null) {
            historyObservable = mItemService.updateHistoryPositionObserve(write.mediaItem, write.positionSec);
        } else { // video launched form ATV channels, or a reset
            historyObservable = mItemService.updateHistoryPositionObserve(write.videoId, write.positionSec);
        }

        mHistoryAction = RxHelper.execute(historyObservable, error -> {
            if (write.isReset) {
                write.onError.onError(error);
            } else {
                setHistoryBroken(true);
            }

            onHistoryUpdateEnded();
        }, () -> {
            if (!write.isReset) {
                setHistoryBroken(false);
            }

            onHistoryUpdateEnded();
        });
    }

    private String getHistoryAccountId() {
        return HomeScreenPlaylistsData.getAccountId(getSelectedAccount());
    }

    /**
     * Once the watch position being sent is, at once when none is: it's sent as the account selected by then
     */
    public void runAfterHistoryUpdate(Runnable action) {
        if (!RxHelper.isAnyActionRunning(mHistoryAction)) {
            action.run();
            return;
        }

        mAfterHistoryUpdate = action;
        mHistoryWaitEndMs = SystemClock.uptimeMillis() + HISTORY_UPDATES_TIMEOUT_MS;
        Utils.postDelayed(mHistoryUpdateEnded, HISTORY_UPDATE_TIMEOUT_MS);
    }

    private void onHistoryUpdateEnded() {
        // FIX (fork): paused since they were told, e.g. by the storage sync. What tells one has the settings already: no context needed.
        if (!mHistoryWaiting.isEmpty() && GeneralData.instance(null).isHistoryPaused()) {
            mHistoryWaiting.clear();
        }

        Iterator<HistoryWrite> waiting = mHistoryWaiting.values().iterator();
        String accountId = getHistoryAccountId();

        while (waiting.hasNext()) {
            HistoryWrite write = waiting.next();
            waiting.remove();

            // It would be sent as the account selected since: not its history
            if (Helpers.equals(write.accountId, accountId)) {
                if (mAfterHistoryUpdate != null) { // waited for too, as long, but no longer than all of them may take
                    long leftMs = mHistoryWaitEndMs - SystemClock.uptimeMillis();
                    Utils.postDelayed(mHistoryUpdateEnded, Math.max(0, Math.min(leftMs, HISTORY_UPDATE_TIMEOUT_MS)));
                }

                sendHistory(write);
                return;
            }
        }

        runAfterHistoryUpdate();
    }

    private void runAfterHistoryUpdate() {
        Utils.removeCallbacks(mHistoryUpdateEnded);
        Runnable action = mAfterHistoryUpdate;
        mAfterHistoryUpdate = null;

        if (action != null) {
            action.run();
        }
    }

    /**
     * The video as only just started in the account's history, where it stays (see VideoMenuPresenter.resetProgress). Not at 0: YouTube
     * takes that as fully watched. Nothing is sent signed out or with history paused. FIX (fork): not dropped while another position is
     * sent, nor sent along with it (the older one could be the last to arrive), but after it.
     */
    public void resetHistoryPosition(Context context, Video video, OnError onError) {
        if (video == null || !mSignInService.isSigned() || GeneralData.instance(context).isHistoryPaused()) {
            return;
        }

        HistoryWrite write = new HistoryWrite(null, video.videoId, RESET_POSITION_SEC, true, onError, getHistoryAccountId());

        if (RxHelper.isAnyActionRunning(mHistoryAction)) {
            addHistoryWaiting(write);
        } else {
            sendHistory(write);
        }
    }

    public void hideNotification(Video item) {
        if (item != null && item.belongsToNotifications()) {
            RxHelper.execute(mNotificationsService.hideNotificationObserve(item.mediaItem));
        }
    }

    public void setNotificationState(NotificationState state, OnError onError) {
        RxHelper.execute(mNotificationsService.setNotificationStateObserve(state), onError::onError);
    }

    public void addToWatchLaterPlaylist(Video video) {
        addRemoveFromWatchLaterPlaylist(video, true, error -> {});
    }

    /**
     * YouTube removes the watched videos from Watch later, the ones it picks: every one with any of it watched
     */
    public void removeWatchedFromWatchLater(Context context, Runnable onSuccess, OnError onError) {
        RxHelper.execute(mItemService.removeWatchedFromWatchLaterObserve(), error -> {
            // YouTube might have removed them all the same, e.g. from a long list after the request timed out
            WatchLaterManager.instance(context).reload();
            onError.onError(error);
        }, () -> {
            WatchLaterManager.instance(context).reload();
            onSuccess.run();
        });
    }

    /**
     * @param onError the playlists or the edit failed (also logged)
     */
    public void addRemoveFromWatchLaterPlaylist(Video video, boolean isAdd, OnError onError) {
        if (video == null || !mSignInService.isSigned()) {
            return;
        }

        Disposable playlistsInfoAction = mItemService.getPlaylistsInfoObserve(video.videoId)
                .subscribe(
                        videoPlaylistInfos -> {
                            // The playlists are by title, so Watch later isn't the first one
                            PlaylistInfo watchLater = Helpers.findFirst(videoPlaylistInfos,
                                    info -> WatchLaterManager.WATCH_LATER_PLAYLIST_ID.equals(info.getPlaylistId()));

                            if (watchLater == null) {
                                Log.e(TAG, "Edit Watch later error: no Watch later");
                                return;
                            }

                            // BUG: YT not marked Watch later as selected
                            //if (watchLater.isSelected() == isAdd) {
                            //    return;
                            //}

                            Observable<Void> editObserve = isAdd ? mItemService.addToPlaylistObserve(watchLater.getPlaylistId(), video.videoId)
                                   : mItemService.removeFromPlaylistObserve(watchLater.getPlaylistId(), video.videoId);

                            RxHelper.execute(editObserve,
                                    error -> {
                                        Log.e(TAG, "Edit Watch later error: %s", error.getMessage());
                                        onError.onError(error);
                                    },
                                    () -> {
                                        WatchLaterManager.onPlaylistEdited(GlobalPreferences.context(), watchLater.getPlaylistId(), video, isAdd);
                                        PlaylistOrderKeeper.onPlaylistEdited(GlobalPreferences.context(), watchLater.getPlaylistId(), isAdd);
                                    });
                        },
                        error -> {
                            Log.e(TAG, "Get playlists error: %s", error.getMessage());
                            onError.onError(error);
                        }
                );
    }

    public void addAccountListener(AccountChangeListener listener) {
        if (!mAccountListeners.contains(listener)) {
            if (listener instanceof AccountsData ||
                listener instanceof AppPrefs) {
                mAccountListeners.add(0, listener); // data classes should be called before regular listeners
            } else {
                mAccountListeners.add(listener);
            }
        }
    }

    public void removeAccountListener(AccountChangeListener listener) {
        mAccountListeners.remove(listener);
    }

    public Account getSelectedAccount() {
        return mSignInService.getSelectedAccount();
    }

    public List<Account> getAccounts() {
        return mSignInService.getAccounts();
    }

    public String printAccountDebugInfo() {
        return mSignInService.printDebugInfo();
    }

    @Override
    public void onAccountChanged(Account account) {
        // Its poToken was reset with the account: made again when the account's videos are shown, not by the first one opened
        resetPlaybackWarmUp();

        for (AccountChangeListener listener : mAccountListeners) {
            listener.onAccountChanged(account);
        }
    }

    /**
     * The caches were cleared (see ViewManager#clearCaches), the poToken and the player's data with them: the warm-up runs again when
     * the sections load, not by the first video opened. Left and opened again in the same process, two starts made their poToken
     * themselves (EENAQFZF: 1419 ms of 3058, 961 ms of 2169), the warm-up held back by its last run minutes before (see
     * #warmUpPlaybackIfExpired).
     */
    public void onCachesCleared() {
        resetPlaybackWarmUp();
    }

    private void resetPlaybackWarmUp() {
        mIsPlaybackWarmedUp = false;
        mIsPlaybackWarmUpStarted = false;
    }

    /**
     * Selecting right presenter for the channel.<br/>
     * Channels could be of two types: regular (usr channel) and playlist channel (contains single row, try search: 'Mon mix')
     */
    public static void chooseChannelPresenter(Context context, Video item) {
        if (item.hasVideo() || item.hasReloadPageKey()) { // a channel item from Channels section
            ChannelPresenter.instance(context).openChannel(item);
            return;
        }

        // Child mode keeps to the subscribed channels
        ChildModeManager.instance(context).checkChannel(context, item.channelId, () -> loadChannelPresenter(context, item));
    }

    private static void loadChannelPresenter(Context context, Video item) {
        LoadingManager.showLoading(context, true);

        AtomicInteger atomicIndex = new AtomicInteger(-1);
        CompositeDisposable lateLookups = new CompositeDisposable();

        MediaServiceManager.instance().loadChannelRows(item, groups -> {
            LoadingManager.showLoading(context, false);

            if (groups == null || groups.isEmpty()) {
                return;
            }

            MediaGroup firstGroup = groups.get(0);
            int type = firstGroup.getType();

            if (type == MediaGroup.TYPE_CHANNEL_UPLOADS) {
                if (atomicIndex.incrementAndGet() == 0) {
                    ChannelUploadsPresenter.instance(context).clear();
                    ChannelUploadsPresenter.instance(context).setChannel(item);
                    ChannelUploadsPresenter.instance(context).addLateLookups(lateLookups);
                }
                ChannelUploadsPresenter.instance(context).updateLater(firstGroup);
            } else if (type == MediaGroup.TYPE_CHANNEL) {
                if (atomicIndex.incrementAndGet() == 0) {
                    ChannelPresenter.instance(context).clear();
                    ChannelPresenter.instance(context).setChannel(item);
                    ChannelPresenter.instance(context).addLateLookups(lateLookups);
                }
                ChannelPresenter.instance(context).updateRowsLater(groups);
            } else {
                MessageHelpers.showMessage(context, "Unknown type of channel");
            }
        }, error -> LoadingManager.showLoading(context, false), () -> LoadingManager.showLoading(context, false), true, lateLookups);
    }

    private void setHistoryBroken(boolean isBroken) {
        VideoStateService stateService = VideoStateService.instance(null);

        if (stateService != null) {
            stateService.setHistoryBroken(isBroken);
        }
    }

    /**
     * A video's position for the account's history (see updateHistory, resetHistoryPosition)
     */
    private static final class HistoryWrite {
        @Nullable
        final MediaItem mediaItem;
        final String videoId;
        final float positionSec;
        final boolean isReset;
        @Nullable
        final OnError onError;
        final String accountId;

        HistoryWrite(@Nullable MediaItem mediaItem, String videoId, float positionSec, boolean isReset, @Nullable OnError onError, String accountId) {
            this.mediaItem = mediaItem;
            this.videoId = videoId;
            this.positionSec = positionSec;
            this.isReset = isReset;
            this.onError = onError;
            this.accountId = accountId;
        }
    }
}
