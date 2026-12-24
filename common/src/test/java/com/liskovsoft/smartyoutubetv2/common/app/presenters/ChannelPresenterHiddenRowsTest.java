package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.app.Activity;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelView;
import com.liskovsoft.smartyoutubetv2.common.prefs.KeywordFilterData;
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

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Observable;
import io.reactivex.subjects.PublishSubject;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The rows of a channel whose first page is all hidden: read on without a scroll, till a page shows a card
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ChannelPresenterHiddenRowsTest {
    private static final String HIDDEN = "membersonly";
    private FakeView mView;
    private ChannelPresenter mPresenter;
    private int mIds;
    // The keys asked for, in order, and the answers still to come
    private final List<String> mRequests = new ArrayList<>();
    private final Map<String, PublishSubject<MediaGroup>> mPages = new HashMap<>();

    @Before
    public void setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
        KeywordFilterData.instance(RuntimeEnvironment.getApplication()).addKeyword(HIDDEN);
        mView = Robolectric.buildActivity(FakeView.class).setup().get();
        ContentService service = (ContentService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[] {ContentService.class},
                (proxy, method, args) -> {
                    if (!"continueGroupObserve".equals(method.getName())) {
                        throw new UnsupportedOperationException(method.getName());
                    }

                    String key = ((MediaGroup) args[0]).getNextPageKey();
                    mRequests.add(key);
                    PublishSubject<MediaGroup> page = PublishSubject.create();
                    mPages.put(key, page);
                    return (Observable<MediaGroup>) page;
                });
        mPresenter = new ChannelPresenter(RuntimeEnvironment.getApplication()) {
            @Override
            protected ContentService getContentService() {
                return service;
            }

            @Override
            Observable<MediaGroup> resolveGroup(Observable<MediaGroup> page, BrowseSection section) {
                return page;
            }
        };
        mPresenter.setView(mView);
    }

    @After
    public void tearDown() {
        KeywordFilterData.instance(RuntimeEnvironment.getApplication()).removeKeyword(HIDDEN);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void eachHiddenRowIsReadOnTillItShowsACard() {
        mPresenter.updateRows(Arrays.asList(page("a2", HIDDEN), page("b2", HIDDEN), page("c2", "Public")));

        VideoGroup first = mView.mUpdates.get(0);
        VideoGroup second = mView.mUpdates.get(1);
        VideoGroup shown = mView.mUpdates.get(2);
        assertTrue(first.isEmpty());

        // One at a time
        assertEquals(Collections.singletonList("a2"), mRequests);
        answer("a2", page("a3", "Public"));
        assertEquals(1, first.getSize());

        assertEquals(Arrays.asList("a2", "b2"), mRequests);
        answer("b2", page("b3", HIDDEN));
        assertTrue(second.isEmpty());
        answer("b3", page("b4", "Public"));
        assertEquals(1, second.getSize());

        // Each once, the shown row left to its scroll
        assertEquals(Arrays.asList("a2", "b2", "b3"), mRequests);
        assertEquals(1, shown.getSize());
        // The same groups: the view keeps their places
        assertEquals(Arrays.asList(first, second, shown, first, second, second), mView.mUpdates);
    }

    @Test
    public void aScrollIsntHeldUp() {
        mPresenter.updateRows(Arrays.asList(page("a2", HIDDEN), page("c2", "Public")));

        mPresenter.onScrollEnd(mView.mUpdates.get(1).getVideos().get(0));

        assertEquals(Arrays.asList("a2", "c2"), mRequests);
    }

    /**
     * A channel's card alone doesn't show the row (see VideoGroup.showsNoVideo): read on till a video does
     */
    @Test
    public void aCardWithoutAVideoIsntTheEnd() {
        mPresenter.updateRows(Arrays.asList(page("a2", HIDDEN), page("b2", HIDDEN)));
        VideoGroup first = mView.mUpdates.get(0);

        answer("a2", channelPage("a3"));
        assertEquals(1, first.getSize());
        assertTrue(first.showsNoVideo());
        answer("a3", page("a4", "Public"));
        assertFalse(first.showsNoVideo());
        answer("b2", page("b3", "Public"));

        assertEquals(Arrays.asList("a2", "a3", "b2"), mRequests);
    }

    @Test
    public void theLastPageHiddenEndsTheRow() {
        mPresenter.updateRows(Arrays.asList(page("a2", HIDDEN), page(null, HIDDEN), page("b2", HIDDEN)));

        answer("a2", page(null, HIDDEN));

        assertEquals(Arrays.asList("a2", "b2"), mRequests);
    }

    /**
     * Hidden to its end: read on for a few pages (see GroupFiller), then the next row
     */
    @Test
    public void aRowHiddenToItsEndIsLeft() {
        mPresenter.updateRows(Arrays.asList(page("a2", HIDDEN), page("b2", HIDDEN)));

        for (int i = 2; i <= 6; i++) {
            answer("a" + i, page("a" + (i + 1), HIDDEN));
        }

        assertEquals(Arrays.asList("a2", "a3", "a4", "a5", "a6", "b2"), mRequests);
    }

    @Test
    public void aFailedPageGoesOnWithTheNextRow() {
        mPresenter.updateRows(Arrays.asList(page("a2", HIDDEN), page("b2", HIDDEN)));

        mPages.get("a2").onError(new IllegalStateException("HTTP 500"));

        assertEquals(Arrays.asList("a2", "b2"), mRequests);
    }

    /**
     * Another channel opened (see MediaServiceManager), or the page left: nothing of the one before is read or shown
     */
    @Test
    public void stopsWithTheChannel() {
        for (Runnable end : new Runnable[] {mPresenter::clear, mPresenter::onViewDestroyed, mPresenter::onFinish}) {
            mRequests.clear();
            mPresenter.setView(mView);
            mPresenter.updateRows(Arrays.asList(page("a2", HIDDEN), page("b2", HIDDEN)));
            int updates = mView.mUpdates.size();

            end.run();

            assertFalse(mPages.get("a2").hasObservers());
            answer("a2", page("a3", "Public"));
            assertEquals(Collections.singletonList("a2"), mRequests);
            assertEquals(updates, mView.mUpdates.size());
        }
    }

    /**
     * A sort order picked whose first page is all hidden: read on, not behind the other rows
     */
    @Test
    public void aSortedRowIsReadOn() {
        mPresenter.updateRows(Arrays.asList(page("a2", HIDDEN), page("b2", HIDDEN)));
        mPresenter.sortUploads(page("popular", "Popular"), 1);
        answer("popular", page("p2", HIDDEN));
        VideoGroup sorted = mView.mUpdates.get(2);

        assertEquals(Arrays.asList("a2", "popular", "p2"), mRequests);
        // Not replaced again by its next page
        assertEquals(VideoGroup.ACTION_APPEND, sorted.getAction());
        answer("p2", page("p3", "Public"));
        assertEquals(1, sorted.getSize());
        assertEquals(Arrays.asList("a2", "popular", "p2"), mRequests);
    }

    /**
     * Another order picked: the row before isn't read on, and an answer that comes late isn't shown
     */
    @Test
    public void theLastSortOrderPickedIsShown() {
        mPresenter.updateRows(Collections.singletonList(page("c2", "Public")));
        mPresenter.sortUploads(page("popular", "Popular"), 1);
        answer("popular", page("p2", HIDDEN));
        mPresenter.sortUploads(page("oldest", "Oldest"), 2);
        mPresenter.sortUploads(page("latest", "Latest"), 0);
        int updates = mView.mUpdates.size();

        assertFalse(mPages.get("oldest").hasObservers());
        answer("latest", page("l2", "Public"));

        assertFalse(mPages.get("p2").hasObservers());
        assertEquals(updates + 1, mView.mUpdates.size());
        assertEquals(Arrays.asList("popular", "p2", "oldest", "latest"), mRequests);
    }

    /**
     * The order not loaded: the row before it goes on
     */
    @Test
    public void aFailedSortOrderChangesNothing() {
        mPresenter.updateRows(Collections.singletonList(page("a2", HIDDEN)));
        mPresenter.sortUploads(page("popular", "Popular"), 1);

        mPages.get("popular").onError(new IllegalStateException("HTTP 500"));

        assertTrue(mPages.get("a2").hasObservers());
        assertEquals(1, mView.mUpdates.size());
    }

    @Test
    public void aSortOrderEndsWithTheChannel() {
        mPresenter.updateRows(Collections.singletonList(page("c2", "Public")));
        mPresenter.sortUploads(page("popular", "Popular"), 1);
        mPresenter.clear();
        assertFalse(mPages.get("popular").hasObservers());

        // Its next pages too
        mPresenter.sortUploads(page("oldest", "Oldest"), 2);
        answer("oldest", page("o2", HIDDEN));
        assertTrue(mPages.get("o2").hasObservers());
        mPresenter.clear();
        assertFalse(mPages.get("o2").hasObservers());
    }

    private void answer(String key, MediaGroup page) {
        PublishSubject<MediaGroup> subject = mPages.get(key);
        subject.onNext(page);
        subject.onComplete();
    }

    private MediaGroup page(String nextKey, String title) {
        Video video = new Video();
        video.videoId = "v" + mIds++;
        video.title = title;
        return page(nextKey, video);
    }

    private MediaGroup channelPage(String nextKey) {
        Video channel = new Video();
        channel.channelId = "UC" + mIds++;
        channel.title = "A channel";
        return page(nextKey, channel);
    }

    private MediaGroup page(String nextKey, Video video) {
        YouTubeMediaGroup group = new YouTubeMediaGroup(MediaGroup.TYPE_CHANNEL);
        group.setMediaItems(new ArrayList<>(Collections.singletonList(SimpleMediaItem.from(video))));
        group.setNextPageKey(nextKey);
        return group;
    }

    public static class FakeView extends Activity implements ChannelView {
        private final List<VideoGroup> mUpdates = new ArrayList<>();

        @Override
        public void update(VideoGroup videoGroup) {
            mUpdates.add(videoGroup);
        }

        @Override
        public void setPosition(int index) {
        }

        @Override
        public void showProgressBar(boolean show) {
        }

        @Override
        public void clear() {
        }
    }
}
