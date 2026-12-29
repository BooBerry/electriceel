package com.liskovsoft.smartyoutubetv2.common.app.models.data;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.mediaserviceinterfaces.data.ItemGroup;
import com.liskovsoft.mediaserviceinterfaces.data.ChapterItem;
import com.liskovsoft.mediaserviceinterfaces.data.Collaborator;
import com.liskovsoft.mediaserviceinterfaces.data.DislikeData;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.ItemGroup.Item;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.mediaserviceinterfaces.data.NotificationState;
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo;
import com.liskovsoft.sharedutils.helpers.DateHelper;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.misc.AiLabelManager;
import com.liskovsoft.smartyoutubetv2.common.misc.AiSListManager;
import com.liskovsoft.smartyoutubetv2.common.misc.BlockedChannelManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.FilterExclusionData;
import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.googlecommon.common.helpers.ServiceHelper;
import com.liskovsoft.googlecommon.common.helpers.YouTubeHelper;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/**
 * Video is an object that holds the various metadata associated with a single video.
 */
public final class Video {
    public static final String PLAYLIST_LIKED_MUSIC = "LM";
    public static final String TERTIARY_TEXT_DELIM = "•";
    public static final long MAX_LIVE_DURATION_MS = 24 * 60 * 60 * 1_000;
    public static final float MIN_WATCHED_PERCENT = 10; // min value for immediately closed videos
    private static final int MAX_AUTHOR_LENGTH_CHARS = 20;
    private static final String BLACK_PLACEHOLDER_URL = "https://via.placeholder.com/1280x720/000000/000000";
    private static final String PLAYLIST_CHANNEL_ID_PREFIX = "VL"; // a playlist page is opened as a channel "VL<playlist id>"
    public int id;
    public String title;
    public String deArrowTitle;
    /**
     * The title as its channel wrote it, untranslated (see UnlocalizedTitleManager). DeArrow's title goes before it.
     */
    public String unlocalizedTitle;
    /**
     * As unlocalizedTitle, of the video the card of a mix or a playlist plays: the player shows it, the card keeps its own title
     */
    public String unlocalizedVideoTitle;
    public CharSequence secondTitle;
    /**
     * The channel the second title starts with, null when it doesn't or it isn't known, e.g. a card kept from an earlier run (see
     * MediaItem.getSecondTitleChannel)
     */
    public String secondTitleChannel;
    private String metadataTitle;
    /**
     * The metadataTitle says why the video doesn't play, or when it will (see sync(MediaItemFormatInfo)): no title goes before it
     */
    private boolean isMetadataTitleReason;
    private CharSequence metadataSecondTitle;
    public String description;
    public String howThisWasMade; // YouTube's section of the description, e.g. "Made with AI" (see MediaItemMetadata)
    public String category;
    public int itemType = -1;
    public String channelId;
    public String channelHandle;
    public int aiMarkList = -1; // AiSListFilterData.LIST_* the card is marked for (its channel's list, or YouTube's label of the video), or -1
    public boolean isCollaboration; // marked as a collaboration (see CollaborationManager)
    public boolean isInWatchLater; // marked as in Watch later (see WatchLaterManager)
    public boolean isShowMarked; // marked as a show (see ShowsData)
    public boolean isMembersMarked; // marked as a video only the channel's members watch (see MembersData)
    public boolean isStreamedMarked; // marked as a live stream that ended (see StreamedData)
    public boolean isLiveMarked; // marked as a stream that's live now (see StreamedData)
    public boolean isTopChannelMarked; // marked as a channel of a row of channels (see TopChannelsData)
    public boolean isExploreTopicMarked; // marked as a topic of a row of topics (see ExploreTopicsData)
    public int categoryMarks; // the categories marked in Home, bits by the index of the filter (see CategoryFilterData.all)
    public boolean isDateAdded; // the date of a short is in the second title (see ShortsDateManager)
    public String videoId;
    public String playlistId;
    public String remotePlaylistId;
    public int playlistIndex = -1;
    public String playlistParams;
    public String reloadPageKey;
    public String bgImageUrl;
    public String cardImageUrl;
    public String altCardImageUrl;
    public String author;
    public String badge;
    public String previewUrl;
    public float percentWatched = -1;
    public int startTimeSeconds;
    /**
     * FIX (fork): as YouTube told them, -1 for not told. The two above change as it's played here, YouTube's don't with the history paused.
     */
    private float mServicePercent = -1;
    private int mServiceStartSec = -1;
    /**
     * The percents are of playing here, though they may be the same as YouTube's
     */
    private boolean mIsPlayedHere;
    public MediaItem mediaItem;
    public MediaItem nextMediaItem;
    public MediaItem shuffleMediaItem;
    public PlaylistInfo playlistInfo;
    public boolean hasNewContent;
    public boolean isLive;
    public boolean isUpcoming;
    public boolean isUnplayable;
    public boolean isShorts;
    public boolean isChapter;
    public boolean isMovie;
    public boolean isShow; // a show (podcast) of episodes, see MediaItem.isShow()
    /**
     * Only the channel's members watch it: the label of its badge ("Members only", "Members first", translated), empty without one, null
     * for any other video (see MediaItem.getMembersLabel)
     */
    public String membersLabel;
    /**
     * The labels of the grey badges before the info ("New", "4K", "CC"), null or empty without one (see MediaItem.getDescBadges)
     */
    public List<String> descBadges;
    /**
     * The tab of a channel's page it opens (e.g. "Videos" at the end of the page), one of MediaItem.CHANNEL_TAB_*
     * (see MediaItem.getChannelTab)
     */
    public int channelTab;
    public boolean isSubscribed;
    public boolean isRemote;
    public int groupPosition = -1; // group position in multi-grid fragments
    public String clickTrackingParams;
    public boolean isSynced;
    public final long timestamp = System.currentTimeMillis();
    public int sectionId = -1;
    public String channelGroupId;
    public long startTimeMs;
    public long pendingPosMs;
    public boolean fromQueue;
    /**
     * Added to the playback queue (Add to queue, Play next, the phone's queue, a link's add_to_queue) and not played yet: Close and
     * Pause after each video go on with it. Not a video played before, which the queue keeps too (e.g. the next one after Previous):
     * fromQueue only says it's in the queue already.
     */
    public boolean isQueued;
    public boolean fromCrashRestorer;
    /**
     * Opened again by a reload (e.g. ErrorFixerController's): it stays where it was, even near its end (see VideoStateController)
     */
    public boolean fromReload;
    public boolean isPending;
    public boolean finishOnEnded;
    public boolean incognito;
    public String likeCount;
    /**
     * Return YouTube Dislike's alone (see sync(DislikeData)), null when it gave none: YouTube's metadata doesn't tell it
     */
    public String dislikeCount;
    /**
     * As YouTube words it ("212", "1.1K"), null when it doesn't tell it (see MediaItemMetadata#getCommentCount)
     */
    public String commentCount;
    public String subscriberCount;
    public float volume = 1.0f;
    public boolean deArrowProcessed;
    public boolean isLiveEnd;
    public boolean isShuffled;
    public String searchQuery;
    private int startSegmentNum;
    private long liveDurationMs = -1;
    private long durationMs = -1;
    /**
     * When its position was told (see getPositionMs): with the video, but for a home screen card's (see setProgress)
     */
    private long positionTimeMs = timestamp;
    private WeakReference<VideoGroup> group; // Memory leak fix. Used to get next page when scrolling.
    public List<NotificationState> notificationStates;
    /**
     * The channels of a collaboration, the uploader's first, as channel items (see from(Collaborator)). Empty for one channel's video.
     * Once the metadata is synced.
     */
    public List<Video> collaborators = Collections.emptyList();

    public Video() {
       // NOP
    }

    private Video(
            final int id,
            final String category,
            final String title,
            final String desc,
            final String videoId,
            final String bgImageUrl,
            final String cardImageUrl,
            final String author) {
        this.id = id;
        this.category = category;
        this.title = title;
        this.secondTitle = desc;
        this.videoId = videoId;
        this.bgImageUrl = bgImageUrl;
        this.cardImageUrl = cardImageUrl;
        this.author = author;
    }

    public static Video from(MediaItem item) {
        if (item == null) {
            return null;
        }

        Video video = new Video();

        video.id = item.getId();
        video.title = item.getTitle();
        video.secondTitle = item.getSecondTitle();
        video.secondTitleChannel = item.getSecondTitleChannel();
        video.category = item.getContentType();
        video.itemType = item.getType();
        video.videoId = item.getVideoId();
        video.channelId = item.getChannelId();
        video.channelHandle = item.getChannelHandle();
        video.bgImageUrl = item.getBackgroundImageUrl();
        video.cardImageUrl = item.getCardImageUrl();
        video.author = item.getAuthor();
        video.percentWatched = item.getPercentWatched();
        video.startTimeSeconds = item.getStartTimeSeconds();
        video.mServicePercent = video.percentWatched;
        video.mServiceStartSec = video.startTimeSeconds;
        video.badge = item.getBadgeText();
        video.hasNewContent = item.hasNewContent();
        video.previewUrl = item.getVideoPreviewUrl();
        video.playlistId = item.getPlaylistId();
        video.playlistIndex = item.getPlaylistIndex();
        video.playlistParams = item.getParams();
        video.reloadPageKey = item.getReloadPageKey();
        video.isLive = item.isLive();
        video.isUpcoming = item.isUpcoming();
        // As everything tells a short (see YouTubeHelper.isShort): its card, the row of shorts it makes and the player's Shorts behaviours.
        // Not with the legacy UI's guess: the service marks the shorts of its tiles (see BaseMediaGroup), the others are modern tiles.
        video.isShorts = YouTubeHelper.isShort(item, false);
        video.isMovie = item.isMovie();
        video.isShow = item.isShow();
        video.membersLabel = item.getMembersLabel();
        video.descBadges = item.getDescBadges();
        video.channelTab = item.getChannelTab();
        video.clickTrackingParams = item.getClickTrackingParams();
        video.durationMs = item.getDurationMs();
        video.searchQuery = item.getSearchQuery();
        video.mediaItem = item;

        return video;
    }

    public static Video from(Video item) {
        Video video = new Video();

        video.id = item.id;
        video.title = item.title;
        video.category = item.category;
        video.itemType = item.itemType;
        video.secondTitle = item.secondTitle;
        video.secondTitleChannel = item.secondTitleChannel;
        video.videoId = item.videoId;
        video.channelId = item.channelId;
        video.channelHandle = item.channelHandle;
        video.aiMarkList = item.aiMarkList;
        video.isCollaboration = item.isCollaboration;
        video.isInWatchLater = item.isInWatchLater;
        video.isShowMarked = item.isShowMarked;
        video.isMembersMarked = item.isMembersMarked;
        video.isStreamedMarked = item.isStreamedMarked;
        video.isLiveMarked = item.isLiveMarked;
        video.isTopChannelMarked = item.isTopChannelMarked;
        video.isExploreTopicMarked = item.isExploreTopicMarked;
        video.categoryMarks = item.categoryMarks;
        video.isDateAdded = item.isDateAdded;
        video.bgImageUrl = item.bgImageUrl;
        video.cardImageUrl = item.cardImageUrl;
        video.author = item.author;
        video.percentWatched = item.percentWatched;
        video.mServicePercent = item.mServicePercent;
        video.mServiceStartSec = item.mServiceStartSec;
        video.mIsPlayedHere = item.mIsPlayedHere;
        video.badge = item.badge;
        video.hasNewContent = item.hasNewContent;
        video.previewUrl = item.previewUrl;
        video.playlistId = item.playlistId;
        video.playlistIndex = item.playlistIndex;
        video.playlistParams = item.playlistParams;
        video.reloadPageKey = item.getReloadPageKey();
        video.isLive = item.isLive;
        video.isUpcoming = item.isUpcoming;
        video.isShow = item.isShow;
        video.membersLabel = item.membersLabel;
        video.descBadges = item.descBadges;
        video.channelTab = item.channelTab;
        video.clickTrackingParams = item.clickTrackingParams;
        video.mediaItem = item.mediaItem;
        video.group = item.group;

        return video;
    }

    public static Video from(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return video;
    }

    public static Video from(ChapterItem chapter) {
        Video video = new Video();
        video.isChapter = true;
        video.title = chapter.getTitle();
        video.cardImageUrl = chapter.getCardImageUrl();
        video.startTimeMs = chapter.getStartTimeMs();
        video.badge = ServiceHelper.millisToTimeText(chapter.getStartTimeMs());
        return video;
    }

    public static Video from(ItemGroup group) {
        Video video = new Video();
        video.title = group.getTitle();
        video.cardImageUrl = group.getIconUrl();
        video.channelGroupId = group.getId();
        return video;
    }

    public static Video from(Item channel) {
        Video video = new Video();
        video.title = channel.getTitle();
        video.cardImageUrl = channel.getIconUrl();
        video.channelId = channel.getChannelId();
        return video;
    }

    /**
     * A channel of a collaboration, as a channel item: blocked, subscribed to and opened as one (see CollaboratorsPresenter)
     */
    public static Video from(Collaborator collaborator) {
        Video video = new Video();
        video.channelId = collaborator.getChannelId();
        video.title = collaborator.getTitle();
        video.author = collaborator.getTitle();
        video.channelHandle = collaborator.getHandle();
        video.cardImageUrl = collaborator.getAvatarUrl();
        video.subscriberCount = collaborator.getSubscriberCount();
        video.isSubscribed = collaborator.isSubscribed();
        return video;
    }

    /**
     * The video is a collaboration of channels (see collaborators)
     */
    public boolean hasCollaborators() {
        return collaborators.size() > 1;
    }
    ///**
    // * Don't change the logic from equality by reference!<br/>
    // * Or adapters won't work properly (same video may appear twice).
    // */
    //@Override
    //public boolean equals(@Nullable Object obj) {
    //    return super.equals(obj);
    //}

    /**
     * Use with caution.<br/>
     * Old logic is equality by reference!<br/>
     * Adapters may not work properly when detecting scroll position (same video may appear twice).
     */
    @Override
    public boolean equals(@Nullable Object obj) {
        if (obj instanceof Video) {
            Video video = (Video) obj;

            return hashCode() == video.hashCode() && isMix() == video.isMix();
        }

        return false;
    }

    /**
     * NOTE: hashCode is used generate id that should be the same if contents of items is the same
     */
    @Override
    public int hashCode() {
        // NOTE: With full hash code won't jump to last known position
        int hashCode = Helpers.hashCodeAny(videoId, playlistId, reloadPageKey, playlistParams, channelId, sectionId, channelGroupId, mediaItem);
        return hashCode != -1 ? hashCode : super.hashCode();
    }

    public static void printDebugInfo(Context context, Video item) {
        MessageHelpers.showLongMessage(context,
                String.format("videoId=%s, playlistId=%s, reloadPageKey=%s, playlistParams=%s, channelId=%s, mediaItem=%s, extra=%s",
                        item.videoId, item.playlistId, item.reloadPageKey, item.playlistParams, item.channelId, item.mediaItem, item.sectionId)
        );
    }
    
    public static boolean equals(Video video1, Video video2) {
        if (video1 == null) {
            return false;
        }

        return video1.equals(video2);
    }

    public static boolean isEmpty(Video video) {
        return video == null || video.videoId == null;
    }

    public int getId() {
        if (id == 0 || id == -1) {
            id = hashCode();
        }

        return id;
    }

    /**
     * Brought to the id its subscription group or its playlist kept on the device has now: a group's id comes from its title, its
     * old random one is an alias (see GroupReferences)
     * @param channelGroupId the group's id now, from any id it had; null when no group has it
     * @param playlistId the same for a playlist
     * @return changed: its id, a hash, is made again
     */
    public boolean normalizeGroupIds(Function<String, String> channelGroupId, Function<String, String> playlistId) {
        boolean isChanged = false;

        if (this.channelGroupId != null) {
            String newId = channelGroupId.apply(this.channelGroupId);

            if (newId != null && !newId.equals(this.channelGroupId)) {
                this.channelGroupId = newId;
                isChanged = true;
            }
        }

        if (this.playlistId != null) {
            String newId = playlistId.apply(this.playlistId);

            if (newId != null && !newId.equals(this.playlistId)) {
                // A playlist kept on the device has its id as the channel id too (see BrowseService2Wrapper.getCachedPlaylists)
                if (this.playlistId.equals(channelId)) {
                    channelId = newId;
                }

                this.playlistId = newId;
                isChanged = true;
            }
        }

        if (isChanged) {
            id = 0;
        }

        return isChanged;
    }

    public String getTitle() {
        return deArrowTitle != null ? deArrowTitle : unlocalizedTitle != null ? unlocalizedTitle : title;
    }

    public String getTitleFull() {
        if (isMetadataTitleReason && metadataTitle != null) {
            return metadataTitle;
        }

        return deArrowTitle != null ? deArrowTitle : unlocalizedTitle != null ? unlocalizedTitle :
                unlocalizedVideoTitle != null ? unlocalizedVideoTitle : metadataTitle != null ? metadataTitle : title;
    }

    public CharSequence getSecondTitle() {
        return secondTitle;
    }

    public CharSequence getSecondTitleFull() {
        // Don't sync future translation because of not precise info
        return metadataSecondTitle != null && !isUpcoming ? metadataSecondTitle : secondTitle;
    }

    public String getPlaylistId() {
        return isRemote && remotePlaylistId != null ? remotePlaylistId : playlistId;
    }

    public String getCardImageUrl() {
        return altCardImageUrl != null ? altCardImageUrl : cardImageUrl;
    }

    public String getAuthor() {
        if (author != null && !Helpers.startsWith(author, "@")) { // not a channel handle (alias)
            return extractAuthor(author);
        }

        String mainTitle = metadataTitle != null ? metadataTitle : title;
        CharSequence subtitle = metadataSecondTitle != null ? metadataSecondTitle : secondTitle;
        //return hasVideo() ? extractAuthor(subtitle) : Helpers.toString(YouTubeHelper.createInfo(mainTitle, subtitle)); // BAD idea
        return hasVideo() ? extractAuthor(subtitle) : extractAuthor(YouTubeHelper.createInfo(mainTitle, subtitle));
    }

    public VideoGroup getGroup() {
        return group != null ? group.get() : null;
    }

    public void setGroup(VideoGroup group) {
        this.group = new WeakReference<>(group);
    }

    public int getPositionInsideGroup() {
        VideoGroup group = getGroup(); // read once: a weak reference, cleared between two reads it threw an NPE
        return group != null && !group.isEmpty() ? group.getVideos().indexOf(this) : -1;
    }

    private String extractAuthor(CharSequence secondTitle) {
        return extractAuthor(Helpers.toString(secondTitle));
    }

    private String extractAuthor(String secondTitle) {
        String result = null;

        if (secondTitle != null) {
            secondTitle = secondTitle.replace(TERTIARY_TEXT_DELIM + " LIVE", ""); // remove special marks
            String[] split = secondTitle.split(TERTIARY_TEXT_DELIM);

            if (split.length <= 1) {
                result = secondTitle;
            } else {
                // First part may be a special label (4K, Stream, New etc)
                // Two cases to detect label: 1) Description is long (4 items); 2) First item of info is too short (2 letters)
                //result = split.length < 4 && split[0].trim().length() > 2 ? split[0] : split[1];
                result = split.length < 4 ? split[0] : split[1];
            }
        }

        // Skip subtitles starting with number of views (e.g. 1.4M views). Usually found in channel uploads.
        return !TextUtils.isEmpty(result) && (!belongsToChannelUploads() || !Helpers.isNumeric(result.substring(0, 1))) ? result.trim() : null;
    }

    public static List<Video> findVideosByAuthor(VideoGroup group, String author) {
        List<Video> result = new ArrayList<>();

        if (group != null && group.getVideos() != null) {
            for (Video video : group.getVideos()) {
                if (Helpers.equals(video.getAuthor(), author)) {
                    result.add(video);
                }
            }
        }

        return result;
    }

    public int describeContents() {
        return 0;
    }

    public static Video fromString(String spec) {
        if (spec == null) {
            return null;
        }

        String[] split = Helpers.splitObj(spec);

        // 'playlistParams' backward compatibility
        if (split.length == 10) {
            split = Helpers.appendArray(split, new String[]{null});
        }

        // 'extra' backward compatibility
        if (split.length == 11) {
            split = Helpers.appendArray(split, new String[]{"-1"});
        }

        // 'reloadPageKey' backward compatibility
        if (split.length == 12) {
            split = Helpers.appendArray(split, new String[]{null});
        }

        // 'type' backward compatibility
        if (split.length == 13) {
            split = Helpers.appendArray(split, new String[]{"-1"});
        }

        if (split.length == 14) {
            split = Helpers.appendArray(split, new String[]{null});
        }

        if (split.length == 15) {
            split = Helpers.appendArray(split, new String[]{null});
        }

        if (split.length == 16) {
            split = Helpers.appendArray(split, new String[]{"-1"});
        }

        if (split.length == 17) {
            split = Helpers.appendArray(split, new String[]{null});
        }

        if (split.length == 18) {
            split = Helpers.appendArray(split, new String[]{null});
        }

        if (split.length == 19) {
            split = Helpers.appendArray(split, new String[]{null});
        }

        if (split.length == 20) {
            split = Helpers.appendArray(split, new String[]{"false"});
        }

        if (split.length == 21) {
            split = Helpers.appendArray(split, new String[]{"-1"});
        }

        if (split.length == 22) {
            split = Helpers.appendArray(split, new String[]{null});
        }

        if (split.length != 23) {
            return null;
        }

        Video result = new Video();

        result.id = Helpers.parseInt(split[0]);
        result.category = Helpers.parseStr(split[1]);
        result.title = Helpers.parseStr(split[2]);
        result.videoId = Helpers.parseStr(split[3]);
        //result.videoUrl = Helpers.parseStr(split[4]);
        result.playlistId = Helpers.parseStr(split[5]);
        result.channelId = Helpers.parseStr(split[6]);
        result.bgImageUrl = Helpers.parseStr(split[7]);
        result.cardImageUrl = Helpers.parseStr(split[8]);
        //result.mediaItem = YouTubeMediaItem.deserializeMediaItem(Helpers.parseStr(split[9]));
        result.playlistParams = Helpers.parseStr(split[10]);
        result.sectionId = Helpers.parseInt(split[11]);
        result.reloadPageKey = Helpers.parseStr(split[12]);
        result.itemType = Helpers.parseInt(split[13]);
        result.secondTitle = Helpers.parseStr(split[14]);
        result.previewUrl = Helpers.parseStr(split[15]);
        result.percentWatched = Helpers.parseFloat(split[16]);
        result.metadataTitle = Helpers.parseStr(split[17]);
        result.metadataSecondTitle = Helpers.parseStr(split[18]);
        result.badge = Helpers.parseStr(split[19]);
        result.isLive = Helpers.parseBoolean(split[20]);
        result.channelGroupId = Helpers.parseStr(split[21]);
        result.searchQuery = Helpers.parseStr(split[22]);

        // Reset old type (int)
        if (Helpers.equals(result.channelGroupId, "-1")) {
            result.channelGroupId = null;
        }

        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return Helpers.mergeObj(id, category, title, videoId, null, playlistId, channelId, bgImageUrl, cardImageUrl,
                null, playlistParams, sectionId, getReloadPageKey(), itemType, secondTitle, previewUrl, percentWatched,
                metadataTitle, metadataSecondTitle, badge, isLive, channelGroupId, searchQuery);
    }

    public boolean hasVideo() {
        return videoId != null;
    }

    public boolean hasChannel() {
        return channelId != null;
    }

    /**
     * NOTE: Channels section uses <em>playlistParams</em> instead of <em>playlistId</em>
     */
    public boolean hasPlaylist() {
        return playlistId != null;
    }

    //public boolean hasPlaylist() {
    //    return playlistId != null || (playlistParams != null && !Helpers.containsAny(playlistParams, sNotPlaylistParams));
    //}

    /**
     * Also of a playlist opened as a channel, e.g. a card of the Playlists section
     */
    public String findPlaylistId() {
        String playlistId = getPlaylistId();

        if (playlistId != null) {
            return playlistId;
        }

        return channelId != null && channelId.length() > PLAYLIST_CHANNEL_ID_PREFIX.length() && channelId.startsWith(PLAYLIST_CHANNEL_ID_PREFIX) ?
                channelId.substring(PLAYLIST_CHANNEL_ID_PREFIX.length()) : null;
    }

    public boolean hasNextPlaylist() {
        return hasNextItem() && getPlaylistId() != null && getPlaylistId().equals(nextMediaItem.getPlaylistId());
    }

    /**
     * Persist on Channels and User playlists sections
     */
    public boolean hasReloadPageKey() {
        return getReloadPageKey() != null;
    }

    public boolean hasNextPageKey() {
        return getNextPageKey() != null;
    }

    public boolean hasNextItem() {
        return nextMediaItem != null;
    }

    public boolean hasNestedItems() {
        return mediaItem != null && mediaItem.hasUploads();
    }

    public boolean hasPlaylistIndex() {
        return playlistIndex > 0;
    }

    public boolean isChannel() {
        return videoId == null && playlistId == null && channelId != null;
    }

    /**
     * The button at the end of the rows of Home (and of the sections loaded by the same API): a channel without an image
     */
    public boolean isContinuation() {
        return isChannel() && cardImageUrl == null && belongsToHomeLikeSection();
    }

    /**
     * Special type of channels that work as playlist
     */
    public boolean isPlaylistAsChannel() {
        return videoId == null && channelId != null && itemType == MediaItem.TYPE_PLAYLIST;
    }

    /**
     * A single playlist item inside a channel. Usually has a badge (e.g. 20 videos)
     */
    public boolean isBadgePlaylistInChannel() {
        return belongsToChannel() && hasPlaylist() && !belongsToSamePlaylistGroup();
    }

    public boolean isMix() {
        // NOTE: don't check for 'mediaItem != null'. some objects are lightweight
        return !isLive && !isLiveEnd && Helpers.hasWords(badge) &&
                (durationMs <= 0 || isSynced) && (hasPlaylist() || hasChannel() || hasNestedItems());
    }

    public boolean isFullLive() {
        return isLive && startSegmentNum == 0;
    }

    public boolean isEmpty() {
        if (isChapter) {
            return false;
        }

        // NOTE: Movies labeled as "Free with Ads" not supported yet
        return Helpers.allNulls(videoId, playlistId, reloadPageKey, playlistParams, channelId, searchQuery) || isMovie || isMembersOnly();
    }

    /**
     * Members only videos appears as videos with a length badge but has only a channel id
     */
    private boolean isMembersOnly() {
        return videoId == null && durationMs > 0;
    }

    public String getGroupTitle() {
        VideoGroup group = getGroup(); // read once: a weak reference
        return group != null ? group.getTitle() : null;
    }

    /**
     * Persist on Channels and User playlists sections
     */
    public String getReloadPageKey() {
        VideoGroup group = getGroup(); // read once: a weak reference, and the history is written off the main thread
        return reloadPageKey != null ? reloadPageKey : group != null ? group.getReloadPageKey() : null;
    }

    public String getNextPageKey() {
        VideoGroup group = getGroup(); // read once: a weak reference
        return group != null ? group.getNextPageKey() : null;
    }

    public String getBackgroundUrl() {
        return bgImageUrl != null ? bgImageUrl : BLACK_PLACEHOLDER_URL;
    }

    public boolean belongsToSameAuthorGroup() {
        VideoGroup group = getGroup(); // read once: a weak reference

        if (group == null || group.getSize() < 2) {
            return false;
        }

        Video first = group.get(0);
        Video last = group.get(group.getSize() - 1);

        String author1 = extractAuthor(first.getSecondTitle());
        String author2 = extractAuthor(last.getSecondTitle());

        return author1 != null && author2 != null && Helpers.equals(author1, author2);
    }

    public boolean belongsToSamePlaylistGroup() {
        VideoGroup group = getGroup(); // read once: a weak reference

        if (group == null || group.getSize() < 2) {
            return false;
        }

        // Some items may not have a playlistId (e.g. movies)
        List<Video> filtered = Helpers.filter(group.getVideos(), item -> item.getPlaylistId() != null || item.playlistParams != null, 2);

        if (filtered == null || filtered.size() < 2) {
            return false;
        }

        Video first = filtered.get(0);
        Video second = filtered.get(1);

        String playlist1 = first.getPlaylistId() != null ? first.getPlaylistId() : first.playlistParams;
        String playlist2 = second.getPlaylistId() != null ? second.getPlaylistId() : second.playlistParams;

        return playlist1 != null && playlist2 != null && Helpers.equals(playlist1, playlist2);
    }

    private boolean checkAllVideosHasPlaylist() {
        VideoGroup group = getGroup(); // read once: a weak reference

        if (group == null || group.getSize() < 2) {
            return false;
        }

        return playlistId != null && group.get(0).playlistId != null && group.get(1).playlistId != null && group.get(group.getSize() - 1).playlistId != null;
    }

    public boolean belongsToHome() {
        return belongsToGroup(MediaGroup.TYPE_HOME);
    }

    /**
     * Home and the sections loaded by the same API, which get the Home feedback ("Not interested", "Don't recommend channel")
     */
    public boolean belongsToHomeLikeSection() {
        VideoGroup group = getGroup(); // read once: a weak reference
        return group != null && isHomeLikeType(group.getType());
    }

    /**
     * The type (MediaGroup.TYPE_*) of Home or of a section loaded by the same API
     */
    public static boolean isHomeLikeType(int type) {
        return type == MediaGroup.TYPE_HOME || type == MediaGroup.TYPE_GAMING || type == MediaGroup.TYPE_MUSIC
                || type == MediaGroup.TYPE_NEWS || type == MediaGroup.TYPE_SPORTS || type == MediaGroup.TYPE_LIVE
                || type == MediaGroup.TYPE_MOVIES;
    }

    public boolean belongsToChannel() {
        return belongsToGroup(MediaGroup.TYPE_CHANNEL);
    }

    public boolean belongsToChannelUploads() {
        return belongsToGroup(MediaGroup.TYPE_CHANNEL_UPLOADS);
    }

    public boolean belongsToSubscriptions() {
        return belongsToGroup(MediaGroup.TYPE_SUBSCRIPTIONS);
    }

    /**
     * A card of a subscription group: of its section or of its row of Home (see VideoGroup.isChannelGroup)
     */
    public boolean belongsToSubscriptionGroup() {
        VideoGroup group = getGroup(); // read once: a weak reference

        return group != null && group.isChannelGroup();
    }

    public boolean belongsToHistory() {
        return belongsToGroup(MediaGroup.TYPE_HISTORY);
    }

    public boolean belongsToMusic() {
        return belongsToGroup(MediaGroup.TYPE_MUSIC);
    }

    public boolean belongsToShorts() {
        return belongsToGroup(MediaGroup.TYPE_SHORTS);
    }

    public boolean belongsToKids() {
        return belongsToGroup(MediaGroup.TYPE_KIDS_HOME);
    }

    public boolean belongsToShortsGroup() {
        return isShorts && (belongsToShorts() || belongsToHome());
    }

    public boolean belongsToSearch() {
        return belongsToGroup(MediaGroup.TYPE_SEARCH);
    }

    public boolean belongsToNotifications() {
        return belongsToGroup(MediaGroup.TYPE_NOTIFICATIONS);
    }

    public boolean belongsToPlaybackQueue() {
        return belongsToGroup(MediaGroup.TYPE_PLAYBACK_QUEUE);
    }

    public boolean belongsToSuggestions() {
        return belongsToGroup(MediaGroup.TYPE_SUGGESTIONS);
    }

    public boolean belongsToUserPlaylists() {
        return belongsToGroup(MediaGroup.TYPE_USER_PLAYLISTS);
    }

    public boolean belongsToUndefined() {
        return belongsToGroup(MediaGroup.TYPE_UNDEFINED);
    }

    public boolean belongsToBlockedChannels() {
        return belongsToGroup(MediaGroup.TYPE_BLOCKED_CHANNELS);
    }

    /**
     * A card of the Unhide section (see HiddenVideosData)
     */
    public boolean belongsToHiddenVideos() {
        return belongsToGroup(MediaGroup.TYPE_HIDDEN_VIDEOS);
    }

    /**
     * Get the appropriate channel ID for blocking.
     * Tries channelId first, then falls back to author name.
     *
     * @return The channel ID to use for blocking, or null if not available
     */
    public String getChannelIdOrName() {
        if (channelId != null && !channelId.isEmpty()) {
            return channelId;
        }

        // Fallback: use author name if no ID available (less reliable but better than
        // nothing)
        String authorName = getAuthor();
        return authorName != null && !authorName.isEmpty() ? authorName : null;
    }

    private boolean belongsToGroup(int groupId) {
        VideoGroup group = getGroup(); // read once: a weak reference
        return group != null && group.getType() == groupId;
    }

    public boolean belongsToSection() {
        VideoGroup group = getGroup(); // read once: a weak reference
        return group != null && group.getSection() != null;
    }

    public void sync(Video video) {
        if (video == null) {
            return;
        }

        percentWatched = video.percentWatched;
        mIsPlayedHere = video.mIsPlayedHere;
    }

    public void sync(MediaItemMetadata metadata) {
        if (metadata == null) {
            return;
        }

        if (isLive && !metadata.isLive()) {
            isLiveEnd = true;
        }

        // NOTE: Skip unplayable to preserve the error message (the playability reason, see sync(MediaItemFormatInfo))
        // NOTE: Skip upcoming (no media) because default title more informative (e.g. has scheduled time).
        // NOTE: Upcoming videos metadata wrongly reported as live
        boolean keepExistingTitle = metadataTitle != null && (isUnplayable || isUpcoming);
        if (!keepExistingTitle) {
            metadataTitle = metadata.getTitle();
            isMetadataTitleReason = false;
        }
        metadataSecondTitle = metadata.getSecondTitle();
        // A video opened by its id alone (e.g. a link, a cast, the launcher's channels) has no card: else it's kept in the history
        // played here without a title (see VideoStateService). The image comes from the id (see CardImageUrls).
        if (title == null) {
            title = metadata.getTitle();
        }
        if (secondTitle == null) {
            secondTitle = metadata.getSecondTitle();
        }
        // NOTE: Upcoming videos metadata wrongly reported as live (live == true, upcoming == false)
        //isLive = metadata.isLive();
        //isUpcoming = metadata.isUpcoming();

        // No checks. This data wasn't existed before sync.
        if (metadata.getDescription() != null) {
            description = metadata.getDescription();
        }
        howThisWasMade = metadata.getHowThisWasMade();
        channelId = metadata.getChannelId();
        nextMediaItem = findNextVideo(metadata);
        shuffleMediaItem = metadata.getShuffleVideo();
        playlistInfo = metadata.getPlaylistInfo();
        isSubscribed = metadata.isSubscribed();
        likeCount = metadata.getLikeCount();
        commentCount = metadata.getCommentCount();
        subscriberCount = metadata.getSubscriberCount();
        notificationStates = metadata.getNotificationStates();
        author = metadata.getAuthor();
        collaborators = fromCollaborators(metadata.getCollaborators());
        durationMs = metadata.getDurationMs();
        // A card may not say it (e.g. the next video of autoplay, a link): the video's own badge does
        if (metadata.getMembersLabel() != null) {
            membersLabel = metadata.getMembersLabel();
        }
        mediaItem = toMediaItem(); // Fix subscribe during playback (see PlayerUIController.callMediaItemObservable)
        isSynced = true;
    }

    /**
     * As channel items (see from(Collaborator)). Empty for one channel's video.
     */
    public static List<Video> fromCollaborators(List<Collaborator> collaborators) {
        if (collaborators == null || collaborators.size() < 2) {
            return Collections.emptyList();
        }

        List<Video> result = new ArrayList<>();

        for (Collaborator collaborator : collaborators) {
            if (collaborator != null && collaborator.getChannelId() != null) {
                result.add(from(collaborator));
            }
        }

        return result.size() > 1 ? result : Collections.emptyList();
    }

    /**
     * No client gave its formats, each one said why (see ErrorFixerController): as with formats that say so (see
     * sync(MediaItemFormatInfo)), the reason stays the title once its metadata comes
     */
    public void syncUnplayable(@Nullable String reason) {
        if (reason != null) {
            metadataTitle = reason;
            isMetadataTitleReason = true;
        }

        isUnplayable = true;
    }

    public void sync(MediaItemFormatInfo formatInfo) {
        if (formatInfo == null) {
            return;
        }

        // The reason is the title only of what won't play: one that plays may still carry a reason, e.g. "OK" (SmartTube #6675)
        boolean playable = formatInfo.containsMedia() && !formatInfo.isUnplayable();
        metadataTitle = playable ? null : formatInfo.getPlayabilityReason();
        isMetadataTitleReason = metadataTitle != null;

        isLive = formatInfo.isLive();
        if (isLive) {
            isUpcoming = false;
        }

        if (description == null) {
            description = formatInfo.getDescription();
        }

        // Published time used on live videos only
        if (formatInfo.isLive()) {
            startTimeMs = formatInfo.getStartTimeMs() > 0 ? formatInfo.getStartTimeMs() : DateHelper.toUnixTimeMs(formatInfo.getStartTimestamp());
            startSegmentNum = formatInfo.getStartSegmentNum();
        }

        volume = formatInfo.getVolumeLevel();
        isUnplayable = formatInfo.isUnplayable();
    }

    public void sync(DislikeData dislikeData) {
        if (dislikeData == null) {
            return;
        }

        String likeCountNew = dislikeData.getLikeCount();
        String dislikeCountNew = dislikeData.getDislikeCount();
        if (likeCountNew != null) {
            likeCount = likeCountNew;
        }
        if (dislikeCountNew != null) {
            dislikeCount = dislikeCountNew;
        }
    }

    /**
     * Creating lightweight copy of origin.
     */
    public Video copy() {
        Video video = new Video();
        video.videoId = videoId;
        video.playlistId = playlistId;
        video.playlistIndex = playlistIndex;
        video.channelId = channelId;
        video.title = title;
        video.unlocalizedTitle = unlocalizedTitle;
        video.unlocalizedVideoTitle = unlocalizedVideoTitle;
        video.metadataTitle = metadataTitle;
        video.isMetadataTitleReason = isMetadataTitleReason;
        video.secondTitle = secondTitle;
        video.secondTitleChannel = secondTitleChannel;
        video.metadataSecondTitle = metadataSecondTitle;
        video.percentWatched = percentWatched;
        video.mServicePercent = mServicePercent;
        video.mServiceStartSec = mServiceStartSec;
        video.mIsPlayedHere = mIsPlayedHere;
        video.cardImageUrl = cardImageUrl;
        video.fromQueue = fromQueue;
        video.isQueued = isQueued;
        video.bgImageUrl = bgImageUrl;
        video.isLive = isLive;
        video.isUpcoming = isUpcoming;
        video.membersLabel = membersLabel;
        video.descBadges = descBadges;
        video.nextMediaItem = nextMediaItem;
        video.shuffleMediaItem = shuffleMediaItem;
        video.durationMs = durationMs;

        VideoGroup group = getGroup(); // read once: a weak reference

        if (group != null) {
            video.setGroup(group.copy()); // Needed for proper multi row fragments sync (row id == group id)
        }

        return video;
    }

    /**
     * The description, then YouTube's "How this was made" of it (e.g. "Made with AI", "Auto-dubbed"), as its own app shows them
     * @return null or empty without either
     */
    public String getFullDescription() {
        return joinDescription(description, howThisWasMade);
    }

    /**
     * @param howThisWasMade YouTube's section of the description (see MediaItemMetadata.getHowThisWasMade) or null
     */
    public static String joinDescription(String description, String howThisWasMade) {
        if (howThisWasMade == null || howThisWasMade.isEmpty()) {
            return description;
        }

        return description == null || description.isEmpty() ? howThisWasMade : description + "\n\n" + howThisWasMade;
    }

    private MediaItem findNextVideo(MediaItemMetadata metadata) {
        if (metadata == null) {
            return null;
        }

        MediaItem nextVideo = metadata.getNextVideo();

        // BUGFIX: player closed after last video from the remote queue
        if (nextVideo == null && isRemote) {
            List<MediaGroup> suggestions = metadata.getSuggestions();

            if (suggestions != null && suggestions.size() > 1) {
                List<MediaItem> mediaItems = suggestions.get(1).getMediaItems();
                BlockedChannelData blockedChannelData = BlockedChannelData.instance(GlobalPreferences.context());
                AiSListManager aiSListManager = AiSListManager.instance(GlobalPreferences.context());
                AiLabelManager aiLabelManager = AiLabelManager.instance(GlobalPreferences.context());
                FilterExclusionData exclusionData = FilterExclusionData.instance(GlobalPreferences.context());
                boolean isLabelHidden =
                        aiSListManager.isHiddenList(AiSListFilterData.LIST_YOUTUBE_LABEL, AiSListFilterData.SECTION_SUGGESTIONS);
                nextVideo = Helpers.findFirst(mediaItems,
                        item -> {
                            // TV cards carry only the channel name: its handle was looked up with the suggestions (see HiddenVideoResolver)
                            String handle = item.getChannelHandle() != null ? item.getChannelHandle() :
                                    aiSListManager.getCachedHandle(AiSListManager.getLookupKey(Video.from(item)), AiSListFilterData.SECTION_SUGGESTIONS);

                            if (aiSListManager.isHidden(handle, AiSListFilterData.SECTION_SUGGESTIONS)) {
                                return false;
                            }

                            Video video = Video.from(item);

                            // One YouTube labels as made with AI, where its list hides it from the suggestions (see VideoGroup)
                            if (video != null && isLabelHidden && aiLabelManager.isLabelled(video.videoId)
                                    && !exclusionData.isExcluded(FilterExclusionData.FILTER_AI_LABEL, video.channelId, video.getAuthor())) {
                                return false;
                            }

                            if (blockedChannelData.isEmpty()) {
                                return item.getVideoId() != null;
                            }

                            return video != null && video.videoId != null
                                    && !BlockedChannelManager.instance(GlobalPreferences.context()).isBlocked(video);
                        });
            }
        }

        return nextVideo;
    }

    public void markFullyViewed() {
        percentWatched = 100;
        mIsPlayedHere = true;
        startTimeSeconds = (int)(getDurationMs() / 1_000);
    }

    /**
     * FIX (fork): the progress on its card, by the place YouTube told with it unless it's played here since: YouTube draws no less than
     * 10% (e.g. 10% for 7 s of 958). Reset at the 10%, a video left at 5% was taken as watched since, and resumed there (see
     * VideoStateService.State#isOldProgress).
     */
    public float getProgressPercent(long durationMs) {
        return !mIsPlayedHere && percentWatched == mServicePercent ? getServicePercent(durationMs) : percentWatched;
    }

    /**
     * The progress YouTube told, whatever is played here since. -1 for not told.
     */
    public float getServicePercent(long durationMs) {
        return isServicePlaceKnown(durationMs) ? mServiceStartSec * 100_000f / durationMs : mServicePercent;
    }

    /**
     * The place YouTube told is one before the state's, whatever the card shows now
     */
    public boolean isServiceProgressOld(VideoStateService.State state) {
        return state.isOldProgress(mServiceStartSec, mServicePercent, durationMs);
    }

    /**
     * YouTube told the time, not only the percents of the card
     */
    public boolean isServicePlaceKnown(long durationMs) {
        return mServiceStartSec > 0 && durationMs > 0;
    }

    public void markNotViewed() {
        percentWatched = 0;
        mIsPlayedHere = true;
        startTimeSeconds = 0;
    }

    public long getLiveDurationMs() {
        if (startTimeMs == 0) {
            return 0;
        }

        // Disable updates if stream ended while watching
        if (!isLive) {
            // Stream ended. We can use real duration now.
            return durationMs > 0 ? durationMs : liveDurationMs;
        }

        // Is stream real length may exceeds calculated length???
        liveDurationMs = System.currentTimeMillis() - startTimeMs;
        return liveDurationMs > 0 ? liveDurationMs : 0;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public long getPositionMs() {
        if (startTimeSeconds > 0) {
            return startTimeSeconds * 1_000L;
        }

        return getPositionFromPercentWatched();
    }

    public long getPositionTimeMs() {
        return positionTimeMs;
    }

    /**
     * Of a home screen card the video is opened from: as old as the card
     */
    public void setProgress(ClipProgress progress) {
        percentWatched = progress.percentWatched;
        startTimeSeconds = progress.startTimeSeconds;
        mServicePercent = percentWatched;
        mServiceStartSec = startTimeSeconds;
        mIsPlayedHere = false;
        durationMs = progress.durationMs;
        positionTimeMs = progress.timeMs;
    }

    private long getPositionFromPercentWatched() {
        // Ignore up to 10% watched because the video might be opened on phone and closed immediately.
        if (percentWatched <= MIN_WATCHED_PERCENT || percentWatched >= 100) {
            return 0;
        }

        long posMs = (long) (durationMs / 100f * percentWatched);
        return posMs > 0 && posMs < durationMs ? posMs : 0;
    }

    public MediaItem toMediaItem() {
        return SimpleMediaItem.from(this);
    }

    public void sync(VideoStateService.State state) {
        if (state != null) {
            long realDurationMs = state.durationMs != -1 ? state.durationMs : getDurationMs();
            if (realDurationMs > 0) {
                percentWatched = state.positionMs / (realDurationMs / 100f);
                mIsPlayedHere = true;
            }
        }
    }

    ///**
    // * The section playlist intended (as a backup replacement) for cases when regular playlist not available
    // */
    //public boolean isSectionPlaylistEnabled(Context context) {
    //    return PlayerTweaksData.instance(context).isSectionPlaylistEnabled() && !belongsToSuggestions()
    //            && (!checkAllVideosHasPlaylist() || PLAYLIST_LIKED_MUSIC.equals(playlistId) || nextMediaItem == null
    //                   || (!isMix() && !belongsToSamePlaylistGroup())) // skip hidden playlists (music videos usually)
    //            && (!isRemote || remotePlaylistId == null);
    //}

    /**
     * The section playlist intended (as a backup replacement) for cases when regular playlist not available
     */
    public boolean isSectionPlaylistEnabled(Context context) {
        return PlayerTweaksData.instance(context).isSectionPlaylistEnabled() && !belongsToSuggestions() && !belongsToPlaybackQueue()
                && (!checkAllVideosHasPlaylist() || nextMediaItem == null || !isMix()) // skip hidden playlists (music videos usually)
                && (!isRemote || remotePlaylistId == null);
    }

    public String createPlaylistTitle() {
        if (!hasPlaylist()) {
            return null;
        }
        
        // Trying to properly format channel playlists, mixes etc
        boolean isChannelPlaylistItem = getGroupTitle() != null && belongsToSameAuthorGroup() && belongsToSamePlaylistGroup();
        boolean isUserPlaylistItem = getGroupTitle() != null && belongsToSamePlaylistGroup();
        String title = isChannelPlaylistItem ? getAuthor() : isUserPlaylistItem ? null : getTitle();
        String subtitle = isChannelPlaylistItem || isUserPlaylistItem || belongsToUserPlaylists() ? getGroupTitle() : getAuthor();
        return title != null && subtitle != null ? String.format("%s - %s", title, subtitle) : String.format("%s", title != null ? title : subtitle);
    }

    public String createChannelTitle() {
        if (!hasReloadPageKey() && !hasChannel()) {
            return null;
        }
        
        // Trying to properly format channel playlists, mixes etc
        boolean hasChannel = hasChannel() && !isChannel();
        boolean isUserPlaylistItem = getGroupTitle() != null && belongsToSamePlaylistGroup();
        String title = hasChannel ? getAuthor() : isUserPlaylistItem ? null : getTitle();
        String subtitle = isUserPlaylistItem ? getGroupTitle() : hasChannel || isChannel() ? null : getAuthor();
        return title != null && subtitle != null ? String.format("%s - %s", title, subtitle) : String.format("%s", title != null ? title : subtitle);
    }
}
