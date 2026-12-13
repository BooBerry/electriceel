package com.liskovsoft.smartyoutubetv2.common.misc;

import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.helpers.YouTubeHelper;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

import java.util.ArrayList;
import java.util.List;

/**
 * Search inside a section of the account, History (#187), Subscriptions or My videos (#197): the section is read a page at a time, and its
 * videos are matched here by their title and their channel's name, as the videos of a playlist are (see PlaylistSearch). YouTube's own
 * search of History isn't used: it left out videos whose title has the word (e.g. "'tis the season" for "season", every time) and found
 * others that don't. The others have none.<br/>
 * The pages read are kept for the next search of the same section: it matches them at once and reads on from where the last one stopped.
 */
public final class SectionSearch {
    private final List<Video> mVideos = new ArrayList<>();
    private final List<String> mSearchTexts = new ArrayList<>();
    private final boolean mIsShortsMarked;
    private final boolean mIsLegacyUI;
    // The last page read, the next one is read from it. Null before the first.
    private MediaGroup mLastPage;
    private boolean mIsComplete;

    /**
     * @param isShortsMarked the shorts are told apart as History's grids tell them (see isShort). Otherwise the cards are as the
     *                       section's grid has them (e.g. Subscriptions).
     * @param isLegacyUI the shorts are told apart as with the legacy UI (see isShort)
     */
    public SectionSearch(boolean isShortsMarked, boolean isLegacyUI) {
        mIsShortsMarked = isShortsMarked;
        mIsLegacyUI = isLegacyUI;
    }

    /**
     * The next page of the section, in its order. The section is all read after its last page (one without a next page).
     */
    public void addPage(@Nullable MediaGroup page) {
        if (page == null) {
            mIsComplete = true;
            return;
        }

        List<MediaItem> items = page.getMediaItems();

        if (items != null) {
            for (MediaItem item : items) {
                Video video = item != null ? Video.from(item) : null;

                // Without a video, a card has nothing to play (e.g. a deleted one)
                if (video == null || video.videoId == null) {
                    continue;
                }

                // As History's grid of shorts marks them (see MediaGroupOptions.part): their cards are those of shorts
                if (mIsShortsMarked && isShort(item, mIsLegacyUI)) {
                    video.isShorts = true;
                }

                mVideos.add(video);
                mSearchTexts.add(PlaylistSearch.getSearchText(video));
            }
        }

        mLastPage = page;
        mIsComplete = page.getNextPageKey() == null;
    }

    /**
     * No more pages can be read (e.g. the next one came back empty)
     */
    public void setComplete() {
        mIsComplete = true;
    }

    public boolean isComplete() {
        return mIsComplete;
    }

    /**
     * The page the next one is read from, null before the first
     */
    @Nullable
    public MediaGroup getLastPage() {
        return mLastPage;
    }

    /**
     * The videos read so far
     */
    public int size() {
        return mVideos.size();
    }

    /**
     * @param queryWords see PlaylistSearch.getQueryWords
     * @param from the first of the videos read to look at, e.g. the first of the page just read
     * @return the videos the query finds among them, in the section's order
     */
    public List<Video> find(List<String> queryWords, int from) {
        List<Video> result = new ArrayList<>();

        for (int i = Math.max(0, from); i < mVideos.size(); i++) {
            if (PlaylistSearch.matches(mSearchTexts.get(i), queryWords)) {
                result.add(mVideos.get(i));
            }
        }

        return result;
    }

    /**
     * A short, as the grids of a feed split by kind tell them apart (see MediaGroupOptions.part): by its tile, or by its length or title
     * (see YouTubeHelper.isShorts)
     */
    public static boolean isShort(MediaItem item, boolean isLegacyUI) {
        return item.isShorts() || YouTubeHelper.isShorts(item, isLegacyUI);
    }

    /**
     * A card of a short, as the grids of a feed split by kind tell them apart (see isShort(MediaItem, boolean)): marked as one, or by
     * its item
     */
    public static boolean isShort(Video video) {
        return video.isShorts || (video.mediaItem != null && isShort(video.mediaItem, MediaServiceData.instance().isLegacyUIEnabled()));
    }
}
