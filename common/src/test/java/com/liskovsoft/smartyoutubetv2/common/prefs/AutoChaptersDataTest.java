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
public class AutoChaptersDataTest {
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
     * Only the creator's chapters show (SmartTube #6721)
     */
    @Test
    public void hiddenByDefault() {
        assertFalse(getData().isShowEnabled());
    }

    @Test
    public void valueSurvivesRestart() {
        getData().setShowEnabled(true);
        getData().persistNow();
        ShadowLooper.shadowMainLooper().idle();
        AutoChaptersData.resetInstanceForTesting();

        assertTrue(getData().isShowEnabled());
    }

    @Test
    public void eachAccountHasItsOwnValue() {
        AppPrefs prefs = getPrefs();
        AutoChaptersData data = getData();

        prefs.onAccountChanged(FIRST_ACCOUNT);
        data.setShowEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved before the account changes

        prefs.onAccountChanged(SECOND_ACCOUNT);

        // Starts from the default, not the other account's value
        assertFalse(data.isShowEnabled());

        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertTrue(data.isShowEnabled());
    }

    /**
     * Copied to an account that shares another's settings, as the other settings of the player
     */
    @Test
    public void isAccountData() throws Exception {
        java.lang.reflect.Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);

        assertTrue(Arrays.asList((String[]) keys.get(null)).contains(AutoChaptersData.class.getSimpleName()));
    }

    private static void clearSaved() {
        TestAccounts.clearSaved(getPrefs(), AutoChaptersData.class.getSimpleName());
        AutoChaptersData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static AutoChaptersData getData() {
        return AutoChaptersData.instance(RuntimeEnvironment.getApplication());
    }
}
