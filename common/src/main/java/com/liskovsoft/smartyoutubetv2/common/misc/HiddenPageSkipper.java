package com.liskovsoft.smartyoutubetv2.common.misc;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Reads on past the pages of a grid or row whose videos are all hidden (e.g. Member videos hidden on channel pages, on a channel that
 * posts members-only ones). Such a page adds no card, and the next one is only asked for when the focus moves onto one of the last
 * cards: the grid looked like the channel ended there, or stayed empty (upstream SmartTube #6624).<br/>
 * One page after another until one shows a card, as upstream's ContinuationSkipper: MAX_PAGES at most, and not a page twice.
 */
public class HiddenPageSkipper {
    // A load of the user's and the pages read on after it. Hide content might hide every video of a long channel: the next scroll
    // reads on from there.
    static final int MAX_PAGES = 50;
    // Group -> the keys of the pages read in a row for it, the first one's too. Each group apart: a row preloads while another loads.
    private final Map<Object, Set<String>> mRuns = new WeakHashMap<>();

    /**
     * The cards the group shows, to compare once its next page is added (see shouldContinue)
     */
    public static int getShownCount(@Nullable VideoGroup group) {
        return group != null ? Math.max(group.getSize(), 0) : 0;
    }

    /**
     * The key the group's next page is asked for with (see shouldContinue)
     */
    @Nullable
    public static String getNextPageKey(@Nullable VideoGroup group) {
        MediaGroup page = group != null ? group.getMediaGroup() : null;

        return page != null ? page.getNextPageKey() : null;
    }

    /**
     * The group's next page is to be loaded at once: the page just added showed no card, the group has one more, not read in this
     * run yet, and the run has had fewer than MAX_PAGES pages
     * @param shownBefore the group's cards before the page was added (see getShownCount)
     * @param keyBefore the key the page was asked for with (see getNextPageKey)
     */
    public boolean shouldContinue(@Nullable VideoGroup group, int shownBefore, @Nullable String keyBefore) {
        return shouldContinue(group, shownBefore, getShownCount(group), keyBefore, getNextPageKey(group));
    }

    /**
     * As shouldContinue, of a row that isn't on the screen for having no video (see VideoGroup.showsNoVideo): FIX (fork): a page that
     * only adds a card without a video (e.g. of a channel) doesn't show it. A row hidden as a whole isn't read on.
     */
    public boolean shouldContinueHiddenRow(VideoGroup group, @Nullable String keyBefore) {
        boolean isDone = group.isHiddenRow() || !group.showsNoVideo();

        return shouldContinue(group, 0, isDone ? 1 : 0, keyBefore, getNextPageKey(group));
    }

    boolean shouldContinue(@Nullable Object group, int shownBefore, int shownAfter, @Nullable String keyBefore, @Nullable String nextKey) {
        if (group == null) {
            return false;
        }

        // A card shown, or the last page: the next run counts from the start
        if (shownAfter > shownBefore || nextKey == null) {
            mRuns.remove(group);
            return false;
        }

        Set<String> keys = mRuns.get(group);

        if (keys == null) {
            keys = new HashSet<>();
            mRuns.put(group, keys);
        }

        // The page itself: e.g. it gave nothing, and the key is the same
        if (keyBefore != null) {
            keys.add(keyBefore);
        }

        // Each key read gave a page: as many pages as keys so far
        if (keys.size() >= MAX_PAGES || !keys.add(nextKey)) {
            mRuns.remove(group);
            return false;
        }

        return true;
    }
}
