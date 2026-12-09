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
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.MainUISettingsPresenter;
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
 * Badges on the cards (Card options) and in the player (Show options) are Electric Eel's: on by default, each kept apart from the data
 * SmartTube adds its values to the end of, synced as the other settings of the account, a toggle only in a skin that shows them
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class BadgeSettingsTest {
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
    public void onByDefault() {
        assertTrue(ui().isCardBadgesEnabled());
        assertTrue(tweaks().isPlayerBadgesEnabled());
    }

    @Test
    public void keptOverARestart_each() {
        ui().setCardBadgesEnabled(false);
        ShadowLooper.shadowMainLooper().idle(); // saved
        MainUIData.resetInstanceForTesting();
        assertFalse(ui().isCardBadgesEnabled());
        assertTrue("the other one", tweaks().isPlayerBadgesEnabled());

        tweaks().setPlayerBadgesEnabled(false);
        ShadowLooper.shadowMainLooper().idle(); // saved
        PlayerTweaksData.resetInstanceForTesting();
        assertFalse(tweaks().isPlayerBadgesEnabled());
    }

    @Test
    public void notInTheDataSmartTubeShares() {
        ui().setCardBadgesEnabled(false);
        tweaks().setPlayerBadgesEnabled(false);
        ShadowLooper.shadowMainLooper().idle(); // saved

        // Their last values are the custom theme (36, see SyncedSettings) and SmartTube's 63 (see PlayerTweaksData#restoreData)
        assertEquals(37, Helpers.splitData(getPrefs().getProfileData(MainUIData.MAIN_UI_DATA)).length);
        assertEquals(64, Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA)).length);
    }

    @Test
    public void isAccountData() throws Exception {
        java.lang.reflect.Field keys = AppPrefs.class.getDeclaredField("PROFILE_DATA_KEYS");
        keys.setAccessible(true);
        List<String> all = Arrays.asList((String[]) keys.get(null));

        assertTrue(all.contains(MainUIData.CARD_BADGES_DATA));
        assertTrue(all.contains(PlayerTweaksData.PLAYER_BADGES_DATA));
    }

    /**
     * Another device's value of the account, synced: applied at once
     */
    @Test
    public void aSyncedValueIsApplied_each() {
        assertTrue(ui().isCardBadgesEnabled()); // read before
        assertTrue(tweaks().isPlayerBadgesEnabled());

        getPrefs().setProfileData(MainUIData.CARD_BADGES_DATA, Helpers.mergeData(false));
        ui().onProfileDataSynced(Collections.singleton(MainUIData.CARD_BADGES_DATA));
        assertFalse(ui().isCardBadgesEnabled());

        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BADGES_DATA, Helpers.mergeData(false));
        tweaks().onProfileDataSynced(Collections.singleton(PlayerTweaksData.PLAYER_BADGES_DATA));
        assertFalse(tweaks().isPlayerBadgesEnabled());
    }

    @Test
    public void isSynced_each() {
        assertSynced(MainUIData.CARD_BADGES_DATA, "ui.cardBadges");
        assertSynced(PlayerTweaksData.PLAYER_BADGES_DATA, "tweaks.playerBadges");
    }

    @Test
    public void cardOptions_aToggleInASkinWithCardBadges() {
        skin(true, false);

        OptionItem toggle = option(cardRows(), R.string.cards_style, R.string.card_badges);

        assertNotNull(toggle);
        assertEquals(context().getString(R.string.card_badges_desc), toggle.getDescription().toString());
        assertTrue(toggle.isSelected());
        toggle.onSelect(false);
        assertFalse(ui().isCardBadgesEnabled());
        toggle.onSelect(true);
        assertTrue(ui().isCardBadgesEnabled());
    }

    @Test
    public void cardOptions_noToggleInASkinWithout() {
        skin(false, true);

        assertNull(option(cardRows(), R.string.cards_style, R.string.card_badges));
    }

    @Test
    public void cardOptions_offShownOff() {
        skin(true, false);
        ui().setCardBadgesEnabled(false);

        assertFalse(option(cardRows(), R.string.cards_style, R.string.card_badges).isSelected());
    }

    @Test
    public void showOptions_aToggleInASkinWithPlayerBadges() {
        skin(false, true);

        OptionItem toggle = option(showRows(), R.string.settings_show_options, R.string.player_badges);

        assertNotNull(toggle);
        assertEquals(context().getString(R.string.player_badges_desc), toggle.getDescription().toString());
        assertTrue(toggle.isSelected());
        toggle.onSelect(false);
        assertFalse(tweaks().isPlayerBadgesEnabled());
        toggle.onSelect(true);
        assertTrue(tweaks().isPlayerBadgesEnabled());
    }

    @Test
    public void showOptions_noToggleInASkinWithout() {
        skin(true, false);

        assertNull(option(showRows(), R.string.settings_show_options, R.string.player_badges));
    }

    @Test
    public void showOptions_offShownOff() {
        skin(false, true);
        tweaks().setPlayerBadgesEnabled(false);

        assertFalse(option(showRows(), R.string.settings_show_options, R.string.player_badges).isSelected());
    }

    private static void assertSynced(String dataKey, String key) {
        SyncedSettings.Field field = null;

        for (SyncedSettings.Field each : SyncedSettings.all()) {
            if (dataKey.equals(each.dataKey)) {
                field = each;
            }
        }

        assertNotNull(dataKey, field);
        assertEquals(key, field.key);
        assertEquals(0, field.index);
        assertEquals(SyncedSettings.Type.BOOL, field.type);
        assertTrue(field.isAccount);
    }

    /**
     * The applied skin has these badges or not
     */
    private static void skin(boolean cardBadges, boolean playerBadges) {
        SkinTraits traits = (SkinTraits) Proxy.newProxyInstance(SkinTraits.class.getClassLoader(), new Class<?>[] {SkinTraits.class},
                (proxy, method, args) -> method.getName().equals("hasCardBadges") ? cardBadges
                        : method.getName().equals("hasPlayerBadges") ? playerBadges
                        : method.getReturnType() == boolean.class ? false : null);
        Skins.setProvider((Skins.Provider) Proxy.newProxyInstance(Skins.Provider.class.getClassLoader(), new Class<?>[] {Skins.Provider.class},
                (proxy, method, args) -> method.getName().equals("getTraits") ? traits
                        : method.getReturnType() == int.class ? (Object) MainUIData.SKIN_MODERN
                        : method.getReturnType() == boolean.class ? false : null));
    }

    private static List<OptionCategory> cardRows() {
        List<OptionCategory> rows = new ArrayList<>();
        MainUISettingsPresenter.instance(context()).appendCardsRows(rows::add);
        return rows;
    }

    private static List<OptionCategory> showRows() {
        List<OptionCategory> rows = new ArrayList<>();
        PlayerSettingsPresenter.instance(context()).appendShowsRows(rows::add);
        return rows;
    }

    private static OptionItem option(List<OptionCategory> rows, int categoryResId, int titleResId) {
        OptionCategory category = null;

        for (OptionCategory each : rows) {
            if (context().getString(categoryResId).contentEquals(each.title)) {
                category = each;
            }
        }

        assertNotNull(context().getString(categoryResId), category);

        for (OptionItem item : category.options) {
            if (context().getString(titleResId).contentEquals(item.getTitle())) {
                return item;
            }
        }

        return null;
    }

    private static void clearSaved() {
        AppPrefs prefs = getPrefs();
        TestAccounts.clearSaved(prefs, MainUIData.MAIN_UI_DATA);
        TestAccounts.clearSaved(prefs, MainUIData.CARD_BADGES_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.PLAYER_BADGES_DATA);
        MainUIData.resetInstanceForTesting();
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static Context context() {
        return RuntimeEnvironment.getApplication();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(context());
    }

    private static MainUIData ui() {
        return MainUIData.instance(context());
    }

    private static PlayerTweaksData tweaks() {
        return PlayerTweaksData.instance(context());
    }
}
