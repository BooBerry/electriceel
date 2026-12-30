package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.app.Activity;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelUploadsView;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaGroup;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;
import io.reactivex.plugins.RxJavaPlugins;
import io.reactivex.schedulers.Schedulers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Search inside the playlist shown (#156): its results in place of its cards, Back brings them back. The playlist is read whole once.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ChannelUploadsPresenterSearchTest {
    private static final String PLAYLIST_ID = "PLtest";
    private FakeView mView;
    private ChannelUploadsPresenter mPresenter;
    private final List<String> mReads = new ArrayList<>();
    private Observable<MediaGroup> mRead;

    @Before
    public void setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
        // The playlist is matched off the main thread (see ChannelUploadsPresenter.getPlaylistVideos): here, at once
        RxJavaPlugins.setComputationSchedulerHandler(scheduler -> Schedulers.trampoline());
        ShadowToast.reset();

        mView = Robolectric.buildActivity(FakeView.class).setup().get();
        mPresenter = new ChannelUploadsPresenter(RuntimeEnvironment.getApplication());
        mPresenter.setView(mView);
        mRead = Observable.just(group(
                item("v1", "Minecraft survival", "Builder"),
                item("v2", "Cooking pasta", "Chef"),
                item("v3", "Minecraft cooking", "Chef")));
        mPresenter.mPlaylistReader = playlistId -> {
            mReads.add(playlistId);
            return mRead;
        };
        // The lookups of the shared managers (see HiddenVideoResolver) are other tests' (see HiddenVideoResolverTest)
        mPresenter.mHiddenResolver = (context, found) -> found;
    }

    @After
    public void tearDown() {
        RxJavaPlugins.reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void theMatchesTakeThePlaceOfThePlaylist() {
        open(PLAYLIST_ID);

        search("minecraft");

        VideoGroup shown = mView.last();
        assertEquals(VideoGroup.ACTION_REPLACE, shown.getAction());
        assertEquals(Arrays.asList("v1", "v3"), ids(shown.getVideos()));
        assertEquals("minecraft", mView.mQuery);
        assertEquals("minecraft", mPresenter.getSearchQuery());
        assertEquals(Collections.singletonList(PLAYLIST_ID), mReads);
    }

    @Test
    public void backBringsThePlaylistBackOnTheCardSelectedBefore() {
        open(PLAYLIST_ID);
        mView.mPosition = 1;

        search("minecraft");
        mView.mPosition = 0;

        assertTrue(mPresenter.onBack());

        VideoGroup shown = mView.last();
        assertEquals(VideoGroup.ACTION_REPLACE, shown.getAction());
        assertEquals(Arrays.asList("v1", "v2"), ids(shown.getVideos()));
        assertEquals(1, mView.mPosition);
        assertNull(mView.mQuery);
        assertNull(mPresenter.getSearchQuery());
        // The screen closes then
        assertFalse(mPresenter.onBack());
    }

    /**
     * A search of the results shown changes them: Back still brings the playlist back on the card selected before the first one
     */
    @Test
    public void anotherSearchReadsThePlaylistNoMore() {
        open(PLAYLIST_ID);
        mView.mPosition = 1;

        search("minecraft");
        search("chef");

        assertEquals(Arrays.asList("v2", "v3"), ids(mView.last().getVideos()));
        assertEquals(Collections.singletonList(PLAYLIST_ID), mReads);

        assertTrue(mPresenter.onBack());
        assertEquals(1, mView.mPosition);
    }

    /**
     * A result plays on with the next video of the playlist (see SuggestionsController.findNextSectionVideo), not with the next result
     */
    @Test
    public void aResultIsInTheWholePlaylist() {
        open(PLAYLIST_ID);

        search("minecraft");

        Video first = mView.last().getVideos().get(0);
        assertEquals(Arrays.asList("v1", "v2", "v3"), ids(first.getGroup().getVideos()));
        assertSame(first.getGroup(), mView.last().getVideos().get(1).getGroup());
    }

    @Test
    public void nothingFoundKeepsThePlaylist() {
        open(PLAYLIST_ID);
        int updates = mView.mUpdates.size();

        search("knitting");

        assertEquals(updates, mView.mUpdates.size());
        assertNull(mPresenter.getSearchQuery());
        assertEquals(RuntimeEnvironment.getApplication().getString(com.liskovsoft.smartyoutubetv2.common.R.string.nothing_found),
                ShadowToast.getTextOfLatestToast());
        assertFalse(mPresenter.onBack());
    }

    /**
     * A read that failed says why, with the host (see ErrorMessages), and the next search reads the playlist again
     */
    @Test
    public void aFailedReadSaysWhyAndIsReadAgain() {
        open(PLAYLIST_ID);
        Observable<MediaGroup> read = mRead;
        mRead = Observable.error(new IllegalStateException(RxHelper.NULL_RESULT + ": HTTP 429 (www.youtube.com)"));

        search("minecraft");

        assertEquals("HTTP 429 (www.youtube.com)", ShadowToast.getTextOfLatestToast());
        assertNull(mPresenter.getSearchQuery());

        mRead = read;
        search("minecraft");

        assertEquals(Arrays.asList(PLAYLIST_ID, PLAYLIST_ID), mReads);
        assertEquals(Arrays.asList("v1", "v3"), ids(mView.last().getVideos()));
    }

    /**
     * A mix is endless: no search box, and nothing is read
     */
    @Test
    public void aMixIsntSearched() {
        open("RDMM");

        assertFalse(mView.mIsSearchEnabled);

        search("minecraft");

        assertEquals(Collections.emptyList(), mReads);
        assertNull(mPresenter.getSearchQuery());
    }

    @Test
    public void aPlaylistHasTheSearchBox() {
        open(PLAYLIST_ID);

        assertTrue(mView.mIsSearchEnabled);
        assertTrue(mPresenter.canSearch());
    }

    /**
     * Another playlist opened reads its own videos
     */
    @Test
    public void anotherPlaylistIsReadForItsSearch() {
        open(PLAYLIST_ID);
        search("minecraft");

        mPresenter.clear();
        open("PLother");
        search("minecraft");

        assertEquals(Arrays.asList(PLAYLIST_ID, "PLother"), mReads);
    }

    /**
     * Another playlist opened, or the page left, while the first page of the one before waits to be shown (see updateLater)
     */
    @Test
    public void aWaitingPageIsOfItsPlaylist() {
        mPresenter.clear();
        mPresenter.updateLater(group(item("v1", "Minecraft survival", "Builder")));
        mPresenter.clear();
        mPresenter.updateLater(group(item("v2", "Cooking pasta", "Chef")));
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);

        assertEquals(1, mView.mUpdates.size());
        assertEquals(Collections.singletonList("v2"), ids(mView.last().getVideos()));

        mPresenter.updateLater(group(item("v3", "Minecraft cooking", "Chef")));
        mPresenter.onFinish();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        assertEquals(1, mView.mUpdates.size());
    }

    /**
     * The playlist's first page, as the screen shows it when it's open
     */
    private void open(String playlistId) {
        Video card = new Video();
        card.channelId = "VL" + playlistId;
        card.title = "Test playlist";
        mPresenter.setChannel(card);
        mPresenter.update(group(item("v1", "Minecraft survival", "Builder"), item("v2", "Cooking pasta", "Chef")));
        ShadowLooper.idleMainLooper();
    }

    private void search(String query) {
        mPresenter.onSearchSubmit(query);
        awaitSearch();
    }

    /**
     * The lookups of the results (see HiddenVideoResolver) may answer on other threads: the main thread runs until the search ends
     */
    private void awaitSearch() {
        long deadlineMs = System.currentTimeMillis() + 10_000;

        while (System.currentTimeMillis() < deadlineMs) {
            ShadowLooper.idleMainLooper();

            if (!RxHelper.isAnyActionRunning(getSearchAction())) {
                return;
            }

            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        throw new AssertionError("The search didn't end");
    }

    private Disposable getSearchAction() {
        try {
            Field field = ChannelUploadsPresenter.class.getDeclaredField("mSearchAction");
            field.setAccessible(true);
            return (Disposable) field.get(mPresenter);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static MediaGroup group(MediaItem... items) {
        YouTubeMediaGroup group = new YouTubeMediaGroup(MediaGroup.TYPE_CHANNEL_UPLOADS);
        group.setMediaItems(new ArrayList<>(Arrays.asList(items)));
        return group;
    }

    private static MediaItem item(String videoId, String title, String author) {
        Video video = new Video();
        video.videoId = videoId;
        video.playlistId = PLAYLIST_ID;
        video.title = title;
        video.author = author;
        return SimpleMediaItem.from(video);
    }

    private static List<String> ids(List<Video> videos) {
        List<String> result = new ArrayList<>();

        for (Video video : videos) {
            result.add(video.videoId);
        }

        return result;
    }

    public static class FakeView extends Activity implements ChannelUploadsView {
        private final List<VideoGroup> mUpdates = new ArrayList<>();
        private int mPosition = -1;
        private boolean mIsSearchEnabled;
        private String mQuery;

        VideoGroup last() {
            return mUpdates.get(mUpdates.size() - 1);
        }

        @Override
        public void update(VideoGroup videoGroup) {
            // As it's shown: the group's action is set again after (see ChannelUploadsPresenter.closeSearch)
            VideoGroup copy = VideoGroup.from(new ArrayList<>(videoGroup.getVideos()));
            copy.setAction(videoGroup.getAction());
            mUpdates.add(copy);
        }

        @Override
        public void showProgressBar(boolean show) {
        }

        @Override
        public void clear() {
        }

        @Override
        public int getPosition() {
            return mPosition;
        }

        @Override
        public void setPosition(int index) {
            mPosition = index;
        }

        @Override
        public void setSearchEnabled(boolean enabled) {
            mIsSearchEnabled = enabled;
        }

        @Override
        public void setSearchQuery(@Nullable String query) {
            mQuery = query;
        }

        @Override
        public void setKind(boolean hasToggle, boolean isShorts) {
        }
    }
}
