package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.text.TextUtils;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * OkHttp is everyone's network engine till another is picked: the installs from before too, whose saved engine was the default of its
 * time (Cronet, or the device's own) or a pick, with no telling which.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerTweaksDataEngineTest {
    /**
     * Where the engine was saved, and is for SmartTube
     */
    private static final int ENGINE_INDEX = 26;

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

    @Test
    public void okHttpForANewUser() {
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, getData().getPlayerDataSource());
        // Only the default: nothing to save
        assertTrue(TextUtils.isEmpty(getPrefs().getProfileData(PlayerTweaksData.PLAYER_ENGINE_DATA)));
    }

    @Test
    public void okHttpForAnInstallFromBefore() {
        for (int engine : new int[] {PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT, PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET}) {
            String[] values = new String[ENGINE_INDEX + 1];
            values[ENGINE_INDEX] = String.valueOf(engine);
            getPrefs().setProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, Helpers.mergeData((Object[]) values));
            restart();

            assertEquals("Engine " + engine, PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, getData().getPlayerDataSource());
        }
    }

    @Test
    public void theOnePickedIsKept_andSavedForSmartTubeToo() {
        getData().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET);
        restart();

        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET, getData().getPlayerDataSource());
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET, Helpers.parseInt(
                Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA)), ENGINE_INDEX, -1));
    }

    private static void restart() {
        ShadowLooper.shadowMainLooper().idle();
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static void clearSaved() {
        TestAccounts.clearSaved(getPrefs(), PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
        TestAccounts.clearSaved(getPrefs(), PlayerTweaksData.PLAYER_ENGINE_DATA);
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData getData() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }
}
