package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.app.Activity;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelView;
import com.liskovsoft.smartyoutubetv2.common.misc.BrowseProcessorManager;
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
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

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
    private final List<PublishSubject<List<MediaGroup>>> mMenus = new ArrayList<>();
    private final List<PublishSubject<MediaGroup>> mSearches = new ArrayList<>();
    private final PublishSubject<List<MediaGroup>> mRows = PublishSubject.create();

    @Before
    public void setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
        KeywordFilterData.instance(RuntimeEnvironment.getApplication()).addKeyword(HIDDEN);
        mView = Robolectric.buildActivity(FakeView.class).setup().get();
        ContentService service = (ContentService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[] {ContentService.class},
                (proxy, method, args) -> {
                    if ("getChannelSortingOptionsObserve".equals(method.getName())) {
                        mMenus.add(PublishSubject.create());
                        return mMenus.get(mMenus.size() - 1);
                    }

                    if ("getChannelSearchObserve".equals(method.getName())) {
                        mSearches.add(PublishSubject.create());
                        return mSearches.get(mSearches.size() - 1);
                    }

                    if ("getChannelObserve".equals(method.getName())) {
                        return mRows;
                    }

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

    /**
     * The sort menu asked for, or a search, and another channel opened before the answer: neither shows. Nor the channel's rows still
     * to come. The menu asked for again, or another search: only the last one.
     */
    @Test
    public void whatWasAskedForTheChannelBeforeIsntShown() {
        openChannel("UCa");
        mPresenter.onSearchSettingsClicked();
        mPresenter.onSearchSettingsClicked();
        assertFalse(mMenus.get(0).hasObservers());
        assertTrue(mMenus.get(1).hasObservers());
        mPresenter.onSearchSubmit("a");
        mPresenter.onSearchSubmit("ab");
        assertFalse(mSearches.get(0).hasObservers());
        assertTrue(mSearches.get(1).hasObservers());

        openChannel("UCb");

        assertFalse("Late options, or a late error", mMenus.get(1).hasObservers());
        assertFalse(mSearches.get(1).hasObservers());

        mPresenter.setChannelId("UCb");
        mPresenter.onViewInitialized();
        assertTrue(mRows.hasObservers());
        openChannel("UCc");
        assertFalse(mRows.hasObservers());

        mPresenter.onSearchSettingsClicked();
        mPresenter.onSearchSubmit("c");
        mPresenter.onViewDestroyed();
        assertFalse(mMenus.get(2).hasObservers());
        assertFalse(mSearches.get(2).hasObservers());
    }

    /**
     * The menu left open while another channel opened: an order picked in it does nothing, in the new channel's own it does
     */
    @Test
    public void aSortMenuIsOfItsChannel() {
        openChannel("UCa");
        List<OptionItem> menu = openSortMenu();
        assertTrue(menu.get(0).isSelected());
        menu.get(2).onSelect(true);
        answer("oldest", page("o2", "Public"));
        assertTrue(openSortMenu().get(2).isSelected());

        // In the same view (see MediaServiceManager)
        openChannel("UCb");
        mRequests.clear();
        menu.get(1).onSelect(true);
        assertEquals(Collections.emptyList(), mRequests);

        List<OptionItem> next = openSortMenu();
        assertTrue("The default order, not the one of the channel before", next.get(0).isSelected());
        assertFalse(next.get(2).isSelected());
        next.get(1).onSelect(true);
        assertEquals(Collections.singletonList("popular"), mRequests);
    }

    /**
     * Another search inside the channel: a next page of the results before isn't added to its own. Of the other rows it is.
     */
    @Test
    public void aSearchIsntMixedWithTheOneBefore() {
        for (boolean isScroll : new boolean[] {true, false}) {
            openChannel("UCa");
            VideoGroup first = search("a1");
            scroll(first, isScroll);
            assertTrue(mPages.get("a1").hasObservers());

            // Nothing found: the results before stay, and go on
            mPresenter.onSearchSubmit("nothing");
            YouTubeMediaGroup nothing = new YouTubeMediaGroup(MediaGroup.TYPE_SEARCH);
            nothing.setMediaItems(new ArrayList<>());
            mSearches.get(mSearches.size() - 1).onNext(nothing);
            answer("a1", page("a2", "Public"));
            assertEquals(2, first.getSize());

            // Its page first, then the other search
            scroll(first, isScroll);
            mPresenter.onSearchSubmit("b");
            assertTrue(mPages.get("a2").hasObservers());
            VideoGroup second = answerSearch("b1");
            int updates = mView.mUpdates.size();

            assertFalse(mPages.get("a2").hasObservers());
            answer("a2", page("a3", "Public"));
            assertEquals(updates, mView.mUpdates.size());
            assertEquals(1, second.getSize());

            // Its own pages load at once
            scroll(second, isScroll);
            answer("b1", page("b2", "Public"));
            assertEquals(2, second.getSize());
        }
    }

    @Test
    public void aSearchOrASortOrderLeavesTheOtherRowsLoading() {
        for (boolean isScroll : new boolean[] {true, false}) {
            openChannel("UCa");
            search("a1");
            mPresenter.sortUploads(page("popular", "Popular"), 1);
            answer("popular", page("p2", "Public"));
            scroll(mView.mUpdates.get(0), isScroll);

            search("b1");
            mPresenter.sortUploads(page("oldest", "Oldest"), 2);
            answer("oldest", page("o2", "Public"));

            assertTrue(mPages.get("c2").hasObservers());
            mView.mUpdates.clear();
        }
    }

    /**
     * A sorted row whose first pages are all hidden while another row's next page is on its way: both get theirs
     */
    @Test
    public void aHiddenSortedRowIsReadOnWhileAnotherLoads() {
        for (boolean isScroll : new boolean[] {true, false}) {
            openChannel("UCa");
            VideoGroup other = mView.mUpdates.get(0);
            scroll(other, isScroll);
            mPresenter.sortUploads(page("popular", "Popular"), 1);
            answer("popular", page("p2", HIDDEN));
            VideoGroup sorted = mView.mUpdates.get(1);
            assertTrue(mPages.get("c2").hasObservers());
            answer("p2", page("p3", HIDDEN));

            // The sorted row is still waited for
            answer("c2", page("c3", "Public"));
            assertEquals(2, other.getSize());
            assertTrue(mView.mIsLoading);

            answer("p3", page("p4", "Public"));
            assertEquals(1, sorted.getSize());
            assertFalse(mView.mIsLoading);

            // Another order, or another channel: no more of it
            mPresenter.sortUploads(page("oldest", "Oldest"), 2);
            answer("oldest", page("o2", HIDDEN));
            mPresenter.sortUploads(page("latest", "Latest"), 0);
            answer("latest", page("l2", HIDDEN));
            assertFalse(mPages.get("o2").hasObservers());
            assertTrue(mPages.get("l2").hasObservers());
            mPresenter.clear();
            assertFalse(mPages.get("l2").hasObservers());
            mView.mUpdates.clear();
        }
    }

    /**
     * The presenter outlives the page: the rows shown, with all of their cards, aren't kept by it
     */
    @Test
    public void theRowsArentKeptOnceThePageIsLeft() throws ReflectiveOperationException {
        for (Runnable leave : new Runnable[] {mPresenter::clear, mPresenter::onFinish, () -> mPresenter.openChannel("UCb")}) {
            openChannel("UCa");
            VideoGroup shown = mView.mUpdates.get(mView.mUpdates.size() - 1);
            VideoGroup found = search("a1");
            mPresenter.sortUploads(page("popular", "Popular"), 1);
            answer("popular", page("p2", "Public"));
            scroll(shown, true);
            scroll(found, false);
            mPresenter.sortUploads(page("oldest", "Oldest"), 2);
            answer("oldest", page("o2", HIDDEN));
            mPresenter.updateRows(Collections.singletonList(page("h2", HIDDEN)));
            assertEquals(4, countRowsKept());
            assertEquals(4, countActionsKept());

            leave.run();
            assertEquals(0, countRowsKept());
            assertEquals(0, countActionsKept());

            // The next channel's show
            int updates = mView.mUpdates.size();
            openChannelLater("UCc", false);
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            assertEquals(updates + 1, mView.mUpdates.size());
        }
    }

    /**
     * The loading stays shown until all that the user waits for is there, and no longer
     */
    @Test
    public void theLoadingIsShownWhileAnOrderIsOnItsWay() {
        openChannel("UCa");
        assertFalse(mView.mIsLoading);
        scroll(mView.mUpdates.get(0), true);
        mPresenter.sortUploads(page("popular", "Popular"), 1);
        answer("c2", page("c3", "Public"));
        assertTrue(mView.mIsLoading);
        mPages.get("popular").onNext(page("p2", "Public"));
        assertFalse("Shown with the row, not once its load ends", mView.mIsLoading);

        // The next order fails while the row before is still read on
        mPresenter.sortUploads(page("oldest", "Oldest"), 2);
        answer("oldest", page("o2", HIDDEN));
        mPresenter.sortUploads(page("latest", "Latest"), 0);
        mPages.get("latest").onError(new IllegalStateException("HTTP 500"));
        assertTrue(mView.mIsLoading);
        answer("o2", page("o3", "Public"));
        assertFalse(mView.mIsLoading);

        // No answer at all
        mPresenter.sortUploads(page("latest", "Latest"), 0);
        assertTrue(mView.mIsLoading);
        mPages.get("latest").onComplete();
        assertFalse(mView.mIsLoading);

        // Left on its way: not waited for on the next channel's page
        mPresenter.sortUploads(page("latest", "Latest"), 0);
        openChannel("UCb");
        assertFalse(mView.mIsLoading);
    }

    /**
     * The ones that load for a row: disposed, they'd still hold it
     */
    private int countActionsKept() throws ReflectiveOperationException {
        int count = 0;

        for (String name : new String[] {"mScrollAction", "mPreloadAction", "mSortedRowAction", "mHiddenRowAction"}) {
            Field field = ChannelPresenter.class.getDeclaredField(name);
            field.setAccessible(true);
            count += field.get(mPresenter) != null ? 1 : 0;
        }

        return count;
    }

    private int countRowsKept() throws ReflectiveOperationException {
        int count = 0;

        for (Field field : ChannelPresenter.class.getDeclaredFields()) {
            if (field.getType() == VideoGroup.class) {
                field.setAccessible(true);
                count += field.get(mPresenter) != null ? 1 : 0;
            }
        }

        return count;
    }

    /**
     * Another channel opened while the rows of the one before wait to be shown (see updateRowsLater): neither they nor its subscription
     * are the new one's
     */
    @Test
    public void waitingRowsAreOfTheirChannel() {
        openChannelLater("UCa", true);
        openChannelLater("UCb", false);
        // Its next ones
        mPresenter.updateRowsLater(Collections.singletonList(subscribed(page("d2", "Public"), false)));
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);

        assertEquals(2, mView.mUpdates.size());
        assertEquals("UCb", mView.mUpdates.get(0).getTitle());
        assertFalse(mPresenter.isSubscribed());

        // Opened by its id alone
        openChannelLater("UCa", true);
        mPresenter.openChannel("UCc");
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        assertEquals(2, mView.mUpdates.size());

        // The page left
        openChannelLater("UCa", true);
        mPresenter.onFinish();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        assertEquals(2, mView.mUpdates.size());

        // The view of a page left before goes only now
        openChannelLater("UCd", true);
        mPresenter.onViewDestroyed();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        assertEquals(3, mView.mUpdates.size());
        assertTrue(mPresenter.isSubscribed());
    }

    /**
     * The same for the rows that wait for the page to open
     */
    @Test
    public void rowsWaitingForThePageAreOfTheirChannel() {
        mView.finish();
        openChannelLater("UCa", true);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        openChannelLater("UCb", false);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);

        assertEquals(0, mView.mUpdates.size());

        mView = Robolectric.buildActivity(FakeView.class).setup().get();
        mPresenter.setView(mView);
        mPresenter.onViewInitialized();

        assertEquals(1, mView.mUpdates.size());
        assertEquals("UCb", mView.mUpdates.get(0).getTitle());
        assertFalse(mPresenter.isSubscribed());
    }

    /**
     * What's looked up for the cards of the channel before (e.g. DeArrow's titles) ends with it
     */
    @Test
    public void theCardsLookupsEndWithTheChannel() {
        int[] disposed = {0};
        ReflectionHelpers.setField(mPresenter, "mBrowseProcessor", new BrowseProcessorManager(RuntimeEnvironment.getApplication(), video -> {}) {
            @Override
            public void dispose() {
                disposed[0]++;
            }
        });

        mPresenter.clear();

        assertEquals(1, disposed[0]);
    }

    private void openChannelLater(String channelId, boolean isSubscribed) {
        Video channel = new Video();
        channel.channelId = channelId;
        YouTubeMediaGroup row = subscribed(page("c2", "Public"), isSubscribed);
        row.setTitle(channelId);
        mPresenter.clear();
        mPresenter.setChannel(channel);
        mPresenter.updateRowsLater(Collections.singletonList(row));
    }

    private static YouTubeMediaGroup subscribed(MediaGroup page, boolean isSubscribed) {
        YouTubeMediaGroup row = new YouTubeMediaGroup(MediaGroup.TYPE_CHANNEL) {
            @Override
            public Boolean isChannelSubscribed() {
                return isSubscribed;
            }
        };
        row.setMediaItems(page.getMediaItems());
        return row;
    }

    private VideoGroup search(String nextKey) {
        mPresenter.onSearchSubmit(nextKey);
        return answerSearch(nextKey);
    }

    private VideoGroup answerSearch(String nextKey) {
        mSearches.get(mSearches.size() - 1).onNext(page(nextKey, "Public"));
        return mView.mUpdates.get(mView.mUpdates.size() - 1);
    }

    private void scroll(VideoGroup row, boolean isScroll) {
        if (isScroll) {
            mPresenter.onScrollEnd(row.get(0));
        } else {
            mPresenter.onScrollNearEnd(row.get(0));
        }
    }

    /**
     * As MediaServiceManager does, over the one before
     */
    private void openChannel(String channelId) {
        Video channel = new Video();
        channel.channelId = channelId;
        mPresenter.clear();
        mPresenter.setChannel(channel);
        mPresenter.updateRows(Collections.singletonList(page("c2", "Public")));
    }

    private List<OptionItem> openSortMenu() {
        List<OptionCategory> categories = AppDialogPresenter.instance(RuntimeEnvironment.getApplication()).buildUnseen(() -> {
            mPresenter.onSearchSettingsClicked();
            mMenus.get(mMenus.size() - 1).onNext(Arrays.asList(page("latest", "Latest"), page("popular", "Popular"), page("oldest", "Oldest")));
        });

        return categories.get(0).options;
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
        private boolean mIsLoading;

        @Override
        public void update(VideoGroup videoGroup) {
            mUpdates.add(videoGroup);
        }

        @Override
        public void setPosition(int index) {
        }

        @Override
        public void showProgressBar(boolean show) {
            mIsLoading = show;
        }

        @Override
        public void clear() {
        }
    }
}
