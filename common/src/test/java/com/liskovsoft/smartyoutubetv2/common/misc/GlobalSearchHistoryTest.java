package com.liskovsoft.smartyoutubetv2.common.misc;

import android.app.Application;
import android.os.Looper;

import com.liskovsoft.smartyoutubetv2.common.prefs.SearchData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

/**
 * "Disable search history" covers the searches made on the whole TV: they're the account's, so its results are personal and YouTube keeps them
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class GlobalSearchHistoryTest {
    private int mClears;
    private Runnable mOnSearched;

    @Before
    public void setUp() {
        Application app = RuntimeEnvironment.getApplication();
        mOnSearched = GlobalSearchHistory.createOnSearched(app, () -> mClears++);
    }

    @After
    public void tearDown() {
        SearchData.instance(RuntimeEnvironment.getApplication()).setSearchHistoryDisabled(false);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void theHistoryStaysByDefault() {
        mOnSearched.run();
        pass(GlobalSearchHistory.CLEAR_DELAY_MS);

        assertEquals(0, mClears);
    }

    @Test
    public void disabledItsClearedOnceAfterSeveralSearches() {
        SearchData.instance(RuntimeEnvironment.getApplication()).setSearchHistoryDisabled(true);

        mOnSearched.run();
        pass(GlobalSearchHistory.CLEAR_DELAY_MS / 2);
        mOnSearched.run();
        pass(GlobalSearchHistory.CLEAR_DELAY_MS / 2);

        assertEquals(0, mClears);

        pass(GlobalSearchHistory.CLEAR_DELAY_MS / 2);

        assertEquals(1, mClears);
    }

    private static void pass(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS);
    }
}
