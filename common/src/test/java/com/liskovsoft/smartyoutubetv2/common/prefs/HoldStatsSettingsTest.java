package com.liskovsoft.smartyoutubetv2.common.prefs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.PlayerGeneralSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.PlayerSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Hold for stats (off, OK, play/pause), Electric Eel's: off by default, kept apart from the data SmartTube adds its values to the end
 * of, synced as the other settings of the account, a choice under OK button behavior
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HoldStatsSettingsTest {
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
        assertEquals(PlayerTweaksData.HOLD_STATS_OFF, tweaks().getHoldStatsKey());
    }

    @Test
    public void keptOverARestart() {
        for (int key : new int[] {PlayerTweaksData.HOLD_STATS_PLAY_PAUSE, PlayerTweaksData.HOLD_STATS_OK, PlayerTweaksData.HOLD_STATS_OFF}) {
            tweaks().setHoldStatsKey(key);
            ShadowLooper.shadowMainLooper().idle(); // saved
            PlayerTweaksData.resetInstanceForTesting();

            assertEquals(key, tweaks().getHoldStatsKey());
        }
    }

    /**
     * Off by default, also in a file of before it, whose button stays
     */
    @Test
    public void theFullOverlay() {
        getPrefs().setProfileData(PlayerTweaksData.HOLD_STATS_DATA, String.valueOf(PlayerTweaksData.HOLD_STATS_OK));
        PlayerTweaksData.resetInstanceForTesting();
        assertFalse(tweaks().isFullStatsEnabled());

        tweaks().setFullStatsEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved
        PlayerTweaksData.resetInstanceForTesting();

        assertTrue(tweaks().isFullStatsEnabled());
        assertEquals(PlayerTweaksData.HOLD_STATS_OK, tweaks().getHoldStatsKey());

        int synced = 0;

        for (SyncedSettings.Field each : SyncedSettings.all()) {
            synced += PlayerTweaksData.HOLD_STATS_DATA.equals(each.dataKey) && each.index == 1 ? 1 : 0;
        }

        assertEquals(1, synced);
    }

    @Test
    public void notInTheDataSmartTubeShares() {
        tweaks().setHoldStatsKey(PlayerTweaksData.HOLD_STATS_PLAY_PAUSE);
        ShadowLooper.shadowMainLooper().idle(); // saved

        // Its last value is SmartTube's 63 (see PlayerTweaksData#restoreData)
        assertEquals(64, Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA)).length);
    }

    @Test
    public void isAccountData() throws Exception {
        java.lang.reflect.Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);
        List<String> all = Arrays.asList((String[]) keys.get(null));

        assertTrue(all.contains(PlayerTweaksData.HOLD_STATS_DATA));
    }

    /**
     * Another device's value of the account, synced: applied at once
     */
    @Test
    public void aSyncedValueIsApplied() {
        assertEquals(PlayerTweaksData.HOLD_STATS_OFF, tweaks().getHoldStatsKey()); // read before

        getPrefs().setProfileData(PlayerTweaksData.HOLD_STATS_DATA, Helpers.mergeData(PlayerTweaksData.HOLD_STATS_PLAY_PAUSE));
        tweaks().onProfileDataSynced(Collections.singleton(PlayerTweaksData.HOLD_STATS_DATA));

        assertEquals(PlayerTweaksData.HOLD_STATS_PLAY_PAUSE, tweaks().getHoldStatsKey());
    }

    @Test
    public void isSynced() {
        SyncedSettings.Field field = null;

        for (SyncedSettings.Field each : SyncedSettings.all()) {
            if (field == null && PlayerTweaksData.HOLD_STATS_DATA.equals(each.dataKey)) {
                field = each;
            }
        }

        assertNotNull(field);
        assertEquals("tweaks.holdStats", field.key);
        assertEquals(0, field.index);
        assertEquals(SyncedSettings.Type.INT, field.type);
        assertTrue(field.isAccount);
    }

    /**
     * Go back on resume too
     */
    @Test
    public void resumeBackIsSynced() {
        TestAccounts.clearSaved(getPrefs(), PlayerTweaksData.RESUME_BACK_DATA);
        PlayerTweaksData.resetInstanceForTesting();

        try {
            assertEquals(0, tweaks().getResumeBackMs());
            getPrefs().setProfileData(PlayerTweaksData.RESUME_BACK_DATA, Helpers.mergeData(PlayerTweaksData.RESUME_BACK_BY_TIME));
            tweaks().onProfileDataSynced(Collections.singleton(PlayerTweaksData.RESUME_BACK_DATA));
            assertEquals(PlayerTweaksData.RESUME_BACK_BY_TIME, tweaks().getResumeBackMs());

            SyncedSettings.Field field = null;

            for (SyncedSettings.Field each : SyncedSettings.all()) {
                if (PlayerTweaksData.RESUME_BACK_DATA.equals(each.dataKey)) {
                    field = each;
                }
            }

            assertNotNull(field);
            assertEquals(SyncedSettings.Type.INT, field.type);
            assertTrue(field.isAccount);
        } finally {
            TestAccounts.clearSaved(getPrefs(), PlayerTweaksData.RESUME_BACK_DATA);
        }
    }

    /**
     * The new default buttons of the second field wait while it isn't saved
     */
    @Test
    public void newButtonsOfTheSecondFieldWait() {
        long both = 1L << 40 | 1L << 29;
        assertEquals(both, PlayerTweaksData.getNewButtons(both, 0, false));
        assertEquals(1L << 29, PlayerTweaksData.getNewButtons(both, 0, true));
        assertEquals(1L << 40, PlayerTweaksData.getNewButtons(both, 1L << 29, false));
    }

    /**
     * In a panel of the player's general settings of their own, no longer among the buttons
     */
    @Test
    public void aPanelOfItsOwn_offOKPlayPause() {
        List<OptionCategory> buttons = new ArrayList<>();
        PlayerSettingsPresenter.instance(context()).appendButtonsRows(buttons::add);

        for (OptionCategory each : buttons) {
            assertFalse(each.title != null && context().getString(R.string.hold_stats).contentEquals(each.title));
        }

        List<OptionCategory> rows = null;

        for (SettingsItem item : PlayerGeneralSettingsPresenter.instance(context()).getItems(context())) {
            if (context().getString(R.string.settings_stats_overlay).equals(item.title)) {
                rows = SettingsPanel.collect(item.getPanel());
            }
        }

        assertEquals(2, rows.size()); // and the full overlay
        int hold = 0;
        assertEquals("Hold for stats", rows.get(hold).title.toString());
        assertNull(rows.get(hold).options.get(0).getDescription());
        assertNotNull(rows.get(hold).options.get(1).getDescription());

        List<OptionItem> options = rows.get(hold).options;
        assertEquals(3, options.size());
        assertTrue(options.get(0).isSelected()); // off

        options.get(2).onSelect(true);
        assertEquals(PlayerTweaksData.HOLD_STATS_PLAY_PAUSE, tweaks().getHoldStatsKey());
        options.get(1).onSelect(true);
        assertEquals(PlayerTweaksData.HOLD_STATS_OK, tweaks().getHoldStatsKey());
        options.get(0).onSelect(true);
        assertEquals(PlayerTweaksData.HOLD_STATS_OFF, tweaks().getHoldStatsKey());
    }

    private static void clearSaved() {
        AppPrefs prefs = getPrefs();
        TestAccounts.clearSaved(prefs, PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.HOLD_STATS_DATA);
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static Context context() {
        return RuntimeEnvironment.getApplication();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(context());
    }

    private static PlayerTweaksData tweaks() {
        return PlayerTweaksData.instance(context());
    }
}
