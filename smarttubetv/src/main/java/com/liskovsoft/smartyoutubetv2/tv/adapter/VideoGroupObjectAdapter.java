package com.liskovsoft.smartyoutubetv2.tv.adapter;

import androidx.annotation.Nullable;
import androidx.leanback.widget.ObjectAdapter;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.PresenterSelector;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.misc.WeakHashSet;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.HeapContents;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

public class VideoGroupObjectAdapter extends ObjectAdapter {
    /**
     * Of a card whose marks alone changed, or its date (see refilterAll): its text is set again, nothing else of the card
     */
    public static final Object PAYLOAD_MARKS = new Object();
    private static final WeakHashSet<VideoGroupObjectAdapter> sAdapterRegistry = new WeakHashSet<>();

    static {
        // The rows alive are part of what the heap holds: told with a failure (see HeapContents)
        HeapContents.setRows(VideoGroupObjectAdapter::countRows);
    }

    private final List<Video> mVideoItems = new ArrayList<>();
    // CopyOnWriteArrayList to fix Fatal Exception: java.lang.ArrayIndexOutOfBoundsException: length=10; index=-1
    private final List<VideoGroup> mVideoGroups = new CopyOnWriteArrayList<>(); // keep groups from being garbage collected
    /**
     * The cards taken out here for good (e.g. removed from a playlist): the next page of their group doesn't bring them back, whether
     * the group still has them or YouTube gives them again (see getNotShown, isRemoved). A few, as many as the user removed.
     * Not the ones a filter hides (e.g. Not interested): they show again when the filters change (see refilterAll).
     */
    private final List<Video> mRemovedItems = new ArrayList<>();
    private static final int TYPE_ADD = 0;
    private static final int TYPE_REMOVE = 1;
    private static final int TYPE_SYNC = 2;
    private Runnable mOnFiltered;

    public VideoGroupObjectAdapter(VideoGroup videoGroup, Presenter presenter) {
        super(presenter);

        initData(videoGroup);
    }

    public VideoGroupObjectAdapter(VideoGroup videoGroup, PresenterSelector presenter) {
        super(presenter);

        initData(videoGroup);
    }

    public VideoGroupObjectAdapter(Presenter presenter) {
        this(null, presenter);
    }

    public VideoGroupObjectAdapter(PresenterSelector presenter) {
        this(null, presenter);
    }

    /**
     * The rows of every screen that are still alive, and the videos in them (see HeapContents.Rows). On any thread.
     */
    private static int[] countRows() {
        List<VideoGroupObjectAdapter> adapters = sAdapterRegistry.asList();
        int videos = 0;

        for (VideoGroupObjectAdapter adapter : adapters) {
            videos += adapter.size();
        }

        return new int[]{adapters.size(), videos};
    }

    private void initData(VideoGroup videoGroup) {
        sAdapterRegistry.add(this);

        if (videoGroup != null) {
            add(videoGroup);
        }
    }

    @Override
    public int size() {
        return mVideoItems.size();
    }

    @Override
    public Object get(int index) {
        if (index < 0 || index >= mVideoItems.size()) {
            return null;
        }

        return mVideoItems.get(index);
    }

    public List<Video> getAll() {
        return mVideoItems;
    }

    public List<VideoGroup> getAllGroups() {
        return mVideoGroups;
    }

    public void add(VideoGroup group) {
        if (group == null || group.getVideos() == null) {
            return;
        }

        // Not one shown here: the filters are applied again to it with the others (see refilterAll)
        if (!mVideoGroups.contains(group)) {
            group.refilterIfMissed();
        }

        if (group.getAction() == VideoGroup.ACTION_PREPEND) {
            prepend(group); // add at the begin of the existing group
        } else {
            append(group); // add at the end of the the existing group
        }

        notifyOtherAdapters(group, TYPE_ADD);
    }

    public void add(List<Video> videos) {
        if (videos == null || videos.isEmpty()) {
            return;
        }

        add(VideoGroup.from(videos));
    }

    private void prepend(VideoGroup group) {
        int begin = mVideoItems.size();

        if (mVideoGroups.contains(group)) {
            mVideoItems.addAll(0, getNotShown(group));
        } else {
            mVideoItems.addAll(0, group.getVideos());
            mVideoGroups.add(0, group);
        }

        // Fix double item blinking by specifying exact range
        notifyItemRangeInserted(0, mVideoItems.size() - begin);
    }

    private void append(VideoGroup group) {
        int begin = mVideoItems.size();

        if (mVideoGroups.contains(group)) {
            mVideoItems.addAll(getNotShown(group));
        } else {
            mVideoItems.addAll(group.getVideos());
            mVideoGroups.add(group);
        }

        // Fix double item blinking by specifying exact range
        notifyItemRangeInserted(begin, mVideoItems.size() - begin);
    }

    /**
     * The videos of a group shown here that aren't shown yet: the ones its next page added. Not by position (the group's videos from
     * the number of cards on): a card taken out here but not from its group (e.g. by a copy of its video, whose group is another, see
     * Video#copy) moved the position back, and the group's last videos were added again, the removed one too.
     */
    private List<Video> getNotShown(VideoGroup group) {
        // By reference, as the cards are (see indexOf): two cards may be of the same video
        Set<Video> shown = Collections.newSetFromMap(new IdentityHashMap<>());
        shown.addAll(mVideoItems);

        List<Video> result = new ArrayList<>();

        for (Video video : group.getVideos()) {
            if (!shown.contains(video) && !isRemoved(video)) {
                result.add(video);
            }
        }

        return result;
    }

    /**
     * By Video#equals (the video given again is another object), and by the playlist too: a playlist card equals its first video
     */
    private boolean isRemoved(Video video) {
        for (Video removed : mRemovedItems) {
            if (removed.equals(video) && Helpers.equals(removed.playlistId, video.playlistId)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Compare by reference. Because there may be multiple same videos.
     */
    public int indexOf(Video item) {
        // Compare by reference. Because there may be multiple same videos.
        int index = -1;

        for (Video video : mVideoItems) {
            index++;
            if (video == item) {
                return index;
            }
        }

        return -1;
    }

    /**
     * Regular compare. Use with caution!<br/>
     * UI may consists of multiple rows with same video or even multiple videos in the same row.
     */
    public int indexOfAlt(Video item) {
        int index = -1;

        for (Video video : mVideoItems) {
            index++;
            if (video.equals(item)) {
                return index;
            }
        }

        return -1;
    }

    /**
     * Clear takes some time. Do not call it immediately before the add or you'll get an exception!
     * IndexOutOfBoundsException: Invalid item position... GridLayoutManager.getViewForPosition
     */
    public void clear() {
        int itemCount = mVideoItems.size();
        mVideoItems.clear();
        mVideoGroups.clear();
        mRemovedItems.clear();
        if (itemCount != 0) {
            // NOTE: Crashes RecycleView IndexOutOfBoundsException when doing add immediately after clear
            notifyItemRangeRemoved(0, itemCount);
        }
    }

    /**
     * Takes the cards out for good (e.g. removed from a playlist), every one of the video. Not one a filter hides now (e.g. Not
     * interested, a blocked channel): it goes with the filters, and shows again when they change (see refilterAll).
     * By position, not by indexOf: the first card of the video may be one a filter hides.
     */
    public void remove(VideoGroup group) {
        for (Video video : group.getVideos()) {
            boolean isRemoved = false;

            for (int i = mVideoItems.size() - 1; i >= 0; i--) {
                Video origin = mVideoItems.get(i);
                VideoGroup originGroup = origin.getGroup();

                if (!origin.equals(video) || (originGroup != null && originGroup.isHiddenNow(origin))) {
                    continue;
                }

                mVideoItems.remove(i);
                notifyItemRangeRemoved(i, 1);
                isRemoved = true;
            }

            if (isRemoved) {
                mRemovedItems.add(video);
                removeFromGroup(video);
            }
        }

        notifyOtherAdapters(group, TYPE_REMOVE);
    }

    /**
     * Applies the filters of now again to the cards of every row and every screen, the hidden ones too (see VideoGroup.refilter): a
     * card a filter hides now goes, one it no longer hides shows again in its place, and the marks follow. A row that shows no video
     * after is the screen's to hide, or to show again (see setOnFiltered). Set as the one of ShownVideoFilter when the app starts.
     * @param kept a video left as it is (see VideoGroup.refilter)
     * @return the groups of the cards
     */
    public static List<VideoGroup> refilterAll(@Nullable Video kept) {
        List<VideoGroupObjectAdapter> adapters = sAdapterRegistry.asList();
        // A group may be in two adapters at once (see notifyOtherAdapters): applied once, for both. Null: no filter looks at it.
        Map<VideoGroup, Set<Video>> marksChanged = new IdentityHashMap<>();

        for (VideoGroupObjectAdapter adapter : adapters) {
            for (VideoGroup group : adapter.getAllGroups()) {
                if (!marksChanged.containsKey(group)) {
                    marksChanged.put(group, group.refilter(kept));
                }
            }

            // A card of another group (e.g. a list of cards of rows, see add(List))
            for (Video video : adapter.mVideoItems) {
                VideoGroup group = video.getGroup();

                if (group != null && !marksChanged.containsKey(group)) {
                    marksChanged.put(group, group.refilter(kept));
                }
            }
        }

        // The cards each group shows now
        Map<VideoGroup, Set<Video>> shown = new IdentityHashMap<>();

        for (Map.Entry<VideoGroup, Set<Video>> entry : marksChanged.entrySet()) {
            if (entry.getValue() != null) {
                Set<Video> videos = Collections.newSetFromMap(new IdentityHashMap<>());
                videos.addAll(entry.getKey().getVideos());
                shown.put(entry.getKey(), videos);
            }
        }

        for (VideoGroupObjectAdapter adapter : adapters) {
            adapter.applyFilters(shown, marksChanged);
        }

        return new ArrayList<>(marksChanged.keySet());
    }

    /**
     * Takes out the cards their groups hide now, adds the ones they show again in their place, and redraws the ones whose marks changed
     * @param shown the cards each group shows now, of the groups a filter looks at
     * @param marksChanged the cards of each group whose marks changed
     */
    private void applyFilters(Map<VideoGroup, Set<Video>> shown, Map<VideoGroup, Set<Video>> marksChanged) {
        boolean isChanged = false;

        // From the first on: the grid gives the focus of a card taken out to the one that takes its place, and doesn't count the cards
        // taken out before it after that (see GridLayoutManager.onItemsRemoved)
        for (int i = 0; i < mVideoItems.size(); ) {
            Video video = mVideoItems.get(i);
            VideoGroup group = video.getGroup();
            // Only where its group is shown: not a card lent to another list (e.g. the first cards of a short row moved to the row
            // before, see GridFragmentHelper.findRelatedAdapter), which its group no longer has
            Set<Video> groupShown = group != null && mVideoGroups.contains(group) ? shown.get(group) : null;

            if (groupShown != null && !groupShown.contains(video)) {
                mVideoItems.remove(i);
                notifyItemRangeRemoved(i, 1);
                isChanged = true;
            } else {
                i++;
            }
        }

        for (VideoGroup group : mVideoGroups) {
            if (shown.containsKey(group)) {
                isChanged |= addShownAgain(group);
            }
        }

        for (int i = 0; i < mVideoItems.size(); i++) {
            Video video = mVideoItems.get(i);
            Set<Video> changed = video.getGroup() != null ? marksChanged.get(video.getGroup()) : null;

            if (changed != null && changed.contains(video)) {
                notifyItemRangeChanged(i, 1, PAYLOAD_MARKS);
                isChanged = true;
            }
        }

        if (isChanged && mOnFiltered != null) {
            mOnFiltered.run();
        }
    }

    /**
     * The cards of the group shown again: each after the card of the group before it, or before the one after it, or where the group
     * starts
     * @return true when a card was added
     */
    private boolean addShownAgain(VideoGroup group) {
        List<Video> videos = group.getVideos();
        boolean isAdded = false;
        // The index of the card of the group before (by reference: two cards may be of the same video, see indexOf)
        int previous = -1;

        for (int i = 0; i < videos.size(); i++) {
            Video video = videos.get(i);
            int index = indexOf(video);

            if (index != -1) {
                previous = index;
                continue;
            }

            if (isRemoved(video)) {
                continue;
            }

            int position = previous != -1 ? previous + 1 : findNextShown(videos, i + 1);

            if (position == -1) {
                position = mVideoGroups.indexOf(group) == 0 ? 0 : mVideoItems.size();
            }

            mVideoItems.add(position, video);
            notifyItemRangeInserted(position, 1);
            previous = position;
            isAdded = true;
        }

        return isAdded;
    }

    /**
     * The index of the first of the cards from the index on that's shown here, or -1
     */
    private int findNextShown(List<Video> videos, int from) {
        for (int i = from; i < videos.size(); i++) {
            int index = indexOf(videos.get(i));

            if (index != -1) {
                return index;
            }
        }

        return -1;
    }

    /**
     * No card of a video: its cards are hidden, or only cards without a video are left (see VideoGroup.showsNoVideo)
     */
    public boolean showsNoVideo() {
        if (isEmpty()) {
            return true;
        }

        for (VideoGroup group : mVideoGroups) {
            if (!group.showsNoVideo()) {
                return false;
            }
        }

        return !mVideoGroups.isEmpty();
    }

    /**
     * Its cards changed other than through an update of its screen (see refilterAll): the screen hides the row when it shows no video
     * (see showsNoVideo), or shows it again
     */
    public void setOnFiltered(Runnable onFiltered) {
        mOnFiltered = onFiltered;
    }

    public void removeAuthor(VideoGroup group) {
        String author = group.getVideos().get(0).getAuthor(); // assume same author
        List<Video> result = Helpers.filter(mVideoItems, video -> Helpers.equals(author, video.getAuthor()));
        if (result != null) {
            remove(VideoGroup.from(result));
        }
    }

    public void sync(VideoGroup group) {
        for (Video video : group.getVideos()) {
            // Search for multiple occurrences (e.g. History section)
            for (int i = 0; i < mVideoItems.size(); i++) {
                Video origin = mVideoItems.get(i);
                if (origin.equals(video)) {
                    origin.sync(video);
                    notifyItemRangeChanged(i, 1);
                }
            }
        }

        notifyOtherAdapters(group, TYPE_SYNC);
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    private void removeFromGroup(Video video) {
        if (video != null && video.getGroup() != null) {
            video.getGroup().remove(video);
        }
    }

    private void notifyOtherAdapters(VideoGroup group, int type) {
        sAdapterRegistry.forEach(adapter -> {
            if (adapter == this || adapter.isEmpty()) {
                return;
            }

            List<VideoGroup> groups = adapter.getAllGroups();

            if (groups.isEmpty()) {
                return;
            }

            VideoGroup lastGroup = groups.get(groups.size() - 1);
            boolean adapterFound = lastGroup.getId() == group.getId();

            if (adapterFound) {
                switch (type) {
                    case TYPE_ADD:
                        adapter.add(group);
                        break;
                    case TYPE_REMOVE:
                        adapter.remove(group);
                        break;
                    case TYPE_SYNC:
                        adapter.sync(group);
                        break;
                }
                sAdapterRegistry.stopForEach();
            }
        });
    }
}
