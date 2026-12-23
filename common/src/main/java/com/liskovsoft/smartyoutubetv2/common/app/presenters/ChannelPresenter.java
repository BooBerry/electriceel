package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.annotation.SuppressLint;
import android.content.Context;

import androidx.annotation.VisibleForTesting;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.CollaboratorsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.VideoActionPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter.VideoMenuCallback;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.interfaces.VideoGroupPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelView;
import com.liskovsoft.smartyoutubetv2.common.misc.BrowseProcessorManager;
import com.liskovsoft.smartyoutubetv2.common.misc.ChannelUploadsResolver;
import com.liskovsoft.smartyoutubetv2.common.misc.ChildModeManager;
import com.liskovsoft.smartyoutubetv2.common.misc.HiddenPageSkipper;
import com.liskovsoft.smartyoutubetv2.common.misc.HiddenVideoResolver;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.misc.SubscriptionsManager;
import com.liskovsoft.smartyoutubetv2.common.utils.LoadingManager;
import io.reactivex.Observable;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.disposables.Disposable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public class ChannelPresenter extends BasePresenter<ChannelView> implements VideoGroupPresenter {
    private static final String TAG = ChannelPresenter.class.getSimpleName();
    @SuppressLint("StaticFieldLeak")
    private static ChannelPresenter sInstance;
    private final BrowseProcessorManager mBrowseProcessor;
    private String mChannelId;
    private final List<List<MediaGroup>> mPendingGroups = new ArrayList<>();
    private Disposable mUpdateAction;
    private Disposable mScrollAction;
    // Loads a row's next page before it's needed. Apart, so it never holds up the one the user waits for.
    private Disposable mPreloadAction;
    // What AiSList still looks up for the rows shown (see HiddenVideoResolver.resolveGroups)
    private final CompositeDisposable mLateLookups = new CompositeDisposable();
    // The pages of a row read on past while each of their videos is hidden
    private final HiddenPageSkipper mHiddenPages = new HiddenPageSkipper();
    // The rows whose first page is all hidden, to read on, one at a time (see continueHiddenRows). Apart: they never hold up a scroll.
    private final Deque<VideoGroup> mHiddenRows = new ArrayDeque<>();
    private VideoGroup mLoadingHiddenRow;
    private Disposable mHiddenRowAction;
    // The row of the sort order picked, and its first page on its way (see sortRow)
    private VideoGroup mSortedRow;
    private Disposable mSortAction;
    // Holds a page of them until what hides its videos after a lookup is known (see HiddenVideoResolver). Replaced in tests.
    ChannelUploadsPresenter.HiddenResolver mHiddenResolver = (context, page) -> HiddenVideoResolver.resolveGroup(context, page, null, mLateLookups);
    private int mSortIdx;
    private Video mChannel;
    // Whether the account is subscribed to the channel: as its page has it, or as it was changed here. Null until then.
    private Boolean mIsSubscribed;
    // Not disposed with the page: leaving it doesn't take the change back
    private Disposable mSubscribeAction;

    private interface OnChannelId {
        void onChannelId(String channelId);
    }

    public interface OnUploadsRow {
        void onUploadsRow(Observable<MediaGroup> row);
    }

    public ChannelPresenter(Context context) {
        super(context);
        mBrowseProcessor = new BrowseProcessorManager(getContext(), this::syncItem);
    }

    /**
     * The cards shown again get their DeArrow and unlocalized titles too: the ones that have them aren't asked again
     */
    @Override
    public void onFiltersApplied(List<VideoGroup> groups) {
        for (VideoGroup group : groups) {
            mBrowseProcessor.process(group);
        }
    }

    public static ChannelPresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new ChannelPresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    @Override
    public void onViewInitialized() {
        super.onViewInitialized();

        if (mChannelId != null) {
            getView().clear();
            updateRows(obtainChannelObservable(mChannelId));
        } else if (!mPendingGroups.isEmpty()) {
            getView().clear();
            for (List<MediaGroup> group : mPendingGroups) {
                updateRows(group);
            }
            mPendingGroups.clear();
        }
    }

    @Override
    public void onViewDestroyed() {
        super.onViewDestroyed();
        disposeActions();
    }

    @Override
    public void onFinish() {
        super.onFinish();

        // Destroy the cache only (!) when user pressed back (e.g. wants to explicitly kill the activity)
        // Otherwise keep the cache to easily restore in case activity is killed by the system.
        mChannelId = null;
        mPendingGroups.clear();
        disposeActions();
    }

    @Override
    public void onVideoItemSelected(Video item) {
        // NOP
    }

    @Override
    public void onVideoItemClicked(Video item) {
        VideoActionPresenter.instance(getContext()).apply(item);
    }

    @Override
    public void onVideoItemLongClicked(Video item) {
        VideoMenuPresenter.instance(getContext()).showMenu(item, (videoItem, action) -> {
            if (action == VideoMenuCallback.ACTION_HIDE) {
                removeItem(videoItem);
            }
        });
    }

    @Override
    public void onScrollEnd(Video item) {
        if (item == null) {
            Log.e(TAG, "Can't scroll. Video is null.");
            return;
        }

        if (item.getGroup() == null) {
            Log.e(TAG, "Can't scroll. Video group is null.");
            return;
        }

        VideoGroup group = item.getGroup();

        Log.d(TAG, "onScrollEnd: Group title: " + group.getTitle());

        continueGroup(group);
    }

    @Override
    public void onScrollNearEnd(Video item) {
        if (item == null || item.getGroup() == null) {
            Log.e(TAG, "Can't scroll. Video or its group is null.");
            return;
        }

        continueGroup(item.getGroup(), false);
    }

    @Override
    public boolean hasPendingActions() {
        return RxHelper.isAnyActionRunning(mScrollAction, mUpdateAction);
    }

    public static boolean canOpenChannel(Video item) {
        if (item == null) {
            return false;
        }

        return item.videoId != null || item.channelId != null || item.belongsToChannelUploads();
    }

    public void openChannel(Video item) {
        extractChannelId(item, channelId -> {
            if (channelId == null) {
                return;
            }

            // Kept only when it opens: the channel shown might be another (e.g. its search, see getChannelId)
            ChildModeManager.instance(getContext()).checkChannel(getContext(), channelId, () -> {
                mChannel = item;
                openChannelInt(channelId);
            });
        });
    }

    public void openChannel(String channelId) {
        if (channelId == null) {
            return;
        }

        // Child mode keeps to the subscribed channels
        ChildModeManager.instance(getContext()).checkChannel(getContext(), channelId, () -> {
            // By its id alone: not the item another channel was opened from before (its id, name and subscription, see getChannelId)
            mChannel = null;
            openChannelInt(channelId);
        });
    }

    private void openChannelInt(String channelId) {
        disposeActions();

        mChannelId = channelId;
        mIsSubscribed = null;

        if (getView() != null) {
            getView().clear();
            updateRows(obtainChannelObservable(channelId));
            // Fix double results. Prevent from doing the same in onViewInitialized()
            //mChannelId = null;
        }

        getViewManager().startView(ChannelView.class);
    }

    public String getChannelId() {
        return mChannel != null && mChannel.channelId != null ? mChannel.channelId : mChannelId;
    }

    public void setChannelId(String channelId) {
        mChannelId = channelId;
    }

    public Video getChannel() {
        return mChannel;
    }

    public void setChannel(Video channel) {
        mChannel = channel;
    }

    /**
     * Whether the account is subscribed to the channel: as its page has it (or as it was changed here), before that as the item it
     * was opened from knows it (see VideoMenuPresenter.appendSubscribeButton)
     */
    public boolean isSubscribed() {
        if (mIsSubscribed == null) {
            return mChannel != null && (mChannel.isSubscribed || mChannel.belongsToSubscriptions() || mChannel.belongsToChannelUploads());
        }

        // The channel's menu changes it on the item (see VideoMenuPresenter.toggleSubscribe)
        return mChannel != null ? mChannel.isSubscribed : mIsSubscribed;
    }

    /**
     * Subscribes to the channel or unsubscribes from it (the subscribe button of the channel's page)
     */
    public void toggleSubscribe() {
        String channelId = getChannelId();

        if (channelId == null) {
            return;
        }

        boolean subscribe = !isSubscribed();
        setSubscribed(subscribe);
        SubscriptionsManager.instance(getContext()).onSubscriptionChanged(channelId, mChannel != null ? mChannel.getAuthor() : null, subscribe);

        RxHelper.disposeActions(mSubscribeAction);
        mSubscribeAction = RxHelper.execute(subscribe ?
                getMediaItemService().subscribeObserve(channelId) : getMediaItemService().unsubscribeObserve(channelId));
    }

    private void setSubscribed(boolean subscribed) {
        mIsSubscribed = subscribed;

        // The channel's menu shows the same
        if (mChannel != null) {
            mChannel.isSubscribed = subscribed;
        }
    }

    private void disposeActions() {
        RxHelper.disposeActions(mUpdateAction, mScrollAction, mPreloadAction);
        stopHiddenRows();
        // The rows go with them
        mLateLookups.clear();
        getServiceManager().disposeActions();
        mSortIdx = 0;
        mBrowseProcessor.dispose();
    }

    private void updateRows(Observable<List<MediaGroup>> group) {
        Log.d(TAG, "updateRows: Start loading...");

        disposeActions();

        getView().showProgressBar(true);

        mUpdateAction = HiddenVideoResolver.resolveGroups(getContext(), group, null, mLateLookups)
                .subscribe(
                        this::updateRows,
                        error -> {
                            Log.e(TAG, "updateRows error: %s", error.getMessage());
                            getView().showProgressBar(false);
                        },
                        // Also with no rows at all (e.g. its page couldn't be read): the page shows, without the spinner
                        () -> {
                            if (getView() != null) {
                                getView().showProgressBar(false);
                            }
                        }
                 );
    }

    public Observable<List<MediaGroup>> obtainChannelObservable(String channelId) {
        return getContentService().getChannelObserve(channelId);
    }

    public void updateRows(List<MediaGroup> mediaGroups) {
        if (getView() == null) { // starting from outside (e.g. MediaServiceManager)
            mChannelId = null;
            mPendingGroups.add(mediaGroups);
            getViewManager().startView(ChannelView.class);
            return;
        }

        // The view could be running in the background
        getViewManager().startView(ChannelView.class);

        for (MediaGroup mediaGroup : mediaGroups) {
            // Once: not over a change made meanwhile
            if (mIsSubscribed == null && mediaGroup.isChannelSubscribed() != null) {
                setSubscribed(mediaGroup.isChannelSubscribed());
            }

            if (mediaGroup.getMediaItems() == null) {
                Log.e(TAG, "updateRowsHeader: MediaGroup is empty. Group Name: " + mediaGroup.getTitle());
                continue;
            }

            VideoGroup group = VideoGroup.from(mediaGroup);
            getView().update(group);
            mBrowseProcessor.process(group);

            if (isHiddenPage(group)) {
                mHiddenRows.add(group);
            }
        }

        getView().showProgressBar(false);

        continueHiddenRows();
    }

    /**
     * Each video of the row is hidden, and it has a next page. Not a row hidden as a whole, nor one of shorts with Hide shorts: its
     * next pages are hidden too.
     */
    private static boolean isHiddenPage(VideoGroup group) {
        return (group.isEmpty() || group.hasOnlyHiddenVideos()) && group.hasHiddenVideos() && !group.isHiddenRow()
                && HiddenPageSkipper.getNextPageKey(group) != null && !isHiddenShorts(group.getMediaGroup());
    }

    /**
     * The service left out each item of the page as a short (see MediaItem.getContentFlags)
     */
    static boolean isHiddenShorts(MediaGroup page) {
        List<MediaItem> all = page.getAllMediaItems();

        if (all == null || all.isEmpty() || (page.getMediaItems() != null && !page.getMediaItems().isEmpty())) {
            return false;
        }

        for (MediaItem item : all) {
            if (item != null && (item.getContentFlags() & MediaItem.CONTENT_FLAG_SHORTS) == 0) {
                return false;
            }
        }

        return true;
    }

    /**
     * FIX (fork): a row whose first page is all hidden (e.g. members-only videos) isn't shown, so no card of it asks for the next page:
     * its pages are read till one shows a card (see HiddenPageSkipper), one row after another
     */
    private void continueHiddenRows() {
        if (RxHelper.isAnyActionRunning(mHiddenRowAction)) {
            return;
        }

        mLoadingHiddenRow = null;

        while (getView() != null && !mHiddenRows.isEmpty()) {
            VideoGroup group = mHiddenRows.poll();

            // The filters changed meanwhile: its cards ask for the next page now
            if (isHiddenPage(group)) {
                continueHiddenRow(group);
                return;
            }
        }
    }

    private void continueHiddenRow(VideoGroup group) {
        mLoadingHiddenRow = group;
        String keyBefore = HiddenPageSkipper.getNextPageKey(group);

        mHiddenRowAction = mHiddenResolver.resolve(getContext(), getContentService().continueGroupObserve(group.getMediaGroup()))
                .subscribe(
                        continueMediaGroup -> {
                            if (getView() == null) {
                                return;
                            }

                            VideoGroup newGroup = VideoGroup.from(group, continueMediaGroup);
                            getView().update(newGroup);
                            mBrowseProcessor.process(newGroup);
                        },
                        error -> {
                            Log.e(TAG, "continueHiddenRow error: %s", error.getMessage());
                            continueHiddenRows();
                        },
                        () -> {
                            if (getView() != null && mHiddenPages.shouldContinueHiddenRow(group, keyBefore)) {
                                continueHiddenRow(group);
                            } else {
                                continueHiddenRows();
                            }
                        }
                );
    }

    private void stopHiddenRows() {
        mHiddenRows.clear();
        mLoadingHiddenRow = null;
        mSortedRow = null;
        RxHelper.disposeActions(mHiddenRowAction, mSortAction);
    }

    private void continueGroup(VideoGroup group) {
        continueGroup(group, true);
    }

    private void continueGroup(VideoGroup group, boolean showLoading) {
        Disposable runningAction = showLoading ? mScrollAction : mPreloadAction;
        boolean scrollInProgress = runningAction != null && !runningAction.isDisposed();

        if (scrollInProgress) {
            return;
        }

        if (getView() == null) {
            Log.e(TAG, "Can't continue group. The view is null.");
            return;
        }

        if (group == null) {
            Log.e(TAG, "Can't continue group. The group is null.");
            return;
        }

        // Its next page is on its way (see continueHiddenRows)
        if (group == mLoadingHiddenRow) {
            return;
        }

        Log.d(TAG, "continueGroup: start continue group: " + group.getTitle());

        if (showLoading) {
            getView().showProgressBar(true);
        }

        MediaGroup mediaGroup = group.getMediaGroup();
        int shownBefore = HiddenPageSkipper.getShownCount(group);
        String keyBefore = HiddenPageSkipper.getNextPageKey(group);

        Disposable action = HiddenVideoResolver.resolveGroup(getContext(), getContentService().continueGroupObserve(mediaGroup), group.getSection(),
                        mLateLookups)
                .subscribe(
                        continueMediaGroup -> {
                            VideoGroup newGroup = VideoGroup.from(group, continueMediaGroup);
                            getView().update(newGroup);
                            mBrowseProcessor.process(newGroup);
                        },
                        error -> {
                            Log.e(TAG, "continueGroup error: %s", error.getMessage());
                            if (showLoading && getView() != null) {
                                getView().showProgressBar(false);
                            }
                        },
                        () -> {
                            // Each video of the page hidden: the next one at once, as the focus can't move onto a card that isn't
                            // there (see HiddenPageSkipper). The loading stays shown.
                            if (getView() != null && mHiddenPages.shouldContinue(group, shownBefore, keyBefore)) {
                                Log.d(TAG, "continueGroup: each video of the page is hidden, the next one: " + group.getTitle());
                                continueGroup(group, showLoading);
                                return;
                            }

                            if (showLoading && getView() != null) {
                                getView().showProgressBar(false);
                            }
                        }
                );

        if (showLoading) {
            mScrollAction = action;
        } else {
            mPreloadAction = action;
        }
    }

    /**
     * Sort channel content: move Uploads on top.
     */
    private void moveToTopIfNeeded(List<MediaGroup> mediaGroups) {
        moveToTop(mediaGroups, R.string.playlists_row_name);
        moveToTop(mediaGroups, R.string.popular_uploads_row_name);
        moveToTop(mediaGroups, R.string.uploads_row_name);
        moveToTop(mediaGroups, R.string.live_now_row_name);
    }

    private void moveToTop(List<MediaGroup> mediaGroups, int rowNameResId) {
        if (rowNameResId <= 0) {
            return;
        }

        String rowName = getContext().getString(rowNameResId);

        List<MediaGroup> group = Helpers.removeIf(mediaGroups, value -> rowName.equals(value.getTitle()));

        if (group != null) {
            mediaGroups.addAll(0, group);
        }
    }

    /**
     * What AiSList still looks up for the rows loaded elsewhere (see MediaServiceManager.loadChannelPresenter): it ends with them
     */
    public void addLateLookups(Disposable lateLookups) {
        mLateLookups.add(lateLookups);
    }

    public void clear() {
        // Another channel's rows come next (see MediaServiceManager)
        stopHiddenRows();
        mIsSubscribed = null;
        mLateLookups.clear();
        if (getView() != null) {
            getView().clear();
        }
        mChannel = null;
        mChannelId = null;
    }

    private void extractChannelId(Video item, OnChannelId callback) {
        if (item != null) {
            if (item.channelId != null) {
                callback.onChannelId(item.channelId);
            } else if (item.videoId != null) {
                LoadingManager.showLoading(getContext(), true);
                getServiceManager().loadMetadata(item, metadata -> {
                    LoadingManager.showLoading(getContext(), false);
                    callback.onChannelId(metadata.getChannelId());
                    item.channelId = metadata.getChannelId();
                },
                e -> LoadingManager.showLoading(getContext(), false),
                () -> LoadingManager.showLoading(getContext(), false));
            } else if (item.belongsToChannelUploads()) {
                // A card of the Channels section: the channel's name alone, its uploads have other channels' collaborations too
                ChannelUploadsResolver.resolve(getContext(), item, new ChannelUploadsResolver.Callback() {
                    @Override
                    public void onChannelId(String channelId) {
                        callback.onChannelId(channelId);
                    }

                    @Override
                    public void onCollaborators(List<Video> collaborators) {
                        // The channel picked is the one shown (see getChannel)
                        CollaboratorsPresenter.instance(getContext()).pickChannel(collaborators, getContext().getString(R.string.open_channel), channel -> {
                            AppDialogPresenter.instance(getContext()).closeDialog();
                            openChannel(channel);
                        });
                    }
                });
            }
        }
    }

    public void onSearchSettingsClicked() {
        Observable<List<MediaGroup>> sorting = getContentService().getChannelSortingOptionsObserve(getChannelId());
        Disposable result = sorting.subscribe(
                items -> {
                    AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());
                    List<OptionItem> options = new ArrayList<>();
                    int idx = 0;
                    for (MediaGroup group : items) {
                        final int tempIdx = idx;
                        options.add(UiOptionItem.from(group.getTitle(), item -> {
                            //dialogPresenter.closeDialog();
                            sortRow(group, tempIdx);
                        }, mSortIdx == idx));
                        idx++;
                    }
                    dialogPresenter.appendRadioCategory(getContext().getString(R.string.search_sorting), options);
                    dialogPresenter.showDialog();
                },
                error -> Log.e(TAG, "onSearchSettingsClicked error: %s", error.getMessage())
        );
    }

    /**
     * The videos in the order picked, one of getChannelSortingOptions, as the first row. The last one picked, whichever answers first.
     */
    @VisibleForTesting
    void sortRow(MediaGroup option, int idx) {
        RxHelper.disposeActions(mSortAction);
        mSortAction = mHiddenResolver.resolve(getContext(), getContentService().continueGroupObserve(option)).subscribe(
                mediaGroup -> {
                    if (getView() == null) {
                        return;
                    }

                    VideoGroup replace = VideoGroup.from(mediaGroup);
                    replace.setId(144);
                    replace.setPosition(0);
                    replace.setAction(VideoGroup.ACTION_REPLACE);
                    getView().update(replace);
                    //getView().setPosition(1);
                    mSortIdx = idx;
                    continueSortedRow(replace);
                },
                error -> Log.e(TAG, "sortRow error: %s", error.getMessage())
        );
    }

    /**
     * FIX (fork): a sorted row whose first page is all hidden is read on as the others are (see continueHiddenRows), before them: it's
     * the one asked for. The one it replaced isn't anymore.
     */
    private void continueSortedRow(VideoGroup group) {
        VideoGroup replaced = mSortedRow;
        mSortedRow = group;
        VideoGroup loading = mLoadingHiddenRow;
        boolean isHidden = isHiddenPage(group);
        mHiddenRows.remove(replaced);

        if (loading != null && (isHidden || loading == replaced)) {
            RxHelper.disposeActions(mHiddenRowAction);
            mLoadingHiddenRow = null;

            if (loading != replaced) {
                mHiddenRows.addFirst(loading);
            }
        }

        if (isHidden) {
            // Replaced already: its next pages are added to it
            group.setAction(VideoGroup.ACTION_APPEND);
            mHiddenRows.addFirst(group);
        }

        continueHiddenRows();
    }

    public boolean onSearchSubmit(String query) {
        Observable<MediaGroup> search = getContentService().getChannelSearchObserve(getChannelId(), query);
        Disposable result = search.subscribe(
                items -> {
                    if (getView() == null) {
                        return;
                    }

                    VideoGroup update = VideoGroup.from(items);

                    if (update.isEmpty()) {
                        MessageHelpers.showMessage(getContext(), R.string.nothing_found);
                        return;
                    }

                    update.setId(112);
                    update.setPosition(0);
                    update.setAction(VideoGroup.ACTION_REPLACE);
                    getView().update(update);
                    getView().setPosition(1);
                },
                error -> Log.e(TAG, "onSearchSubmit error: %s", error.getMessage())
        );

        return true;
    }
}
