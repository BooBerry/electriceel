package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.SystemClock;
import android.text.TextUtils;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.VideoActionPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter.VideoMenuCallback;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.interfaces.VideoGroupPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelUploadsView;
import com.liskovsoft.smartyoutubetv2.common.misc.BrowseProcessorManager;
import com.liskovsoft.smartyoutubetv2.common.misc.HiddenVideoResolver;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager.OnComplete;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager.OnError;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager.OnMediaGroup;
import com.liskovsoft.smartyoutubetv2.common.misc.PlaylistOrderKeeper;
import com.liskovsoft.smartyoutubetv2.common.misc.PlaylistSearch;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaGroup;

import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;
import io.reactivex.schedulers.Schedulers;

import java.util.ArrayList;
import java.util.List;

public class ChannelUploadsPresenter extends BasePresenter<ChannelUploadsView> implements VideoGroupPresenter {
    private static final String TAG = ChannelUploadsPresenter.class.getSimpleName();
    // A search of another screen waits this long for its playlist to open (see searchPlaylist): an open that failed (e.g. no network)
    // never runs it on a later opening of the playlist
    private static final long PENDING_SEARCH_MAX_MS = 60_000;
    @SuppressLint("StaticFieldLeak")
    private static ChannelUploadsPresenter sInstance;
    private final BrowseProcessorManager mBrowseProcessor;
    private Disposable mUpdateAction;
    private Disposable mScrollAction;
    private Video mChannel;
    private MediaGroup mPendingGroup;
    private VideoGroup mBaseGroup;
    // Search inside the playlist (see PlaylistSearch). The playlist is read whole once, for each search while it's open.
    private Disposable mSearchAction;
    private String mSearchPlaylistId;
    private Observable<PlaylistSearch.Videos> mPlaylistVideos;
    private PlaylistSearch.Videos mLoadedVideos;
    // The query whose results are shown, null while the playlist is
    private String mSearchQuery;
    // The card selected in the playlist before the results took its place
    private int mPlaylistPosition = -1;
    // Search in playlist of a card of another screen (see searchPlaylist): run once its playlist is open here
    private String mPendingQuery;
    private String mPendingQueryPlaylistId;
    private long mPendingQueryTimeMs;
    // Reads a playlist whole (see ContentService.getPlaylistVideosObserve). Replaced in tests.
    PlaylistReader mPlaylistReader = playlistId -> getContentService().getPlaylistVideosObserve(playlistId);
    // Holds the found videos until what hides some of them after a lookup is known (see HiddenVideoResolver). Replaced in tests.
    HiddenResolver mHiddenResolver = (context, found) -> HiddenVideoResolver.resolveGroup(context, found, null);

    interface PlaylistReader {
        Observable<MediaGroup> read(String playlistId);
    }

    interface HiddenResolver {
        Observable<MediaGroup> resolve(Context context, Observable<MediaGroup> found);
    }

    public ChannelUploadsPresenter(Context context) {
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

    public static ChannelUploadsPresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new ChannelUploadsPresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    @Override
    public void onViewInitialized() {
        super.onViewInitialized();

        refresh();
    }

    @Override
    public void onViewDestroyed() {
        super.onViewDestroyed();
        disposeActions();
        RxHelper.disposeActions(mSearchAction);
    }

    @Override
    public void onFinish() {
        super.onFinish();

        // Destroy the cache only (!) when user pressed back (e.g. wants to explicitly kill the activity)
        // Otherwise keep the cache to easily restore in case activity is killed by the system.
        disposeActions();
        mChannel = null;
        mPendingGroup = null;
        mBaseGroup = null;
        resetSearch();
        mPendingQuery = null;
        mPendingQueryPlaylistId = null;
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
            if (action == VideoMenuCallback.ACTION_REMOVE_FROM_PLAYLIST || action == VideoMenuCallback.ACTION_HIDE) {
                removeItem(videoItem);
                onVideoRemoved(videoItem);
            } else if (action == VideoMenuCallback.ACTION_UNSUBSCRIBE) {
                MessageHelpers.showMessage(getContext(), R.string.unsubscribed_from_channel);
            }
        });
    }

    @Override
    public void onScrollEnd(Video item) {
        // The results of a search are all there: the playlist was read whole
        if (mSearchQuery != null) {
            return;
        }

        if (item == null) {
            Log.e(TAG, "Can't scroll. Video is null.");
            return;
        }

        VideoGroup group = item.getGroup();

        if (group == null) {
            Log.e(TAG, "Can't scroll. VideoGroup is null.");
            return;
        }

        Log.d(TAG, "onScrollEnd: Group title: " + group.getTitle());

        boolean scrollInProgress = mScrollAction != null && !mScrollAction.isDisposed();

        if (!scrollInProgress) {
            continueGroup(group);
        }
    }

    @Override
    public boolean hasPendingActions() {
        return RxHelper.isAnyActionRunning(mScrollAction, mUpdateAction);
    }

    public void openChannel(Video item) {
        // Working with uploads or playlists
        if (item == null || (!item.hasNestedItems() && !item.hasPlaylist())) {
            return;
        }

        clear();

        mChannel = item;
        // The search box of this playlist, not of the one shown before
        updateSearchState();

        getViewManager().startView(ChannelUploadsView.class);

        if (getView() != null) {
            update(item);
        }
    }

    public void obtainGroup(Video item, OnMediaGroup callback) {
        obtainGroup(item, callback, null, null);
    }

    public void obtainGroup(Video item, OnMediaGroup callback, OnError onError, OnComplete onComplete) {
        if (item != null && item.mediaItem != null) {
            obtainGroup(item.mediaItem, callback, onError, onComplete);
        }
    }

    public Observable<MediaGroup> obtainUploadsObservable(Video item) {
        if (item == null) {
            return null;
        }

        if (item.mediaItem == null) {
            item.mediaItem = SimpleMediaItem.from(item);
        }

        disposeActions();

        Observable<MediaGroup> uploads = item.hasNestedItems() || item.isChannel() ?
               getContentService().getGroupObserve(item.mediaItem != null ? item.mediaItem : SimpleMediaItem.from(item)) :
               item.hasReloadPageKey() ?
               getContentService().getGroupObserve(item.getReloadPageKey()) :
               getMediaItemService().getMetadataObserve(item.videoId, item.playlistId, 0, item.playlistParams)
                       .flatMap(mediaItemMetadata -> Observable.just(findPlaylistRow(mediaItemMetadata)));

        // A playlist, e.g. a pinned one or one opened with Open playlist (a card of the Playlists section: see MediaServiceManager.loadChannelRows)
        return PlaylistOrderKeeper.beforeLoad(getContext(), item.findPlaylistId(), uploads);
    }

    public Video getChannel() {
        return mChannel;
    }

    public void setChannel(Video channel) {
        mChannel = channel;
        // The search box of this playlist, not of the one shown before
        updateSearchState();
    }

    private void disposeActions() {
        RxHelper.disposeActions(mUpdateAction, mScrollAction);
        MediaServiceManager.instance().disposeActions();
        mBrowseProcessor.dispose();
    }

    private void continueGroup(VideoGroup group) {
        disposeActions();

        if (getView() == null) {
            Log.e(TAG, "Can't continue group. The view is null.");
            return;
        }

        if (group == null) {
            Log.e(TAG, "Can't continue group. The group is null.");
            return;
        }

        Log.d(TAG, "continueGroup: start continue group: " + group.getTitle());

        getView().showProgressBar(true);

        MediaGroup mediaGroup = group.getMediaGroup();

        Observable<MediaGroup> continuation;

        continuation = HiddenVideoResolver.resolveGroup(getContext(), getContentService().continueGroupObserve(mediaGroup), group.getSection());

        mScrollAction = continuation
                .subscribe(
                        continueMediaGroup -> {
                            VideoGroup newGroup = VideoGroup.from(group, continueMediaGroup);
                            getView().update(newGroup);
                            mBrowseProcessor.process(newGroup);
                        },
                        error -> {
                            Log.e(TAG, "continueGroup error: %s", error.getMessage());
                            if (getView() != null) {
                                getView().showProgressBar(false);
                            }
                        },
                        () -> {
                            if (getView() != null) {
                                getView().showProgressBar(false);
                            }
                        }
                );
    }

    private void update(Video item) {
        // Liked music fix - not all videos displayed. The behavior with other playlists is buggy.
        if (Helpers.equals(item.playlistId, Video.PLAYLIST_LIKED_MUSIC)) {
            update(item.getGroup());
        } else {
            update(obtainUploadsObservable(item));
        }
    }

    private void update(Observable<MediaGroup> group) {
        Log.d(TAG, "update: Start loading a group...");

        disposeActions();

        getView().showProgressBar(true);

        // The uploads group has no sidebar section (see update(MediaGroup))
        mUpdateAction = HiddenVideoResolver.resolveGroup(getContext(), group, null)
                .subscribe(
                        this::update,
                        error -> {
                            Log.e(TAG, "update error: %s", error.getMessage());
                            getView().showProgressBar(false);
                        },
                        () -> getView().showProgressBar(false)
                );
    }

    public void update(MediaGroup mediaGroup) {
        // The view could be running in the background
        getViewManager().startView(ChannelUploadsView.class);

        if (getView() == null) { // starting from outside (e.g. MediaServiceManager)
            mPendingGroup = mediaGroup; // start loading from this group
            return;
        }

        mBaseGroup = mBaseGroup != null ? VideoGroup.from(mBaseGroup, mediaGroup) : VideoGroup.from(mediaGroup);
        if (mChannel != null && TextUtils.isEmpty(mBaseGroup.getTitle())) {
            mBaseGroup.setTitle(mChannel.getTitle());
        }
        update(mBaseGroup);
    }

    private void update(VideoGroup group) {
        disposeActions();

        if (getView() == null || group == null) {
            return;
        }

        updateSearchState();

        // The results of a search are shown: the playlist is kept for when they close (see closeSearch)
        if (mSearchQuery != null) {
            return;
        }

        getView().update(group);
        mBrowseProcessor.process(group);

        // Hide loading as long as first group received
        if (!group.isEmpty()) {
            getView().showProgressBar(false);
        } else if (group.hasHiddenVideos()) {
            // Each of its videos is hidden (e.g. a channel's members-only ones): its next page, if it has one, else the loading ends.
            // This load was let go above, its end doesn't hide the loading.
            continueGroup(group);
        }

        runPendingSearch();
    }

    private void obtainGroup(MediaItem mediaItem, OnMediaGroup callback, OnError onError, OnComplete onComplete) {
        Log.d(TAG, "obtainGroup: Start loading group...");

        disposeActions();

        mUpdateAction = obtainUploadsObservable(Video.from(mediaItem))
                .subscribe(
                        callback::onMediaGroup,
                        error -> {
                            Log.e(TAG, "obtainGroup error: %s", error.getMessage());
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

    /**
     * Playlist usually is the first row with media items.<br/>
     * NOTE: before playlist may be the video description row
     */
    private MediaGroup findPlaylistRow(MediaItemMetadata mediaItemMetadata) {
        if (mediaItemMetadata == null || mediaItemMetadata.getSuggestions() == null) {
            return null;
        }

        for (MediaGroup group : mediaItemMetadata.getSuggestions()) {
            List<MediaItem> mediaItems = group.getMediaItems();
            if (mediaItems != null && !mediaItems.isEmpty()) {
                return group;
            }
        }

        return null;
    }

    public void clear() {
        disposeActions();
        if (getView() != null) {
            getView().clear();
        }
        mChannel = null;
        mPendingGroup = null;
        mBaseGroup = null;
        // Another playlist is opened: a search reads its own videos. Not the pending search: it's of the playlist being opened.
        resetSearch();
    }

    public void refresh() {
        if (getView() == null) {
            return;
        }

        // A new view (e.g. after the activity was killed) shows the playlist, not the results the old one had
        RxHelper.disposeActions(mSearchAction);
        mSearchQuery = null;
        mPlaylistPosition = -1;
        updateSearchState();

        if (mPendingGroup != null) {
            getView().clear();
            update(mPendingGroup);
        } else if (mChannel != null) {
            getView().clear();
            update(mChannel);
        }
    }

    /**
     * A playlist that can be searched is shown (see PlaylistSearch.getSearchablePlaylistId)
     */
    public boolean canSearch() {
        return PlaylistSearch.getSearchablePlaylistId(mChannel) != null;
    }

    /**
     * The query whose results are shown, null while the playlist is
     */
    public String getSearchQuery() {
        return mSearchQuery;
    }

    /**
     * Search inside the playlist shown: its videos whose title or channel has each word of the query (see PlaylistSearch), in place
     * of its cards. The playlist is read whole for the first search, the next ones search it at once.
     */
    public void onSearchSubmit(String query) {
        String playlistId = PlaylistSearch.getSearchablePlaylistId(mChannel);
        List<String> queryWords = PlaylistSearch.getQueryWords(query);

        if (playlistId == null || queryWords.isEmpty() || getView() == null) {
            return;
        }

        RxHelper.disposeActions(mSearchAction);
        getView().showProgressBar(true);

        mSearchAction = getPlaylistVideos(playlistId)
                .concatMap(playlist -> {
                    List<Video> found = playlist.find(queryWords);
                    // What hides some of them after a lookup is known before the results are made (see VideoGroup.add)
                    return mHiddenResolver.resolve(getContext(), Observable.just(toMediaGroup(found)))
                            .map(resolved -> new Found(playlist, found));
                })
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(
                        found -> showResults(query, found),
                        error -> {
                            Log.e(TAG, "onSearchSubmit error: %s", error.getMessage());
                            // Read again by the next search
                            mPlaylistVideos = null;
                            mSearchPlaylistId = null;

                            if (getView() != null) {
                                getView().showProgressBar(false);
                            }

                            MessageHelpers.showLongMessage(getContext(), ErrorMessages.describe(error));
                        }
                );
    }

    /**
     * Search in playlist of a card's menu: inside the playlist shown here, else inside the card's playlist, opened as Open playlist
     * opens it and searched once it's open
     */
    public void searchPlaylist(Video video, String query) {
        String playlistId = PlaylistSearch.getSearchablePlaylistId(video);

        if (playlistId == null || PlaylistSearch.getQueryWords(query).isEmpty()) {
            return;
        }

        if (getView() != null && getViewManager().getTopView() == ChannelUploadsView.class
                && playlistId.equals(PlaylistSearch.getSearchablePlaylistId(mChannel))) {
            onSearchSubmit(query);
            return;
        }

        mPendingQuery = query;
        mPendingQueryPlaylistId = playlistId;
        mPendingQueryTimeMs = SystemClock.elapsedRealtime();

        // As Open playlist (see VideoMenuPresenter.appendOpenPlaylistButton)
        if (video.isPlaylistAsChannel() && ChannelPresenter.canOpenChannel(video)) {
            MediaServiceManager.chooseChannelPresenter(getContext(), video);
        } else {
            openChannel(video);
        }
    }

    /**
     * Back while the results of a search are shown: the playlist again, on the card selected before
     * @return true when they were
     */
    public boolean onBack() {
        if (mSearchQuery == null) {
            // A search still running ends with the screen
            RxHelper.disposeActions(mSearchAction);
            return false;
        }

        closeSearch();

        return true;
    }

    private void closeSearch() {
        RxHelper.disposeActions(mSearchAction);
        mSearchQuery = null;
        int position = mPlaylistPosition;
        mPlaylistPosition = -1;

        if (getView() == null) {
            return;
        }

        getView().setSearchQuery(null);
        getView().showProgressBar(false);

        if (mBaseGroup != null && !mBaseGroup.isEmpty()) {
            // Its cards as they were, also the ones its next pages added: no reading again
            mBaseGroup.setAction(VideoGroup.ACTION_REPLACE);
            getView().update(mBaseGroup);
            mBaseGroup.setAction(VideoGroup.ACTION_APPEND);
            getView().setPosition(position);
        } else {
            // Not shown yet when the results came
            refresh();
        }
    }

    private void showResults(String query, Found found) {
        if (getView() == null) {
            return;
        }

        getView().showProgressBar(false);

        VideoGroup results = VideoGroup.from((MediaGroup) null);
        results.setType(MediaGroup.TYPE_CHANNEL_UPLOADS);
        results.setTitle(found.playlist.getGroup().getTitle());

        for (Video video : found.videos) {
            // Left out when it's hidden, as on the playlist's cards (see VideoGroup.add)
            results.add(results.getVideos().size(), video);
        }

        if (results.isEmpty()) {
            MessageHelpers.showMessage(getContext(), R.string.nothing_found);
            return;
        }

        // Playback goes on through the playlist, not through the results (see PlaylistSearch.Videos)
        for (Video video : results.getVideos()) {
            video.setGroup(found.playlist.getGroup());
        }

        if (mSearchQuery == null) {
            mPlaylistPosition = getView().getPosition();
        }

        mSearchQuery = query;
        // The playlist's loads: their cards would go after the results
        RxHelper.disposeActions(mUpdateAction, mScrollAction);
        results.setAction(VideoGroup.ACTION_REPLACE);
        getView().update(results);
        getView().setSearchQuery(query);
        mBrowseProcessor.process(results);
    }

    /**
     * The playlist read whole, once while it's open: a search typed while it's read waits for the same read
     */
    private Observable<PlaylistSearch.Videos> getPlaylistVideos(String playlistId) {
        if (mPlaylistVideos == null || !playlistId.equals(mSearchPlaylistId)) {
            // The title of its cards' group, as the playlist's (see update(MediaGroup))
            String title = mBaseGroup != null && !TextUtils.isEmpty(mBaseGroup.getTitle()) ? mBaseGroup.getTitle() :
                    mChannel != null ? mChannel.getTitle() : null;
            mSearchPlaylistId = playlistId;
            mLoadedVideos = null;
            mPlaylistVideos = mPlaylistReader.read(playlistId)
                    // Thousands of videos: matched off the main thread
                    .observeOn(Schedulers.computation())
                    .map(playlist -> new PlaylistSearch.Videos(playlist, !TextUtils.isEmpty(playlist.getTitle()) ? playlist.getTitle() : title))
                    .observeOn(AndroidSchedulers.mainThread())
                    .doOnNext(videos -> {
                        // Of the playlist still open (see onVideoRemoved)
                        if (playlistId.equals(mSearchPlaylistId)) {
                            mLoadedVideos = videos;
                        }
                    })
                    .cache();
        }

        return mPlaylistVideos;
    }

    private static MediaGroup toMediaGroup(List<Video> videos) {
        YouTubeMediaGroup group = new YouTubeMediaGroup(MediaGroup.TYPE_CHANNEL_UPLOADS);
        List<MediaItem> items = new ArrayList<>();

        for (Video video : videos) {
            if (video.mediaItem != null) {
                items.add(video.mediaItem);
            }
        }

        group.setMediaItems(items);

        return group;
    }

    /**
     * Taken out of the playlist (e.g. Remove from playlist): out of what a search finds, and of the playlist the results close to
     */
    private void onVideoRemoved(Video video) {
        if (video == null) {
            return;
        }

        if (mSearchQuery != null && mBaseGroup != null) {
            mBaseGroup.remove(video);
        }

        if (mLoadedVideos != null) {
            mLoadedVideos.remove(video.videoId);
        }
    }

    private void runPendingSearch() {
        String query = mPendingQuery;
        String playlistId = mPendingQueryPlaylistId;
        mPendingQuery = null;
        mPendingQueryPlaylistId = null;

        // Of the playlist opened for it, not of another one opened since, nor of an opening long after
        if (query != null && playlistId != null && playlistId.equals(PlaylistSearch.getSearchablePlaylistId(mChannel))
                && SystemClock.elapsedRealtime() - mPendingQueryTimeMs <= PENDING_SEARCH_MAX_MS) {
            onSearchSubmit(query);
        }
    }

    private void updateSearchState() {
        if (getView() != null) {
            getView().setSearchEnabled(canSearch());
            getView().setSearchQuery(mSearchQuery);
        }
    }

    private void resetSearch() {
        RxHelper.disposeActions(mSearchAction);
        mSearchPlaylistId = null;
        mPlaylistVideos = null;
        mLoadedVideos = null;
        mSearchQuery = null;
        mPlaylistPosition = -1;

        if (getView() != null) {
            getView().setSearchQuery(null);
        }
    }

    /**
     * The videos a search found, of the playlist read whole
     */
    private static final class Found {
        final PlaylistSearch.Videos playlist;
        final List<Video> videos;

        Found(PlaylistSearch.Videos playlist, List<Video> videos) {
            this.playlist = playlist;
            this.videos = videos;
        }
    }
}
