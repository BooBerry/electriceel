package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.HomeLoads;
import com.liskovsoft.smartyoutubetv2.common.prefs.KeywordFilterData;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import io.reactivex.disposables.CompositeDisposable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TitleHoldTest {
    private static final BrowseSection HOME = new BrowseSection(MediaGroup.TYPE_HOME, "Home", BrowseSection.TYPE_ROW, 0);
    @Rule
    public final UnlocalizedTitlesRule mTitles = new UnlocalizedTitlesRule();
    private final Context mContext = RuntimeEnvironment.getApplication();
    private final CompositeDisposable mLateLookups = new CompositeDisposable();
    private final List<List<VideoGroup>> mShown = new ArrayList<>();

    @Before
    public void setUp() {
        UnlocalizedTitleManagerTest.clearKeywords(mContext);
    }

    @After
    public void tearDown() {
        UnlocalizedTitleManagerTest.clearKeywords(mContext);
    }

    /**
     * The next page of a short row is read while the titles are looked up, and the row waits once for both
     */
    @Test
    public void aFilledRowIsHeldOnce() {
        MediaGroup page = UnlocalizedTitleManagerTest.createPage("a");
        TitleHold hold = begin(page);
        VideoGroup row = VideoGroup.from(page, HOME);
        mTitles.advance(600);
        MediaGroup nextPage = UnlocalizedTitleManagerTest.createPage("b");
        hold.addNextPage(nextPage);
        VideoGroup.from(row, nextPage);

        hold.hold(Collections.singletonList(row)).subscribe(mShown::add);
        mTitles.answer("a", "Original a");
        assertTrue(mShown.isEmpty());

        mTitles.answer("b", "Original b");

        assertEquals(1, mShown.size());
        assertEquals(Arrays.asList("Original a", "Original b"), UnlocalizedTitleManagerTest.getTitles(row));
    }

    /**
     * Home's pages come together, and are shown one after another: none adds its own second
     */
    @Test
    public void thePagesThatCameTogetherAreHeldTogether() {
        TitleHold first = begin(UnlocalizedTitleManagerTest.createPage("a"));
        TitleHold second = begin(UnlocalizedTitleManagerTest.createPage("b"));

        first.hold(Collections.emptyList()).concatMap(rows -> second.hold(Collections.emptyList())).subscribe(mShown::add);
        mTitles.advance(UnlocalizedTitleManager.MAX_HOLD_MS - 1);
        assertTrue(mShown.isEmpty());
        mTitles.advance(1);

        assertEquals(1, mShown.size());
    }

    /**
     * Its next pages may take seconds: the titles of the first one are still looked up, and the row has them when it's shown
     */
    @Test
    public void theLookupsGoOnWhileTheRowIsFilled() {
        MediaGroup page = UnlocalizedTitleManagerTest.createPage("a", "b", "c", "d", "e");
        TitleHold hold = begin(page);
        VideoGroup row = VideoGroup.from(page, HOME);
        mTitles.advance(UnlocalizedTitleManager.MAX_HOLD_MS);

        for (String videoId : new String[] {"a", "b", "c", "d", "e"}) {
            mTitles.answer(videoId, "Original " + videoId);
        }

        hold.hold(Collections.singletonList(row)).subscribe(mShown::add);

        assertEquals(1, mShown.size());
        assertEquals(Arrays.asList("Original a", "Original b", "Original c", "Original d", "Original e"),
                UnlocalizedTitleManagerTest.getTitles(row));
    }

    /**
     * The row was made before the title was known
     */
    @Test
    public void aHiddenWordOfTheOriginalTitleHidesTheCard() {
        KeywordFilterData.instance(mContext).addKeyword("reaction");
        MediaGroup page = UnlocalizedTitleManagerTest.createPage("a", "b");
        TitleHold hold = begin(page);
        VideoGroup row = VideoGroup.from(page, HOME);

        hold.hold(Collections.singletonList(row)).subscribe(mShown::add);
        mTitles.answer("a", "Reaction to a");
        mTitles.answer("b", "Original b");

        assertEquals(1, mShown.size());
        assertEquals(Collections.singletonList("Original b"), UnlocalizedTitleManagerTest.getTitles(row));
    }

    /**
     * The section was left: a load that goes on anyway isn't stuck
     */
    @Test
    public void lookupsLetGoDontHold() {
        TitleHold hold = begin(UnlocalizedTitleManagerTest.createPage("a"));

        mLateLookups.clear();
        hold.hold(Collections.emptyList()).subscribe(mShown::add);

        assertEquals(1, mShown.size());
    }

    @Test
    public void nothingIsHeldWithTheOptionOff() {
        mTitles.setEnabled(false);

        begin(UnlocalizedTitleManagerTest.createPage("a")).hold(Collections.emptyList()).subscribe(mShown::add);

        assertEquals(1, mShown.size());
        assertTrue(mTitles.takeAsked().isEmpty());
    }

    /**
     * The short rows are filled first, while the titles are looked up: only what the titles held the rows for after that is theirs
     */
    @Test
    public void homesLoadHasHowLongTheTitlesHeldIt() {
        List<MediaGroup> page = Collections.singletonList(UnlocalizedTitleManagerTest.createPage("a"));
        HomeLoads.Recorder homeLoad = HomeLoads.begin();
        homeLoad.onPage(page);
        TitleHold hold = TitleHold.begin(mContext, page, HOME, mLateLookups, homeLoad);
        ShadowSystemClock.advanceBy(600, TimeUnit.MILLISECONDS);

        hold.hold(Collections.emptyList()).subscribe(mShown::add);
        ShadowSystemClock.advanceBy(300, TimeUnit.MILLISECONDS);
        mTitles.answer("a", "Original a");
        homeLoad.onRows(1);

        assertEquals(1, mShown.size());
        HomeLoads.Load load = getLastLoad();
        assertEquals(1, load.waits.size());
        HomeLoads.Wait wait = load.waits.get(0);
        assertEquals(HomeLoads.WAIT_UNLOCALIZED_TITLES, wait.name);
        assertEquals(600, wait.startMs - load.pageMs);
        assertEquals(300, wait.endMs - wait.startMs);
    }

    /**
     * They came while the rows were filled
     */
    @Test
    public void titlesThatDidntHoldHomeArentAWait() {
        List<MediaGroup> page = Collections.singletonList(UnlocalizedTitleManagerTest.createPage("a"));
        HomeLoads.Recorder homeLoad = HomeLoads.begin();
        homeLoad.onPage(page);
        TitleHold hold = TitleHold.begin(mContext, page, HOME, mLateLookups, homeLoad);
        ShadowSystemClock.advanceBy(600, TimeUnit.MILLISECONDS);
        mTitles.answer("a", "Original a");

        hold.hold(Collections.emptyList()).subscribe(mShown::add);
        homeLoad.onRows(1);

        assertEquals(1, mShown.size());
        assertTrue(getLastLoad().waits.isEmpty());
    }

    private static HomeLoads.Load getLastLoad() {
        List<HomeLoads.Load> loads = HomeLoads.snapshot();

        return loads.get(loads.size() - 1);
    }

    private TitleHold begin(MediaGroup page) {
        return TitleHold.begin(mContext, Collections.singletonList(page), HOME, mLateLookups, null);
    }
}
