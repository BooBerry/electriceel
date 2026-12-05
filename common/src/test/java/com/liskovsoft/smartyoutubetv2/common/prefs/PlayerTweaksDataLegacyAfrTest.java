package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The developer option that goes back to the legacy auto frame rate (see LegacyAutoFrameRateController)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerTweaksDataLegacyAfrTest {
    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null); // the anonymous account
        clearSaved();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        clearSaved();
    }

    @Test
    public void offByDefault() {
        assertFalse(getData().isLegacyAfrEnabled());
    }

    @Test
    public void keptAcrossRestarts() {
        getData().setLegacyAfrEnabled(true);
        restart();

        assertTrue(getData().isLegacyAfrEnabled());

        getData().setLegacyAfrEnabled(false);
        restart();

        assertFalse(getData().isLegacyAfrEnabled());
    }

    /**
     * The account's, as the other settings: another account has its own
     */
    @Test
    public void theAccounts() {
        getData().setLegacyAfrEnabled(true);
        getPrefs().onAccountChanged(TestAccounts.FIRST);
        restart();

        try {
            assertFalse(getData().isLegacyAfrEnabled());

            getPrefs().onAccountChanged(null);
            restart();

            assertTrue(getData().isLegacyAfrEnabled());
        } finally {
            getPrefs().onAccountChanged(null);
        }
    }

    private static void restart() {
        ShadowLooper.shadowMainLooper().idle();
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static void clearSaved() {
        TestAccounts.clearSaved(getPrefs(), PlayerTweaksData.LEGACY_AFR_DATA);
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData getData() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }
}
