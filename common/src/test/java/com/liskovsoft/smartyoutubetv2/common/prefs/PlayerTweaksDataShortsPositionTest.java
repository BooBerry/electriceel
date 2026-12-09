package com.liskovsoft.smartyoutubetv2.common.prefs;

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

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Remember position of Shorts is Electric Eel's: off by default (Shorts start from their beginning, as YouTube's), kept apart from the
 * tweaks SmartTube adds its values to the end of, synced as the other settings of the player
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerTweaksDataShortsPositionTest {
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
    public void offByDefault() {
        assertFalse(getData().isRememberPositionOfShortsEnabled());
    }

    @Test
    public void keptOverARestart() {
        getData().setRememberPositionOfShortsEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved

        PlayerTweaksData.resetInstanceForTesting();

        assertTrue(getData().isRememberPositionOfShortsEnabled());
    }

    @Test
    public void notInTheTweaksSmartTubeShares() {
        getData().setRememberPositionOfShortsEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved

        String[] tweaks = Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));

        // Its last value is SmartTube's 63 (see PlayerTweaksData#restoreData)
        assertEquals(64, tweaks.length);
    }

    /**
     * Not the option of the short videos: each its own
     */
    @Test
    public void apartFromTheShortVideosOption() {
        getData().setRememberPositionOfShortVideosEnabled(true);
        assertFalse(getData().isRememberPositionOfShortsEnabled());

        getData().setRememberPositionOfShortVideosEnabled(false);
        getData().setRememberPositionOfShortsEnabled(true);
        assertFalse(getData().isRememberPositionOfShortVideosEnabled());
    }

    @Test
    public void isAccountData() throws Exception {
        java.lang.reflect.Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);

        assertTrue(Arrays.asList((String[]) keys.get(null)).contains(PlayerTweaksData.SHORTS_POSITION_DATA));
    }

    /**
     * Another device's value of the account, synced: applied at once
     */
    @Test
    public void aSyncedValueIsApplied() {
        assertFalse(getData().isRememberPositionOfShortsEnabled()); // read before
        getPrefs().setProfileData(PlayerTweaksData.SHORTS_POSITION_DATA, Helpers.mergeData(true));

        getData().onProfileDataSynced(Collections.singleton(PlayerTweaksData.SHORTS_POSITION_DATA));

        assertTrue(getData().isRememberPositionOfShortsEnabled());
    }

    @Test
    public void isSynced() {
        SyncedSettings.Field field = null;

        for (SyncedSettings.Field each : SyncedSettings.all()) {
            if (PlayerTweaksData.SHORTS_POSITION_DATA.equals(each.dataKey)) {
                field = each;
            }
        }

        assertNotNull(field);
        assertEquals(0, field.index);
        assertEquals(SyncedSettings.Type.BOOL, field.type);
        assertTrue(field.isAccount);
    }

    private static void clearSaved() {
        AppPrefs prefs = getPrefs();
        TestAccounts.clearSaved(prefs, PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.SHORTS_POSITION_DATA);
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData getData() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }
}
