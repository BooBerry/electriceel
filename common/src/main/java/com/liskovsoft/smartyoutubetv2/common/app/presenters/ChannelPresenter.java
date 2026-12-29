package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.annotation.SuppressLint;
import android.content.Context;

import androidx.annotation.VisibleForTesting;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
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
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.LoadingManager;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import io.reactivex.Observable;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.disposables.Disposable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public class ChannelPresenter extends BasePresenter<ChannelView> implements VideoGroupPresenter {
    private static final String TAG = ChannelPresenter.class.getSimpleName();
    // The row of the uploads in the order picked (see sortUploads): one, another order takes its place
    private static final int SORTED_ROW_ID = 144;
    @SuppressLint("StaticFieldLeak")
    private static ChannelPresenter sInstance;
    private final BrowseProcessorManager mBrowseProcessor;
    private String mChannelId;
    private final List<List<MediaGroup>> mPendingGroups = new ArrayList<>();
    private Disposable mUpdateAction;
    private Disposable mScrollAction;
    // Loads a row's next page before it's needed. Apart, so it never holds up the one the user waits for.
    private Disposable mPreloadAction;
    // The rows these two load for (see disposePages)
    private VideoGroup mScrollRow;
    private VideoGroup mPreloadRow;
    // The rows whose videos are all hidden, still to read on for one to show (see fillHiddenRows). Apart too, one after another.
    private final Deque<VideoGroup> mHiddenRows = new ArrayDeque<>();
    private Disposable mHiddenRowAction;
    private Disposable mSortAction;
    // Reads the sorted row on while its videos are all hidden. Apart, so another row's page on its way doesn't hold it up.
    private Disposable mSortedRowAction;
    // The order picked is on its way (see hideLoading): not its action, which still runs while its row is shown
    private boolean mIsSortLoading;
    // The sort menu's orders, and the search inside the channel (see onSearchSubmit)
    private Disposable mSortMenuAction;
    private Disposable mSearchAction;
    // What AiSList still looks up for the rows shown (see HiddenVideoResolver.resolveGroups)
    private final CompositeDisposable mLateLookups = new CompositeDisposable();
    // The pages of a row read on past while each of their videos is hidden
    private final HiddenPageSkipper mHiddenPages = new HiddenPageSkipper();
    private int mSortIdx;
    // The rows of the order picked and of the search, as shown: another one takes the place of each
    private VideoGroup mSortedRow;
    private VideoGroup mSearchRow;
    // The channel opened, counted: the rows that wait to be shown are of one (see updateRowsLater)
    private int mOpenedCount;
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
        forgetWaitingRows();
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
        forgetWaitingRows();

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
        RxHelper.disposeActions(mUpdateAction, mSortAction, mSortMenuAction, mSearchAction);
        disposeRowActions();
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
                            hideLoading();
                        },
                        // Also with no rows at all (e.g. its page couldn't be read): the page shows, without the spinner
                        this::hideLoading
                 );
    }

    public Observable<List<MediaGroup>> obtainChannelObservable(String channelId) {
        return getContentService().getChannelObserve(channelId);
    }

    /**
     * The rows of the channel opened (see MediaServiceManager.loadChannelPresenter), shown a moment later.
     * NOTE: Crashes RecycleView IndexOutOfBoundsException when doing add immediately after clear
     */
    public void updateRowsLater(List<MediaGroup> mediaGroups) {
        int opened = mOpenedCount;

        Utils.postDelayed(() -> {
            // FIX (fork): another channel opened, or the page left meanwhile: they showed on that one's page, and set whether it's
            // subscribed to
            if (opened == mOpenedCount) {
                updateRows(mediaGroups);
            }
        }, 100);
    }

    /**
     * Not with the view destroyed: the one of a page left may go only once the next channel's rows wait here
     */
    private void forgetWaitingRows() {
        mOpenedCount++;
        mPendingGroups.clear();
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

            if (group.showsNoVideo()) {
                mHiddenRows.add(group);
            }
        }

        hideLoading();
        fillHiddenRows();
    }

    /**
     * A row whose videos are all hidden (e.g. the members-only ones of its first page) isn't shown, so no card of it asks for its next
     * page: its later videos never came. It reads on till one shows, for a few pages, as a row of Home does (see GroupFiller): a row
     * can be hidden to its end (e.g. of members-only videos alone). One row at a time, behind what the user waits for.
     */
    private void fillHiddenRows() {
        if (RxHelper.isAnyActionRunning(mHiddenRowAction)) {
            return;
        }

        VideoGroup row = mHiddenRows.peek();

        while (row != null && !shouldFill(row)) {
            mHiddenRows.poll();
            row = mHiddenRows.peek();
        }

        if (row == null || getView() == null) {
            return;
        }

        VideoGroup hiddenRow = row;
        Log.d(TAG, "fillHiddenRows: each video of the row is hidden, its next page: " + hiddenRow.getTitle());

        mHiddenRowAction = continueGroupObserve(hiddenRow)
                .subscribe(
                        page -> appendPage(hiddenRow, page),
                        error -> {
                            Log.e(TAG, "fillHiddenRows error: %s", error.getMessage());
                            mHiddenRows.remove(hiddenRow);
                            fillHiddenRows();
                        },
                        this::fillHiddenRows
                );
    }

    /**
     * Counts the page (see GroupFiller.shouldContinue): asked once for each
     */
    private boolean shouldFill(VideoGroup row) {
        if (!row.showsNoVideo() || row.getNextPageKey() == null) {
            return false;
        }

        // Its next pages are Shorts too
        if (row.isShorts() && MediaServiceData.instance().isContentHidden(MediaServiceData.CONTENT_SHORTS_CHANNEL)) {
            return false;
        }

        return getServiceManager().shouldContinueRowGroup(getContext(), row);
    }

    /**
     * What loads for the rows shown. Let go too, as the rows are: a disposed action still holds its callbacks, and they its row with all
     * of its cards.
     */
    private void disposeRowActions() {
        RxHelper.disposeActions(mScrollAction, mPreloadAction, mSortedRowAction, mHiddenRowAction);
        mScrollAction = null;
        mPreloadAction = null;
        mSortedRowAction = null;
        mHiddenRowAction = null;
        mHiddenRows.clear();
        mScrollRow = null;
        mPreloadRow = null;
        mSortedRow = null;
        mSearchRow = null;
        mIsSortLoading = false;
    }

    private Observable<MediaGroup> continueGroupObserve(VideoGroup group) {
        return resolveGroup(getContentService().continueGroupObserve(group.getMediaGroup()), group.getSection());
    }

    /**
     * Replaced in tests: the lookups are of the shared managers
     */
    @VisibleForTesting
    Observable<MediaGroup> resolveGroup(Observable<MediaGroup> page, BrowseSection section) {
        return HiddenVideoResolver.resolveGroup(getContext(), page, section, mLateLookups);
    }

    private void appendPage(VideoGroup group, MediaGroup page) {
        VideoGroup newGroup = VideoGroup.from(group, page);

        if (getView() != null) {
            getView().update(newGroup);
        }

        mBrowseProcessor.process(newGroup);
    }

    /**
     * FIX (fork): another row takes the row's place, with the same id: a next page of it still on its way was added to that one, with all
     * of its videos. The other rows' go on.
     */
    private void disposePages(VideoGroup row) {
        if (row == null) {
            return;
        }

        if (mPreloadRow == row) {
            RxHelper.disposeActions(mPreloadAction);
            mPreloadAction = null;
            mPreloadRow = null;
        }

        if (mScrollRow == row) {
            RxHelper.disposeActions(mScrollAction);
            mScrollAction = null;
            mScrollRow = null;
            // Its end doesn't hide it now
            hideLoading();
        }
    }

    /**
     * Not while something else the user waits for still loads: a row's next page, or the order picked
     */
    private void hideLoading() {
        if (getView() != null && !mIsSortLoading && !RxHelper.isAnyActionRunning(mScrollAction, mSortedRowAction)) {
            getView().showProgressBar(false);
        }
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

        Log.d(TAG, "continueGroup: start continue group: " + group.getTitle());

        if (showLoading) {
            getView().showProgressBar(true);
        }

        if (showLoading) {
            mScrollRow = group;
        } else {
            mPreloadRow = group;
        }

        int shownBefore = HiddenPageSkipper.getShownCount(group);
        String keyBefore = HiddenPageSkipper.getNextPageKey(group);

        Disposable action = continueGroupObserve(group)
                .subscribe(
                        page -> appendPage(group, page),
                        error -> {
                            Log.e(TAG, "continueGroup error: %s", error.getMessage());
                            if (showLoading) {
                                hideLoading();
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

                            if (showLoading) {
                                hideLoading();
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
        mIsSubscribed = null;
        mLateLookups.clear();
        // FIX (fork): all that's on its way for this channel: it showed on the next one's page. Not the service manager's (see
        // disposeActions): the next channel's rows are loading there.
        RxHelper.disposeActions(mUpdateAction, mSortAction, mSortMenuAction, mSearchAction);
        disposeRowActions();
        mBrowseProcessor.dispose();
        mSortIdx = 0;
        forgetWaitingRows();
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
        String channelId = getChannelId();
        RxHelper.disposeActions(mSortMenuAction);
        mSortMenuAction = getContentService().getChannelSortingOptionsObserve(channelId).subscribe(
                items -> {
                    AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());
                    List<OptionItem> options = new ArrayList<>();
                    int idx = 0;
                    for (MediaGroup group : items) {
                        final int tempIdx = idx;
                        options.add(UiOptionItem.from(group.getTitle(), item -> {
                            // FIX (fork): the menu left open while another channel opened: its orders aren't this one's
                            if (Helpers.equals(channelId, getChannelId())) {
                                sortUploads(group, tempIdx);
                            }
                        }, mSortIdx == idx));
                        idx++;
                    }
                    dialogPresenter.appendRadioCategory(getContext().getString(R.string.search_sorting), options);
                    dialogPresenter.showDialog();
                },
                error -> {
                    Log.e(TAG, "onSearchSettingsClicked error: %s", error.getMessage());
                    showError(error);
                }
        );
    }

    /**
     * The channel's uploads in the order picked, as a row on top of the others
     */
    @VisibleForTesting
    void sortUploads(MediaGroup order, int orderIdx) {
        RxHelper.disposeActions(mSortAction);
        mIsSortLoading = true;

        if (getView() != null) {
            getView().showProgressBar(true);
        }

        mSortAction = resolveGroup(getContentService().continueGroupObserve(order), null)
                .subscribe(
                        mediaGroup -> {
                            mIsSortLoading = false;
                            showSortedUploads(VideoGroup.from(mediaGroup), orderIdx);
                        },
                        error -> {
                            Log.e(TAG, "sortUploads error: %s", error.getMessage());
                            mIsSortLoading = false;
                            hideLoading();
                            showError(error);
                        },
                        // Also with no answer at all
                        () -> {
                            mIsSortLoading = false;
                            hideLoading();
                        }
                );
    }

    private void showSortedUploads(VideoGroup row, int orderIdx) {
        if (getView() == null) {
            return;
        }

        disposePages(mSortedRow);
        RxHelper.disposeActions(mSortedRowAction);
        mSortedRowAction = null;
        mSortedRow = row;
        row.setId(SORTED_ROW_ID);
        row.setPosition(0);
        row.setAction(VideoGroup.ACTION_REPLACE);
        getView().update(row);
        // In its place now: its next pages are added to it
        row.setAction(VideoGroup.ACTION_APPEND);
        mBrowseProcessor.process(row);
        mSortIdx = orderIdx;
        hideLoading();

        // Each video of its first page hidden: the row isn't shown, and no card of it asks for the next one. The user waits for this one,
        // so it reads on as a row scrolled to its end does.
        if (row.showsNoVideo() && row.getNextPageKey() != null) {
            fillSortedRow(row);
        }
    }

    /**
     * FIX (fork): not with continueGroup: it does nothing while another row's next page is on its way, and the sorted row never showed
     */
    private void fillSortedRow(VideoGroup row) {
        if (getView() == null) {
            return;
        }

        getView().showProgressBar(true);

        int shownBefore = HiddenPageSkipper.getShownCount(row);
        String keyBefore = HiddenPageSkipper.getNextPageKey(row);

        mSortedRowAction = continueGroupObserve(row)
                .subscribe(
                        page -> appendPage(row, page),
                        error -> {
                            Log.e(TAG, "fillSortedRow error: %s", error.getMessage());
                            hideLoading();
                        },
                        () -> {
                            if (mHiddenPages.shouldContinue(row, shownBefore, keyBefore)) {
                                fillSortedRow(row);
                            } else {
                                hideLoading();
                            }
                        }
                );
    }

    /**
     * What the user asked for failed. One that only gave nothing says so.
     */
    private void showError(Throwable error) {
        if (ErrorMessages.isEmptyResult(error)) {
            MessageHelpers.showMessage(getContext(), R.string.nothing_found);
        } else {
            MessageHelpers.showLongMessage(getContext(), ErrorMessages.describe(error));
        }
    }

    public boolean onSearchSubmit(String query) {
        RxHelper.disposeActions(mSearchAction);
        mSearchAction = getContentService().getChannelSearchObserve(getChannelId(), query).subscribe(
                items -> {
                    if (getView() == null) {
                        return;
                    }

                    VideoGroup update = VideoGroup.from(items);

                    if (update.isEmpty()) {
                        MessageHelpers.showMessage(getContext(), R.string.nothing_found);
                        return;
                    }

                    disposePages(mSearchRow);
                    mSearchRow = update;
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
