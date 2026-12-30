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

import java.lang.reflect.Field;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Keep audio alive is Electric Eel's: off by default, and kept apart from the tweaks SmartTube adds its values to the end of
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerTweaksDataKeepAudioAliveTest {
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
        assertFalse(getData().isKeepAudioAliveEnabled());
    }

    @Test
    public void keptOverARestart() {
        getData().setKeepAudioAliveEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved

        PlayerTweaksData.resetInstanceForTesting();

        assertTrue(getData().isKeepAudioAliveEnabled());
    }

    @Test
    public void notInTheTweaksSmartTubeShares() {
        getData().setKeepAudioAliveEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved

        String[] tweaks = Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));

        // Its last value is SmartTube's 63 (see PlayerTweaksData#restoreData)
        assertEquals(64, tweaks.length);
    }

    /**
     * A SmartTube backup restored has values of its own past Electric Eel's: none of them turns it on
     */
    @Test
    public void aSmartTubeBackupDoesntTurnItOn() {
        String[] tweaks = new String[80];
        Arrays.fill(tweaks, "true");
        getPrefs().setProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, Helpers.mergeData((Object[]) tweaks));

        PlayerTweaksData.resetInstanceForTesting();

        assertFalse(getData().isKeepAudioAliveEnabled());
    }

    /**
     * AKA-05: a setting just changed, its save still waiting: kept with the same account told again, and saved to the account left, not
     * the next one. It was dropped for an account with a name.
     */
    @Test
    public void aChangeNotSavedYetIsKeptWithItsAccount() {
        getPrefs().onAccountChanged(account("SaverA"));
        getData().setKeepAudioAliveEnabled(true);

        getPrefs().onAccountChanged(account("SaverA"));

        assertTrue(getData().isKeepAudioAliveEnabled());

        getData().setKeepAudioAliveEnabled(false);
        ShadowLooper.shadowMainLooper().idle(); // saved
        getData().setKeepAudioAliveEnabled(true);
        getPrefs().onAccountChanged(account("SaverB"));

        assertFalse(getData().isKeepAudioAliveEnabled());

        getPrefs().onAccountChanged(account("SaverA"));

        assertTrue(getData().isKeepAudioAliveEnabled());
        getData().setKeepAudioAliveEnabled(false);
        ShadowLooper.shadowMainLooper().idle();
    }

    private static com.liskovsoft.mediaserviceinterfaces.oauth.Account account(String name) {
        Class<?> type = com.liskovsoft.mediaserviceinterfaces.oauth.Account.class;

        return (com.liskovsoft.mediaserviceinterfaces.oauth.Account) java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[]{type}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getName":
                        case "getProfileName":
                        case "toString":
                            return name;
                        case "getId":
                        case "hashCode":
                            return name.hashCode();
                        case "equals":
                            return proxy == args[0];
                        default:
                            return method.getReturnType() == boolean.class ? (Object) !method.getName().equals("isEmpty") : null;
                    }
                });
    }

    /**
     * Copied to an account that shares another's settings, as the other settings of the player
     */
    @Test
    public void isAccountData() throws Exception {
        Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);

        assertTrue(Arrays.asList((String[]) keys.get(null)).contains(PlayerTweaksData.KEEP_AUDIO_ALIVE_DATA));
    }

    private static void clearSaved() {
        AppPrefs prefs = getPrefs();
        TestAccounts.clearSaved(prefs, PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.KEEP_AUDIO_ALIVE_DATA);
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData getData() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }
}
