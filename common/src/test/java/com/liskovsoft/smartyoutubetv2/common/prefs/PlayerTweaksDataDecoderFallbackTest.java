package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.CustomOverridesRenderersFactory;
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
 * Trying the next decoder when one can't start is Electric Eel's: off by default, kept apart from the tweaks SmartTube adds its values
 * to the end of, and given to the player's renderers (see CustomOverridesRenderersFactory)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerTweaksDataDecoderFallbackTest {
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
    public void offByDefault() throws Exception {
        assertFalse(getData().isDecoderFallbackEnabled());
        assertFalse(isFallbackOn(new CustomOverridesRenderersFactory(RuntimeEnvironment.getApplication())));
    }

    @Test
    public void givenToTheRenderers() throws Exception {
        getData().setDecoderFallbackEnabled(true);

        assertTrue(isFallbackOn(new CustomOverridesRenderersFactory(RuntimeEnvironment.getApplication())));
    }

    @Test
    public void keptOverARestart() {
        getData().setDecoderFallbackEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved

        PlayerTweaksData.resetInstanceForTesting();

        assertTrue(getData().isDecoderFallbackEnabled());
    }

    @Test
    public void notInTheTweaksSmartTubeShares() {
        getData().setDecoderFallbackEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved

        String[] tweaks = Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));

        // Its last value is SmartTube's 63 (see PlayerTweaksData#restoreData)
        assertEquals(64, tweaks.length);
    }

    @Test
    public void isAccountData() throws Exception {
        Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);

        assertTrue(Arrays.asList((String[]) keys.get(null)).contains(PlayerTweaksData.DECODER_FALLBACK_DATA));
    }

    private static boolean isFallbackOn(DefaultRenderersFactory factory) throws Exception {
        Field field = DefaultRenderersFactory.class.getDeclaredField("enableDecoderFallback");
        field.setAccessible(true);
        return field.getBoolean(factory);
    }

    private static void clearSaved() {
        AppPrefs prefs = getPrefs();
        TestAccounts.clearSaved(prefs, PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.DECODER_FALLBACK_DATA);
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData getData() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }
}
