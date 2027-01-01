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
public class AutoDubsDataTest {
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
     * The audio language plays whatever dub it has, as before the setting
     */
    @Test
    public void offByDefault() {
        assertFalse(getData().isPreventEnabled());
    }

    @Test
    public void valueSurvivesRestart() {
        getData().setPreventEnabled(true);
        getData().persistNow();
        ShadowLooper.shadowMainLooper().idle();
        AutoDubsData.resetInstanceForTesting();

        assertTrue(getData().isPreventEnabled());
    }

    @Test
    public void eachAccountHasItsOwnValue() {
        AppPrefs prefs = getPrefs();
        AutoDubsData data = getData();

        prefs.onAccountChanged(FIRST_ACCOUNT);
        data.setPreventEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved before the account changes

        prefs.onAccountChanged(SECOND_ACCOUNT);

        // Starts from the default, not the other account's value
        assertFalse(data.isPreventEnabled());

        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertTrue(data.isPreventEnabled());
    }

    /**
     * Copied to an account that shares another's settings, as the other settings of the player
     */
    @Test
    public void isAccountData() throws Exception {
        java.lang.reflect.Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);

        assertTrue(Arrays.asList((String[]) keys.get(null)).contains(AutoDubsData.class.getSimpleName()));
    }

    private static void clearSaved() {
        TestAccounts.clearSaved(getPrefs(), AutoDubsData.class.getSimpleName());
        AutoDubsData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static AutoDubsData getData() {
        return AutoDubsData.instance(RuntimeEnvironment.getApplication());
    }
}
