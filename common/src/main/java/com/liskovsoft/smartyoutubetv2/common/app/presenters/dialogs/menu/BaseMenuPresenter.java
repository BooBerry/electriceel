package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu;

import android.content.Context;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCallback;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.AccountSelectionPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.AppUpdatePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter.VideoMenuCallback;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.WatchLaterManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeRowsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeScreenPlaylistsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.youtubeapi.playlist.LocalPlaylistException;
import com.liskovsoft.youtubeapi.playlist.PlaylistMergeResult;
import com.liskovsoft.youtubeapi.service.YouTubeMediaItemService;
import io.reactivex.Observable;

import java.util.ArrayList;
import java.util.List;

public abstract class BaseMenuPresenter extends BasePresenter<Void> {
    private static final String LIKED_PLAYLIST_ID = "LL"; // Liked videos (see BrowseApiHelper.LIKED_PLAYLIST)
    private final MediaServiceManager mServiceManager;
    private boolean mIsPinToSidebarEnabled;
    private boolean mIsSaveRemovePlaylistEnabled;
    private boolean mIsCreatePlaylistEnabled;
    private boolean mIsCreateLocalPlaylistEnabled;
    private boolean mIsAccountSelectionEnabled;
    private boolean mIsAddToNewPlaylistEnabled;
    private boolean mIsToggleHistoryEnabled;
    private boolean mIsClearHistoryEnabled;
    private boolean mIsUpdateCheckEnabled;
    private boolean mIsExcludeFromContentBlockEnabled;
    private boolean mIsRenamePlaylistEnabled;
    private boolean mIsCopyPlaylistToYouTubeEnabled;
    private boolean mIsMergePlaylistEnabled;
    private boolean mIsAddToHomeScreenEnabled;
    private boolean mIsAddToHomeRowsEnabled;

    protected BaseMenuPresenter(Context context) {
        super(context);
        mServiceManager = MediaServiceManager.instance();
        updateEnabledMenuItems();
    }

    protected abstract Video getVideo();
    protected BrowseSection getSection() { return null; }

    /**
     * The menu whose items are shown (see MainUIData.MENU_VIDEOS...)
     */
    protected int getMenu() {
        return MainUIData.MENU_VIDEOS;
    }

    protected abstract AppDialogPresenter getDialogPresenter();
    protected abstract VideoMenuCallback getCallback();

    public void closeDialog() {
        if (getDialogPresenter() != null) {
            getDialogPresenter().closeDialog();
        }
        MessageHelpers.cancelToasts();
    }

    protected void appendTogglePinVideoToSidebarButton() {
        if (!mIsPinToSidebarEnabled) {
            return;
        }

        Video original = getVideo();

        if (original == null || (!original.hasPlaylist() && !original.hasVideo() && !original.hasReloadPageKey() && !original.hasChannel())) {
            return;
        }

        boolean isPlaylist = original.hasPlaylist() || original.isPlaylistAsChannel() || (original.hasNestedItems() && original.belongsToUserPlaylists());
        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(
                        getContext().getString(isPlaylist ? R.string.pin_playlist : R.string.pin_channel),
                        optionItem -> {
                            if (original.hasPlaylist()) {
                                togglePinToSidebar(createPinnedPlaylist(original));
                            } else if (original.hasVideo()) {
                                pinChannelOfVideo(original);
                            } else {
                                togglePinToSidebar(createPinnedChannel(original));
                            }
                        }));

        // A video of a playlist (e.g. of the Playlists section): its channel too. Not a card of a whole playlist or a mix: its
        // video is the first one, whose channel isn't the playlist's.
        if (original.hasPlaylist() && original.hasVideo() && original.itemType != MediaItem.TYPE_PLAYLIST) {
            getDialogPresenter().appendSingleButton(
                    UiOptionItem.from(getContext().getString(R.string.pin_channel), optionItem -> pinChannelOfVideo(original)));
        }
    }

    /**
     * The channel of the video: a card may not name it, its metadata does
     */
    private void pinChannelOfVideo(Video original) {
        MessageHelpers.showMessage(getContext(), R.string.wait_data_loading);

        mServiceManager.loadMetadata(
                original,
                metadata -> {
                    Video video = Video.from(original);
                    video.sync(metadata);
                    Video section = createPinnedChannelOfVideo(video);

                    if (section != null) {
                        togglePinToSidebar(section);
                    }
                },
                error -> MessageHelpers.showLongMessage(getContext(), ErrorMessages.describe(error)),
                null
        );
    }

    private void togglePinToSidebar(Video section) {
        BrowsePresenter presenter = BrowsePresenter.instance(getContext());

        // Toggle between pin/unpin while dialog is opened
        boolean isItemPinned = presenter.isItemPinned(section);

        if (isItemPinned && section.getGroup() == null) { // allow deletion only from the Sidebar
            presenter.unpinItem(section);
            MessageHelpers.showMessage(getContext(), getContext().getString(R.string.unpinned_from_sidebar));
        } else {
            presenter.pinItem(section);
            section.setGroup(null);
            MessageHelpers.showMessage(getContext(), getContext().getString(R.string.pinned_to_sidebar));
        }
    }

    private static Video createPinnedPlaylist(Video video) {
        if (video == null) {
            return null;
        }

        Video section = Video.from(video);
        section.videoId = section.channelId = section.reloadPageKey = null; // reset to proper comparison
        section.title = video.createPlaylistTitle();

        return section;
    }

    private static Video createPinnedChannel(Video video) {
        if (video == null) {
            return null;
        }

        Video section = Video.from(video);
        section.videoId = section.playlistId = section.playlistParams = null; // reset to proper comparison
        section.title = video.createChannelTitle();

        return section;
    }

    /**
     * Named after the channel only: Video.createChannelTitle adds the playlist of a video of one. Without the reload key of the
     * video's row and the video's media item (see Video.sync): the section would load that row, not the channel (see
     * ContentService.getGroup, ChannelUploadsPresenter.obtainUploadsObservable).
     * @return null when the metadata doesn't name the channel (e.g. a private video of a playlist)
     */
    private static Video createPinnedChannelOfVideo(Video video) {
        if (!video.hasChannel()) {
            return null;
        }

        Video section = createPinnedChannel(video);
        String author = video.getAuthor();

        if (author != null) {
            section.title = author;
        }

        section.reloadPageKey = null;
        section.mediaItem = null;

        return section;
    }

    /**
     * The channel of the card (a channel, or a video of it) as a row of Home of its uploads, for the current account
     * (see HomeRowsData). Not a playlist: its channel is the playlist ("VL" + its id).
     */
    protected void appendToggleHomeRowButton() {
        if (!mIsAddToHomeRowsEnabled) {
            return;
        }

        Video original = getVideo();

        if (original == null || original.isChapter || original.isPlaylistAsChannel() || original.channelGroupId != null
                || (!original.hasVideo() && !original.isChannel())) {
            return;
        }

        HomeRowsData data = HomeRowsData.instance(getContext());
        // A card of the row of its channel in Home
        String rowChannelId = original.hasChannel() ? null : BrowsePresenter.instance(getContext()).findAddedHomeRowChannelId(original);
        // It does what it says: a card that doesn't name its channel adds it, the channel is known once it's pressed
        boolean isAdded = data.isChannelAdded(rowChannelId != null ? rowChannelId : original.channelId);

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(
                        getContext().getString(isAdded ? R.string.remove_channel_from_home : R.string.add_channel_to_home),
                        optionItem -> {
                            String title = original.isChannel() ? original.getTitle() : original.getAuthor();

                            if (rowChannelId != null) {
                                setHomeRow(rowChannelId, title, !isAdded);
                                return;
                            }

                            // A video whose card doesn't name its channel gets it from its metadata
                            if (original.hasChannel() && (title != null || !original.hasVideo())) {
                                setHomeRow(original.channelId, title, !isAdded);
                                return;
                            }

                            MessageHelpers.showMessage(getContext(), R.string.wait_data_loading);

                            mServiceManager.loadMetadata(
                                    original,
                                    metadata -> {
                                        Video video = Video.from(original);
                                        video.sync(metadata);
                                        setHomeRow(video.channelId, video.getAuthor(), !isAdded);
                                    }
                            );
                        }));
    }

    /**
     * Subscriptions, or a channel added to the sidebar, as a row of Home (see HomeRowsData)
     */
    protected void appendToggleSectionHomeRowButton() {
        if (!mIsAddToHomeRowsEnabled) {
            return;
        }

        BrowseSection section = getSection();
        Video channel = getVideo();
        HomeRowsData data = HomeRowsData.instance(getContext());
        boolean isAdded;

        if (section == null) {
            return;
        } else if (section.getId() == MediaGroup.TYPE_SUBSCRIPTIONS && channel == null) {
            isAdded = data.isSubscriptionsAdded();
        } else if (channel != null && channel.isChannel() && !channel.isPlaylistAsChannel() && channel.channelGroupId == null) {
            isAdded = data.isChannelAdded(channel.channelId);
        } else {
            return;
        }

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(
                        getContext().getString(isAdded ? R.string.remove_from_home_rows : R.string.add_to_home_rows),
                        optionItem -> {
                            if (channel == null) {
                                data.setSubscriptionsAdded(!isAdded);
                                onHomeRowToggled(!isAdded);
                            } else {
                                setHomeRow(channel.channelId, channel.getTitle(), !isAdded);
                            }
                        }));
    }

    private void setHomeRow(String channelId, String title, boolean add) {
        if (channelId == null) {
            return;
        }

        HomeRowsData data = HomeRowsData.instance(getContext());

        if (add) {
            data.addChannel(channelId, title);
        } else {
            data.removeChannel(channelId);
        }

        onHomeRowToggled(add);
    }

    private void onHomeRowToggled(boolean isAdded) {
        closeDialog();
        MessageHelpers.showMessage(getContext(), isAdded ? R.string.added_to_home_rows : R.string.removed_from_home_rows);
        BrowsePresenter.instance(getContext()).updateHomeRows();
    }

    /**
     * The playlist as a channel of the launcher's home screen, for the current account (see HomeScreenPlaylistsData)
     */
    protected void appendToggleHomeScreenPlaylistButton() {
        if (!mIsAddToHomeScreenEnabled || !HomeScreenPlaylistsData.isSupported(getContext())) {
            return;
        }

        Video original = getVideo();
        String playlistId = original != null ? original.findPlaylistId() : null;

        if (playlistId == null) {
            return;
        }

        HomeScreenPlaylistsData data = HomeScreenPlaylistsData.instance(getContext());

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(
                        getContext().getString(data.contains(playlistId) ? R.string.remove_playlist_from_home_screen : R.string.add_playlist_to_home_screen),
                        optionItem -> {
                            boolean isAdded = data.contains(playlistId);

                            if (isAdded) {
                                data.remove(playlistId);
                            } else {
                                data.add(playlistId, createHomeScreenTitle(original));
                            }

                            Utils.updateChannels(getContext());
                            closeDialog();
                            MessageHelpers.showMessage(getContext(), isAdded ? R.string.removed_from_home_screen : R.string.added_to_home_screen);
                        }));
    }

    /**
     * A card is the playlist itself. A video in it is named after the playlist, as when it's added to the sidebar.
     */
    private String createHomeScreenTitle(Video video) {
        String title = video.hasVideo() ? video.createPlaylistTitle() : video.getTitle();

        return title != null && !title.isEmpty() ? title : getContext().getString(R.string.playlist);
    }

    protected void appendUnpinVideoFromSidebarButton() {
        if (!mIsPinToSidebarEnabled) {
            return;
        }

        Video video = getVideo();

        if (video == null || (!video.hasPlaylist() && !video.hasReloadPageKey() && !video.hasChannel())) {
            return;
        }

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(getContext().getString(R.string.unpin_from_sidebar),
                        optionItem -> {
                            togglePinToSidebar(video);
                            closeDialog();
                        }));
    }

    protected void appendUnpinSectionFromSidebarButton() {
        if (!mIsPinToSidebarEnabled) {
            return;
        }

        BrowseSection section = getSection();

        if (section == null || section.getId() == MediaGroup.TYPE_SETTINGS || getVideo() != null) {
            return;
        }

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(getContext().getString(R.string.unpin_from_sidebar),
                        optionItem -> {
                            BrowsePresenter.instance(getContext()).enableSection(section.getId(), false);
                            closeDialog();
                        }));
    }

    protected void appendAccountSelectionButton() {
        if (!mIsAccountSelectionEnabled) {
            return;
        }

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(
                        getContext().getString(R.string.dialog_account_list),
                        optionItem -> AccountSelectionPresenter.instance(getContext()).show(true)
                ));
    }

    protected void appendSaveRemovePlaylistButton() {
        if (!mIsSaveRemovePlaylistEnabled) {
            return;
        }

        Video original = getVideo();

        if (original == null || (!original.hasPlaylist() && !original.isPlaylistAsChannel() && !original.belongsToUserPlaylists())) {
            return;
        }

        if (original.belongsToUserPlaylists() && isBuiltInPlaylist(original)) {
            return;
        }

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(
                        getContext().getString(original.belongsToUserPlaylists()? R.string.delete_playlist : R.string.save_playlist),
                        optionItem -> {
                            if (original.hasPlaylist()) {
                                syncToggleSaveRemovePlaylist(original, null);
                            } else if (original.belongsToUserPlaylists()) {
                                // NOTE: Can't get empty playlist id. Empty playlist doesn't contain videos.
                                mServiceManager.loadChannelUploads(
                                        original,
                                        mediaGroup -> {
                                            String playlistId = getFirstPlaylistId(mediaGroup);

                                            if (playlistId != null) {
                                                syncToggleSaveRemovePlaylist(original, playlistId);
                                            } else {
                                                // Empty playlist fix. Get 'add to playlist' infos
                                                mServiceManager.getPlaylistInfos(playlistInfos -> {
                                                    List<PlaylistInfo> infos = Helpers.filter(playlistInfos, value -> Helpers.equals(
                                                            value.getTitle(), original.getTitle()));

                                                    String playlistId2 = null;

                                                    // Multiple playlists may share same name
                                                    if (infos != null && infos.size() == 1) {
                                                        playlistId2 = infos.get(0).getPlaylistId();
                                                    }

                                                    syncToggleSaveRemovePlaylist(original, playlistId2);
                                                });
                                            }
                                        }
                                );
                            } else {
                                mServiceManager.loadChannelPlaylist(
                                        original,
                                        mediaGroup -> syncToggleSaveRemovePlaylist(original, getFirstPlaylistId(mediaGroup))
                                );
                            }
                        }
                ));
    }

    /**
     * Watch later and Liked videos: YouTube's own, they can't be deleted or renamed (see PlaylistService.removePlaylist and
     * PlaylistServiceWrapper.renameCachedPlaylist)
     */
    private static boolean isBuiltInPlaylist(Video video) {
        return Helpers.equalsAny(video.findPlaylistId(), WatchLaterManager.WATCH_LATER_PLAYLIST_ID, LIKED_PLAYLIST_ID);
    }

    private void syncToggleSaveRemovePlaylist(Video original, String playlistId) {
        Video video = Video.from(original);

        // Need correct playlist title to further comparison (decide whether save or remove)
        if (original.getGroup() != null && original.belongsToSamePlaylistGroup()) {
            video.title = original.getGroup().getTitle();
        }

        if (!original.hasPlaylist() && playlistId != null) {
            video.playlistId = playlistId;
        }

        toggleSaveRemovePlaylist(video);
    }

    private void toggleSaveRemovePlaylist(Video video) {
        mServiceManager.loadPlaylists(video, group -> {
            if (group.getMediaItems() == null)
                return;

            boolean isSaved = false;

            for (MediaItem playlist : group.getMediaItems()) {
                if (playlist.getTitle().contains(video.getTitle())) {
                    isSaved = true;
                    break;
                }
            }

            if (isSaved && video.belongsToUserPlaylists()) { // allow deletion only from the Playlists section
                if (video.playlistId == null) {
                    MessageHelpers.showMessage(getContext(), R.string.cant_delete_empty_playlist);
                } else {
                    AppDialogUtil.showConfirmationDialog(getContext(), getContext().getString(R.string.delete_playlist_fmt, video.title), () -> {
                        removePlaylist(video);
                        closeDialog();
                    });
                }
            } else {
                savePlaylist(video);
            }
        });
    }

    private void removePlaylist(Video video) {
        MediaItemService manager = YouTubeMediaItemService.instance();
        Observable<Void> action = manager.removePlaylistObserve(video.playlistId);
        RxHelper.execute(action,
                (error) -> MessageHelpers.showMessage(getContext(), ErrorMessages.describe(error)),
                () -> {
                    if (getCallback() != null) {
                        getCallback().onItemAction(getVideo(), VideoMenuCallback.ACTION_REMOVE);
                    }
                    GeneralData.instance(getContext()).setPlaylistOrder(video.playlistId, -1);
                    MessageHelpers.showMessage(getContext(), getContext().getString(R.string.removed_from_playlists));
                }
        );
    }

    private void savePlaylist(Video video) {
        MediaItemService manager = YouTubeMediaItemService.instance();
        Observable<Void> action = video.mediaItem != null && video.mediaItem.getPlaylistId() != null ? manager.savePlaylistObserve(video.mediaItem) : manager.savePlaylistObserve(video.playlistId);
        RxHelper.execute(action,
                (error) -> MessageHelpers.showMessage(getContext(), ErrorMessages.describe(error)),
                () -> MessageHelpers.showMessage(getContext(), getContext().getString(R.string.saved_to_playlists))
        );
    }

    private String getFirstPlaylistId(MediaGroup mediaGroup) {
        if (mediaGroup != null && mediaGroup.getMediaItems() != null) {
            MediaItem first = mediaGroup.getMediaItems().get(0);
            return first.getPlaylistId();
        }

        return null;
    }

    protected void appendCreatePlaylistButton() {
        if (!mIsCreatePlaylistEnabled) {
            return;
        }

        Video original = getVideo() != null ? getVideo() : new Video();

        BrowsePresenter presenter = BrowsePresenter.instance(getContext());

        if (original.hasVideo() || !(presenter.isPlaylistsSection() && presenter.inForeground())) {
            return;
        }

        getDialogPresenter().appendSingleButton(createPlaylistButton(R.string.create_playlist, optionItem -> showCreatePlaylistDialog(original)));
    }

    /**
     * Only offered signed in: signed out, Create playlist already keeps the playlist on this device
     */
    protected void appendCreateLocalPlaylistButton() {
        if (!mIsCreateLocalPlaylistEnabled) {
            return;
        }

        Video original = getVideo() != null ? getVideo() : new Video();

        BrowsePresenter presenter = BrowsePresenter.instance(getContext());

        if (original.hasVideo() || !(presenter.isPlaylistsSection() && presenter.inForeground())) {
            return;
        }

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(
                        getContext().getString(R.string.create_local_playlist),
                        optionItem -> showCreateLocalPlaylistDialog()
                ));
    }

    private void showCreateLocalPlaylistDialog() {
        closeDialog();
        SimpleEditDialog.show(
                getContext(),
                getContext().getString(R.string.create_local_playlist),
                getContext().getString(R.string.create_playlist_note),
                null,
                newValue -> {
                    RxHelper.execute(
                            YouTubeMediaItemService.instance().createLocalPlaylistObserve(newValue),
                            (error) -> MessageHelpers.showMessage(getContext(), error.getLocalizedMessage()),
                            () -> BrowsePresenter.instance(getContext()).refresh()
                    );
                    return true;
                });
    }

    protected void appendAddToNewPlaylistButton() {
        if (!mIsAddToNewPlaylistEnabled) {
            return;
        }

        Video original = getVideo() != null ? getVideo() : new Video();

        if (!original.hasVideo()) {
            return;
        }

        getDialogPresenter().appendSingleButton(createPlaylistButton(R.string.add_video_to_new_playlist, optionItem -> showCreatePlaylistDialog(original)));
    }

    /**
     * A button that creates a playlist on YouTube. Greyed out, saying why, when the account has no channel: YouTube refuses
     * to create the playlist then. Signed out, the playlist is kept on this device.
     */
    private OptionItem createPlaylistButton(int titleResId, OptionCallback callback) {
        Account account = getSignInService().isSigned() ? getSignInService().getSelectedAccount() : null;
        boolean hasChannel = account == null || account.hasChannel();

        OptionItem button = UiOptionItem.from(getContext().getString(titleResId),
                hasChannel ? null : getContext().getString(R.string.create_playlist_requires_channel),
                callback);
        button.setEnabled(hasChannel);

        return button;
    }

    private void showCreatePlaylistDialog(Video video) {
        closeDialog();
        String title = getContext().getString(R.string.create_playlist);
        SimpleEditDialog.show(
                getContext(),
                title,
                // Signed out, the playlist is kept on this device only
                getSignInService().isSigned() ? title : getContext().getString(R.string.create_playlist_note),
                null,
                newValue -> {
                    MediaItemService manager = YouTubeMediaItemService.instance();
                    MediaItem mediaItem = null;
                    if (video.hasVideo()) {
                        mediaItem = video.mediaItem != null ? video.mediaItem : SimpleMediaItem.from(video);
                    }
                    Observable<Void> action =
                            manager.createPlaylistObserve(newValue, mediaItem);
                    RxHelper.execute(
                            action,
                            (error) -> {
                                if (!(error instanceof LocalPlaylistException)) {
                                    MessageHelpers.showMessage(getContext(), ErrorMessages.describe(error));
                                    return;
                                }

                                // Signed in, YouTube refused it: the playlist was kept on this device only
                                MessageHelpers.showLongMessage(getContext(), R.string.create_playlist_note);
                                if (!video.hasVideo()) { // Playlists section
                                    BrowsePresenter.instance(getContext()).refresh();
                                }
                            },
                            () -> {
                                if (!video.hasVideo()) { // Playlists section
                                    BrowsePresenter.instance(getContext()).refresh();
                                } else {
                                    MessageHelpers.showMessage(getContext(), getContext().getString(R.string.saved_to_playlists));
                                }
                            }
                    );
                    return true;
                });
    }

    protected void appendCopyPlaylistToYouTubeButton() {
        if (!mIsCopyPlaylistToYouTubeEnabled) {
            return;
        }

        Video original = getVideo();

        BrowsePresenter presenter = BrowsePresenter.instance(getContext());

        if (original == null || !(presenter.isPlaylistsSection() && presenter.inForeground())
                || !YouTubeMediaItemService.instance().isLocalPlaylist(original.playlistId)) {
            return;
        }

        getDialogPresenter().appendSingleButton(createPlaylistButton(R.string.copy_playlist_to_youtube, optionItem -> copyPlaylistToYouTube(original)));
    }

    private void copyPlaylistToYouTube(Video video) {
        closeDialog();
        RxHelper.execute(
                YouTubeMediaItemService.instance().copyPlaylistToYouTubeObserve(video.playlistId),
                (error) -> MessageHelpers.showMessage(getContext(), ErrorMessages.describe(error)),
                () -> {
                    MessageHelpers.showMessage(getContext(), R.string.copied_to_youtube);
                    BrowsePresenter.instance(getContext()).refresh();
                }
        );
    }

    /**
     * Of a playlist kept on this device: its videos are added to a playlist on YouTube that's picked, the ones that one hasn't yet.
     * Signed in only (see VideoMenuPresenter.initMenuMapping).
     */
    protected void appendMergePlaylistButton() {
        if (!mIsMergePlaylistEnabled) {
            return;
        }

        Video original = getVideo();

        BrowsePresenter presenter = BrowsePresenter.instance(getContext());

        if (original == null || !(presenter.isPlaylistsSection() && presenter.inForeground())
                || !YouTubeMediaItemService.instance().isLocalPlaylist(original.playlistId)) {
            return;
        }

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(getContext().getString(R.string.merge_playlist), optionItem -> loadMergeTargets(original)));
    }

    private void loadMergeTargets(Video video) {
        MessageHelpers.showMessage(getContext(), R.string.wait_data_loading);
        RxHelper.execute(
                YouTubeMediaItemService.instance().getPlaylistsInfoObserve(null),
                playlistInfos -> showMergePlaylistDialog(video, playlistInfos),
                error -> MessageHelpers.showMessage(getContext(), ErrorMessages.describe(error))
        );
    }

    /**
     * The playlists on YouTube the videos can go to: the account's own and Watch later, in the order of Add to playlist. Not the ones
     * kept on this device, and not Liked videos: a video added to it is liked.
     */
    private void showMergePlaylistDialog(Video video, List<PlaylistInfo> playlistInfos) {
        YouTubeMediaItemService itemService = YouTubeMediaItemService.instance();
        List<OptionItem> options = new ArrayList<>();

        if (playlistInfos != null) {
            if (MainUIData.instance(getContext()).getAddToPlaylistSorting() == MainUIData.ADD_TO_PLAYLIST_SORTING_NAME) {
                playlistInfos = itemService.sortPlaylistsByTitle(playlistInfos);
            }

            for (PlaylistInfo playlistInfo : playlistInfos) {
                if (itemService.isKeptOnDevice(playlistInfo) || LIKED_PLAYLIST_ID.equals(playlistInfo.getPlaylistId())) {
                    continue;
                }

                options.add(UiOptionItem.from(playlistInfo.getTitle(), optionItem -> confirmMergePlaylist(video, playlistInfo)));
            }
        }

        if (options.isEmpty()) {
            MessageHelpers.showMessage(getContext(), R.string.no_youtube_playlists);
            return;
        }

        MessageHelpers.cancelToasts();
        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());
        String title = getContext().getString(R.string.merge_playlist_into, video.getTitle());
        dialogPresenter.appendStringsCategory(title, options);
        dialogPresenter.showDialog(title);
    }

    private void confirmMergePlaylist(Video video, PlaylistInfo target) {
        AppDialogUtil.showConfirmationDialog(getContext(),
                getContext().getString(R.string.merge_playlist_confirm, video.getTitle(), target.getTitle()),
                () -> {
                    closeDialog();
                    mergePlaylist(video, target);
                });
    }

    private void mergePlaylist(Video video, PlaylistInfo target) {
        // One request a video: a big playlist takes a while
        MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.merging_playlist, target.getTitle()));
        RxHelper.execute(
                YouTubeMediaItemService.instance().mergePlaylistToYouTubeObserve(video.playlistId, target.getPlaylistId()),
                result -> {
                    // Into Watch later: its videos count in the app right away, as when added one by one (see AppDialogUtil)
                    for (String videoId : result.getAddedVideoIds()) {
                        WatchLaterManager.onPlaylistEdited(getContext(), target.getPlaylistId(), Video.from(videoId), true);
                    }

                    MessageHelpers.showLongMessage(getContext(), getMergeMessage(video, target, result));

                    if (result.getAddedCount() > 0) {
                        BrowsePresenter.instance(getContext()).refresh();
                    }
                },
                error -> MessageHelpers.showLongMessage(getContext(), ErrorMessages.describe(error))
        );
    }

    private String getMergeMessage(Video video, PlaylistInfo target, PlaylistMergeResult result) {
        int added = result.getAddedCount();
        int existing = result.getExistingCount();
        int failed = result.getFailedCount();

        if (added == 0 && existing == 0 && failed == 0) {
            return getContext().getString(R.string.merge_playlist_empty, video.getTitle());
        }

        if (added == 0 && failed == 0) {
            return getContext().getString(R.string.merge_playlist_all_there, target.getTitle());
        }

        StringBuilder message = new StringBuilder(
                getContext().getResources().getQuantityString(R.plurals.merge_playlist_added, added, added, target.getTitle()));

        if (existing > 0) {
            message.append('\n').append(getContext().getResources().getQuantityString(R.plurals.merge_playlist_existing, existing, existing));
        }

        if (failed > 0) {
            message.append('\n').append(getContext().getResources().getQuantityString(R.plurals.merge_playlist_failed, failed, failed));
        }

        return message.toString();
    }

    protected void appendRenamePlaylistButton() {
        if (!mIsRenamePlaylistEnabled) {
            return;
        }

        Video original = getVideo();

        BrowsePresenter presenter = BrowsePresenter.instance(getContext());

        if (original == null || !(presenter.isPlaylistsSection() && presenter.inForeground()) || isBuiltInPlaylist(original)) {
            return;
        }

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(
                        getContext().getString(R.string.rename_playlist),
                        optionItem -> showRenamePlaylistDialog(original)
                ));
    }

    private void showRenamePlaylistDialog(Video video) {
        if (video.hasPlaylist()) {
            showRenamePlaylistDialogSimple(video);
        } else {
            showRenamePlaylistDialogUploads(video);
        }
    }

    private void showRenamePlaylistDialogUploads(Video video) {
        MessageHelpers.showMessage(getContext(), R.string.wait_data_loading);
        mServiceManager.loadChannelUploads(
                video,
                mediaGroup -> {
                    if (mediaGroup.getMediaItems() == null) { // crash fix
                        return;
                    }

                    MediaItem firstItem = mediaGroup.getMediaItems().get(0);
                    video.playlistId = firstItem.getPlaylistId();

                    showRenamePlaylistDialogSimple(video);
                }
        );
    }

    private void showRenamePlaylistDialogSimple(Video video) {
        if (video.getPlaylistId() == null) {
            MessageHelpers.showMessage(getContext(), R.string.cant_rename_empty_playlist);
            return;
        }

        closeDialog();

        SimpleEditDialog.show(
                getContext(),
                getContext().getString(R.string.rename_playlist),
                video.getTitle(),
                newValue -> {
                    MediaItemService manager = YouTubeMediaItemService.instance();
                    Observable<Void> action = manager.renamePlaylistObserve(video.getPlaylistId(), newValue);
                    RxHelper.execute(
                            action,
                            (error) -> MessageHelpers.showMessage(getContext(), R.string.owned_playlist_warning),
                            () -> {
                                video.title = newValue;
                                BrowsePresenter.instance(getContext()).syncItem(video);

                                if (HomeScreenPlaylistsData.instance(getContext()).rename(video.getPlaylistId(), newValue)) {
                                    Utils.updateChannels(getContext());
                                }
                            }
                    );
                    return true;
                });
    }

    protected void appendToggleHistoryButton() {
        if (!mIsToggleHistoryEnabled) {
            return;
        }

        Video original = getVideo();

        if (original != null && original.isChapter) {
            return;
        }

        if (getSection() != null && getSection().getId() != MediaGroup.TYPE_HISTORY) {
            return;
        }

        GeneralData generalData = GeneralData.instance(getContext());

        if (generalData.isHistoryPaused()) {
            // Enabled where it was disabled: locally only, or on the account globally too
            appendHistoryStateButton(R.string.enable_history,
                    generalData.getHistoryState() == GeneralData.HISTORY_PAUSED ? GeneralData.HISTORY_ENABLED : GeneralData.HISTORY_AUTO);
        } else {
            appendHistoryStateButton(R.string.disable_history_local, GeneralData.HISTORY_DISABLED);
            appendHistoryStateButton(R.string.disable_history_global, GeneralData.HISTORY_PAUSED);
        }
    }

    private void appendHistoryStateButton(int titleResId, int historyState) {
        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(getContext().getString(titleResId),
                        optionItem -> {
                            mServiceManager.applyHistoryState(getContext(), historyState);
                            getDialogPresenter().closeDialog();
                        }));
    }

    protected void appendClearHistoryButton() {
        if (!mIsClearHistoryEnabled) {
            return;
        }

        BrowsePresenter presenter = BrowsePresenter.instance(getContext());

        if (!(presenter.isHistorySection() && presenter.inForeground())) {
            return;
        }

        getDialogPresenter().appendSingleButton(
                UiOptionItem.from(getContext().getString(R.string.clear_history),
                        optionItem -> AppDialogUtil.showConfirmationDialog(getContext(),
                                getContext().getString(R.string.clear_history), () -> {
                                    mServiceManager.clearHistory(getContext(), () -> {
                                        getDialogPresenter().closeDialog();
                                        presenter.refresh();
                                    });
                        })));
    }

    protected void appendUpdateCheckButton() {
        if (!mIsUpdateCheckEnabled) {
            return;
        }

        getDialogPresenter().appendSingleButton(AppUpdatePresenter.createCheckButton(getContext()));
    }

    protected void appendToggleExcludeFromContentBlockButton() {
        if (!mIsExcludeFromContentBlockEnabled) {
            return;
        }

        Video original = getVideo();

        if (original == null || !(original.hasChannel() || original.hasVideo())) {
            return;
        }

        getDialogPresenter().appendSingleButton(AppDialogUtil.createExcludeFromContentBlockButton(getContext(), original, mServiceManager, this::closeDialog));
    }

    protected void updateEnabledMenuItems() {
        MainUIData mainUIData = MainUIData.instance(getContext());
        int menu = getMenu();

        mIsPinToSidebarEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_PIN_TO_SIDEBAR);
        mIsSaveRemovePlaylistEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_SAVE_REMOVE_PLAYLIST);
        mIsCreatePlaylistEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_CREATE_PLAYLIST);
        mIsCreateLocalPlaylistEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_CREATE_LOCAL_PLAYLIST);
        mIsRenamePlaylistEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_RENAME_PLAYLIST);
        mIsCopyPlaylistToYouTubeEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_COPY_PLAYLIST_TO_YOUTUBE);
        mIsMergePlaylistEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_MERGE_PLAYLIST);
        mIsAddToHomeScreenEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_ADD_TO_HOME_SCREEN);
        mIsAddToHomeRowsEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_ADD_TO_HOME_ROWS);
        // Another account would leave Child mode (it's kept per account)
        mIsAccountSelectionEnabled = !GeneralData.instance(getContext()).isChildModeEnabled() && mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_SELECT_ACCOUNT);
        mIsAddToNewPlaylistEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_ADD_TO_NEW_PLAYLIST);
        mIsToggleHistoryEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_TOGGLE_HISTORY);
        mIsClearHistoryEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_CLEAR_HISTORY);
        mIsUpdateCheckEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_UPDATE_CHECK);
        mIsExcludeFromContentBlockEnabled = mainUIData.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_EXCLUDE_FROM_CONTENT_BLOCK);
    }
}
