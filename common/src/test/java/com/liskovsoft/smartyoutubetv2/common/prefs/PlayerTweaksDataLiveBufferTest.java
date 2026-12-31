package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.LiveEdge;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Live stream buffer is Electric Eel's: automatic by default, kept apart from the tweaks SmartTube adds its values to the end of, where it's
 * still "Disable buffer on streams" (no buffer), as it follows. The account's, not synced.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerTweaksDataLiveBufferTest {
    private static final int DISABLE_BUFFER_INDEX = 30;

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
    public void automaticByDefault() {
        assertEquals(LiveEdge.AUTO_BUFFER, getData().getLiveBufferMs());
    }

    /**
     * 15 s saved while it was the default: automatic now
     */
    @Test
    public void theOldDefaultSavedIsTheNewOne() {
        getPrefs().setProfileData(PlayerTweaksData.LIVE_BUFFER_DATA, Helpers.mergeData(15_000));
        PlayerTweaksData.resetInstanceForTesting();

        assertEquals(LiveEdge.AUTO_BUFFER, getData().getLiveBufferMs());
    }

    /**
     * 15 s chosen since: kept
     */
    @Test
    public void fifteenSecondsChosenSinceIsKept() {
        getData().setLiveBufferMs(15_000);
        ShadowLooper.shadowMainLooper().idle(); // saved
        PlayerTweaksData.resetInstanceForTesting();

        assertEquals(15_000, getData().getLiveBufferMs());
    }

    /**
     * 60 s, a choice before: the longest there is
     */
    @Test
    public void sixtySecondsSavedAreThirty() {
        getPrefs().setProfileData(PlayerTweaksData.LIVE_BUFFER_DATA, Helpers.mergeData(60_000, true));
        PlayerTweaksData.resetInstanceForTesting();

        assertEquals(30_000, getData().getLiveBufferMs());
    }

    @Test
    public void keptOverARestart() {
        for (int bufferMs : LiveEdge.BUFFER_CHOICES_MS) {
            getData().setLiveBufferMs(bufferMs);
            ShadowLooper.shadowMainLooper().idle(); // saved

            PlayerTweaksData.resetInstanceForTesting();

            assertEquals(bufferMs, getData().getLiveBufferMs());
        }

        // Back to automatic
        getData().setLiveBufferMs(LiveEdge.AUTO_BUFFER);
        ShadowLooper.shadowMainLooper().idle();
        PlayerTweaksData.resetInstanceForTesting();
        assertEquals(LiveEdge.AUTO_BUFFER, getData().getLiveBufferMs());
    }

    /**
     * Saved before there was a choice: the default all the same, "Disable buffer on streams" on or off
     */
    @Test
    public void theBufferOnStreamsDisabledBeforeIsTheDefault() {
        getPrefs().setProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, tweaksWithBufferDisabled(true));
        PlayerTweaksData.resetInstanceForTesting();

        assertEquals(LiveEdge.AUTO_BUFFER, getData().getLiveBufferMs());
    }

    /**
     * There it follows the buffer: off once anything is saved, as the buffer is the default
     */
    @Test
    public void theBufferOnStreamsDisabledBeforeIsOffOnceSaved() {
        getPrefs().setProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, tweaksWithBufferDisabled(true));
        PlayerTweaksData.resetInstanceForTesting();

        getData().setQuickSkipChaptersEnabled(true); // anything else saved
        ShadowLooper.shadowMainLooper().idle();
        String[] tweaks = Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));

        assertFalse(Helpers.parseBoolean(tweaks, DISABLE_BUFFER_INDEX, true));
    }

    @Test
    public void theBufferOnStreamsNotDisabledBeforeIsTheDefault() {
        getPrefs().setProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, tweaksWithBufferDisabled(false));
        PlayerTweaksData.resetInstanceForTesting();

        assertEquals(LiveEdge.AUTO_BUFFER, getData().getLiveBufferMs());
    }

    /**
     * Once chosen, the choice: not the toggle there
     */
    @Test
    public void aChosenBufferOverTheToggleSavedBefore() {
        getPrefs().setProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, tweaksWithBufferDisabled(true));
        getPrefs().setProfileData(PlayerTweaksData.LIVE_BUFFER_DATA, Helpers.mergeData(10_000));
        PlayerTweaksData.resetInstanceForTesting();

        assertEquals(10_000, getData().getLiveBufferMs());
    }

    /**
     * In the tweaks SmartTube shares, as before: no buffer is "Disable buffer on streams" on, any other off. Their length as it was.
     */
    @Test
    public void stillTheToggleInTheTweaksSmartTubeShares() {
        getData().setLiveBufferMs(0);
        ShadowLooper.shadowMainLooper().idle(); // saved
        String[] tweaks = Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));

        assertTrue(Helpers.parseBoolean(tweaks, DISABLE_BUFFER_INDEX, false));
        // Its last value is SmartTube's 63 (see PlayerTweaksData#restoreData)
        assertEquals(64, tweaks.length);

        getData().setLiveBufferMs(2_000);
        ShadowLooper.shadowMainLooper().idle();
        tweaks = Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));

        assertFalse(Helpers.parseBoolean(tweaks, DISABLE_BUFFER_INDEX, false));
        assertEquals(64, tweaks.length);
    }

    @Test
    public void isAccountData() throws Exception {
        java.lang.reflect.Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);

        assertTrue(Arrays.asList((String[]) keys.get(null)).contains(PlayerTweaksData.LIVE_BUFFER_DATA));
    }

    /**
     * Buffer before playback too (see #getStartBufferMs): the player's own till chosen, saved, the account's
     */
    @Test
    public void theStartBufferIsSaved() throws Exception {
        assertEquals(0, getData().getStartBufferMs());

        try {
            getData().setStartBufferMs(10_000);
            ShadowLooper.shadowMainLooper().idle(); // saved
            PlayerTweaksData.resetInstanceForTesting();

            assertEquals(10_000, getData().getStartBufferMs());
        } finally {
            getData().setStartBufferMs(0);
            ShadowLooper.shadowMainLooper().idle();
        }

        java.lang.reflect.Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);
        assertTrue(Arrays.asList((String[]) keys.get(null)).contains(PlayerTweaksData.START_BUFFER_DATA));
    }

    /**
     * For this device's network, as the other buffers
     */
    @Test
    public void isntSynced() {
        for (SyncedSettings.Field each : SyncedSettings.all()) {
            assertFalse(PlayerTweaksData.LIVE_BUFFER_DATA.equals(each.dataKey));
            assertFalse(PlayerTweaksData.START_BUFFER_DATA.equals(each.dataKey));
            assertFalse(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA.equals(each.dataKey) && each.index == DISABLE_BUFFER_INDEX);
        }
    }

    /**
     * The tweaks as saved before there was a choice: no live buffer saved
     */
    private static String tweaksWithBufferDisabled(boolean disabled) {
        getData().setLiveBufferMs(LiveEdge.NORMAL_LATENCY_BUFFER_MS);
        ShadowLooper.shadowMainLooper().idle(); // saved
        String[] tweaks = Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));
        tweaks[DISABLE_BUFFER_INDEX] = String.valueOf(disabled);
        clearSaved();

        return Helpers.mergeData((Object[]) tweaks);
    }

    private static void clearSaved() {
        AppPrefs prefs = getPrefs();
        TestAccounts.clearSaved(prefs, PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.LIVE_BUFFER_DATA);
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData getData() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }
}
