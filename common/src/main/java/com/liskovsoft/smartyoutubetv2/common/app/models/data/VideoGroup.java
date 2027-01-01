package com.liskovsoft.smartyoutubetv2.common.app.models.data;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.ChapterItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.misc.AiLabelManager;
import com.liskovsoft.smartyoutubetv2.common.misc.AiSListManager;
import com.liskovsoft.smartyoutubetv2.common.misc.BlockedChannelManager;
import com.liskovsoft.smartyoutubetv2.common.misc.ChannelGroupFilter;
import com.liskovsoft.smartyoutubetv2.common.misc.ChildModeManager;
import com.liskovsoft.smartyoutubetv2.common.misc.DuplicateFilter;
import com.liskovsoft.smartyoutubetv2.common.misc.DurationFilter;
import com.liskovsoft.smartyoutubetv2.common.misc.HiddenVideoResolver;
import com.liskovsoft.smartyoutubetv2.common.misc.KeywordFilter;
import com.liskovsoft.smartyoutubetv2.common.misc.CollaborationManager;
import com.liskovsoft.smartyoutubetv2.common.misc.NotInterestedManager;
import com.liskovsoft.smartyoutubetv2.common.misc.OldVideoFilter;
import com.liskovsoft.smartyoutubetv2.common.misc.ShortsDateManager;
import com.liskovsoft.smartyoutubetv2.common.misc.UnlocalizedTitleManager;
import com.liskovsoft.smartyoutubetv2.common.misc.VideoCategoryManager;
import com.liskovsoft.smartyoutubetv2.common.misc.ViewsFilter;
import com.liskovsoft.smartyoutubetv2.common.misc.MembersVideos;
import com.liskovsoft.smartyoutubetv2.common.misc.StreamedManager;
import com.liskovsoft.smartyoutubetv2.common.misc.WatchLaterManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ChannelGroupFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ExploreTopicsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.FilterExclusionData;
import com.liskovsoft.smartyoutubetv2.common.prefs.HiddenVideosData;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeRowsData.Row;
import com.liskovsoft.smartyoutubetv2.common.prefs.KeywordFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.OpenedVideosData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SectionFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MembersData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ShowsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.StreamedData;
import com.liskovsoft.smartyoutubetv2.common.prefs.TopChannelsData;
import com.liskovsoft.smartyoutubetv2.common.utils.CompactInfo;
import com.liskovsoft.youtubeapi.service.internal.ContentFilter;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

public class VideoGroup {
    /**
     * Add at the end of the existing group
     */
    public static final int ACTION_APPEND = 0;
    /**
     * Clear whole fragment and then add this group
     */
    public static final int ACTION_REPLACE = 1;
    public static final int ACTION_REMOVE = 2;
    public static final int ACTION_REMOVE_AUTHOR = 3;
    public static final int ACTION_SYNC = 4;
    /**
     * Add at the begin of the existing group
     */
    public static final int ACTION_PREPEND = 5;
    private static final String TAG = VideoGroup.class.getSimpleName();
    private static final float WATCHED_PERCENT = 80; // as Hide watched videos from Subscriptions (see MediaGroupOptions of MediaServiceCore)
    private int mId;
    private String mTitle;
    private List<Video> mVideos;
    /**
     * Every video given to the group, in its order, the hidden ones too (see refilter): a change of the filters shows or hides them
     * without a reload. Null for a group made of a list of cards, which no filter looks at.
     */
    private List<Video> mAllVideos;
    // Only the videos of one kind (see setKind): its shorts (true), its other videos (false), or both (null)
    @Nullable
    private Boolean mKind;
    // Left out as a video of a row above (see DuplicateFilter): decided once, when it's added
    private final Set<Video> mDuplicates = Collections.newSetFromMap(new IdentityHashMap<>());
    // The videos watched here put on top of the account's History (see addLocal)
    private final Set<Video> mLocalVideos = Collections.newSetFromMap(new IdentityHashMap<>());
    // The videos the service left out of the pages that didn't give them (see MediaGroup.getAllMediaItems)
    private int mServiceHiddenCount;
    // The lookups the filters had when the group was made (see HiddenVideoResolver.getLookups), -1 when unknown
    private int mLookups = -1;
    // What was looked up late was applied this many times when the group was made or filtered again (see refilterIfMissed)
    private int mLateApplyCount = HiddenVideoResolver.getLateApplyCount();
    // The first row of the section's load: VideoCategoryManager keeps its single video (see isCategoryRowHidden)
    private boolean mIsTopRow;
    // What the whole row is about (see MediaGroup.getTopic), from its first page
    private int mTopic = MediaGroup.TOPIC_NONE;
    // VideoCategoryManager hides the whole row (see hideCategoryRowIfNeeded)
    private boolean mIsCategoryRowHidden;
    // The last refilter showed hidden cards again (see isShownAgain)
    private boolean mIsShownAgain;
    private MediaGroup mMediaGroup;
    private BrowseSection mSection;
    private int mPosition = -1;
    private int mAction = ACTION_APPEND;
    private int mType = -1;
    private int mHiddenVideoCount;
    private int mDuplicateCount;
    private DuplicateFilter mDuplicateFilter; // the videos of the rows above, also for the pages added later
    private boolean mIsChannelRow; // every item is a channel (see MediaGroup.isChannelRow), kept by the pages added later
    private boolean mIsSearchTopicRow; // every item is a topic that opens a search (see MediaGroup.isSearchTopicRow), kept by the pages added later
    private int mAddedHomeRowType = -1; // a row added to Home (see HomeRowsData.Row.type), kept by the pages added later
    private int mRowKind = MediaGroup.ROW_KIND_NONE; // which of the rows YouTube shows on every load (see MediaGroup.getRowKind), kept by the pages added later
    public boolean isQueue;

    public static VideoGroup from(BrowseSection section) {
        return from((MediaGroup) null, section);
    }

    public static VideoGroup from(MediaGroup mediaGroup) {
        return from(mediaGroup, (BrowseSection) null);
    }

    public static VideoGroup from(BrowseSection section, int groupPosition) {
        return from((MediaGroup) null, section, groupPosition);
    }

    public static VideoGroup from(MediaGroup mediaGroup, BrowseSection section) {
        return from(mediaGroup, section, -1);
    }

    public static VideoGroup from(Video item) {
        return from(item, extractGroupPosition(item));
    }

    public static VideoGroup from(Video item, int groupPosition) {
        return from(new ArrayList<>(Collections.singletonList(item)), null, groupPosition);
    }

    public static VideoGroup from(List<Video> items) {
        return from(items, null);
    }

    public static VideoGroup from(List<Video> items, BrowseSection section) {
        return from(items, section, extractGroupPosition(items));
    }

    public static VideoGroup from(List<Video> items, BrowseSection section, int groupPosition) {
        VideoGroup videoGroup = new VideoGroup();
        // Getting topmost element. Could help when syncing multi rows fragments.
        Video topItem = findTopmostItemWithGroup(items);
        if (topItem != null && topItem.getGroup() != null) {
            videoGroup.mId = topItem.getGroup().getId();
            videoGroup.mTitle = topItem.getGroup().getTitle();
        }
        videoGroup.mVideos = items;
        videoGroup.mPosition = groupPosition;
        videoGroup.mSection = section;

        for (Video item : items) {
            // Section as playlist fix. Don't change the root.
            if (item.getGroup() == null || section != null) {
                item.setGroup(videoGroup);
            }
        }

        return videoGroup;
    }

    public static VideoGroup from(MediaGroup mediaGroup, BrowseSection section, int groupPosition) {
        return from(mediaGroup, section, groupPosition, null);
    }

    /**
     * @param duplicateFilter the videos of the rows above, left out of the row and of its next pages, or null to keep them
     */
    public static VideoGroup from(MediaGroup mediaGroup, BrowseSection section, int groupPosition, DuplicateFilter duplicateFilter) {
        return from(mediaGroup, section, groupPosition, duplicateFilter, null);
    }

    /**
     * @param duplicateFilter the videos of the rows above, left out of the row and of its next pages, or null to keep them
     * @param addedHomeRow the row of Home it is when it's one added to Home (see HomeRowsData), or null
     */
    public static VideoGroup from(MediaGroup mediaGroup, BrowseSection section, int groupPosition, DuplicateFilter duplicateFilter,
                                  Row addedHomeRow) {
        VideoGroup videoGroup = new VideoGroup();
        videoGroup.mSection = section;
        videoGroup.mPosition = groupPosition;
        videoGroup.mVideos = new ArrayList<>();
        videoGroup.mAllVideos = new ArrayList<>();
        videoGroup.mMediaGroup = mediaGroup;
        videoGroup.mTitle = mediaGroup != null && mediaGroup.getTitle() != null ?
                mediaGroup.getTitle() : section != null ? section.getTitle() : null;
        // Fix duplicated rows e.g. Shorts
        //videoGroup.mId = !TextUtils.isEmpty(videoGroup.mTitle) ? videoGroup.mTitle.hashCode() : videoGroup.hashCode();
        videoGroup.mId = videoGroup.hashCode();
        videoGroup.mDuplicateFilter = duplicateFilter;

        if (mediaGroup == null) {
            return videoGroup;
        }

        // As the pages were looked up before the group is made (see HiddenVideoResolver)
        videoGroup.initLookups();

        // Before the items: they're marked or hidden by it
        videoGroup.mIsChannelRow = mediaGroup.isChannelRow();
        videoGroup.mIsSearchTopicRow = mediaGroup.isSearchTopicRow();
        videoGroup.mAddedHomeRowType = addedHomeRow != null ? addedHomeRow.type : -1;
        videoGroup.mRowKind = mediaGroup.getRowKind();
        videoGroup.mTopic = mediaGroup.getTopic();

        videoGroup.addPage(mediaGroup);

        return videoGroup;
    }

    public static VideoGroup from(VideoGroup baseGroup, MediaGroup mediaGroup) {
        baseGroup.mMediaGroup = mediaGroup;

        if (mediaGroup == null) {
            return baseGroup;
        }

        // A base group made of a section alone (e.g. of a grid): its first page was looked up as it's added now
        if (baseGroup.mLookups == -1) {
            baseGroup.initLookups();
        }

        // A base group made of a section alone (e.g. of a grid) keeps its hidden videos from its first page on
        if (baseGroup.mAllVideos == null && baseGroup.isEmptyList()) {
            baseGroup.mAllVideos = new ArrayList<>();
        }

        if (!baseGroup.addPage(mediaGroup)) {
            return baseGroup;
        }

        baseGroup.mAction = ACTION_APPEND;

        return baseGroup;
    }

    /**
     * Adds the videos of a page: all of them when the service gives the ones its filters left out too, so they can show when the
     * filters change (see MediaGroup.getAllMediaItems). They're counted as hidden as they're added then. Otherwise the ones it shows,
     * and its count of the others: e.g. the watched videos of Hide watched videos from Home.
     * @return false when the page has no items
     */
    private boolean addPage(MediaGroup mediaGroup) {
        List<MediaItem> allItems = mAllVideos != null ? mediaGroup.getAllMediaItems() : null;
        List<MediaItem> items = allItems != null ? allItems : mediaGroup.getMediaItems();

        if (allItems == null) {
            int filteredCount = mediaGroup.getFilteredVideoCount();
            mHiddenVideoCount += filteredCount;
            mServiceHiddenCount += filteredCount;
        }

        if (items == null) {
            Log.e(TAG, "MediaGroup doesn't contain media items. Title: " + mediaGroup.getTitle());
            return false;
        }

        List<Video> videos = new ArrayList<>(items.size());

        for (MediaItem item : items) {
            videos.add(Video.from(item));
        }

        addNew(videos);

        return true;
    }

    /**
     * Adds the videos of a page the group doesn't have, as {@link #add(Video)} does each. The group is gone through once for the page,
     * not once per video: a grid scrolled far has thousands, and the hidden ones are gone through too.
     */
    private synchronized void addNew(List<Video> videos) {
        // Told apart as List.contains does (see Video.equals)
        Set<Video> missing = new HashSet<>(videos);
        removeAll(missing, mVideos);
        removeAll(missing, mAllVideos);

        for (Video video : videos) {
            // Once: the page may have a video twice. One the group didn't take (see insert) doesn't stand for a later one.
            if (missing.contains(video) && insert(isEmptyList() ? 0 : mVideos.size(), video)) {
                missing.remove(video);
            }
        }
    }

    private static void removeAll(Set<Video> from, @Nullable List<Video> videos) {
        if (videos == null) {
            return;
        }

        // Not iterated over: a list given to the group (see from(List)) may be changed meanwhile by who gave it
        for (Object video : videos.toArray()) {
            from.remove(video);
        }
    }

    private boolean isEmptyList() {
        return mVideos == null || mVideos.isEmpty();
    }

    public static VideoGroup from(VideoGroup baseGroup, VideoGroup newGroup) {
        baseGroup.mMediaGroup = newGroup.mMediaGroup;

        if (newGroup.mMediaGroup == null) {
            return baseGroup;
        }

        if (newGroup.getVideos() == null) {
            Log.e(TAG, "MediaGroup doesn't contain media items. Title: " + newGroup.getTitle());
            return baseGroup;
        }

        baseGroup.addNew(new ArrayList<>(newGroup.getVideos()));

        baseGroup.mAction = ACTION_APPEND;

        return baseGroup;
    }

    public static VideoGroup fromChapters(List<ChapterItem> chapters, String title) {
        VideoGroup videoGroup = new VideoGroup();
        videoGroup.mTitle = title;
        videoGroup.mVideos = new ArrayList<>();

        for (ChapterItem chapter : chapters) {
            Video video = Video.from(chapter);

            videoGroup.add(video);
        }

        return videoGroup;
    }

    public List<Video> getVideos() {
        // NOTE: Don't make the collection read only
        // The collection will be filtered inside VideoGroupObjectAdapter
        return Collections.unmodifiableList(mVideos);
    }

    public String getTitle() {
        return mTitle;
    }

    /**
     * The title is converted to unique row id.
     */
    public void setTitle(String title) {
        mTitle = title;

        //if (!TextUtils.isEmpty(title) && (mId == 0 || mId == hashCode())) {
        //    mId = title.hashCode();
        //}
    }

    public int getId() {
        return mId;
    }

    public void setId(int id) {
        mId = id;
    }

    public MediaGroup getMediaGroup() {
        return mMediaGroup;
    }

    public BrowseSection getSection() {
        return mSection;
    }

    /**
     * By its videos shown, or the hidden ones when it shows none: a row of shorts hidden as it's made (e.g. the shorts of Home with Hide
     * Shorts) shows as one when the filters change (see refilter)
     */
    public boolean isShorts() {
        List<Video> videos = !isEmpty() ? mVideos : mAllVideos;

        if (videos == null || videos.isEmpty()) {
            return false;
        }

        for (int i = 0; i < Math.min(8, videos.size()); i++) {
             if (!videos.get(i).isShorts)
                 return false;
        }

        return true;
    }

    public boolean isChapters() {
        return !isEmpty() && mVideos.get(0).isChapter;
    }

    /**
     * Group position in multi-grid fragments<br/>
     * It isn't used on other types of fragments.
     */
    public int getPosition() {
        return mPosition;
    }

    public void setPosition(int position) {
        mPosition = position;
    }

    public int getAction() {
        return mAction;
    }

    public void setAction(int action) {
        mAction = action;

        if (action == ACTION_PREPEND) {
            mPosition = 0;
        }
    }

    public int getType() {
        return mType != -1 ? mType : getMediaGroup() != null ? getMediaGroup().getType() : mSection != null ? mSection.getId() : -1;
    }

    public void setType(int type) {
        mType = type;
    }

    public String getReloadPageKey() {
        MediaGroup mediaGroup = getMediaGroup(); // read once: the history is written off the main thread
        return mediaGroup != null ? mediaGroup.getReloadPageKey() : null;
    }

    public String getNextPageKey() {
        return getMediaGroup() != null ? getMediaGroup().getNextPageKey() : null;
    }

    /**
     * Lightweight copy (without nested videos)
     */
    public VideoGroup copy() {
        VideoGroup videoGroup = new VideoGroup();
        videoGroup.mId = mId;
        videoGroup.mTitle = mTitle;
        videoGroup.mPosition = mPosition;

        return videoGroup;
    }

    /**
     * Getting topmost element. Could help when syncing multi rows fragments.
     */
    private static Video findTopmostItemWithGroup(List<Video> items) {
        if (items.isEmpty()) {
            return null;
        }

        for (int i = (items.size() - 1); i >= 0; i--) {
            Video video = items.get(i);
            if (video.getGroup() != null) {
                return video;
            }
        }

        return items.get(items.size() - 1); // No group. Fallback to last item then.
    }

    private static int extractGroupPosition(List<Video> items) {
        if (items == null || items.isEmpty()) {
            return -1;
        }

        return extractGroupPosition(findTopmostItemWithGroup(items));
    }

    private static int extractGroupPosition(Video item) {
        int groupPosition = -1;

        if (item != null) {
            groupPosition = item.groupPosition;
        }

        return groupPosition;
    }

    public void removeAllBefore(Video video) {
        if (mVideos == null) {
            return;
        }

        removeAllBefore(mVideos.indexOf(video));
    }

    public synchronized void removeAllBefore(int index) {
        if (mVideos == null) {
            return;
        }

        if (index <= 0 || index >= mVideos.size()) {
            return;
        }

        // The hidden ones before it too: they don't show again when the filters change (see refilter)
        if (mAllVideos != null) {
            int allIndex = indexOfReference(mAllVideos, mVideos.get(index));

            if (allIndex > 0) {
                mAllVideos = new ArrayList<>(mAllVideos.subList(allIndex, mAllVideos.size()));
            }
        }

        mVideos = mVideos.subList(index, mVideos.size());
    }

    /**
     * Remove the playlist from all videos, but the phone's (remotePlaylistId, used only while a phone plays them: see
     * Video#getPlaylistId): autoplay goes on in it, and the phone's queue changes, which name it, still apply (see
     * RemoteController's TYPE_UPDATE_PLAYLIST)
     */
    public synchronized void stripPlaylistInfo(String remotePlaylistId) {
        if (mVideos == null) {
            return;
        }

        // The hidden ones too: they can show again (see refilter)
        for (Video video : mAllVideos != null ? mAllVideos : mVideos) {
            video.playlistId = null;
            video.remotePlaylistId = remotePlaylistId;
            video.playlistParams = null;
        }
    }

    public Video findVideoById(String videoId) {
        if (mVideos == null) {
            return null;
        }

        Video result = null;

        for (Video video : mVideos) {
            if (Helpers.equals(videoId, video.videoId)) {
                result = video;
                break;
            }
        }

        return result;
    }

    public synchronized void clear() {
        if (mAllVideos != null) {
            mAllVideos.clear();
            mDuplicates.clear();
        }

        if (mVideos == null) {
            return;
        }

        mVideos.clear();
    }

    public boolean contains(Video video) {
        if (mVideos == null) {
            return false;
        }

        return mVideos.contains(video);
    }

    public int getSize() {
        if (mVideos == null) {
            return -1;
        }

        return mVideos.size();
    }

    public int indexOf(Video video) {
        if (mVideos == null) {
            return -1;
        }

        return mVideos.indexOf(video);
    }

    public Video get(int idx) {
        if (mVideos == null) {
            return null;
        }

        return mVideos.get(idx);
    }

    /**
     * Taken out for good (e.g. removed from a playlist): a change of the filters doesn't show it again (see refilter)
     */
    public synchronized void remove(Video video) {
        if (mVideos == null) {
            return;
        }

        try {
            // ConcurrentModificationException fix?
            int index = mVideos.indexOf(video);
            Video removed = index != -1 ? mVideos.remove(index) : null;

            if (mAllVideos != null) {
                // The card itself, not another one of the same video
                int allIndex = removed != null ? indexOfReference(mAllVideos, removed) : mAllVideos.indexOf(video);

                if (allIndex != -1) {
                    mAllVideos.remove(allIndex);
                }
            }
        } catch (UnsupportedOperationException | ConcurrentModificationException e) { // read only collection
            e.printStackTrace();
        }
    }

    /**
     * The videos left out because the rows above, or this one, have them (see DuplicateFilter). Also counted as hidden.
     */
    public int getDuplicateCount() {
        return mDuplicateCount;
    }

    /**
     * Some of its videos were hidden, here or by the service (see MediaGroup.getFilteredVideoCount)
     */
    public boolean hasHiddenVideos() {
        return mHiddenVideoCount > 0;
    }

    /**
     * Every video was hidden, here or by the service (see MediaGroup.getFilteredVideoCount), and only cards without a video are left
     * (e.g. "More music" of a music row, or of "Listen again" with Hide watched videos from Home)
     */
    public boolean hasOnlyHiddenVideos() {
        // Not isEmpty(): a row left with the continuation button only is one of these, dropped rather than continued (see BrowsePresenter)
        if (mHiddenVideoCount == 0 || mVideos == null || mVideos.isEmpty()) {
            return false;
        }

        for (Video video : mVideos) {
            if (video.videoId != null) {
                return false;
            }
        }

        return true;
    }

    /**
     * Applies the filters of now again to every video of the group, the hidden ones too, after a change of the filters or of what they
     * read (e.g. a video watched, a channel blocked, a setting changed): the cards shown are the ones no filter hides, in their order,
     * and their marks follow the filters too. A duplicate stays hidden (see isDuplicate).
     * @param kept a video left as it is (e.g. the one the player still plays, see PlaybackPresenter): it neither shows nor goes
     * @return the cards shown before and now whose marks or titles changed (see UnlocalizedTitleManager), or that got their date (see
     * addShortsDate), or null when no filter looks at the group (made of a list of cards)
     */
    public synchronized Set<Video> refilter(@Nullable Video kept) {
        if (mAllVideos == null || mVideos == null) {
            return null;
        }

        mLateApplyCount = HiddenVideoResolver.getLateApplyCount();
        Set<Video> shown = Collections.newSetFromMap(new IdentityHashMap<>());
        shown.addAll(mVideos);
        Set<Video> marksChanged = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Video> result = new ArrayList<>();
        int hiddenCount = mServiceHiddenCount;

        for (Video video : mAllVideos) {
            boolean isShown;

            if (mDuplicates.contains(video)) {
                isShown = false;
            } else if (kept != null && kept.equals(video)) {
                isShown = shown.contains(video);
            } else {
                long marks = getMarks(video);
                boolean isDateAdded = video.isDateAdded;
                // Looked up since the card was added (e.g. Shorts date turned on, see HiddenVideoResolver.resolveShown)
                addShortsDate(video);
                String title = video.getTitle();
                // Found since, or the option changed: without it the titles are YouTube's again
                UnlocalizedTitleManager.addKnownTitle(video);
                clearMarks(video);
                isShown = !isFiltered(video);

                if (isShown && shown.contains(video) && (getMarks(video) != marks || video.isDateAdded != isDateAdded
                        || !Helpers.equals(title, video.getTitle()))) {
                    marksChanged.add(video);
                }
            }

            if (isShown) {
                result.add(video);
            } else if (video.videoId != null) {
                hiddenCount++;
            }
        }

        mVideos = result;
        mHiddenVideoCount = hiddenCount;
        hideCategoryRowIfNeeded();

        // After the row: a row the categories hide shows none of them
        mIsShownAgain = false;

        for (Video video : mVideos) {
            if (!shown.contains(video)) {
                mIsShownAgain = true;
                break;
            }
        }

        return marksChanged;
    }

    /**
     * Before the group is shown: what was looked up late (see AiSListLookups) was applied to the cards shown after the group was
     * made (e.g. the rows of Home, held while they're filled, see GroupFiller), so not to its cards. Nothing would look at them again.
     */
    public void refilterIfMissed() {
        if (mAllVideos != null && mLateApplyCount != HiddenVideoResolver.getLateApplyCount()) {
            refilter(null);
        }
    }

    /**
     * Every mark a filter puts on a card (see isFiltered), to tell when they change
     */
    private static long getMarks(Video video) {
        long flags = (video.isCollaboration ? 1 : 0) | (video.isInWatchLater ? 1 << 1 : 0) | (video.isShowMarked ? 1 << 2 : 0)
                | (video.isMembersMarked ? 1 << 3 : 0) | (video.isStreamedMarked ? 1 << 4 : 0) | (video.isLiveMarked ? 1 << 5 : 0)
                | (video.isTopChannelMarked ? 1 << 6 : 0) | (video.isExploreTopicMarked ? 1 << 7 : 0);

        return ((long) video.categoryMarks << 32) | ((long) (video.aiMarkList & 0xFFFFFF) << 8) | flags;
    }

    /**
     * Takes off every mark a filter puts on a card: the filters put back the ones of now (see refilter)
     */
    private static void clearMarks(Video video) {
        video.aiMarkList = -1;
        video.isCollaboration = false;
        video.isInWatchLater = false;
        video.isShowMarked = false;
        video.isMembersMarked = false;
        video.isStreamedMarked = false;
        video.isLiveMarked = false;
        video.isTopChannelMarked = false;
        video.isExploreTopicMarked = false;
        video.categoryMarks = 0;
    }

    /**
     * The whole row goes when VideoCategoryManager hides it (see isCategoryRowHidden): its cards are hidden ones then.
     * Applied again with the filters (see refilter).
     */
    public synchronized void hideCategoryRowIfNeeded() {
        mIsCategoryRowHidden = isCategoryRowHidden();

        if (mVideos == null || mVideos.isEmpty() || !mIsCategoryRowHidden) {
            return;
        }

        for (Video video : mVideos) {
            if (video.videoId != null) {
                mHiddenVideoCount++;
            }
        }

        mVideos = new ArrayList<>();
    }

    /**
     * The row is about a topic the categories hide, or they left it a single video or none (see VideoCategoryManager.isRowHidden).
     * Its videos are the ones the service didn't leave out, as when the row is made.
     */
    private boolean isCategoryRowHidden() {
        // No context before the app is initialized (GlobalPreferences)
        if (mAllVideos == null || GlobalPreferences.context() == null) {
            return false;
        }

        VideoCategoryManager manager = VideoCategoryManager.instance(GlobalPreferences.context());

        if (!manager.isGroupEnabled(getType())) {
            return false;
        }

        List<String> videoIds = new ArrayList<>();

        for (Video video : mAllVideos) {
            if (video.videoId != null && !isServiceHidden(video)) {
                videoIds.add(video.videoId);
            }
        }

        return manager.isRowHidden(getType(), mTopic, videoIds, mIsTopRow);
    }

    /**
     * A filter of now hides the card (see isFiltered): it goes with the filters, not for good, and shows again when they change
     * (see refilter). Not when no filter looks at the group (made of a list of cards).
     */
    public synchronized boolean isHiddenNow(Video video) {
        return mAllVideos != null && video != null && !mDuplicates.contains(video) && isFiltered(video);
    }

    /**
     * Some of its cards are hidden, of videos or not (e.g. the channels of Top channels you watch hidden with their row): they may
     * show when the filters change (see refilter)
     */
    public synchronized boolean hasHiddenCards() {
        return mAllVideos != null && mAllVideos.size() > (mVideos != null ? mVideos.size() : 0);
    }

    /**
     * The row shows no video: its videos are hidden, by the filters or with the whole row (see isHiddenRow). It's kept, so it shows
     * again when the filters change (see refilter).
     */
    public boolean showsNoVideo() {
        return isEmpty() || hasOnlyHiddenVideos() || isHiddenRow();
    }

    /**
     * The last refilter showed hidden cards again: the ones the service hid weren't looked up when the group was made (see
     * HiddenVideoResolver.resolveShown)
     */
    public boolean isShownAgain() {
        return mIsShownAgain;
    }

    private void initLookups() {
        // No context before the app is initialized (GlobalPreferences)
        if (GlobalPreferences.context() != null) {
            mLookups = HiddenVideoResolver.getLookups(GlobalPreferences.context(), this);
        }
    }

    /**
     * The lookups the filters had when the group was made (see HiddenVideoResolver.getLookups), -1 when unknown
     */
    public int getLookups() {
        return mLookups;
    }

    public void setLookups(int lookups) {
        mLookups = lookups;
    }

    /**
     * The first row of the section's load, which VideoCategoryManager lets keep a single video (see isCategoryRowHidden).
     * Set before its videos.
     */
    public void setTopRow(boolean isTopRow) {
        mIsTopRow = isTopRow;
    }

    /**
     * A row with nothing but the continuation button at its end is empty too: it isn't shown (see MultipleRowsFragment#update)
     */
    public boolean isEmpty() {
        try {
            return mVideos == null || mVideos.isEmpty() || (mVideos.size() == 1 && mVideos.get(0).isContinuation());
        } catch (ConcurrentModificationException e) {
            e.printStackTrace();
        }

        return true;
    }

    public synchronized void add(Video video) {
        // TODO: remove the hack someday.
        // Dirty hack for avoiding group duplication.
        // Duplicated items suddenly appeared in Home, Subscriptions and History.
        // See: VideoGroupObjectAdapter.mVideoItems
        // A hidden one too: it's kept (see mAllVideos)
        if (contains(video) || (mAllVideos != null && mAllVideos.contains(video))) {
            return;
        }

        int size = getSize();
        add(size != -1 ? size : 0, video);
    }

    public synchronized void add(int idx, Video video) {
        insert(idx, video);
    }

    /**
     * @return whether the group has it now, shown or hidden (see mAllVideos)
     */
    private boolean insert(int idx, Video video) {
        if (video == null || video.isEmpty()) {
            return false;
        }

        addShortsDate(video);
        // Before the filters too: the hidden words are looked for in the title shown (see hasHiddenKeyword)
        UnlocalizedTitleManager.addKnownTitle(video);

        // Group position in multi-grid fragments
        video.groupPosition = mPosition;
        // A hidden one too: it's asked again when the filters change (see refilter)
        video.setGroup(this);

        // Before the filters, which read it: e.g. a card played to the end in the app that YouTube gives without its progress is a
        // watched one, the same when the filters are applied again (see isWatchedSuggestion)
        syncWithApp(video);

        if (mVideos == null) {
            mVideos = new ArrayList<>();
        }

        if (mAllVideos != null) {
            // In its place among the hidden ones: before the card it's added before
            int allIdx = idx < mVideos.size() ? indexOfReference(mAllVideos, mVideos.get(idx)) : -1;
            mAllVideos.add(allIdx != -1 ? allIdx : mAllVideos.size(), video);
        }

        boolean isFiltered = isFiltered(video);
        // Not a hidden one: a row below may show it
        boolean isDuplicate = !isFiltered && isDuplicate(video);

        if (isFiltered || isDuplicate) {
            if (video.videoId != null) {
                mHiddenVideoCount++;
            }

            if (isDuplicate) {
                mDuplicates.add(video);
            }

            return mAllVideos != null;
        }

        mVideos.add(idx, video);

        return true;
    }

    /**
     * A video watched here, on top of the account's History (see BrowsePresenter.appendLocalHistory)
     */
    public synchronized void addLocal(Video video) {
        mLocalVideos.add(video);
        add(0, video);
    }

    /**
     * Watched here, not one of the account's (see addLocal): its media item is the one of where it was played from
     */
    public synchronized boolean isLocal(Video video) {
        return mLocalVideos.contains(video);
    }

    /**
     * Keep remote completion when an older local playback position exists.
     */
    private static void syncWithApp(Video video) {
        VideoStateService stateService = VideoStateService.instance(null);

        if (stateService == null) {
            return;
        }

        State state = stateService.getByVideoId(video.videoId);

        if (state == null) {
            return;
        }

        if (video.percentWatched == -1) {
            video.sync(state);
        } else if (video.percentWatched > 0 && state.isOldProgress(video)) {
            // FIX: YouTube's place from before the app's, which YouTube wasn't told (e.g. with the history paused), or before a reset: the
            // bar shows where the video resumes from
            video.markNotViewed();
            video.sync(state); // played since, or 0
        }
    }

    /**
     * Hidden by a filter of now. Not a duplicate: that's decided once, when it's added (see isDuplicate).
     * Also marks the video, by the filters that mark instead of hiding.
     */
    private boolean isFiltered(Video video) {
        return isServiceHidden(video) || isChannelBlocked(video) || isNotInterested(video) || isHiddenWithMenu(video) || isAiListed(video)
                || isHiddenCategory(video) || isOld(video) || isHiddenDuration(video) || isHiddenViews(video) || isHiddenCollaboration(video)
                || isHiddenWatchLater(video) || isRemovedFromWatchLater(video) || isHiddenShow(video) || isHiddenMembers(video)
                || isHiddenStreamed(video) || isHiddenTopChannel(video) || isHiddenExploreTopic(video)
                || hasHiddenKeyword(video) || isWatchedSuggestion(video) || isUnsubscribedChannel(video) || isHiddenChannelGroupChannel(video)
                || isWatchedInChannelGroup(video) || isWatchedInAppHidden(video) || isWatchedShort(video) || isHiddenOpened(video)
                || isOtherKind(video);
    }

    /**
     * Only its shorts (true), only its other videos (false), or both (null, as at first), e.g. the Videos/Shorts toggle of a playlist
     * (see ChannelUploadsPresenter.toggleKind). The ones of the other kind are hidden as by a filter, and show again when it changes:
     * the group is to be filtered again then (see refilter). Told apart as everything tells them (see Video.isShorts,
     * YouTubeHelper.isShort).
     * @return it changed
     */
    public synchronized boolean setKind(@Nullable Boolean isShorts) {
        if (Helpers.equals(mKind, isShorts)) {
            return false;
        }

        mKind = isShorts;

        return true;
    }

    /**
     * Not of the kind the group shows (see setKind). A card without a video is of none: it stays.
     */
    private boolean isOtherKind(Video video) {
        return mKind != null && video.videoId != null && video.isShorts != mKind;
    }

    /**
     * Left out by the service's Hide content filters of now (e.g. Hide Shorts from Home), by what its row found it to be when it was
     * made (see MediaItem.getContentFlags). The service left it out of the row already when it was made with the filter on: it's among
     * the items kept for a change of the filters then (see MediaGroup.getAllMediaItems).
     */
    private boolean isServiceHidden(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (video.mediaItem == null || video.mediaItem.getContentFlags() == 0 || GlobalPreferences.context() == null) {
            return false;
        }

        return ContentFilter.isHidden(video.mediaItem, mMediaGroup != null ? mMediaGroup.getType() : getType());
    }

    /**
     * The index of the object in the list, not of one that equals it
     */
    private static int indexOfReference(List<Video> videos, Video video) {
        for (int i = 0; i < videos.size(); i++) {
            if (videos.get(i) == video) {
                return i;
            }
        }

        return -1;
    }

    private boolean isChannelBlocked(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || GlobalPreferences.context() == null) {
            return false;
        }

        if (BlockedChannelData.instance(GlobalPreferences.context()).isEmpty()) {
            return false;
        }

        // A card that has the channel name alone (e.g. of Home) by the channel looked up before the group is created (see HiddenVideoResolver)
        return BlockedChannelManager.instance(GlobalPreferences.context()).isBlocked(video);
    }

    /**
     * Marked "Not interested", or its channel "Don't recommend channel", in the app (see NotInterestedManager).
     * In the sections that offer them and in the player's suggestions, but not in the playlist that plays there.
     * In all of Kids: YouTube doesn't always take a video out of its Recommended, and keeps it in the other sections.
     */
    public boolean isNotInterested(Video video) {
        int type = getType();

        if (!Video.isHomeLikeType(type) && type != MediaGroup.TYPE_SHORTS && type != MediaGroup.TYPE_SUGGESTIONS
                && type != MediaGroup.TYPE_KIDS_HOME) {
            return false;
        }

        if (type == MediaGroup.TYPE_SUGGESTIONS && video.playlistId != null) {
            return false;
        }

        return NotInterestedManager.instance().isHidden(video);
    }

    /**
     * Hidden with the Hide (local) of the context menu, from whichever section (see HiddenVideosData)
     */
    private boolean isHiddenWithMenu(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (!isHideableCard(video) || GlobalPreferences.context() == null) {
            return false;
        }

        HiddenVideosData data = HiddenVideosData.instance(GlobalPreferences.context());

        return !data.isEmpty() && data.isHidden(getHiddenVideosSection(video), video.videoId);
    }

    /**
     * A card the Hide of the context menu hides: a video. Not a playlist (its video id is the first video's), a show, a channel
     * or a chapter.
     */
    public static boolean isHideableCard(Video video) {
        return video != null && video.videoId != null && !video.isChapter && !video.isShow && !video.isPlaylistAsChannel()
                && video.itemType != MediaItem.TYPE_PLAYLIST && video.itemType != MediaItem.TYPE_CHANNEL;
    }

    /**
     * The section a video is hidden in with the context menu, its row of the Unhide section (see HiddenVideosData): the sidebar
     * section, all the subscription groups as one (their sections and their rows of Home), Subscriptions for its row of Home too,
     * then search or the player's suggestions. MediaGroup.TYPE_UNDEFINED elsewhere (e.g. a playlist page, a pinned playlist, a
     * channel page), where nothing is hidden: the playlists keep the hidden videos, as SmartTube's Hide of Subscriptions left them,
     * and so does a channel page (#178). A channel pinned to the sidebar and the Channels section are sections: they hide them.
     */
    public int getHiddenVideosSection() {
        if (isChannelGroup()) {
            return SectionFilterData.SECTION_CHANNEL_GROUPS;
        }

        if (mAddedHomeRowType == Row.TYPE_SUBSCRIPTIONS) {
            return MediaGroup.TYPE_SUBSCRIPTIONS;
        }

        if (getSection() != null) {
            return getSection().isPlaylist() ? MediaGroup.TYPE_UNDEFINED : getSection().getId();
        }

        int sectionId = getFilterSectionId();

        // Search or the player's suggestions, otherwise none. A channel page shows all of the channel's videos, as SmartTube's Hide
        // of Subscriptions left them there.
        return sectionId == MediaGroup.TYPE_CHANNEL ? MediaGroup.TYPE_UNDEFINED : sectionId;
    }

    /**
     * The group's (see getHiddenVideosSection()), but none (MediaGroup.TYPE_UNDEFINED) for a video of the playlist playing in the
     * player's suggestions (e.g. its playlist, its mix): left alone as on a playlist page, as the other filters leave it
     * (see getFilterSectionId(Video))
     */
    public int getHiddenVideosSection(Video video) {
        int sectionId = getHiddenVideosSection();

        return sectionId == MediaGroup.TYPE_SUGGESTIONS && video != null && video.playlistId != null ? MediaGroup.TYPE_UNDEFINED : sectionId;
    }

    /**
     * A video of a channel listed by AiSList, or one YouTube labels as made with AI (see AiLabelManager), in the sections each list
     * applies to. Hidden when one of its lists hides there. Else it's marked for the surest list that marks: the blocklist, then
     * YouTube's label, then the warnlist. A channel card is only marked, and only for AiSList: the label is a video's.
     */
    private boolean isAiListed(Video video) {
        boolean isChannel = isChannelCard(video);

        // Chapters aren't filtered, nor the cards of neither a video nor a channel (e.g. a playlist)
        if (video.isChapter || (video.videoId == null && !isChannel)) {
            return false;
        }

        int section = getAiSListSection();
        AiSListManager manager = AiSListManager.instance(GlobalPreferences.context());
        boolean isAiSListEnabled = manager.isSectionEnabled(section);
        boolean isLabelEnabled = !isChannel && manager.isLabelEnabled(section);

        if (!isAiSListEnabled && !isLabelEnabled) {
            return false;
        }

        if (isAiSListEnabled && video.channelHandle == null) {
            // Most TV cards have only the channel name, a collaboration the names of its channels. The handles are looked up by a video
            // before the group is created (see HiddenVideoResolver), or after when that takes long: the filters are applied again then
            // (see AiSListLookups). A channel card has no video: its name was seen on one.
            video.channelHandle = manager.getCachedHandle(AiSListManager.getLookupKey(video), section);
        }

        if (isChannel) {
            if (video.channelHandle != null) {
                video.aiMarkList = manager.getChannelMarkedList(video.channelHandle, section);
            }

            return false;
        }

        // The list of AiSList the channel is on (-1 without a handle), and YouTube's label of the video itself
        int channelList = manager.getListedIn(video.channelHandle, section);
        boolean isLabelled = isLabelEnabled && AiLabelManager.instance(GlobalPreferences.context()).isLabelled(video.videoId);

        if (manager.isHiddenList(channelList, section)) {
            manager.onHidden(video);
            return true;
        }

        // The channel is excluded from the hiding of YouTube's label (see FilterExclusionData): the video is marked instead
        boolean isLabelHidden = isLabelled && manager.isHiddenList(AiSListFilterData.LIST_YOUTUBE_LABEL, section);
        boolean isLabelExcluded = isLabelHidden && isExcludedChannel(FilterExclusionData.FILTER_AI_LABEL, video);

        if (isLabelHidden && !isLabelExcluded) {
            return true;
        }

        boolean isLabelMarked = isLabelExcluded || (isLabelled && manager.isMarkedList(AiSListFilterData.LIST_YOUTUBE_LABEL, section));

        // A list of AiSList that doesn't hide its channel here marks it
        if (isLabelMarked && channelList != AiSListFilterData.LIST_BLOCKLIST) {
            video.aiMarkList = AiSListFilterData.LIST_YOUTUBE_LABEL;
        } else {
            video.aiMarkList = manager.isMarkedList(channelList, section) ? channelList : -1;
        }

        return false;
    }

    /**
     * A card that opens a channel (e.g. in Top channels you watch, a channel search result or the channels of the Channels section).
     * Not a show or a playlist, which open like a channel.
     */
    private static boolean isChannelCard(Video video) {
        return video.videoId == null && !video.isShow && !video.isPlaylistAsChannel() && (video.isChannel() || video.hasNestedItems());
    }

    /**
     * The categories are looked up before the group is created (see VideoCategoryManager).
     * Also marks the video with the categories set to mark instead of hiding.
     */
    private boolean isHiddenCategory(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || video.videoId == null || GlobalPreferences.context() == null) {
            return false;
        }

        VideoCategoryManager manager = VideoCategoryManager.instance(GlobalPreferences.context());

        if (!manager.isGroupEnabled(getType())) {
            return false;
        }

        if (manager.isVideoHidden(video.videoId, getType())) {
            return true;
        }

        video.categoryMarks = manager.getMarks(video.videoId, getType());

        return false;
    }

    /**
     * The date of a short that comes without it, looked up before the group is created (see ShortsDateManager).
     * Before the filters: Hide old videos reads it too.
     */
    private static void addShortsDate(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || video.videoId == null || GlobalPreferences.context() == null) {
            return;
        }

        ShortsDateManager.instance(GlobalPreferences.context()).addDate(video);
    }

    /**
     * A channel in a subscription group, in the areas picked for them, or a subscribed channel, in the areas picked for every
     * subscribed channel (see ChannelGroupFilter). A channel card is left alone.
     */
    private boolean isHiddenChannelGroupChannel(Video video) {
        int area = getChannelGroupFilterArea();
        int subscribedArea = getSubscribedFilterArea();
        Context context = GlobalPreferences.context();

        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || video.videoId == null || (area == -1 && subscribedArea == -1) || context == null) {
            return false;
        }

        return (area != -1 && ChannelGroupFilter.isHidden(context, area, video.channelId, video.getAuthor()))
                || (subscribedArea != -1 && ChannelGroupFilter.isSubscribedHidden(context, subscribedArea, video.channelId, video.getAuthor()));
    }

    /**
     * Where the group is for the subscribed channels of ChannelGroupFilterData: the section, and of Home the rows YouTube recommends alone.
     * None for Recently uploaded (the subscriptions' videos), Continue watching and Watch later (the user's own), for the rows added to
     * Home, or out of the sections.
     */
    private int getSubscribedFilterArea() {
        if (mAddedHomeRowType != -1 || getSection() == null) {
            return -1;
        }

        int sectionId = getSection().getId();

        if (sectionId == MediaGroup.TYPE_HOME && (mRowKind == MediaGroup.ROW_KIND_RECENTLY_UPLOADED
                || mRowKind == MediaGroup.ROW_KIND_CONTINUE_WATCHING || mRowKind == MediaGroup.ROW_KIND_WATCH_LATER)) {
            return -1;
        }

        return sectionId;
    }

    /**
     * Where the group is for ChannelGroupFilterData: the Subscriptions row added to Home, otherwise the section.
     * None for the other rows added to Home (e.g. the row of a group would hide its own channels) or out of the sections.
     */
    private int getChannelGroupFilterArea() {
        if (mAddedHomeRowType == Row.TYPE_SUBSCRIPTIONS) {
            return ChannelGroupFilterData.AREA_HOME_SUBSCRIPTIONS_ROW;
        }

        if (mAddedHomeRowType != -1 || getSection() == null) {
            return -1;
        }

        return getSection().getId();
    }

    /**
     * Watched, in the section of a subscription group or its row of Home, while the watched videos are hidden from the groups
     * (and the watched quick toggle isn't off). Watched as YouTube's card has it or as the app played it (see VideoStateService).
     * A live stream is left alone.
     */
    private boolean isWatchedInChannelGroup(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || video.videoId == null || video.isLive || !isChannelGroup() || GlobalPreferences.context() == null
                || !ChannelGroupFilterData.instance(GlobalPreferences.context()).isWatchedHidden()
                || MediaServiceData.instance().isWatchedQuickToggleShowing()) {
            return false;
        }

        return video.percentWatched > WATCHED_PERCENT || getPercentWatchedInApp(video) > WATCHED_PERCENT;
    }

    /**
     * Watched as the app played it (see VideoStateService), in Home or Subscriptions while Hide watched is on for it. YouTube's
     * progress is filtered before (see MediaGroupOptions of MediaServiceCore), but YouTube may still have a video played to the
     * end in the app as barely watched, or not have it at all (e.g. incognito, or history paused). A live stream is left alone.
     */
    private boolean isWatchedInAppHidden(Video video) {
        if (video.isChapter || video.videoId == null || video.isLive || !isWatchedHidden()) {
            return false;
        }

        return getPercentWatchedInApp(video) > WATCHED_PERCENT;
    }

    /**
     * Hide watched from Home or Subscriptions is on for the group, as MediaServiceCore applies it (see MediaGroupOptions): by the
     * group's type, so the Subscriptions row added to Home goes by Subscriptions'. Not while the watched quick toggle is off
     * (see MediaServiceData.isContentHidden).
     */
    private boolean isWatchedHidden() {
        switch (getType()) {
            case MediaGroup.TYPE_HOME:
                return MediaServiceData.instance().isContentHidden(MediaServiceData.CONTENT_WATCHED_HOME);
            case MediaGroup.TYPE_SUBSCRIPTIONS:
                return MediaServiceData.instance().isContentHidden(MediaServiceData.CONTENT_WATCHED_SUBSCRIPTIONS);
            default:
                return false;
        }
    }

    /**
     * Has progress on it, however little, as YouTube's card has it or as the app played it (see VideoStateService), while the
     * opened videos are hidden (see OpenedVideosData) and the watched quick toggle isn't off. Only in the feeds
     * (see isOpenedVideoSection). A live stream is left alone.
     */
    private boolean isHiddenOpened(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || video.videoId == null || video.isLive || GlobalPreferences.context() == null
                || !OpenedVideosData.instance(GlobalPreferences.context()).isHidden() || !isOpenedVideoSection()
                || MediaServiceData.instance().isWatchedQuickToggleShowing()) {
            return false;
        }

        return hasProgress(video);
    }

    /**
     * Has progress on it, however little, in the Shorts section while Hide watched videos from Shorts is on (and the watched quick
     * toggle isn't off, see MediaServiceData.isContentHidden). Not past 80% as in Home and Subscriptions: YouTube's tiles of shorts
     * have no progress, and a looped short is saved wherever its loop was when it was left (see VideoStateController.savePosition).
     */
    private boolean isWatchedShort(Video video) {
        if (video.isChapter || video.videoId == null || video.isLive || getType() != MediaGroup.TYPE_SHORTS
                || !MediaServiceData.instance().isContentHidden(MediaServiceData.CONTENT_WATCHED_SHORTS)) {
            return false;
        }

        return hasProgress(video);
    }

    /**
     * Progress, however little, as YouTube's card has it or as the app played it (see VideoStateService)
     */
    public static boolean hasProgress(Video video) {
        State state = getStateInApp(video);

        return video.percentWatched > 0 || (state != null && state.positionMs > 0);
    }

    private boolean isOpenedVideoSection() {
        return isOpenedVideoSection(getAiSListSection(), getType());
    }

    /**
     * The feeds: Home and the sections like it, Subscriptions, the subscription groups and Notifications. Not search, Channels,
     * the channel pages, History, Watch later, the playlists, My videos or the player's suggestions.
     * @param aiSListSection the section AiSListManager knows the group by (see getAiSListSection)
     */
    public static boolean isOpenedVideoSection(int aiSListSection, int groupType) {
        switch (aiSListSection) {
            case AiSListFilterData.SECTION_HOME:
            case AiSListFilterData.SECTION_SUBSCRIPTIONS:
            case AiSListFilterData.SECTION_CHANNEL_GROUPS:
                return true;
            default:
                return groupType == MediaGroup.TYPE_NOTIFICATIONS;
        }
    }

    /**
     * The section of a subscription group (see BrowseSection.isChannelGroup) or its row added to Home
     */
    public boolean isChannelGroup() {
        return mAddedHomeRowType == Row.TYPE_CHANNEL_GROUP || (getSection() != null && getSection().isChannelGroup());
    }

    /**
     * As the card gets it below (see Video.sync), or -1 when the app hasn't played it
     */
    private static float getPercentWatchedInApp(Video video) {
        State state = getStateInApp(video);

        if (state == null) {
            return -1;
        }

        long durationMs = state.durationMs != -1 ? state.durationMs : video.getDurationMs();

        return durationMs > 0 ? state.positionMs / (durationMs / 100f) : -1;
    }

    /**
     * Where the app left the video when it played it, or null
     */
    private static State getStateInApp(Video video) {
        VideoStateService stateService = VideoStateService.instance(null);

        return stateService != null ? stateService.getByVideoId(video.videoId) : null;
    }

    /**
     * Older than the period of the Hide content setting, only in the sections picked there. A row added to Home goes by the section
     * it comes from, and the subscription groups are one (see getFilterSectionId).
     */
    private boolean isOld(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || video.videoId == null || getSection() == null || GlobalPreferences.context() == null) {
            return false;
        }

        return OldVideoFilter.isHidden(GlobalPreferences.context(), getFilterSectionId(), video.getSecondTitle());
    }

    /**
     * Shorter or longer than the durations of the Hide content setting, only in the sections picked there, as isOld. Only a regular
     * video (see isRangeFiltered). Shown when its channel is excluded from the hiding: it's not marked, its duration is on the card.
     */
    private boolean isHiddenDuration(Video video) {
        if (!isRangeFiltered(video)) {
            return false;
        }

        return DurationFilter.isHidden(GlobalPreferences.context(), getFilterSectionId(), video.getDurationMs())
                && !isExcludedChannel(FilterExclusionData.FILTER_DURATION, video);
    }

    /**
     * Fewer or more views than the counts of the Hide content setting, only in the sections picked there, as isOld. Only a regular
     * video (see isRangeFiltered). Shown when its channel is excluded from the hiding: it's not marked, its views are on the card.
     */
    private boolean isHiddenViews(Video video) {
        if (!isRangeFiltered(video)) {
            return false;
        }

        return ViewsFilter.isHidden(GlobalPreferences.context(), getFilterSectionId(), video.getSecondTitle())
                && !isExcludedChannel(FilterExclusionData.FILTER_VIEWS, video);
    }

    /**
     * A regular video of a browse section, for the duration and views filters. Not one live (its count is of viewers) or to come,
     * a short (the shelves of shorts have neither), a mix, or a card of something else (see isHideableCard). Search, channel pages
     * and the player's suggestions aren't filtered, as by isOld.
     */
    private boolean isRangeFiltered(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        return isHideableCard(video) && !video.isLive && !video.isUpcoming && !video.isShorts && !video.isMix()
                && getSection() != null && GlobalPreferences.context() != null;
    }

    /**
     * In Child mode, the card of a channel the account isn't subscribed to on a channel page (e.g. its featured channels).
     * It wouldn't open (see ChildModeManager).
     */
    private boolean isUnsubscribedChannel(Video video) {
        boolean isChannelCard = video.isChannel() || (video.videoId == null && video.itemType == MediaItem.TYPE_CHANNEL);

        // No context before the app is initialized (GlobalPreferences)
        if (getType() != MediaGroup.TYPE_CHANNEL || !isChannelCard || GlobalPreferences.context() == null) {
            return false;
        }

        return ChildModeManager.instance(GlobalPreferences.context()).isHidden(video.channelId);
    }

    /**
     * A collaboration, only in the sections picked in the Collaborations setting.
     * Also marks the video when the setting marks instead of hiding, or a channel of it is excluded from the hiding. The names are looked up before the group is created (see HiddenVideoResolver).
     */
    private boolean isHiddenCollaboration(Video video) {
        int sectionId = getFilterSectionId(video);

        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || video.videoId == null || sectionId == -1 || GlobalPreferences.context() == null) {
            return false;
        }

        String author = video.getAuthor();

        if (!CollaborationManager.isCandidate(author)) {
            return false;
        }

        CollaborationManager manager = CollaborationManager.instance(GlobalPreferences.context());

        if (!manager.isEnabled(sectionId) || !Boolean.TRUE.equals(manager.getCachedResult(author))) {
            return false;
        }

        if (manager.isHidden(sectionId) && !isExcludedCollaboration(video, author)) {
            return true;
        }

        video.isCollaboration = true;

        return false;
    }

    /**
     * In the account's Watch later, only in the sections picked in the Watch later setting.
     * Also marks the video when the setting marks instead of hiding, or its channel is excluded from the hiding. The list is read before the group is created (see HiddenVideoResolver).
     * The card follows the changes made after (see refilter and WatchLaterManager.OnChanged).
     */
    private boolean isHiddenWatchLater(Video video) {
        if (!isWatchLaterCard(video) || !WatchLaterManager.instance(GlobalPreferences.context()).contains(video.videoId)) {
            return false;
        }

        if (isHiddenInWatchLater(video)) {
            return true;
        }

        video.isInWatchLater = true;

        return false;
    }

    /**
     * A card of the Watch later playlist itself (its section, its search, its row in Home or in Playlists) whose video was removed
     * from it in the app after the card was made (e.g. watched, see VideoStateController#syncWithWatchLater): it goes, as the card
     * removed with its menu does (see BrowsePresenter.onVideoMenuAction), and shows again once the video is added back (see
     * WatchLaterManager.OnChanged). Not a playlist card, whose video id is its first video's (see isHideableCard).
     */
    private boolean isRemovedFromWatchLater(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (!isHideableCard(video) || GlobalPreferences.context() == null
                || (getType() != MediaGroup.TYPE_WATCH_LATER && !WatchLaterManager.isWatchLaterPlaylist(this, video))) {
            return false;
        }

        return WatchLaterManager.instance(GlobalPreferences.context()).isRemovedInApp(video);
    }

    /**
     * Watch later marks or hides the card: a video, in a section picked in the Watch later setting, not in the playlist itself.
     * Not a playlist card (e.g. a mix), whose video id is its first video's (see isHideableCard).
     */
    private boolean isWatchLaterCard(Video video) {
        int sectionId = getFilterSectionId(video);

        // No context before the app is initialized (GlobalPreferences)
        if (!isHideableCard(video) || sectionId == -1 || GlobalPreferences.context() == null) {
            return false;
        }

        if (WatchLaterManager.isWatchLaterPlaylist(this, video)) {
            return false;
        }

        return WatchLaterManager.instance(GlobalPreferences.context()).isEnabled(sectionId);
    }

    /**
     * Hidden rather than marked, when it's in Watch later
     */
    private boolean isHiddenInWatchLater(Video video) {
        return WatchLaterManager.instance(GlobalPreferences.context()).isHidden(getFilterSectionId(video))
                && !isExcludedChannel(FilterExclusionData.FILTER_WATCH_LATER, video);
    }

    /**
     * A show (podcast), only in the sections picked in the Shows setting. Also marks the show when the setting marks instead of hiding.
     */
    private boolean isHiddenShow(Video video) {
        int sectionId = getFilterSectionId(video);

        // No context before the app is initialized (GlobalPreferences)
        if (!video.isShow || sectionId == -1 || GlobalPreferences.context() == null) {
            return false;
        }

        ShowsData data = ShowsData.instance(GlobalPreferences.context());

        if (!data.isEnabled(sectionId)) {
            return false;
        }

        if (data.isHidingEnabled(sectionId)) {
            return true;
        }

        video.isShowMarked = true;

        return false;
    }

    /**
     * A video only the channel's members watch (see Video.membersLabel), hidden by default. Unlike the other filters, also where no
     * section is (-1, e.g. a playlist page) and in all of the player's suggestions, whatever the sections picked: a hidden one is never
     * played next (see MembersData.isHidingEnabledIn).
     * Also marks the video when the setting marks instead of hiding. Each one is remembered, hidden or not, for the next video of
     * autoplay, whose card doesn't say it (see MembersVideos).
     */
    private boolean isHiddenMembers(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || video.membersLabel == null || GlobalPreferences.context() == null) {
            return false;
        }

        MembersVideos.add(video.videoId);
        int sectionId = getFilterSectionId();
        MembersData data = MembersData.instance(GlobalPreferences.context());

        if (data.isHidingEnabledIn(sectionId)) {
            return true;
        }

        video.isMembersMarked = data.isMarkingEnabledIn(sectionId);

        return false;
    }

    /**
     * A live stream that ended ("Streamed 5 hours ago") or one that's live now, only in the sections picked in the Streamed or Live setting.
     * Also marks the video when the setting marks instead of hiding, or its channel is excluded from the hiding. Only the English date
     * of a stream that ended is known (see CompactInfo.isStreamed). History cards come without the date: it's looked up before the group
     * is created (see StreamedManager). A stream to come is left alone.
     */
    private boolean isHiddenStreamed(Video video) {
        int sectionId = getFilterSectionId(video);

        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || video.videoId == null || video.isUpcoming || sectionId == -1 || GlobalPreferences.context() == null) {
            return false;
        }

        StreamedData data = StreamedData.instance(GlobalPreferences.context());

        if (!data.isEnabled(sectionId) || (!video.isLive && !isStreamed(video))) {
            return false;
        }

        if (data.isHidingEnabled(sectionId) && !isExcludedChannel(FilterExclusionData.FILTER_STREAMED, video)) {
            return true;
        }

        if (video.isLive) {
            video.isLiveMarked = true;
        } else {
            video.isStreamedMarked = true;
        }

        return false;
    }

    /**
     * The date on the card says it, or a lookup found it (see StreamedManager)
     */
    private static boolean isStreamed(Video video) {
        return CompactInfo.isStreamed(video.getSecondTitle()) || StreamedManager.instance(GlobalPreferences.context()).isStreamed(video.videoId);
    }

    /**
     * The channel of the video is excluded from the hiding of the filter (see FilterExclusionData): the video is marked instead
     * @param filter one of FilterExclusionData.FILTER_*
     */
    private static boolean isExcludedChannel(int filter, Video video) {
        return FilterExclusionData.instance(GlobalPreferences.context()).isExcluded(filter, video.channelId, video.getAuthor());
    }

    /**
     * Excluded as a whole or by one of its channels: the card only has "X and Y" (see CollaborationManager.getChannelNames)
     */
    private static boolean isExcludedCollaboration(Video video, String author) {
        if (isExcludedChannel(FilterExclusionData.FILTER_COLLABORATIONS, video)) {
            return true;
        }

        FilterExclusionData data = FilterExclusionData.instance(GlobalPreferences.context());

        for (String name : CollaborationManager.getChannelNames(author)) {
            if (data.isExcluded(FilterExclusionData.FILTER_COLLABORATIONS, null, name)) {
                return true;
            }
        }

        return false;
    }

    /**
     * A row of channels (e.g. Top channels you watch) or of topics (e.g. Explore more topics) that its setting hides, or a row the
     * categories hide (see hideCategoryRowIfNeeded). It isn't shown or continued.
     */
    public boolean isHiddenRow() {
        return getTopChannelsMode() == SectionFilterData.MODE_HIDE || getExploreTopicsMode() == SectionFilterData.MODE_HIDE
                || mIsCategoryRowHidden;
    }

    /**
     * A channel of a row of channels, hidden with its row. Also marks the channel when the setting marks instead of hiding.
     */
    private boolean isHiddenTopChannel(Video video) {
        int mode = getTopChannelsMode();

        if (mode == SectionFilterData.MODE_MARK) {
            video.isTopChannelMarked = true;
        }

        return mode == SectionFilterData.MODE_HIDE;
    }

    /**
     * The mode of the Top channels you watch setting for the row: the one picked for its section. Shown unless it's a row of channels.
     */
    private int getTopChannelsMode() {
        // No context before the app is initialized (GlobalPreferences)
        if (!mIsChannelRow || getSection() == null || GlobalPreferences.context() == null) {
            return SectionFilterData.MODE_SHOW;
        }

        return TopChannelsData.instance(GlobalPreferences.context()).getMode(getSection().getId());
    }

    /**
     * A topic of a row of topics, hidden with its row. Also marks the topic when the setting marks instead of hiding.
     */
    private boolean isHiddenExploreTopic(Video video) {
        int mode = getExploreTopicsMode();

        if (mode == SectionFilterData.MODE_MARK) {
            video.isExploreTopicMarked = true;
        }

        return mode == SectionFilterData.MODE_HIDE;
    }

    /**
     * The mode of the Explore more topics setting for the row: the one picked for its section. Shown unless it's a row of topics.
     */
    private int getExploreTopicsMode() {
        // No context before the app is initialized (GlobalPreferences)
        if (!mIsSearchTopicRow || getSection() == null || GlobalPreferences.context() == null) {
            return SectionFilterData.MODE_SHOW;
        }

        return ExploreTopicsData.instance(GlobalPreferences.context()).getMode(getSection().getId());
    }

    /**
     * The title has a keyword of the Hide content setting. Not in the lists the user made (e.g. history).
     */
    public boolean hasHiddenKeyword(Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (video.isChapter || video.videoId == null || GlobalPreferences.context() == null) {
            return false;
        }

        KeywordFilterData data = KeywordFilterData.instance(GlobalPreferences.context());

        if (data.isEmpty() || !KeywordFilter.isSupportedSection(getAiSListSection())) {
            return false;
        }

        // DeArrow or Unlocalized titles might have replaced the title already
        return data.isHidden(video.title) || data.isHidden(video.deArrowTitle) || data.isHidden(video.unlocalizedTitle);
    }

    public int getAiSListSection() {
        return getAiSListSection(getType(), getSection(), getMediaGroup() != null ? getMediaGroup().getChannelId() : null);
    }

    /**
     * The section AiSListManager knows a group by. A row added to Home (see HomeRowsData) goes by the section it comes from, as
     * that section's own feed does: the Subscriptions row by its type, Subscriptions. The feed of a subscription group has no type:
     * in its own section and as a row of Home, it's the subscription groups'. (A channel's row has the type of its uploads.)
     * @param section the sidebar section of the group or null (e.g. search, a channel)
     */
    public static int getAiSListSection(int groupType, BrowseSection section, String groupChannelId) {
        if (section != null && section.isChannelGroup()) {
            return AiSListFilterData.SECTION_CHANNEL_GROUPS;
        }

        if (groupType == MediaGroup.TYPE_UNDEFINED && section != null && section.getId() == MediaGroup.TYPE_HOME) {
            return AiSListFilterData.SECTION_CHANNEL_GROUPS;
        }

        return AiSListManager.getSection(groupType, section != null, groupChannelId);
    }

    /**
     * The section id the Collaborations, Watch later, Shows, Members and Streamed settings know the group by
     * (see getFilterSectionId(BrowseSection, int))
     */
    public int getFilterSectionId() {
        return getFilterSectionId(getSection(), getAiSListSection());
    }

    /**
     * The section id of the card for the Collaborations, Watch later, Shows and Streamed settings: the group's
     * (see getFilterSectionId()), but none (-1) for a video of the playlist playing in the player's suggestions (e.g. its playlist,
     * its mix), left alone as on a playlist page and as Not interested leaves it (see isNotInterested)
     */
    private int getFilterSectionId(Video video) {
        int sectionId = getFilterSectionId();

        return sectionId == MediaGroup.TYPE_SUGGESTIONS && video.playlistId != null && isHideableCard(video) ? -1 : sectionId;
    }

    /**
     * The section id the Collaborations, Watch later, Shows, Members and Streamed settings know a group by (see SectionFilterData):
     * its sidebar section (SectionFilterData.SECTION_CHANNEL_GROUPS for the one of a subscription group), MediaGroup.TYPE_SEARCH
     * in search, MediaGroup.TYPE_CHANNEL on a channel page or MediaGroup.TYPE_SUGGESTIONS in the player's suggestions, otherwise -1
     * (e.g. a playlist page). A row added to Home goes by the section it comes from, as AiSList finds it (see getAiSListSection):
     * the Subscriptions row by Subscriptions, the row of a subscription group by the subscription groups.
     * @param aiSListSection the section AiSListManager finds for the group
     */
    public static int getFilterSectionId(BrowseSection section, int aiSListSection) {
        if (section != null && !section.isChannelGroup() && section.getId() == MediaGroup.TYPE_HOME) {
            if (aiSListSection == AiSListFilterData.SECTION_SUBSCRIPTIONS) {
                return MediaGroup.TYPE_SUBSCRIPTIONS;
            }

            if (aiSListSection == AiSListFilterData.SECTION_CHANNEL_GROUPS) {
                return SectionFilterData.SECTION_CHANNEL_GROUPS;
            }
        }

        if (section != null) {
            return section.isChannelGroup() ? SectionFilterData.SECTION_CHANNEL_GROUPS : section.getId();
        }

        switch (aiSListSection) {
            case AiSListFilterData.SECTION_SEARCH:
                return MediaGroup.TYPE_SEARCH;
            case AiSListManager.SECTION_CHANNEL_PAGE:
                return MediaGroup.TYPE_CHANNEL;
            case AiSListFilterData.SECTION_SUGGESTIONS:
                return MediaGroup.TYPE_SUGGESTIONS;
            default:
                return -1;
        }
    }

    /**
     * Last of the filters: a video another one hides isn't counted as shown, so a row below may show it
     */
    private boolean isDuplicate(Video video) {
        if (mDuplicateFilter == null || !mDuplicateFilter.isDuplicate(video)) {
            return false;
        }

        mDuplicateCount++;

        return true;
    }

    /**
     * Watched past 95% (or at Video.MIN_WATCHED_PERCENT), in the top row of Home or among the player's suggestions, while Hide watched
     * videos from Home is on. Not while the watched quick toggle is off (see MediaServiceData.isContentHidden).
     */
    private boolean isWatchedSuggestion(Video video) {
        if (video == null) {
            return false;
        }

        int type = getType();

        if (type != MediaGroup.TYPE_HOME && type != MediaGroup.TYPE_SUGGESTIONS) {
            return false;
        }

        if (type == MediaGroup.TYPE_HOME && getPosition() > 0) {
            return false;
        }

        if (!MediaServiceData.instance().isContentHidden(MediaServiceData.CONTENT_WATCHED_HOME)) {
            return false;
        }

        return video.percentWatched > 95 || video.percentWatched == Video.MIN_WATCHED_PERCENT;
    }
}
