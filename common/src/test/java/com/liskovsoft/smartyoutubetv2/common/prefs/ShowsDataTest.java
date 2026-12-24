package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The shared behavior of SectionFilterData is covered by CollaborationsDataTest
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ShowsDataTest {
    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null); // the anonymous account
        clearSaved();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null); // the anonymous account
        clearSaved();
    }

    @Test
    public void shownByDefaultInEverySection() {
        ShowsData data = getData();

        assertEquals(ShowsData.MODE_SHOW, data.getMode());
        assertEquals(AiSListFilterData.MARK_COLOR_OFF, data.getMarkColor());
        assertEquals(ShowsData.MODE_SHOW, data.getMode(MediaGroup.TYPE_HOME));
        assertEquals(ShowsData.MODE_SHOW, data.getMode(MediaGroup.TYPE_SUBSCRIPTIONS));
        assertFalse(data.isEnabled(MediaGroup.TYPE_HOME));
        assertFalse(data.isMarkingEnabled(MediaGroup.TYPE_HOME));
        assertFalse(data.isHidingEnabled(MediaGroup.TYPE_HOME));
    }

    /**
     * Its own default doesn't change the one of the other filters
     */
    @Test
    public void otherFiltersStillMarkByDefault() {
        getData();

        assertEquals(WatchLaterData.MODE_MARK, WatchLaterData.instance(RuntimeEnvironment.getApplication()).getMode());
    }

    @Test
    public void savedApartFromWatchLater() {
        ShowsData shows = getData();
        WatchLaterData watchLater = WatchLaterData.instance(RuntimeEnvironment.getApplication());

        shows.setMode(ShowsData.MODE_HIDE);
        shows.setMode(MediaGroup.TYPE_GAMING, ShowsData.MODE_SHOW);
        shows.setMarkColor(AiSListFilterData.MARK_COLOR_RED);
        watchLater.setMode(WatchLaterData.MODE_MARK);

        assertEquals(ShowsData.MODE_HIDE, shows.getMode());
        assertEquals(WatchLaterData.MODE_MARK, watchLater.getMode());
        assertEquals(ShowsData.MODE_SHOW, shows.getMode(MediaGroup.TYPE_GAMING));
        assertEquals(WatchLaterData.MODE_MARK, watchLater.getMode(MediaGroup.TYPE_GAMING));
        assertEquals(AiSListFilterData.MARK_COLOR_BLUE, watchLater.getMarkColor());
    }

    /**
     * AppPrefs outlives the test, so do the saved values
     */
    private static void clearSaved() {
        TestAccounts.clearSaved(getPrefs(), ShowsData.class.getSimpleName());
        TestAccounts.clearSaved(getPrefs(), WatchLaterData.class.getSimpleName());
        ShowsData.resetInstanceForTesting();
        WatchLaterData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static ShowsData getData() {
        return ShowsData.instance(RuntimeEnvironment.getApplication());
    }
}
