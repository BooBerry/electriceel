package com.liskovsoft.smartyoutubetv2.common.prefs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.PlayerSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.SkinTraits;
import com.liskovsoft.smartyoutubetv2.common.misc.Skins;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The modern player's controls open on the seekbar, Electric Eel's: off by default, kept apart from the data SmartTube adds its values
 * to the end of, synced as the other settings of the account, a switch in Seek options only with the modern player
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SeekbarFocusSettingsTest {
    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null); // the anonymous account
        clearSaved();
    }

    @After
    public void tearDown() {
        Skins.setProvider(null);
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        clearSaved();
    }

    @Test
    public void offByDefault() {
        assertFalse(tweaks().isSeekbarFocusEnabled());
    }

    @Test
    public void keptOverARestart_apartFromTheBadges() {
        tweaks().setSeekbarFocusEnabled(true);
        tweaks().setPlayerBadgesEnabled(false);
        ShadowLooper.shadowMainLooper().idle(); // saved
        PlayerTweaksData.resetInstanceForTesting();

        assertTrue(tweaks().isSeekbarFocusEnabled());
        assertFalse(tweaks().isPlayerBadgesEnabled());

        tweaks().setSeekbarFocusEnabled(false);
        tweaks().setPlayerBadgesEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved
        PlayerTweaksData.resetInstanceForTesting();

        assertFalse(tweaks().isSeekbarFocusEnabled());
        assertTrue(tweaks().isPlayerBadgesEnabled());
    }

    @Test
    public void notInTheDataSmartTubeShares() {
        tweaks().setSeekbarFocusEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved

        // Its last value is SmartTube's 63 (see PlayerTweaksData#restoreData)
        assertEquals(64, Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA)).length);
    }

    @Test
    public void isAccountData() throws Exception {
        java.lang.reflect.Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);
        List<String> all = Arrays.asList((String[]) keys.get(null));

        assertTrue(all.contains(PlayerTweaksData.SEEKBAR_FOCUS_DATA));
    }

    /**
     * Another device's value of the account, synced: applied at once
     */
    @Test
    public void aSyncedValueIsApplied() {
        assertFalse(tweaks().isSeekbarFocusEnabled()); // read before

        getPrefs().setProfileData(PlayerTweaksData.SEEKBAR_FOCUS_DATA, Helpers.mergeData(true));
        tweaks().onProfileDataSynced(Collections.singleton(PlayerTweaksData.SEEKBAR_FOCUS_DATA));

        assertTrue(tweaks().isSeekbarFocusEnabled());
    }

    @Test
    public void isSynced() {
        SyncedSettings.Field field = null;

        for (SyncedSettings.Field each : SyncedSettings.all()) {
            if (field == null && PlayerTweaksData.SEEKBAR_FOCUS_DATA.equals(each.dataKey)) {
                field = each;
            }
        }

        assertNotNull(field);
        assertEquals("tweaks.seekbarFocus", field.key);
        assertEquals(0, field.index);
        assertEquals(SyncedSettings.Type.BOOL, field.type);
        assertTrue(field.isAccount);
    }

    @Test
    public void seekOptions_aChoiceWithTheModernPlayer() {
        skin(true);

        OptionCategory category = category(buttonRows());

        assertNotNull(category);
        assertEquals(OptionCategory.TYPE_RADIO_LIST, category.type);
        assertEquals(3, category.options.size());
        assertTrue(category.options.get(0).isSelected()); // play/pause
        category.options.get(1).onSelect(true);
        assertTrue(tweaks().isSeekbarFocusEnabled());
        category.options.get(2).onSelect(true);
        assertEquals(PlayerTweaksData.CONTROLS_FOCUS_LAST, tweaks().getControlsFocus());
        assertFalse(tweaks().isSeekbarFocusEnabled());
        category.options.get(0).onSelect(true);
        assertEquals(PlayerTweaksData.CONTROLS_FOCUS_PLAY_PAUSE, tweaks().getControlsFocus());
    }

    @Test
    public void seekOptions_noChoiceWithTheClassicPlayer() {
        skin(false);

        assertNull(category(buttonRows()));
    }

    @Test
    public void seekOptions_onShownOn() {
        skin(true);
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);

        assertTrue(category(buttonRows()).options.get(2).isSelected());
    }

    /**
     * The switch before the choices: on is the seekbar, off play/pause
     */
    @Test
    public void theSwitchBeforeIsKept() {
        getPrefs().setProfileData(PlayerTweaksData.SEEKBAR_FOCUS_DATA, Helpers.mergeData(true));
        PlayerTweaksData.resetInstanceForTesting();
        assertEquals(PlayerTweaksData.CONTROLS_FOCUS_SEEKBAR, tweaks().getControlsFocus());

        getPrefs().setProfileData(PlayerTweaksData.SEEKBAR_FOCUS_DATA, Helpers.mergeData(false));
        PlayerTweaksData.resetInstanceForTesting();
        assertEquals(PlayerTweaksData.CONTROLS_FOCUS_PLAY_PAUSE, tweaks().getControlsFocus());
    }

    @Test
    public void theLastFocusedIsKeptOverARestart() {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        ShadowLooper.shadowMainLooper().idle(); // saved
        PlayerTweaksData.resetInstanceForTesting();

        assertEquals(PlayerTweaksData.CONTROLS_FOCUS_LAST, tweaks().getControlsFocus());
    }

    /**
     * The applied skin has the modern player or not
     */
    private static void skin(boolean modernPlayer) {
        SkinTraits traits = (SkinTraits) Proxy.newProxyInstance(SkinTraits.class.getClassLoader(), new Class<?>[] {SkinTraits.class},
                (proxy, method, args) -> method.getName().equals("hasModernPlayer") ? modernPlayer
                        : method.getReturnType() == boolean.class ? false : null);
        Skins.setProvider((Skins.Provider) Proxy.newProxyInstance(Skins.Provider.class.getClassLoader(), new Class<?>[] {Skins.Provider.class},
                (proxy, method, args) -> method.getName().equals("getTraits") ? traits
                        : method.getReturnType() == int.class ? (Object) MainUIData.SKIN_MODERN
                        : method.getReturnType() == boolean.class ? false : null));
    }

    private static List<OptionCategory> buttonRows() {
        List<OptionCategory> rows = new ArrayList<>();
        PlayerSettingsPresenter.instance(context()).appendButtonsRows(rows::add);
        return rows;
    }

    private static OptionCategory category(List<OptionCategory> rows) {
        for (OptionCategory each : rows) {
            if (each.title != null && context().getString(R.string.seekbar_focus).contentEquals(each.title)) {
                return each;
            }
        }

        return null;
    }

    private static void clearSaved() {
        AppPrefs prefs = getPrefs();
        TestAccounts.clearSaved(prefs, PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.PLAYER_BADGES_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.SEEKBAR_FOCUS_DATA);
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
