package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoAudio;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The Automatic audio format's settings, and the Audio button
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerDataAutoAudioTest {
    @Before
    @After
    public void clear() {
        TestAccounts.clearSaved(getPrefs(), PlayerData.AUTO_AUDIO_DATA);
        TestAccounts.clearSaved(getPrefs(), PlayerTweaksData.AUDIO_BUTTON_DATA);
        restart();
    }

    @Test
    public void saved() {
        assertSettings(AutoAudio.ORDER_OPUS_AAC, AutoAudio.VARIANT_NONE, false);

        change();
        restart();

        assertSettings(AutoAudio.ORDER_AAC_OPUS, AutoAudio.VARIANT_STABLE_VOLUME, true);
    }

    /**
     * The other ones stay as saved
     */
    @Test
    public void changedWhileUnreadable() {
        change();
        String data = getPrefs().getProfileData(PlayerData.AUTO_AUDIO_DATA);
        TestAccounts.makeUnreadable(getPrefs(), PlayerData.AUTO_AUDIO_DATA);
        restart();

        getData().setAudioVariant(AutoAudio.VARIANT_VOICE_BOOST);
        getPrefs().persistPendingData();
        TestAccounts.assertNotSaved(getPrefs(), PlayerData.AUTO_AUDIO_DATA);

        TestAccounts.makeReadable(getPrefs(), PlayerData.AUTO_AUDIO_DATA, data);
        getPrefs().persistPendingData();
        restart();

        assertSettings(AutoAudio.ORDER_AAC_OPUS, AutoAudio.VARIANT_VOICE_BOOST, true);
    }

    @Test
    public void theAudioButton_isOffByDefaultAndKept() {
        assertFalse(isButtonOn());
        String others = getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA);

        getTweaks().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_AUDIO);
        restartTweaks();
        assertTrue(isButtonOn());
        assertEquals("upstream's are left alone", others == null || others.isEmpty() ? (int) (PlayerTweaksData.PLAYER_BUTTON_DEFAULT >>> 32)
                : Integer.parseInt(others), Integer.parseInt(getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA)));

        // Others changed
        getTweaks().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        getTweaks().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        restartTweaks();
        assertTrue(isButtonOn());

        getTweaks().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_AUDIO);
        restartTweaks();
        assertFalse(isButtonOn());

        getTweaks().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_AUDIO);
        getTweaks().setPlayerButtonsDefault();
        restartTweaks();
        assertFalse(isButtonOn());
    }

    @Test
    public void theAudioButton_unreadable() {
        getTweaks().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_AUDIO);
        restartTweaks();
        String data = getPrefs().getProfileData(PlayerTweaksData.AUDIO_BUTTON_DATA);
        TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.AUDIO_BUTTON_DATA);
        PlayerTweaksData.resetInstanceForTesting();

        getTweaks().setLongSpeedListEnabled(!getTweaks().isLongSpeedListEnabled());
        ShadowLooper.shadowMainLooper().idle();
        TestAccounts.assertNotSaved(getPrefs(), PlayerTweaksData.AUDIO_BUTTON_DATA);

        TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.AUDIO_BUTTON_DATA, data);
        assertTrue(isButtonOn());
    }

    private static void change() {
        getData().setAudioCodecOrder(AutoAudio.ORDER_AAC_OPUS);
        getData().setAudioVariant(AutoAudio.VARIANT_STABLE_VOLUME);
        getData().setSurroundSoundEnabled(true);
    }

    private static void assertSettings(int order, int variant, boolean isSurround) {
        assertEquals(order, getData().getAudioCodecOrder());
        assertEquals(variant, getData().getAudioVariant());
        assertEquals(isSurround, getData().isSurroundSoundEnabled());
    }

    private static boolean isButtonOn() {
        return getTweaks().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_AUDIO);
    }

    private static void restart() {
        getData().onProfileChanged();
        restartTweaks();
    }

    private static void restartTweaks() {
        ShadowLooper.shadowMainLooper().idle();
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData getTweaks() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }
}
