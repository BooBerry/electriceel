package com.liskovsoft.smartyoutubetv2.common.misc;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Several cards chosen on their grid, for something done to them all (e.g. Remove several from history, see BrowsePresenter): OK checks
 * a card rather than opens it, and each card shows whether it's checked (see CardCheckView of the app module).<br/>
 * Of one group, which is all the pages of a grid (see VideoGroup.from): the cards of its next pages can be chosen as they come, and the
 * ones of a grid loaded again, another group, can't. On the main thread.
 */
public final class CardSelection {
    private static final CardSelection sInstance = new CardSelection();
    private final Set<Listener> mListeners = new LinkedHashSet<>();
    // By reference: a card, not every one of its video
    private final Set<Video> mChosen = Collections.newSetFromMap(new IdentityHashMap<>());
    // Null while no cards are being chosen
    @Nullable
    private VideoGroup mGroup;

    public interface Listener {
        /**
         * Choosing started or ended, or a card was checked or unchecked
         */
        void onCardSelectionChanged();
    }

    CardSelection() {
    }

    public static CardSelection instance() {
        return sInstance;
    }

    /**
     * @param group the group of the cards to choose from
     * @param video the first one chosen
     */
    public void start(VideoGroup group, Video video) {
        mGroup = group;
        mChosen.clear();
        mChosen.add(video);
        notifyListeners();
    }

    /**
     * Nothing is chosen anymore, and the cards are as before
     */
    public void end() {
        if (mGroup == null) {
            return;
        }

        mGroup = null;
        mChosen.clear();
        notifyListeners();
    }

    public boolean isActive() {
        return mGroup != null;
    }

    /**
     * The card is one to choose from now
     */
    public boolean isSelectable(@Nullable Video video) {
        return mGroup != null && video != null && video.videoId != null && video.getGroup() == mGroup;
    }

    public boolean isChosen(@Nullable Video video) {
        return isSelectable(video) && mChosen.contains(video);
    }

    /**
     * Checks the card, or unchecks it. Not one that can't be chosen (e.g. without a video).
     */
    public void toggle(@Nullable Video video) {
        if (!isSelectable(video)) {
            return;
        }

        if (!mChosen.remove(video)) {
            mChosen.add(video);
        }

        notifyListeners();
    }

    /**
     * The cards chosen, in the order of the grid. Not one gone from it since (e.g. hidden by a filter).
     */
    public List<Video> getChosen() {
        List<Video> result = new ArrayList<>();

        if (mGroup == null || mGroup.isEmpty()) {
            return result;
        }

        for (Video video : mGroup.getVideos()) {
            if (mChosen.contains(video)) {
                result.add(video);
            }
        }

        return result;
    }

    public void addListener(Listener listener) {
        mListeners.add(listener);
    }

    public void removeListener(Listener listener) {
        mListeners.remove(listener);
    }

    private void notifyListeners() {
        for (Listener listener : new ArrayList<>(mListeners)) {
            listener.onCardSelectionChanged();
        }
    }
}
