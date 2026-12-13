package com.liskovsoft.smartyoutubetv2.tv.ui.modern.browse;

import androidx.leanback.widget.PresenterSelector;

import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.misc.ShownVideoFilter;
import com.liskovsoft.smartyoutubetv2.tv.adapter.VideoGroupObjectAdapter;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.video.GridFragmentHelper;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.video.HiddenRows;
import com.liskovsoft.smartyoutubetv2.tv.util.ViewUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Shelves (rows) of a section.<br/>
 * Applies {@link VideoGroup} actions with the same semantics as the classic rows fragment.
 */
public class ShelfListModel {
    private static final Pattern VERTICAL_THUMB = Pattern.compile("/(oar\\d*|oardefault|sardefault)\\.");
    private final PresenterSelector mCardPresenter;
    private final Listener mListener;
    private final List<Shelf> mShelves = new ArrayList<>();
    private final Map<Integer, VideoGroupObjectAdapter> mAdapters = new HashMap<>();
    // The shelf of each adapter of mAdapters, the hidden ones too
    private final Map<Integer, Shelf> mShelvesById = new HashMap<>();
    // As the classic rows: the shelves that show no video now, to show again when the filters change (see ShownVideoFilter)
    private final HiddenRows<Shelf> mHiddenShelves = new HiddenRows<>(new HiddenRows.Rows<Shelf>() {
        @Override
        public int size() {
            return mShelves.size();
        }

        @Override
        public Shelf get(int index) {
            return mShelves.get(index);
        }

        @Override
        public void add(int index, Shelf shelf) {
            mShelves.add(index, shelf);
            mListener.onShelfInserted(index);
        }

        @Override
        public void remove(int index) {
            mShelves.remove(index);
            mListener.onShelfRemoved(index);
        }
    });

    public interface Listener {
        void onShelfInserted(int position);
        void onShelfRemoved(int position);
        void onShelvesCleared();
    }

    public static class Shelf {
        private final String mTitle;
        private final boolean mIsShorts;
        private final VideoGroupObjectAdapter mAdapter;

        private Shelf(String title, boolean isShorts, VideoGroupObjectAdapter adapter) {
            mTitle = title;
            mIsShorts = isShorts;
            mAdapter = adapter;
        }

        public String getTitle() {
            return mTitle;
        }

        public boolean isShorts() {
            return mIsShorts;
        }

        public VideoGroupObjectAdapter getAdapter() {
            return mAdapter;
        }
    }

    public ShelfListModel(PresenterSelector cardPresenter, Listener listener) {
        mCardPresenter = cardPresenter;
        mListener = listener;
    }

    public void apply(VideoGroup group) {
        int action = group.getAction();

        if (action == VideoGroup.ACTION_REPLACE) {
            if (group.getPosition() == -1) {
                clear();
            } else {
                removeById(group.getId());
            }
        } else if (action == VideoGroup.ACTION_REMOVE) {
            VideoGroupObjectAdapter adapter = mAdapters.get(group.getId());
            if (adapter != null) {
                adapter.remove(group);

                // As the classic rows: its last card (e.g. in the Unhide section), no empty shelf is left
                if (adapter.isEmpty()) {
                    removeById(group.getId());
                }
            }

            // Marked "Not interested" or "Don't recommend channel", hidden, its channel blocked: it goes with the filters, from the
            // other shelves and screens too, and shows again when they change
            ShownVideoFilter.apply(GlobalPreferences.context());
            return;
        } else if (action == VideoGroup.ACTION_REMOVE_AUTHOR) {
            VideoGroupObjectAdapter adapter = mAdapters.get(group.getId());
            if (adapter != null) {
                adapter.removeAuthor(group);
            }
            return;
        } else if (action == VideoGroup.ACTION_SYNC) {
            VideoGroupObjectAdapter adapter = mAdapters.get(group.getId());
            if (adapter != null) {
                adapter.sync(group);
            }
            return;
        }

        // As the classic rows: a shelf whose videos are all hidden is kept, to show when the filters change
        if (group.isEmpty() && !group.hasHiddenCards()) {
            return;
        }

        VideoGroupObjectAdapter existing = GridFragmentHelper.findRelatedAdapter(mAdapters, group, freeze -> {});

        if (existing != null) {
            existing.add(group); // continue
            // A hidden shelf that the page gave videos to show
            updateShelfVisibility(findShelf(existing));
            return;
        }

        VideoGroupObjectAdapter adapter = new VideoGroupObjectAdapter(group, mCardPresenter);
        int id = group.getId();
        mAdapters.put(id, adapter);
        Shelf shelf = new Shelf(group.getTitle(), isShorts(group), adapter);
        mShelvesById.put(id, shelf);
        // As the classic rows: its cards changed with the filters, no shelf without a video is left, and one that has some again
        // shows. Not another shelf with its id.
        adapter.setOnFiltered(() -> {
            if (mAdapters.get(id) == adapter) {
                updateShelfVisibility(mShelvesById.get(id));
            }
        });

        int position = group.getPosition();
        if (position == -1 || position > mShelves.size()) {
            position = mShelves.size();
        }

        if (group.showsNoVideo()) {
            // Its videos are all hidden (see BrowsePresenter): kept to show when the filters change
            mHiddenShelves.addHidden(shelf, position);
            return;
        }

        mShelves.add(position, shelf);
        mListener.onShelfInserted(position);
        mHiddenShelves.onShown(shelf);
    }

    /**
     * Hides the shelf when it shows no video (see VideoGroupObjectAdapter.showsNoVideo), or shows it again in its place
     */
    private void updateShelfVisibility(Shelf shelf) {
        if (shelf == null) {
            return;
        }

        boolean showsNoVideo = shelf.getAdapter().showsNoVideo();

        if (showsNoVideo && !mHiddenShelves.isHidden(shelf)) {
            mHiddenShelves.hide(shelf);
        } else if (!showsNoVideo && mHiddenShelves.isHidden(shelf)) {
            mHiddenShelves.show(shelf);
        }
    }

    private Shelf findShelf(VideoGroupObjectAdapter adapter) {
        for (Shelf shelf : mShelvesById.values()) {
            if (shelf.getAdapter() == adapter) {
                return shelf;
            }
        }

        return null;
    }

    /**
     * Some sources (search) don't flag their shorts: vertical thumbnails tell them apart.
     */
    static boolean isShorts(VideoGroup group) {
        if (group.isShorts()) {
            return true;
        }

        List<Video> videos = group.getVideos();

        if (videos == null || videos.isEmpty()) {
            return false;
        }

        for (int i = 0; i < Math.min(8, videos.size()); i++) {
            String url = videos.get(i).cardImageUrl;
            if (url == null || !VERTICAL_THUMB.matcher(url).find()) {
                return false;
            }
        }

        return true;
    }

    public void clear() {
        mShelves.clear();
        mAdapters.clear();
        mShelvesById.clear();
        mHiddenShelves.clear();
        mListener.onShelvesCleared();
    }

    public int size() {
        return mShelves.size();
    }

    public Shelf get(int position) {
        return mShelves.get(position);
    }

    public boolean isEmpty() {
        return mShelves.isEmpty();
    }

    public boolean isNearEnd(int shelfPosition, int itemIndex) {
        if (shelfPosition < 0 || shelfPosition >= mShelves.size()) {
            return false;
        }

        return itemIndex > mShelves.get(shelfPosition).getAdapter().size() - ViewUtil.ROW_SCROLL_CONTINUE_NUM;
    }

    /**
     * For good, a hidden shelf too
     */
    private void removeById(int id) {
        VideoGroupObjectAdapter adapter = mAdapters.remove(id);
        Shelf removed = mShelvesById.remove(id);

        if (removed != null) {
            mHiddenShelves.remove(removed);
        }

        if (adapter == null) {
            return;
        }

        for (int i = 0; i < mShelves.size(); i++) {
            if (mShelves.get(i).getAdapter() == adapter) {
                mShelves.remove(i);
                mListener.onShelfRemoved(i);
                return;
            }
        }
    }
}
