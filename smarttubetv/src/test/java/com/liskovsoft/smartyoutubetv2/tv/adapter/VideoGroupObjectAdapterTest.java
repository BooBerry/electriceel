package com.liskovsoft.smartyoutubetv2.tv.adapter;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.ObjectAdapter;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.PresenterSelector;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ShowsData;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * A grid's next page is added to the group it already shows (see VideoGroup.from(VideoGroup, MediaGroup)): only its new videos are
 * added, and the ones taken out of the grid don't come back with it
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class VideoGroupObjectAdapterTest {
    private static final PresenterSelector NO_PRESENTER = new PresenterSelector() {
        @Override
        public Presenter getPresenter(Object item) {
            return null;
        }
    };
    // Apart from other adapters' groups: a removal is passed on to the adapter whose last group has the id (see notifyOtherAdapters)
    private static final int GROUP_ID = 0x7e57_0001;
    private static final int OTHER_GROUP_ID = 0x7e57_0002;

    /**
     * Removed by a copy of its video (see Video#copy), whose group is another: out of the grid, not out of its group. By position, the
     * next page was added from the number of cards on, and the last video of the first page came back at the end.
     */
    @Test
    public void aVideoRemovedOnlyFromTheGridDoesntComeBack() {
        List<Video> videos = videos("a", "b", "c", "d");
        VideoGroup group = group(videos);
        VideoGroupObjectAdapter adapter = new VideoGroupObjectAdapter(group, NO_PRESENTER);

        adapter.remove(otherGroup(video("d")));

        nextPage(group, videos, "e", "f");
        adapter.add(group);

        assertEquals(Arrays.asList("a", "b", "c", "e", "f"), ids(adapter));
    }

    /**
     * YouTube gives a video again on the next page that was removed from the grid a moment ago (e.g. from Watch later)
     */
    @Test
    public void aRemovedVideoGivenAgainDoesntComeBack() {
        List<Video> videos = videos("a", "b", "c", "d");
        VideoGroup group = group(videos);
        VideoGroupObjectAdapter adapter = new VideoGroupObjectAdapter(group, NO_PRESENTER);

        adapter.remove(otherGroup(videos.get(1)));

        nextPage(group, videos, "b", "e");
        adapter.add(group);

        assertEquals(Arrays.asList("a", "c", "d", "e"), ids(adapter));
    }

    /**
     * Remove several from history (see BasePresenter.removeItems): with one group of them all
     */
    @Test
    public void severalAreRemovedAtOnce() {
        List<Video> videos = videos("a", "b", "c", "d");
        VideoGroup group = group(videos);
        VideoGroupObjectAdapter adapter = new VideoGroupObjectAdapter(group, NO_PRESENTER);

        adapter.remove(VideoGroup.from(Collections.unmodifiableList(Arrays.asList(videos.get(0), videos.get(1), videos.get(3)))));

        assertEquals(Collections.singletonList("c"), ids(adapter));
        assertEquals(1, group.getSize());
    }

    /**
     * Every card removed: the next page, asked for then (see BrowsePresenter.removeHistoryItems), shows in the same grid
     */
    @Test
    public void aGridLeftEmptyShowsItsNextPage() {
        List<Video> videos = videos("a", "b");
        VideoGroup group = group(videos);
        VideoGroupObjectAdapter adapter = new VideoGroupObjectAdapter(group, NO_PRESENTER);

        adapter.remove(VideoGroup.from(Collections.unmodifiableList(new ArrayList<>(videos))));

        assertEquals(Collections.emptyList(), ids(adapter));
        assertEquals(0, group.getSize());

        nextPage(group, videos, "b", "c", "d");
        adapter.add(group);

        assertEquals(Arrays.asList("c", "d"), ids(adapter));
    }

    /**
     * Their grid was loaded again before YouTube answered, and their group is gone: they get the one they're removed with, which is gone
     * through as they're taken out of it
     */
    @Test
    public void severalWithoutAGroupAreRemovedAtOnce() {
        VideoGroupObjectAdapter adapter = new VideoGroupObjectAdapter(group(videos("a", "b", "c")), NO_PRESENTER);

        adapter.remove(VideoGroup.from(Collections.unmodifiableList(videos("a", "b"))));

        assertEquals(Collections.singletonList("c"), ids(adapter));
    }

    /**
     * A playlist card equals its first video (see Video#equals): the video on the next page isn't the playlist removed
     */
    @Test
    public void aRemovedPlaylistLeavesItsFirstVideo() {
        List<Video> videos = videos("a", "b");
        videos.get(0).playlistId = "PLplaylist";
        VideoGroup group = group(videos);
        VideoGroupObjectAdapter adapter = new VideoGroupObjectAdapter(group, NO_PRESENTER);

        adapter.remove(otherGroup(videos.get(0)));

        nextPage(group, videos, "a");
        adapter.add(group);

        assertEquals(Arrays.asList("b", "a"), ids(adapter));
        assertNull(adapter.getAll().get(1).playlistId);
    }

    /**
     * Put before the cards: its new videos, wherever the group has them
     */
    @Test
    public void aPrependedPageAddsItsNewVideosFirst() {
        List<Video> videos = videos("a", "b");
        VideoGroup group = group(videos);
        VideoGroupObjectAdapter adapter = new VideoGroupObjectAdapter(group, NO_PRESENTER);

        Video next = video("z");
        next.setGroup(group);
        videos.add(0, next);
        group.setAction(VideoGroup.ACTION_PREPEND);
        adapter.add(group);

        assertEquals(Arrays.asList("z", "a", "b"), ids(adapter));
    }

    /**
     * Loaded again from the start (e.g. the section refreshed): what was removed before is shown if it's there
     */
    @Test
    public void clearForgetsTheRemovedVideos() {
        VideoGroupObjectAdapter adapter = new VideoGroupObjectAdapter(group(videos("a", "b")), NO_PRESENTER);

        adapter.remove(otherGroup(video("b")));
        adapter.clear();

        List<Video> videos = videos("a");
        VideoGroup group = group(videos);
        adapter.add(group);
        nextPage(group, videos, "b");
        adapter.add(group);

        assertEquals(Arrays.asList("a", "b"), ids(adapter));
    }

    /**
     * A video AiSList finds late goes while the user is in the row (see AiSListLookups): the focused card keeps its focus and its place
     */
    @Test
    public void cardHiddenBeforeTheFocusedOneLeavesItInPlace() {
        VideoGroup group = filteredGroup(videosOf("One", "Blocked", "One", "One", "One", "One", "One", "One", "One", "One", "One", "One"));
        HorizontalGridView row = createRow(new VideoGroupObjectAdapter(group, new CardPresenter()), 4);
        View focused = row.getFocusedChild();
        assertEquals("v4", focused.getTag());
        int left = focused.getLeft();

        refilterWithBlocked(row);

        assertEquals("v4", row.getFocusedChild().getTag());
        assertEquals(left, row.getFocusedChild().getLeft());
        assertEquals(3, row.getSelectedPosition());
    }

    /**
     * The card after it has the focus, also when one before it goes too
     */
    @Test
    public void focusOfAHiddenCardGoesToTheNextOne() {
        VideoGroup group = filteredGroup(videosOf("One", "Blocked", "Blocked", "One", "Blocked", "One", "One", "One", "One", "One", "One", "One"));
        HorizontalGridView row = createRow(new VideoGroupObjectAdapter(group, new CardPresenter()), 4);
        assertEquals("v4", row.getFocusedChild().getTag());

        refilterWithBlocked(row);

        assertTrue(row.hasFocus());
        assertEquals("v5", row.getFocusedChild().getTag());
        assertEquals(2, row.getSelectedPosition());
    }

    /**
     * The last one: the card before it
     */
    @Test
    public void focusOfTheLastCardHiddenGoesToTheOneBefore() {
        VideoGroup group = filteredGroup(videosOf("One", "One", "One", "Blocked"));
        HorizontalGridView row = createRow(new VideoGroupObjectAdapter(group, new CardPresenter()), 3);
        assertEquals("v3", row.getFocusedChild().getTag());

        refilterWithBlocked(row);

        assertTrue(row.hasFocus());
        assertEquals("v2", row.getFocusedChild().getTag());
    }

    /**
     * On the screen, the card at the position focused
     */
    private static HorizontalGridView createRow(VideoGroupObjectAdapter adapter, int focused) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        HorizontalGridView row = new HorizontalGridView(activity);
        row.setRowHeight(100);
        row.setAdapter(new ItemBridgeAdapter(adapter));
        activity.setContentView(row, new FrameLayout.LayoutParams(400, 100));
        shadowOf(Looper.getMainLooper()).idle();
        row.setSelectedPosition(focused);
        row.requestFocus();
        shadowOf(Looper.getMainLooper()).idle();

        return row;
    }

    private static void refilterWithBlocked(HorizontalGridView row) {
        BlockedChannelData blocked = BlockedChannelData.instance(row.getContext());
        blocked.addChannel(null, "Blocked");

        try {
            VideoGroupObjectAdapter.refilterAll(null);
        } finally {
            blocked.clear();
        }

        // The animations too
        shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS);
    }

    private static final class CardPresenter extends Presenter {
        @Override
        public ViewHolder onCreateViewHolder(ViewGroup parent) {
            View card = new View(parent.getContext());
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return new ViewHolder(card);
        }

        @Override
        public void onBindViewHolder(ViewHolder viewHolder, Object item) {
            viewHolder.view.setTag(((Video) item).videoId);
        }

        @Override
        public void onUnbindViewHolder(ViewHolder viewHolder) {
            // NOP
        }
    }

    /**
     * "v0", "v1"... of the channels
     */
    private static Video[] videosOf(String... authors) {
        Video[] result = new Video[authors.length];

        for (int i = 0; i < authors.length; i++) {
            result[i] = video("v" + i, authors[i]);
        }

        return result;
    }

    /**
     * A mark that comes after the card: only the marks are drawn again, not the whole card
     */
    @Test
    public void changedMarksAreToldApart() {
        Video show = video("b", "One");
        show.isShow = true;
        ShowsData shows = ShowsData.instance(RuntimeEnvironment.getApplication());
        shows.setMode(ShowsData.MODE_SHOW);
        VideoGroupObjectAdapter adapter = new VideoGroupObjectAdapter(filteredGroup(video("a", "One"), show), NO_PRESENTER);
        Changes changes = new Changes(adapter);

        shows.setMode(ShowsData.MODE_MARK);

        try {
            VideoGroupObjectAdapter.refilterAll(null);
        } finally {
            shows.setMode(ShowsData.MODE_SHOW);
        }

        assertTrue(show.isShowMarked);
        assertEquals(Collections.singletonList("marks 1"), changes.changes);
    }

    /**
     * What the adapter tells the grid
     */
    private static final class Changes extends ObjectAdapter.DataObserver {
        final List<String> changes = new ArrayList<>();

        Changes(ObjectAdapter adapter) {
            adapter.registerObserver(this);
        }

        @Override
        public void onChanged() {
            changes.add("all");
        }

        @Override
        public void onItemRangeChanged(int positionStart, int itemCount, Object payload) {
            changes.add((payload == VideoGroupObjectAdapter.PAYLOAD_MARKS ? "marks " : "changed ") + positionStart);
        }
    }

    /**
     * A group whose videos the filters look at, of the Home section
     */
    private static VideoGroup filteredGroup(Video... videos) {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
        VideoGroup group = VideoGroup.from(new BrowseSection(MediaGroup.TYPE_HOME, "Home", BrowseSection.TYPE_GRID, 0));

        for (Video video : videos) {
            group.add(video);
        }

        return group;
    }

    private static Video video(String id, String author) {
        Video video = video(id);
        video.title = "Video " + id;
        video.author = author;
        return video;
    }

    private static Video video(String id) {
        Video video = new Video();
        video.videoId = id;
        return video;
    }

    private static List<Video> videos(String... ids) {
        List<Video> result = new ArrayList<>();

        for (String id : ids) {
            result.add(video(id));
        }

        return result;
    }

    private static VideoGroup group(List<Video> videos) {
        VideoGroup group = VideoGroup.from(videos);
        group.setId(GROUP_ID);
        return group;
    }

    /**
     * The group the cards are removed with: the video's own, or a temporary one of its copy (see VideoGroup.from(Video))
     */
    private static VideoGroup otherGroup(Video video) {
        if (video.getGroup() == null) {
            // A copy's: an empty one of its own, as Video#copy gives it
            video.setGroup(VideoGroup.from(new ArrayList<>()));
        }

        VideoGroup group = VideoGroup.from(new ArrayList<>(Collections.singletonList(video)));
        group.setId(OTHER_GROUP_ID);
        return group;
    }

    /**
     * Added to the group itself, as VideoGroup.from(VideoGroup, MediaGroup) does
     */
    private static void nextPage(VideoGroup group, List<Video> videos, String... ids) {
        for (String id : ids) {
            Video video = video(id);
            video.setGroup(group);
            videos.add(video);
        }
    }

    private static List<String> ids(VideoGroupObjectAdapter adapter) {
        List<String> result = new ArrayList<>();

        for (Video video : adapter.getAll()) {
            result.add(video.videoId);
        }

        return result;
    }
}
