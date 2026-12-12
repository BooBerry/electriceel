package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.Arrays;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerClockDataTest {
    private static final Account FIRST_ACCOUNT = TestAccounts.FIRST;
    private static final Account SECOND_ACCOUNT = TestAccounts.SECOND;

    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null); // the anonymous account
        clearSaved();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        clearSaved();
    }

    /**
     * The clocks stay on the screen, as before the setting
     */
    @Test
    public void autoHideOffByDefault() {
        assertFalse(getData().isAutoHideEnabled());
    }

    @Test
    public void dateOffByDefault() {
        assertFalse(getData().isDateEnabled());
    }

    /**
     * Apart from the auto-hide: each its own value
     */
    @Test
    public void dateSurvivesRestart_apartFromTheAutoHide() {
        getData().setDateEnabled(true);
        getData().persistNow();
        ShadowLooper.shadowMainLooper().idle();
        PlayerClockData.resetInstanceForTesting();

        assertTrue(getData().isDateEnabled());
        assertFalse(getData().isAutoHideEnabled());
    }

    @Test
    public void valueSurvivesRestart() {
        getData().setAutoHideEnabled(true);
        getData().persistNow();
        ShadowLooper.shadowMainLooper().idle();
        PlayerClockData.resetInstanceForTesting();

        assertTrue(getData().isAutoHideEnabled());
    }

    @Test
    public void eachAccountHasItsOwnValue() {
        AppPrefs prefs = getPrefs();
        PlayerClockData data = getData();

        prefs.onAccountChanged(FIRST_ACCOUNT);
        data.setAutoHideEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved before the account changes

        prefs.onAccountChanged(SECOND_ACCOUNT);

        // Starts from the default, not the other account's value
        assertFalse(data.isAutoHideEnabled());

        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertTrue(data.isAutoHideEnabled());
    }

    /**
     * Copied to an account that shares another's settings, as the other settings of the player
     */
    @Test
    public void isAccountData() throws Exception {
        java.lang.reflect.Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);

        assertTrue(Arrays.asList((String[]) keys.get(null)).contains(PlayerClockData.class.getSimpleName()));
    }

    private static void clearSaved() {
        TestAccounts.clearSaved(getPrefs(), PlayerClockData.class.getSimpleName());
        PlayerClockData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerClockData getData() {
        return PlayerClockData.instance(RuntimeEnvironment.getApplication());
    }
}
