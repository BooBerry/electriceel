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
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The fork's settings with a file of their own (see SettingsRecord), there but not to be read at the start: another setting saved
 * doesn't save their defaults over them, they're used once they can be read, and what's changed meanwhile is kept
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SettingsRecordTest {
    private interface Setter {
        void set(Object value);
    }

    private interface Getter {
        Object get();
    }

    private static final class Setting {
        final String key;
        final Object value;
        final Object other;
        final Setter setter;
        final Getter getter;

        /**
         * @param value not the default
         * @param other what it's changed to
         */
        @SuppressWarnings("unchecked")
        <T> Setting(String key, T value, T other, java.util.function.Consumer<T> setter, Getter getter) {
            this.key = key;
            this.value = value;
            this.other = other;
            this.setter = newValue -> setter.accept((T) newValue);
            this.getter = getter;
        }
    }

    private final List<Setting> mTweaks = Arrays.asList(
            new Setting(PlayerTweaksData.KEEP_AUDIO_ALIVE_DATA, true, false, v -> tweaks().setKeepAudioAliveEnabled(v),
                    () -> tweaks().isKeepAudioAliveEnabled()),
            new Setting(PlayerTweaksData.DECODER_FALLBACK_DATA, true, false, v -> tweaks().setDecoderFallbackEnabled(v),
                    () -> tweaks().isDecoderFallbackEnabled()),
            new Setting(PlayerTweaksData.SHORTS_POSITION_DATA, true, false, v -> tweaks().setRememberPositionOfShortsEnabled(v),
                    () -> tweaks().isRememberPositionOfShortsEnabled()),
            new Setting(PlayerTweaksData.PLAYER_BADGES_DATA, false, true, v -> tweaks().setPlayerBadgesEnabled(v),
                    () -> tweaks().isPlayerBadgesEnabled()),
            new Setting(PlayerTweaksData.HOLD_STATS_DATA, 2, 1, v -> tweaks().setHoldStatsKey(v), () -> tweaks().getHoldStatsKey()),
            new Setting(PlayerTweaksData.SEEKBAR_FOCUS_DATA, PlayerTweaksData.CONTROLS_FOCUS_LAST, PlayerTweaksData.CONTROLS_FOCUS_SEEKBAR,
                    v -> tweaks().setControlsFocus(v), () -> tweaks().getControlsFocus()),
            new Setting(PlayerTweaksData.LIVE_BUFFER_DATA, 30_000, 15_000, v -> tweaks().setLiveBufferMs(v),
                    () -> tweaks().getLiveBufferMs()),
            new Setting(PlayerTweaksData.START_BUFFER_DATA, 10_000, 5_000, v -> tweaks().setStartBufferMs(v),
                    () -> tweaks().getStartBufferMs()),
            new Setting(PlayerTweaksData.NOT_TUNNELED_DATA, false, true, v -> tweaks().setTunneled(2, v), () -> tweaks().isTunneled(2)),
            new Setting(PlayerTweaksData.RESUME_BACK_DATA, PlayerTweaksData.RESUME_BACK_BY_TIME, 5_000, v -> tweaks().setResumeBackMs(v),
                    () -> tweaks().getResumeBackMs()),
            new Setting(PlayerTweaksData.PLAYER_ENGINE_DATA, PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET,
                    PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT, v -> tweaks().setPlayerDataSource(v),
                    () -> tweaks().getPlayerDataSource()));

    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null);
        clearSaved();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        clearSaved();
    }

    @Test
    public void anotherSettingSaved_kept() {
        for (Setting setting : mTweaks) {
            for (boolean isReadableBefore : new boolean[] {true, false}) {
                String data = startUnreadable(setting);

                if (!isReadableBefore) {
                    saveAnother();
                    TestAccounts.assertNotSaved(getPrefs(), setting.key);
                }

                TestAccounts.makeReadable(getPrefs(), setting.key, data);

                if (isReadableBefore) {
                    saveAnother();
                }

                restart();
                assertEquals(setting.key, setting.value, setting.getter.get());
                assertEquals(data, getPrefs().getProfileData(setting.key));
            }
        }
    }

    /**
     * No save, no restart
     */
    @Test
    public void usedOnceReadable() {
        for (Setting setting : mTweaks) {
            String data = startUnreadable(setting);
            assertTrue(setting.key, !setting.value.equals(setting.getter.get()));
            TestAccounts.makeReadable(getPrefs(), setting.key, data);
            assertEquals(setting.key, setting.value, setting.getter.get());
        }
    }

    /**
     * Kept over a sync and the account picked again, saved once it can be
     */
    @Test
    public void changedMeanwhile_kept() {
        for (Setting setting : mTweaks) {
            String data = startUnreadable(setting);
            setting.setter.set(setting.other);
            ShadowLooper.shadowMainLooper().idle();
            TestAccounts.assertNotSaved(getPrefs(), setting.key);
            tweaks().onProfileDataSynced(Collections.singleton(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));
            getPrefs().onAccountChanged(null);
            assertEquals(setting.key, setting.other, setting.getter.get());

            TestAccounts.makeReadable(getPrefs(), setting.key, data);
            assertEquals(setting.key, setting.other, setting.getter.get());
            getPrefs().persistPendingData();
            restart();
            assertEquals(setting.key, setting.other, setting.getter.get());
        }
    }

    @Test
    public void changedMeanwhile_notAnotherAccounts() {
        for (Setting setting : mTweaks) {
            Object byDefault = setting.getter.get();
            String data = startUnreadable(setting);
            setting.setter.set(setting.value);
            getPrefs().onAccountChanged(TestAccounts.FIRST);
            assertEquals(setting.key, byDefault, setting.getter.get());
            saveAnother();
            TestAccounts.makeReadable(getPrefs(), setting.key, data);
            getPrefs().onAccountChanged(null);
            assertEquals(setting.key, setting.value, setting.getter.get());
            clearSaved();
        }
    }

    /**
     * The chat's and the comments' sides, in one file: one changed keeps the other
     */
    @Test
    public void playerPlaces() {
        tweaks().setChatPlacedLeft(false);
        tweaks().setCommentsPlacedLeft(false);
        restart();
        String both = getPrefs().getProfileData(PlayerTweaksData.PLAYER_PLACES_DATA);
        assertEquals(Helpers.mergeData(true, true), both);
        TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_PLACES_DATA);
        PlayerTweaksData.resetInstanceForTesting();

        tweaks().setChatPlacedLeft(true);
        ShadowLooper.shadowMainLooper().idle();
        TestAccounts.assertNotSaved(getPrefs(), PlayerTweaksData.PLAYER_PLACES_DATA);
        TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_PLACES_DATA, both);
        saveAnother();

        assertEquals(Helpers.mergeData(false, true), getPrefs().getProfileData(PlayerTweaksData.PLAYER_PLACES_DATA));
    }

    /**
     * YouTube's badges and HDR, in one file
     */
    @Test
    public void cardBadges() {
        String key = MainUIData.CARD_BADGES_DATA;
        String data = Helpers.mergeData(false, true);

        for (boolean isChanged : new boolean[] {false, true}) {
            for (boolean isReadableBefore : new boolean[] {true, false}) {
                TestAccounts.clearSaved(getPrefs(), key);
                TestAccounts.makeUnreadable(getPrefs(), key);
                MainUIData.resetInstanceForTesting();
                assertTrue(ui().isCardBadgesEnabled()); // the default

                if (isChanged) {
                    ui().setCardHdrBadgeEnabled(false);
                    ShadowLooper.shadowMainLooper().idle();
                    ui().onProfileDataSynced(Collections.singleton(MainUIData.MAIN_UI_DATA));
                    getPrefs().onAccountChanged(null);
                }

                if (isReadableBefore) {
                    TestAccounts.makeReadable(getPrefs(), key, data);
                    assertEquals(false, ui().isCardBadgesEnabled());
                }

                ui().setCardTextAutoScrollEnabled(!ui().isCardTextAutoScrollEnabled());
                ShadowLooper.shadowMainLooper().idle();

                if (!isReadableBefore) {
                    TestAccounts.assertNotSaved(getPrefs(), key);
                    TestAccounts.makeReadable(getPrefs(), key, data);
                    getPrefs().persistPendingData();
                }

                MainUIData.resetInstanceForTesting();
                assertEquals(false, ui().isCardBadgesEnabled());
                assertEquals(!isChanged, ui().isCardHdrBadgeEnabled());
            }
        }
    }

    /**
     * The AFR's two files, two settings each: one changed keeps the other
     */
    @Test
    public void afr() {
        PlayerData data = PlayerData.instance(RuntimeEnvironment.getApplication());

        try {
            for (boolean isReadableBefore : new boolean[] {true, false}) {
                for (String key : new String[] {PlayerData.AFR_KEEP_MODE_DATA, PlayerData.AFR_SKIP_RATES_DATA}) {
                    TestAccounts.clearSaved(getPrefs(), key);
                }

                data.onProfileChanged();
                assertTrue(data.getAfrSkipFrameRates().isEmpty() && data.getAfrSkipRefreshRates().isEmpty());
                data.setAfrKeepModeEnabled(true);
                data.setAfrSkipFrameRate(48_000, true);
                data.setAfrSkipFrameRate(25_000, true);
                String keepMode = getPrefs().getProfileData(PlayerData.AFR_KEEP_MODE_DATA);
                String skipRates = getPrefs().getProfileData(PlayerData.AFR_SKIP_RATES_DATA);
                TestAccounts.makeUnreadable(getPrefs(), PlayerData.AFR_KEEP_MODE_DATA);
                TestAccounts.makeUnreadable(getPrefs(), PlayerData.AFR_SKIP_RATES_DATA);
                data.onProfileChanged();
                assertEquals(false, data.isAfrKeepModeEnabled());

                if (isReadableBefore) {
                    TestAccounts.makeReadable(getPrefs(), PlayerData.AFR_KEEP_MODE_DATA, keepMode);
                    TestAccounts.makeReadable(getPrefs(), PlayerData.AFR_SKIP_RATES_DATA, skipRates);
                }

                data.setAfrKeepModeMinRate(48);
                data.setAfrSkipRefreshRate(24_000, true);

                if (!isReadableBefore) {
                    TestAccounts.assertNotSaved(getPrefs(), PlayerData.AFR_KEEP_MODE_DATA);
                    TestAccounts.assertNotSaved(getPrefs(), PlayerData.AFR_SKIP_RATES_DATA);
                    getPrefs().onAccountChanged(null);
                    TestAccounts.makeReadable(getPrefs(), PlayerData.AFR_KEEP_MODE_DATA, keepMode);
                    TestAccounts.makeReadable(getPrefs(), PlayerData.AFR_SKIP_RATES_DATA, skipRates);
                    getPrefs().persistPendingData();
                }

                data.onProfileChanged(); // as saved
                assertEquals(true, data.isAfrKeepModeEnabled());
                assertEquals(48, data.getAfrKeepModeMinRate());
                assertEquals(Arrays.asList(48_000, 25_000), data.getAfrSkipFrameRates());
                assertEquals(Collections.singletonList(24_000), data.getAfrSkipRefreshRates());
            }
        } finally {
            TestAccounts.clearSaved(getPrefs(), PlayerData.AFR_KEEP_MODE_DATA);
            TestAccounts.clearSaved(getPrefs(), PlayerData.AFR_SKIP_RATES_DATA);
            data.onProfileChanged();
        }
    }

    /**
     * A rate added to a list and one taken from it while it can't be read: the others of the list stay skipped
     */
    @Test
    public void afrSkippedRates_oneChanged() {
        PlayerData data = PlayerData.instance(RuntimeEnvironment.getApplication());
        String key = PlayerData.AFR_SKIP_RATES_DATA;

        try {
            for (int i = 0; i < 3; i++) {
                TestAccounts.clearSaved(getPrefs(), key);
                data.onProfileChanged();
                data.setAfrSkipFrameRate(48_000, true);
                data.setAfrSkipFrameRate(25_000, true);
                data.setAfrSkipRefreshRate(59_939, true);
                data.setAfrSkipRefreshRate(50_000, true);
                String saved = getPrefs().getProfileData(key);
                TestAccounts.makeUnreadable(getPrefs(), key);
                data.onProfileChanged();

                data.setAfrSkipFrameRate(30_000, true);
                data.setAfrSkipFrameRate(24_000, true);
                data.setAfrSkipFrameRate(24_000, false);
                data.setAfrSkipFrameRate(25_000, true);
                data.setAfrSkipFrameRate(25_000, false);
                data.setAfrSkipRefreshRate(24_000, true);
                data.setAfrSkipRefreshRate(59_940, false); // the same as the one saved
                assertEquals(Collections.singletonList(30_000), data.getAfrSkipFrameRates());

                if (i == 1) {
                    data.onProfileDataSynced(Collections.singleton(PlayerData.VIDEO_PLAYER_DATA));
                    getPrefs().onAccountChanged(null);
                } else if (i == 2) {
                    getPrefs().onAccountChanged(TestAccounts.FIRST);
                    assertTrue(data.getAfrSkipFrameRates().isEmpty());
                }

                TestAccounts.assertNotSaved(getPrefs(), key);
                TestAccounts.makeReadable(getPrefs(), key, saved);
                getPrefs().persistPendingData();

                if (i == 2) {
                    getPrefs().onAccountChanged(null);
                }

                data.onProfileChanged(); // as saved
                assertEquals(i < 2 ? Arrays.asList(48_000, 30_000) : Arrays.asList(48_000, 25_000), data.getAfrSkipFrameRates());
                assertEquals(i < 2 ? Arrays.asList(50_000, 24_000) : Arrays.asList(59_939, 50_000), data.getAfrSkipRefreshRates());
            }
        } finally {
            getPrefs().onAccountChanged(null);
            TestAccounts.clearSaved(getPrefs(), key);
            data.onProfileChanged();
        }
    }

    /**
     * Saved as its value, the app started again with its file not to be read
     *
     * @return its data
     */
    private static String startUnreadable(Setting setting) {
        TestAccounts.clearSaved(getPrefs(), setting.key);
        PlayerTweaksData.resetInstanceForTesting();
        setting.setter.set(setting.value);
        restart();
        String data = getPrefs().getProfileData(setting.key);
        TestAccounts.makeUnreadable(getPrefs(), setting.key);
        PlayerTweaksData.resetInstanceForTesting();
        return data;
    }

    private static void saveAnother() {
        tweaks().setLongSpeedListEnabled(!tweaks().isLongSpeedListEnabled());
        ShadowLooper.shadowMainLooper().idle();
    }

    private static void restart() {
        ShadowLooper.shadowMainLooper().idle();
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static void clearSaved() {
        for (String key : AppPrefs.getProfileKeys()) {
            if (key.startsWith("player_") || key.startsWith("card_badges")) {
                TestAccounts.clearSaved(getPrefs(), key);
            }
        }

        for (String key : new String[] {PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, PlayerTweaksData.KEEP_AUDIO_ALIVE_DATA,
                PlayerTweaksData.DECODER_FALLBACK_DATA, PlayerTweaksData.SHORTS_POSITION_DATA, PlayerTweaksData.HOLD_STATS_DATA,
                PlayerTweaksData.SEEKBAR_FOCUS_DATA, PlayerTweaksData.LIVE_BUFFER_DATA, PlayerTweaksData.START_BUFFER_DATA,
                PlayerTweaksData.RESUME_BACK_DATA, PlayerTweaksData.NOT_TUNNELED_DATA,
                PlayerTweaksData.LIVE_BUTTON_DATA, MainUIData.MAIN_UI_DATA}) {
            TestAccounts.clearSaved(getPrefs(), key);
        }

        PlayerTweaksData.resetInstanceForTesting();
        MainUIData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData tweaks() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }

    private static MainUIData ui() {
        return MainUIData.instance(RuntimeEnvironment.getApplication());
    }
}
