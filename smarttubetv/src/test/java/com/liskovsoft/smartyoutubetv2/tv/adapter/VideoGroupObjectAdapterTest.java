package com.liskovsoft.smartyoutubetv2.tv.adapter;

import android.app.Application;

import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.PresenterSelector;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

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
