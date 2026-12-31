package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.app.Activity;
import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.ContextMenuManager;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.ContextMenuProvider;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.channelgroup.ChannelGroupMenuProvider;
import com.liskovsoft.smartyoutubetv2.common.misc.SkinTraits;
import com.liskovsoft.smartyoutubetv2.common.misc.Skins;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.ColorScheme;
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
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MainUIDataTest {
    private static final String DATA_KEY = "main_ui_data2";
    private static final Account FIRST_ACCOUNT = TestAccounts.FIRST;
    private static final Account SECOND_ACCOUNT = TestAccounts.SECOND;
    private static final int[] CARD_MENUS = {MainUIData.MENU_VIDEOS, MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_HISTORY,
            MainUIData.MENU_PLAYLISTS};

    /**
     * The profile was used before (e.g. by a version before this one): it isn't new (each test starts with a new one)
     */
    private static void setUsed() {
        getPrefs().setNewProfileForTesting(false);
    }

    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null); // the anonymous account
        getPrefs().resetSharedSettingsProfileForTesting();
        clearSaved();
    }

    @After
    public void tearDown() {
        Skins.setProvider(null);
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        getPrefs().resetSharedSettingsProfileForTesting();
        clearSaved();
    }

    /**
     * The shared settings are the first account's (e.g. from before each account had its own): an added account doesn't get them
     */
    @Test
    public void addedAccountStartsFromTheDefaultColorScheme() {
        AppPrefs prefs = getPrefs();
        MainUIData data = getData();
        int defaultId = data.getColorScheme().id;

        prefs.setData(DATA_KEY, sharedSettings(getOtherScheme(data, defaultId)));
        prefs.onAccountChanged(SECOND_ACCOUNT);

        assertEquals(defaultId, data.getColorScheme().id);
    }

    /**
     * SmartTube's backup or a version before this one: the shared settings are the account's they were made with
     */
    @Test
    public void accountTheSharedSettingsWereMadeWithKeepsThem() {
        setUsed(); // None too, by a version before this one: it has no settings of this version to give the account
        AppPrefs prefs = getPrefs();
        MainUIData data = getData();
        int defaultId = data.getColorScheme().id;
        ColorScheme picked = getOtherScheme(data, defaultId);

        prefs.setData(DATA_KEY, sharedSettings(picked));
        prefs.onAccountChanged(FIRST_ACCOUNT);
        prefs.initSharedSettingsProfile(); // the app starts with these settings
        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertEquals(picked.id, data.getColorScheme().id);

        prefs.onAccountChanged(SECOND_ACCOUNT);

        assertEquals(defaultId, data.getColorScheme().id);

        // Copied to the account's own: a later change of the shared ones doesn't reach it
        prefs.setData(DATA_KEY, sharedSettings(getOtherScheme(data, defaultId, picked.id)));
        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertEquals(picked.id, data.getColorScheme().id);
    }

    /**
     * "Use separate settings per each account" was off: every account used the shared settings, and keeps them
     */
    @Test
    public void sharedSettingsInUseStayWithEachAccount() {
        AppPrefs prefs = getPrefs();
        MainUIData data = getData();
        int defaultId = data.getColorScheme().id;
        ColorScheme picked = getOtherScheme(data, defaultId);
        String stale = sharedSettings(getOtherScheme(data, defaultId, picked.id));

        prefs.setData(DATA_KEY, sharedSettings(picked));
        prefs.setData(FIRST_ACCOUNT.getName() + "_" + DATA_KEY, stale); // from before the switch was turned off
        prefs.setData(SECOND_ACCOUNT.getName() + "_" + DATA_KEY, stale);
        prefs.putBoolean("multi_profiles", false);

        prefs.migrateSharedSettings(); // the app starts with these settings

        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertEquals(picked.id, data.getColorScheme().id);

        prefs.onAccountChanged(SECOND_ACCOUNT);

        assertEquals(picked.id, data.getColorScheme().id);
    }

    @Test
    public void eachAccountHasItsOwnColorScheme() {
        AppPrefs prefs = getPrefs();
        MainUIData data = getData();
        int defaultId = data.getColorScheme().id;
        ColorScheme picked = getOtherScheme(data, defaultId);

        prefs.onAccountChanged(FIRST_ACCOUNT);
        data.setColorScheme(picked);
        ShadowLooper.shadowMainLooper().idle();

        prefs.onAccountChanged(SECOND_ACCOUNT);

        assertEquals(defaultId, data.getColorScheme().id);

        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertEquals(picked.id, data.getColorScheme().id);
    }

    /**
     * New users (a new profile, no settings saved) get the hybrid skin, saved at once: it stays once the profile is used
     */
    @Test
    public void newUsersGetTheHybridSkin() {
        assertEquals(MainUIData.SKIN_HYBRID, getData().getSkinId());

        ShadowLooper.shadowMainLooper().idle();
        setUsed();
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.SKIN_HYBRID, getData().getSkinId());
    }

    /**
     * New users (hybrid skin) get Electric Blue Gradient, saved at once: it stays once the profile is used
     */
    @Test
    public void newUsersGetElectricBlueGradient() {
        setAppliedSkin(MainUIData.SKIN_HYBRID);
        assertEquals(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE_GRADIENT, getData().getColorScheme().id);

        ShadowLooper.shadowMainLooper().idle();
        setUsed();
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE_GRADIENT, getData().getColorScheme().id);
    }

    /**
     * A used profile that never saved these settings keeps the classic look, in Electric Blue
     */
    @Test
    public void usedProfileWithoutSettingsIsElectricBlue() {
        setUsed();
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE, getData().getColorScheme().id);
    }

    /**
     * Without a color scheme saved, the default is the skin's: Electric Blue Gradient in the modern skin
     */
    @Test
    public void modernSkinWithoutAColorSchemeIsElectricBlueGradient() {
        setAppliedSkin(MainUIData.SKIN_MODERN);
        Object[] data = new Object[33];
        data[32] = MainUIData.SKIN_MODERN;
        getPrefs().setProfileData(DATA_KEY, Helpers.mergeData(data));
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.SKIN_MODERN, getData().getSkinId());
        assertEquals(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE_GRADIENT, getData().getColorScheme().id);
    }

    /**
     * A color scheme saved stays in every skin: Electric Blue saved in the hybrid skin isn't turned into its gradient
     */
    @Test
    public void colorSchemeSavedStaysInEverySkin() {
        setAppliedSkin(MainUIData.SKIN_HYBRID);
        Object[] data = new Object[33];
        data[3] = MainUIData.COLOR_SCHEME_ELECTRIC_BLUE;
        data[32] = MainUIData.SKIN_HYBRID;
        getPrefs().setProfileData(DATA_KEY, Helpers.mergeData(data));
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.SKIN_HYBRID, getData().getSkinId());
        assertEquals(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE, getData().getColorScheme().id);
    }

    /**
     * Electric Blue Gradient is Electric Blue in the classic skin (it has no gradients), from the moment the skin is applied (a
     * skin picked while a video is open waits for the player to close). It stays picked: back in the hybrid skin, it's the
     * gradient again.
     */
    @Test
    public void classicSkinShowsElectricBlueGradientAsElectricBlue() {
        setAppliedSkin(MainUIData.SKIN_HYBRID);
        MainUIData data = getData();
        assertEquals(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE_GRADIENT, data.getColorScheme().id);

        data.setSkinId(MainUIData.SKIN_CLASSIC);
        assertEquals(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE_GRADIENT, data.getColorScheme().id);

        setAppliedSkin(MainUIData.SKIN_CLASSIC);
        assertEquals(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE, data.getColorScheme().id);

        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();
        assertEquals(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE, getData().getColorScheme().id);

        getData().setSkinId(MainUIData.SKIN_HYBRID);
        setAppliedSkin(MainUIData.SKIN_HYBRID);
        assertEquals(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE_GRADIENT, getData().getColorScheme().id);
    }

    /**
     * Another gradient picked in the classic skin stays itself (Dark Grey there, by its themes)
     */
    @Test
    public void classicSkinKeepsOtherGradients() {
        setAppliedSkin(MainUIData.SKIN_CLASSIC);
        ColorScheme sunset = null;

        for (ColorScheme scheme : getData().getColorSchemes()) {
            if (scheme.id == 20) {
                sunset = scheme;
            }
        }

        getData().setColorScheme(sunset);

        assertEquals(20, getData().getColorScheme().id);
    }

    /**
     * A used profile that never saved these settings (all defaults) keeps the classic look
     */
    @Test
    public void usedProfileWithoutSettingsIsClassic() {
        setUsed();
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.SKIN_CLASSIC, getData().getSkinId());
    }

    /**
     * Saved before there were skins: the look stays the one they were made with
     */
    @Test
    public void settingsSavedBeforeSkinsAreClassic() {
        getPrefs().setProfileData(DATA_KEY, oldMenuSettings(MainUIData.MENU_ITEM_DEFAULT, new ArrayList<>()));
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.SKIN_CLASSIC, getData().getSkinId());
    }

    @Test
    public void skinPickedIsKept() {
        getData().setSkinId(MainUIData.SKIN_MODERN);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.SKIN_MODERN, getData().getSkinId());
    }

    /**
     * Saved after the context menus (slots 25 - 31): they're kept along with it
     */
    @Test
    public void skinPickedKeepsTheMenus() {
        getData().setMenuItemDisabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_MARK_AS_WATCHED);
        getData().setSkinId(MainUIData.SKIN_MODERN);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.SKIN_MODERN, getData().getSkinId());
        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_MARK_AS_WATCHED));
    }

    /**
     * Settings saved before there was a choice keep the playlists of Add/Remove from playlist by title, as they were
     */
    @Test
    public void addToPlaylistSortingIsByTitleInSettingsSavedBefore() {
        getPrefs().setProfileData(DATA_KEY, sharedSettings(getData().getColorSchemes().get(0)));
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.ADD_TO_PLAYLIST_SORTING_NAME, getData().getAddToPlaylistSorting());
    }

    /**
     * Saved after the skin (slot 32) and the menu marker (33): they're kept along with it
     */
    @Test
    public void addToPlaylistSortingPickedIsKept() {
        getData().setSkinId(MainUIData.SKIN_MODERN);
        getData().setAddToPlaylistSorting(MainUIData.ADD_TO_PLAYLIST_SORTING_LAST_EDITED);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.ADD_TO_PLAYLIST_SORTING_LAST_EDITED, getData().getAddToPlaylistSorting());
        assertEquals(MainUIData.SKIN_MODERN, getData().getSkinId());
    }

    /**
     * Settings saved before there was a choice keep the Playlists section by title, as it was
     */
    @Test
    public void playlistsSortingIsByTitleInSettingsSavedBefore() {
        getPrefs().setProfileData(DATA_KEY, sharedSettings(getData().getColorSchemes().get(0)));
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.PLAYLISTS_SORTING_NAME, getData().getPlaylistsSorting());
    }

    /**
     * Saved after Add/Remove from playlist sorting (slot 34): it's kept along with it
     */
    @Test
    public void playlistsSortingPickedIsKept() {
        getData().setAddToPlaylistSorting(MainUIData.ADD_TO_PLAYLIST_SORTING_LAST_EDITED);
        getData().setPlaylistsSorting(MainUIData.PLAYLISTS_SORTING_LAST_EDITED);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.PLAYLISTS_SORTING_LAST_EDITED, getData().getPlaylistsSorting());
        assertEquals(MainUIData.ADD_TO_PLAYLIST_SORTING_LAST_EDITED, getData().getAddToPlaylistSorting());
    }

    /**
     * Settings saved before there was a choice take YouTube's saved order: a change made in another app stays (#290)
     */
    @Test
    public void playlistOrderSourceIsYouTubesInSettingsSavedBefore() {
        getPrefs().setProfileData(DATA_KEY, sharedSettings(getData().getColorSchemes().get(0)));
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.PLAYLIST_ORDER_YOUTUBE, getData().getPlaylistOrderSource());
    }

    /**
     * Saved after the custom theme (slot 36), also when there's none: they're kept along with it
     */
    @Test
    public void playlistOrderSourcePickedIsKept() {
        getData().setPlaylistsSorting(MainUIData.PLAYLISTS_SORTING_LAST_EDITED);
        getData().setPlaylistOrderSource(MainUIData.PLAYLIST_ORDER_LOCAL);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.PLAYLIST_ORDER_LOCAL, getData().getPlaylistOrderSource());
        assertEquals(MainUIData.PLAYLISTS_SORTING_LAST_EDITED, getData().getPlaylistsSorting());
        assertFalse(getData().hasCustomTheme());

        getData().setCustomTheme(CustomTheme.defaultTheme());
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertEquals(MainUIData.PLAYLIST_ORDER_LOCAL, getData().getPlaylistOrderSource());
        assertTrue(getData().hasCustomTheme());
    }

    @Test
    public void eachAccountHasItsOwnSkin() {
        AppPrefs prefs = getPrefs();
        MainUIData data = getData();

        prefs.onAccountChanged(FIRST_ACCOUNT);
        data.setSkinId(MainUIData.SKIN_MODERN);
        ShadowLooper.shadowMainLooper().idle();

        prefs.onAccountChanged(SECOND_ACCOUNT);

        // A new account: the skin of new users
        assertEquals(MainUIData.SKIN_HYBRID, data.getSkinId());

        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertEquals(MainUIData.SKIN_MODERN, data.getSkinId());
    }

    @Test
    public void copiedSettingsReplaceTheAccountsOwn() {
        AppPrefs prefs = getPrefs();
        MainUIData data = getData();
        int defaultId = data.getColorScheme().id;
        ColorScheme picked = getOtherScheme(data, defaultId);
        ColorScheme other = getOtherScheme(data, defaultId, picked.id);

        prefs.onAccountChanged(FIRST_ACCOUNT);
        data.setColorScheme(picked);
        ShadowLooper.shadowMainLooper().idle();
        prefs.onAccountChanged(SECOND_ACCOUNT);
        data.setColorScheme(other); // not saved yet

        prefs.copyProfileData(FIRST_ACCOUNT);
        ShadowLooper.shadowMainLooper().idle();

        assertEquals(picked.id, data.getColorScheme().id);

        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertEquals(picked.id, data.getColorScheme().id);

        prefs.onAccountChanged(SECOND_ACCOUNT); // saved too

        assertEquals(picked.id, data.getColorScheme().id);
    }

    @Test
    public void copiedFromAccountWithoutItsOwnGivesTheDefaults() {
        AppPrefs prefs = getPrefs();
        MainUIData data = getData();
        int defaultId = data.getColorScheme().id;

        prefs.onAccountChanged(SECOND_ACCOUNT);
        data.setColorScheme(getOtherScheme(data, defaultId));
        ShadowLooper.shadowMainLooper().idle();

        prefs.copyProfileData(FIRST_ACCOUNT);

        assertEquals(defaultId, data.getColorScheme().id);
    }

    @Test
    public void copiedFromTheAccountTheSharedSettingsWereMadeWith() {
        setUsed(); // None too, by a version before this one: it has no settings of this version to give the account
        AppPrefs prefs = getPrefs();
        MainUIData data = getData();
        ColorScheme picked = getOtherScheme(data, data.getColorScheme().id);

        prefs.setData(DATA_KEY, sharedSettings(picked));
        prefs.onAccountChanged(FIRST_ACCOUNT);
        prefs.initSharedSettingsProfile(); // the app starts with these settings

        // The first account never read its settings since: none of them copied to its own yet
        prefs.onAccountChanged(SECOND_ACCOUNT);
        prefs.copyProfileData(FIRST_ACCOUNT);

        assertEquals(picked.id, data.getColorScheme().id);
    }

    /**
     * Its settings are all the copied ones: none of the shared ones come back
     */
    @Test
    public void copiedIntoTheAccountTheSharedSettingsWereMadeWith() {
        setUsed(); // None too, by a version before this one: it has no settings of this version to give the account
        AppPrefs prefs = getPrefs();
        MainUIData data = getData();
        int defaultId = data.getColorScheme().id;
        ColorScheme picked = getOtherScheme(data, defaultId);

        prefs.setData(DATA_KEY, sharedSettings(picked));
        prefs.onAccountChanged(SECOND_ACCOUNT);
        prefs.initSharedSettingsProfile(); // the app starts with these settings
        prefs.onAccountChanged(SECOND_ACCOUNT);

        assertEquals(picked.id, data.getColorScheme().id);

        prefs.copyProfileData(FIRST_ACCOUNT);

        assertEquals(defaultId, data.getColorScheme().id);
    }

    @Test
    public void shareQrLinkIsInTheMenuByDefault() {
        assertTrue(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SHARE_QR_LINK));
    }

    /**
     * It was in the menu settings before it was on by default: one turned off stays off
     */
    @Test
    public void shareQrLinkTurnedOffStaysOff() {
        getData().setMenuItemDisabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SHARE_QR_LINK);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SHARE_QR_LINK));
    }

    @Test
    public void markAsWatchedIsInTheMenuByDefault() {
        assertTrue(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_MARK_AS_WATCHED));
    }

    /**
     * It was in the menu settings before it was on by default: one turned off stays off
     */
    @Test
    public void markAsWatchedTurnedOffStaysOff() {
        getData().setMenuItemDisabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_MARK_AS_WATCHED);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_MARK_AS_WATCHED));
    }

    @Test
    public void likeIsNotInTheMenuByDefault() {
        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_LIKE));
    }

    @Test
    public void likeComesAfterWatchLater() {
        MainUIData data = getData();

        assertEquals(data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_ADD_TO_WATCH_LATER) + 1,
                data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_LIKE));
    }

    @Test
    public void likeTurnedOnStaysOn() {
        getData().setMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_LIKE);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertTrue(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_LIKE));
    }

    /**
     * In the menu of every card, off: it's turned on in the settings
     */
    @Test
    public void playAsRegularVideoIsInEveryCardMenuOffByDefault() {
        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertFalse("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO));
        }

        assertMenus(MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO, CARD_MENUS);
    }

    @Test
    public void playAsRegularVideoComesAfterPlayFromStart() {
        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertEquals("menu " + menu, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_PLAY_FROM_START) + 1,
                    data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO));
        }
    }

    /**
     * Saved before there was one: it's new to the card menus, off, after Play from start
     */
    @Test
    public void playAsRegularVideoIsAddedToTheSavedCardMenusOff() {
        SavedMenus saved = SavedMenus.oldDefaults();

        for (int menu : CARD_MENUS) {
            saved.orders.get(menu).remove((Long) MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO);
            saved.items[menu] &= ~MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO;
        }

        saved.save();

        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertFalse("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO));
            assertEquals("menu " + menu, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_PLAY_FROM_START) + 1,
                    data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO));
        }
    }

    @Test
    public void playAsRegularVideoTurnedOnStaysOn() {
        getData().setMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertTrue(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO));
        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO));
    }

    /**
     * In the menu of every card: a channel's hidden videos have none, any other card of it does
     */
    @Test
    public void excludeChannelFromHidingIsInEveryCardMenuByDefault() {
        MainUIData data = getData();

        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING));
        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_SIDEBAR, MainUIData.MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING));
    }

    @Test
    public void excludeChannelFromHidingComesAfterHideKeywords() {
        MainUIData data = getData();

        assertEquals(data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_HIDE_KEYWORDS) + 1,
                data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING));
    }

    @Test
    public void excludeChannelFromHidingTurnedOffStaysOff() {
        getData().setMenuItemDisabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING));
    }

    /**
     * In the menu of every card. Not an item of the sidebar one: its own is always there (see SectionMenuPresenter).
     */
    @Test
    public void refreshSectionIsInEveryCardMenuByDefault() {
        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertTrue("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_REFRESH_SECTION));
        }

        assertMenus(MainUIData.MENU_ITEM_REFRESH_SECTION, CARD_MENUS);
    }

    @Test
    public void refreshSectionIsTheSecondItemOfEveryCardMenu() {
        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertEquals("menu " + menu, 0, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_PLAY_VIDEO));
            assertEquals("menu " + menu, 1, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_REFRESH_SECTION));
        }
    }

    /**
     * Saved before there was one: it's new to the card menus, on and second there, whatever their order
     */
    @Test
    public void refreshSectionIsAddedToTheSavedCardMenusOnAndSecond() {
        SavedMenus saved = SavedMenus.oldDefaults();

        for (int menu : CARD_MENUS) {
            saved.orders.get(menu).remove((Long) MainUIData.MENU_ITEM_REFRESH_SECTION);
            saved.items[menu] &= ~MainUIData.MENU_ITEM_REFRESH_SECTION;
        }

        // In an order of its own
        List<Long> videos = saved.orders.get(MainUIData.MENU_VIDEOS);
        videos.remove((Long) MainUIData.MENU_ITEM_SHARE_LINK);
        videos.add(0, MainUIData.MENU_ITEM_SHARE_LINK);
        saved.save();

        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertTrue("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_REFRESH_SECTION));
            assertEquals("menu " + menu, 1, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_REFRESH_SECTION));
        }

        assertEquals(0, data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SHARE_LINK));
        assertEquals(-1, data.getMenuItemIndex(MainUIData.MENU_SIDEBAR, MainUIData.MENU_ITEM_REFRESH_SECTION));
    }

    @Test
    public void refreshSectionTurnedOffStaysOff() {
        getData().setMenuItemDisabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_REFRESH_SECTION);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_REFRESH_SECTION));
        assertTrue(getData().isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_REFRESH_SECTION));
    }

    /**
     * Of a playlist kept on this device, in the Playlists section only, like Copy to YouTube
     */
    @Test
    public void mergePlaylistIsInThePlaylistsMenuByDefault() {
        assertTrue(getData().isMenuItemEnabled(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_MERGE_PLAYLIST));
        assertMenus(MainUIData.MENU_ITEM_MERGE_PLAYLIST, MainUIData.MENU_PLAYLISTS);
    }

    @Test
    public void mergePlaylistComesAfterCopyToYouTube() {
        MainUIData data = getData();

        assertEquals(data.getMenuItemIndex(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_COPY_PLAYLIST_TO_YOUTUBE) + 1,
                data.getMenuItemIndex(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_MERGE_PLAYLIST));
    }

    /**
     * Saved before there was one: it's new to the Playlists menu, on there and right after Copy to YouTube
     */
    @Test
    public void mergePlaylistIsAddedToTheSavedPlaylistsMenuOn() {
        SavedMenus saved = SavedMenus.oldDefaults();
        saved.orders.get(MainUIData.MENU_PLAYLISTS).remove((Long) MainUIData.MENU_ITEM_MERGE_PLAYLIST);
        saved.items[MainUIData.MENU_PLAYLISTS] &= ~MainUIData.MENU_ITEM_MERGE_PLAYLIST;
        saved.save();

        MainUIData data = getData();

        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_MERGE_PLAYLIST));
        assertEquals(data.getMenuItemIndex(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_COPY_PLAYLIST_TO_YOUTUBE) + 1,
                data.getMenuItemIndex(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_MERGE_PLAYLIST));
    }

    @Test
    public void mergePlaylistTurnedOffStaysOff() {
        getData().setMenuItemDisabled(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_MERGE_PLAYLIST);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_MERGE_PLAYLIST));
    }

    /**
     * Of a card of a playlist, in each card menu (#156), right after Open playlist, which opens the same playlist. Not of a sidebar
     * section.
     */
    @Test
    public void searchPlaylistIsInEveryCardMenuAfterOpenPlaylist() {
        MainUIData data = getData();

        assertMenus(MainUIData.MENU_ITEM_SEARCH_PLAYLIST, MainUIData.MENU_VIDEOS, MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_HISTORY,
                MainUIData.MENU_PLAYLISTS);

        for (int menu : new int[] {MainUIData.MENU_VIDEOS, MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_HISTORY, MainUIData.MENU_PLAYLISTS}) {
            assertTrue("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_SEARCH_PLAYLIST));
            assertEquals("menu " + menu, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_OPEN_PLAYLIST) + 1,
                    data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_SEARCH_PLAYLIST));
        }
    }

    /**
     * Saved before there was one: it's new to each card menu, on there and right after Open playlist
     */
    @Test
    public void searchPlaylistIsAddedToTheSavedMenusOn() {
        SavedMenus saved = SavedMenus.oldDefaults();

        for (int menu = 0; menu < MainUIData.MENU_COUNT; menu++) {
            saved.orders.get(menu).remove((Long) MainUIData.MENU_ITEM_SEARCH_PLAYLIST);
            saved.items[menu] &= ~MainUIData.MENU_ITEM_SEARCH_PLAYLIST;
        }

        saved.save();

        MainUIData data = getData();

        for (int menu : new int[] {MainUIData.MENU_VIDEOS, MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_HISTORY, MainUIData.MENU_PLAYLISTS}) {
            assertTrue("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_SEARCH_PLAYLIST));
            assertEquals("menu " + menu, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_OPEN_PLAYLIST) + 1,
                    data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_SEARCH_PLAYLIST));
        }
    }

    @Test
    public void searchPlaylistTurnedOffStaysOff() {
        getData().setMenuItemDisabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SEARCH_PLAYLIST);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SEARCH_PLAYLIST));
        assertTrue(getData().isMenuItemEnabled(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_SEARCH_PLAYLIST));
    }

    /**
     * Of a card of the History section (#187): in History's card menu only, on, right after Search in playlist
     */
    @Test
    public void searchHistoryIsInTheHistoryMenuAfterSearchPlaylist() {
        MainUIData data = getData();

        assertMenus(MainUIData.MENU_ITEM_SEARCH_HISTORY, MainUIData.MENU_HISTORY);
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SEARCH_HISTORY));
        assertEquals(data.getMenuItemIndex(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SEARCH_PLAYLIST) + 1,
                data.getMenuItemIndex(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SEARCH_HISTORY));
    }

    /**
     * Saved before there was one: it's new to History's card menu, on there and right after Search in playlist
     */
    @Test
    public void searchHistoryIsAddedToTheSavedHistoryMenuOn() {
        SavedMenus saved = SavedMenus.oldDefaults();

        for (int menu = 0; menu < MainUIData.MENU_COUNT; menu++) {
            saved.orders.get(menu).remove((Long) MainUIData.MENU_ITEM_SEARCH_HISTORY);
            saved.items[menu] &= ~MainUIData.MENU_ITEM_SEARCH_HISTORY;
        }

        saved.save();

        MainUIData data = getData();

        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SEARCH_HISTORY));
        assertEquals(data.getMenuItemIndex(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SEARCH_PLAYLIST) + 1,
                data.getMenuItemIndex(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SEARCH_HISTORY));
    }

    @Test
    public void searchHistoryTurnedOffStaysOff() {
        getData().setMenuItemDisabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SEARCH_HISTORY);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SEARCH_HISTORY));
    }

    /**
     * Of a card of the Subscriptions section: in the Subscriptions card menu only, on, right after Search in playlist (Search history
     * is between them in the default order, not in that menu)
     */
    @Test
    public void searchSubscriptionsIsInTheSubscriptionsMenuAfterSearchPlaylist() {
        MainUIData data = getData();

        assertMenus(MainUIData.MENU_ITEM_SEARCH_SUBSCRIPTIONS, MainUIData.MENU_SUBSCRIPTIONS);
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_SEARCH_SUBSCRIPTIONS));
        assertEquals(data.getMenuItemIndex(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_SEARCH_PLAYLIST) + 1,
                data.getMenuItemIndex(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_SEARCH_SUBSCRIPTIONS));
    }

    /**
     * Saved before there was one: it's new to the Subscriptions card menu, on there and right after Search in playlist
     */
    @Test
    public void searchSubscriptionsIsAddedToTheSavedSubscriptionsMenuOn() {
        SavedMenus saved = SavedMenus.oldDefaults();

        for (int menu = 0; menu < MainUIData.MENU_COUNT; menu++) {
            saved.orders.get(menu).remove((Long) MainUIData.MENU_ITEM_SEARCH_SUBSCRIPTIONS);
            saved.items[menu] &= ~MainUIData.MENU_ITEM_SEARCH_SUBSCRIPTIONS;
        }

        saved.save();

        MainUIData data = getData();

        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_SEARCH_SUBSCRIPTIONS));
        assertEquals(data.getMenuItemIndex(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_SEARCH_PLAYLIST) + 1,
                data.getMenuItemIndex(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_SEARCH_SUBSCRIPTIONS));
    }

    @Test
    public void searchSubscriptionsTurnedOffStaysOff() {
        getData().setMenuItemDisabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_SEARCH_SUBSCRIPTIONS);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_SEARCH_SUBSCRIPTIONS));
    }

    /**
     * Of a card of the My videos section (#197), whose cards have the Videos menu: in that menu only, on, right after Search in playlist
     * (Search history and Search subscriptions are between them in the default order, not in that menu)
     */
    @Test
    public void searchMyVideosIsInTheVideosMenuAfterSearchPlaylist() {
        MainUIData data = getData();

        assertMenus(MainUIData.MENU_ITEM_SEARCH_MY_VIDEOS, MainUIData.MENU_VIDEOS);
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SEARCH_MY_VIDEOS));
        assertEquals(data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SEARCH_PLAYLIST) + 1,
                data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SEARCH_MY_VIDEOS));
    }

    /**
     * Saved before there was one: it's new to the Videos card menu, on there and right after Search in playlist
     */
    @Test
    public void searchMyVideosIsAddedToTheSavedVideosMenuOn() {
        SavedMenus saved = SavedMenus.oldDefaults();

        for (int menu = 0; menu < MainUIData.MENU_COUNT; menu++) {
            saved.orders.get(menu).remove((Long) MainUIData.MENU_ITEM_SEARCH_MY_VIDEOS);
            saved.items[menu] &= ~MainUIData.MENU_ITEM_SEARCH_MY_VIDEOS;
        }

        saved.save();

        MainUIData data = getData();

        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SEARCH_MY_VIDEOS));
        assertEquals(data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SEARCH_PLAYLIST) + 1,
                data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SEARCH_MY_VIDEOS));
    }

    @Test
    public void searchMyVideosTurnedOffStaysOff() {
        getData().setMenuItemDisabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SEARCH_MY_VIDEOS);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertFalse(getData().isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SEARCH_MY_VIDEOS));
    }

    @Test
    public void subscriptionGroupIsTheItemOfItsProvider() {
        for (ContextMenuProvider provider : new ContextMenuManager(RuntimeEnvironment.getApplication()).getProviders()) {
            if (provider instanceof ChannelGroupMenuProvider) {
                assertEquals(MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP, provider.getId());
                return;
            }
        }

        throw new AssertionError("No ChannelGroupMenuProvider");
    }

    @Test
    public void subscriptionGroupIsAboveTheSidebarOneInEveryCardMenuByDefault() {
        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertTrue("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
            assertAboveTheSidebarOne(data, menu);
        }
    }

    /**
     * It was last and off by default: put above the sidebar one and on, wherever that one is
     */
    @Test
    public void subscriptionGroupLastAndOffIsMovedAboveTheSidebarOne() {
        SavedMenus saved = SavedMenus.oldDefaults();
        List<Long> videos = saved.orders.get(MainUIData.MENU_VIDEOS);
        videos.remove((Long) MainUIData.MENU_ITEM_PIN_TO_SIDEBAR);
        videos.add(0, MainUIData.MENU_ITEM_PIN_TO_SIDEBAR);
        saved.save();

        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertTrue("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
            assertAboveTheSidebarOne(data, menu);
        }

        assertEquals(0, data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
    }

    /**
     * Turned on, or moved, it isn't like it was by default: left as it is
     */
    @Test
    public void subscriptionGroupChangedFromItsOldDefaultStaysAsItIs() {
        SavedMenus saved = SavedMenus.oldDefaults();
        saved.items[MainUIData.MENU_VIDEOS] |= MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP;
        List<Long> history = saved.orders.get(MainUIData.MENU_HISTORY);
        history.remove((Long) MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP);
        history.add(0, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP);
        saved.save();

        MainUIData data = getData();

        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
        assertEquals(data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS).size() - 1,
                data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
        assertEquals(0, data.getMenuItemIndex(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
        assertAboveTheSidebarOne(data, MainUIData.MENU_SUBSCRIPTIONS);
    }

    /**
     * Once: last and off again after it was moved, it stays like that
     */
    @Test
    public void subscriptionGroupIsMovedOnce() {
        SavedMenus.oldDefaults().save();
        MainUIData data = getData();
        List<Long> order = new ArrayList<>(data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS));
        order.remove((Long) MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP);

        data.setMenuItemDisabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP);
        data.setMenuItemsOrder(MainUIData.MENU_VIDEOS, order); // the others first: it comes after them
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        data = getData();

        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
        assertEquals(data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS).size() - 1,
                data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
    }

    /**
     * Saved before each menu had its own: last and off there too
     */
    @Test
    public void subscriptionGroupLastAndOffInTheSettingsOfAllMenusIsMoved() {
        List<Long> order = new ArrayList<>();
        for (int menu = 0; menu < MainUIData.MENU_COUNT; menu++) {
            for (Long menuItem : getData().getMenuItemsOrdered(menu)) {
                if (!order.contains(menuItem) && menuItem != MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP) {
                    order.add(menuItem);
                }
            }
        }
        order.add(MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP);
        getPrefs().setProfileData(DATA_KEY, oldMenuSettings(MainUIData.MENU_ITEM_DEFAULT & ~MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP, order));
        MainUIData.resetInstanceForTesting();

        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertTrue("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
            assertAboveTheSidebarOne(data, menu);
        }
    }

    @Test
    public void saveRemovePlaylistIsBelowItsNeighbourByDefault() {
        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertBelowItsNeighbour(data, menu);
        }
    }

    /**
     * It was down by Add/Remove from the home screen: put right below its default neighbour
     */
    @Test
    public void saveRemovePlaylistInItsOldPlaceIsMovedUp() {
        SavedMenus saved = SavedMenus.oldDefaults();
        for (int menu : CARD_MENUS) {
            putBelowHomeScreen(saved.orders.get(menu));
        }
        saved.save();

        MainUIData data = getData();

        for (int menu : CARD_MENUS) {
            assertBelowItsNeighbour(data, menu);
        }
    }

    /**
     * Put above its neighbour, it isn't moved down
     */
    @Test
    public void saveRemovePlaylistAboveItsNeighbourStaysAsItIs() {
        SavedMenus saved = SavedMenus.oldDefaults();
        List<Long> videos = saved.orders.get(MainUIData.MENU_VIDEOS);
        videos.remove((Long) MainUIData.MENU_ITEM_SAVE_REMOVE_PLAYLIST);
        videos.add(0, MainUIData.MENU_ITEM_SAVE_REMOVE_PLAYLIST);
        putBelowHomeScreen(saved.orders.get(MainUIData.MENU_PLAYLISTS));
        saved.save();

        MainUIData data = getData();

        assertEquals(0, data.getMenuItemIndex(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SAVE_REMOVE_PLAYLIST));
        assertBelowItsNeighbour(data, MainUIData.MENU_PLAYLISTS);
    }

    /**
     * Once: put last after it was moved, it stays there
     */
    @Test
    public void saveRemovePlaylistIsMovedOnce() {
        SavedMenus saved = SavedMenus.oldDefaults();
        putBelowHomeScreen(saved.orders.get(MainUIData.MENU_PLAYLISTS));
        saved.save();
        MainUIData data = getData();
        assertBelowItsNeighbour(data, MainUIData.MENU_PLAYLISTS);
        List<Long> order = new ArrayList<>(data.getMenuItemsOrdered(MainUIData.MENU_PLAYLISTS));
        order.remove((Long) MainUIData.MENU_ITEM_SAVE_REMOVE_PLAYLIST);

        data.setMenuItemsOrder(MainUIData.MENU_PLAYLISTS, order); // the others first: it comes after them
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        data = getData();

        assertEquals(data.getMenuItemsOrdered(MainUIData.MENU_PLAYLISTS).size() - 1,
                data.getMenuItemIndex(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_SAVE_REMOVE_PLAYLIST));
    }

    /**
     * The enabled ones put in order: the others come after them, in their order
     */
    @Test
    public void menuItemsOrderPutsTheOthersAfterThem() {
        MainUIData data = getData();
        List<Long> rest = new ArrayList<>(data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS));
        List<Long> order = Arrays.asList(MainUIData.MENU_ITEM_SHARE_QR_LINK, MainUIData.MENU_ITEM_PIN_TO_SIDEBAR);
        rest.removeAll(order);

        data.setMenuItemsOrder(MainUIData.MENU_VIDEOS, order);

        List<Long> result = data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS);
        assertEquals(order, result.subList(0, order.size()));
        assertEquals(rest, result.subList(order.size(), result.size()));
    }

    @Test
    public void menuItemsOrderStaysAfterReload() {
        List<Long> order = Arrays.asList(MainUIData.MENU_ITEM_SHARE_QR_LINK, MainUIData.MENU_ITEM_PIN_TO_SIDEBAR);

        getData().setMenuItemsOrder(MainUIData.MENU_VIDEOS, order);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertEquals(order, getData().getMenuItemsOrdered(MainUIData.MENU_VIDEOS).subList(0, order.size()));
    }

    @Test
    public void menuItemsOrderWithAnUnknownItemIsIgnored() {
        MainUIData data = getData();
        List<Long> before = new ArrayList<>(data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS));

        data.setMenuItemsOrder(MainUIData.MENU_VIDEOS, Arrays.asList(MainUIData.MENU_ITEM_SHARE_QR_LINK, 0L)); // no item has it

        assertEquals(before, data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS));
    }

    @Test
    public void menuItemsOrderWithAnItemTwiceIsIgnored() {
        MainUIData data = getData();
        List<Long> before = new ArrayList<>(data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS));

        data.setMenuItemsOrder(MainUIData.MENU_VIDEOS, Arrays.asList(MainUIData.MENU_ITEM_SHARE_QR_LINK, MainUIData.MENU_ITEM_SHARE_QR_LINK));

        assertEquals(before, data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS));
    }

    @Test
    public void menuItemsOrderWithAnItemOfAnotherMenuIsIgnored() {
        MainUIData data = getData();
        List<Long> before = new ArrayList<>(data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS));

        data.setMenuItemsOrder(MainUIData.MENU_VIDEOS, Arrays.asList(MainUIData.MENU_ITEM_SHARE_QR_LINK, MainUIData.MENU_ITEM_MOVE_SECTION_UP));

        assertEquals(before, data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS));
    }

    @Test
    public void eachMenuHasItsOwnItemsOn() {
        MainUIData data = getData();

        data.setMenuItemDisabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SHARE_QR_LINK);

        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_SHARE_QR_LINK));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_SHARE_QR_LINK));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SHARE_QR_LINK));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_SHARE_QR_LINK));
    }

    @Test
    public void eachMenuHasItsOwnOrder() {
        MainUIData data = getData();
        List<Long> before = new ArrayList<>(data.getMenuItemsOrdered(MainUIData.MENU_HISTORY));
        List<Long> order = Arrays.asList(MainUIData.MENU_ITEM_SHARE_QR_LINK, MainUIData.MENU_ITEM_PIN_TO_SIDEBAR);

        data.setMenuItemsOrder(MainUIData.MENU_VIDEOS, order);

        assertEquals(order, data.getMenuItemsOrdered(MainUIData.MENU_VIDEOS).subList(0, order.size()));
        assertEquals(before, data.getMenuItemsOrdered(MainUIData.MENU_HISTORY));
    }

    /**
     * It's new there: not on until it's turned on
     */
    @Test
    public void notInterestedIsOffInSubscriptionsByDefault() {
        MainUIData data = getData();

        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_NOT_INTERESTED));
        assertTrue(data.getMenuItemsOrdered(MainUIData.MENU_SUBSCRIPTIONS).contains(MainUIData.MENU_ITEM_NOT_INTERESTED));
        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_NOT_INTERESTED));
    }

    @Test
    public void notInterestedTurnedOnInSubscriptionsStaysOn() {
        getData().setMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_NOT_INTERESTED);
        ShadowLooper.shadowMainLooper().idle();
        MainUIData.resetInstanceForTesting();

        assertTrue(getData().isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_NOT_INTERESTED));
    }

    /**
     * Each menu lists only the items that can show up in it
     */
    @Test
    public void menusHaveOnlyTheirItems() {
        assertMenus(MainUIData.MENU_ITEM_NOT_INTERESTED, MainUIData.MENU_VIDEOS, MainUIData.MENU_SUBSCRIPTIONS);
        assertMenus(MainUIData.MENU_ITEM_NOT_RECOMMEND_CHANNEL, MainUIData.MENU_VIDEOS);
        assertMenus(MainUIData.MENU_ITEM_HIDE, MainUIData.MENU_VIDEOS, MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_HISTORY);
        assertMenus(MainUIData.MENU_ITEM_REMOVE_FROM_HISTORY, MainUIData.MENU_HISTORY);
        assertMenus(MainUIData.MENU_ITEM_CLEAR_HISTORY, MainUIData.MENU_HISTORY, MainUIData.MENU_SIDEBAR);
        assertMenus(MainUIData.MENU_ITEM_RENAME_PLAYLIST, MainUIData.MENU_PLAYLISTS);
        assertMenus(MainUIData.MENU_ITEM_CREATE_PLAYLIST, MainUIData.MENU_PLAYLISTS, MainUIData.MENU_SIDEBAR);
        assertMenus(MainUIData.MENU_ITEM_MOVE_SECTION_UP, MainUIData.MENU_SIDEBAR);
        assertMenus(MainUIData.MENU_ITEM_UPDATE_CHECK, MainUIData.MENU_SIDEBAR);
        assertMenus(MainUIData.MENU_ITEM_PIN_TO_SIDEBAR, MainUIData.MENU_VIDEOS, MainUIData.MENU_SUBSCRIPTIONS,
                MainUIData.MENU_HISTORY, MainUIData.MENU_PLAYLISTS, MainUIData.MENU_SIDEBAR);
        assertMenus(MainUIData.MENU_ITEM_SHARE_LINK, MainUIData.MENU_VIDEOS, MainUIData.MENU_SUBSCRIPTIONS,
                MainUIData.MENU_HISTORY, MainUIData.MENU_PLAYLISTS);
        assertMenus(MainUIData.MENU_ITEM_EXIT_FROM_PIP); // always there, not in the settings
    }

    /**
     * Saved when Hide was only in Subscriptions: it's new to the other card menus, on there. Subscriptions keeps it as it was.
     */
    @Test
    public void hideIsAddedToTheOtherCardMenusOn() {
        SavedMenus saved = SavedMenus.oldDefaults();

        for (int menu : CARD_MENUS) {
            saved.orders.get(menu).remove((Long) MainUIData.MENU_ITEM_HIDE);
            saved.items[menu] &= ~MainUIData.MENU_ITEM_HIDE;
        }

        // Turned off in Subscriptions
        saved.orders.get(MainUIData.MENU_SUBSCRIPTIONS).add(MainUIData.MENU_ITEM_HIDE);
        saved.save();

        MainUIData data = getData();

        for (int menu : new int[] {MainUIData.MENU_VIDEOS, MainUIData.MENU_HISTORY}) {
            assertTrue("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_HIDE));
            // Where it is by default: right above Mark as watched
            assertEquals("menu " + menu, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_MARK_AS_WATCHED) - 1,
                    data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_HIDE));
        }

        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_HIDE));
        // The playlists keep the hidden videos: not an item of their menu
        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_HIDE));
    }

    /**
     * Saved while the playlists had Hide: it's gone from their menu, the other menus keep it as it was
     */
    @Test
    public void hideIsDroppedFromThePlaylistsMenu() {
        SavedMenus saved = SavedMenus.oldDefaults();
        saved.orders.get(MainUIData.MENU_PLAYLISTS).add(MainUIData.MENU_ITEM_HIDE);
        saved.items[MainUIData.MENU_PLAYLISTS] |= MainUIData.MENU_ITEM_HIDE;
        saved.save();

        MainUIData data = getData();

        assertFalse(data.getMenuItemsOrdered(MainUIData.MENU_PLAYLISTS).contains(MainUIData.MENU_ITEM_HIDE));
        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_PLAYLISTS, MainUIData.MENU_ITEM_HIDE));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_HIDE));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_HIDE));
    }

    @Test
    public void providersAreInTheMenusOfTheirType() {
        for (ContextMenuProvider provider : new ContextMenuManager(RuntimeEnvironment.getApplication()).getProviders()) {
            if (provider.getMenuType() == ContextMenuProvider.MENU_TYPE_SECTION) {
                assertMenus(provider.getId(), MainUIData.MENU_SIDEBAR);
            } else {
                assertMenus(provider.getId(), MainUIData.MENU_VIDEOS, MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_HISTORY,
                        MainUIData.MENU_PLAYLISTS);
            }
        }
    }

    @Test
    public void anItemOfAnotherMenuIsNotTurnedOn() {
        MainUIData data = getData();

        data.setMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_REMOVE_FROM_HISTORY);

        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_REMOVE_FROM_HISTORY));
    }

    /**
     * In the order it had before it followed one
     */
    @Test
    public void sidebarMenuStartsInItsOldOrder() {
        List<Long> order = getData().getMenuItemsOrdered(MainUIData.MENU_SIDEBAR);

        assertEquals(Arrays.asList(MainUIData.MENU_ITEM_PIN_TO_SIDEBAR, MainUIData.MENU_ITEM_ADD_TO_HOME_SCREEN,
                MainUIData.MENU_ITEM_ADD_TO_HOME_ROWS, MainUIData.MENU_ITEM_SELECT_ACCOUNT, MainUIData.MENU_ITEM_MOVE_SECTION_UP,
                MainUIData.MENU_ITEM_MOVE_SECTION_DOWN, MainUIData.MENU_ITEM_RENAME_SECTION, MainUIData.MENU_ITEM_CREATE_PLAYLIST,
                MainUIData.MENU_ITEM_CREATE_LOCAL_PLAYLIST, MainUIData.MENU_ITEM_TOGGLE_HISTORY, MainUIData.MENU_ITEM_CLEAR_HISTORY,
                MainUIData.MENU_ITEM_UPDATE_CHECK), order.subList(0, 12));
    }

    /**
     * Saved before each menu had its own: the items on and the order of all of them, as far as the menu has them.
     * The sidebar one keeps its fixed order. Not interested is new to Subscriptions: off there.
     */
    @Test
    public void menusStartFromTheSettingsOfAllOfThem() {
        long menuItems = (MainUIData.MENU_ITEM_DEFAULT | MainUIData.MENU_ITEM_LIKE) & ~MainUIData.MENU_ITEM_SHARE_QR_LINK
                & ~MainUIData.MENU_ITEM_MOVE_SECTION_UP;
        // All the items, or the missing ones would be added with their default
        List<Long> order = new ArrayList<>();
        order.add(MainUIData.MENU_ITEM_SHARE_LINK);
        order.add(MainUIData.MENU_ITEM_EXIT_FROM_PIP);
        for (int menu = 0; menu < MainUIData.MENU_COUNT; menu++) {
            for (Long menuItem : getData().getMenuItemsOrdered(menu)) {
                if (!order.contains(menuItem)) {
                    order.add(menuItem);
                }
            }
        }
        getPrefs().setProfileData(DATA_KEY, oldMenuSettings(menuItems, order));
        MainUIData.resetInstanceForTesting();

        MainUIData data = getData();

        for (int menu : new int[] {MainUIData.MENU_VIDEOS, MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_HISTORY, MainUIData.MENU_PLAYLISTS}) {
            assertTrue("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_LIKE));
            assertFalse("menu " + menu, data.isMenuItemEnabled(menu, MainUIData.MENU_ITEM_SHARE_QR_LINK));
            assertEquals("menu " + menu, 0, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_SHARE_LINK));
            assertEquals("menu " + menu, -1, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_UPDATE_CHECK));
        }

        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_NOT_INTERESTED));
        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_NOT_INTERESTED));
        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_SIDEBAR, MainUIData.MENU_ITEM_MOVE_SECTION_UP));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_SIDEBAR, MainUIData.MENU_ITEM_MOVE_SECTION_DOWN));
        assertEquals(0, data.getMenuItemIndex(MainUIData.MENU_SIDEBAR, MainUIData.MENU_ITEM_PIN_TO_SIDEBAR));
        assertEquals(-1, data.getMenuItemIndex(MainUIData.MENU_SIDEBAR, MainUIData.MENU_ITEM_SHARE_LINK));
    }

    /**
     * Child mode: all off, then its own on in each menu that has them, and back to the defaults
     */
    @Test
    public void allMenusAtOnce() {
        MainUIData data = getData();

        data.setAllMenuItemsDisabled();
        data.setMenuItemsEnabled(MainUIData.MENU_ITEM_PLAY_NEXT);

        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_PLAY_NEXT));
        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_REMOVE_FROM_HISTORY));
        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_SIDEBAR, MainUIData.MENU_ITEM_PLAY_NEXT));

        // None but its own, the ones past the int bits too
        for (int menu = 0; menu < MainUIData.MENU_COUNT; menu++) {
            for (Long menuItem : data.getMenuItemsOrdered(menu)) {
                assertEquals("menu " + menu + " item " + menuItem, menuItem == MainUIData.MENU_ITEM_PLAY_NEXT,
                        data.isMenuItemEnabled(menu, menuItem));
            }
        }

        data.setDefaultMenuItemsEnabled();

        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_REMOVE_FROM_HISTORY));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_HISTORY, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
        assertTrue(data.isMenuItemEnabled(MainUIData.MENU_VIDEOS, MainUIData.MENU_ITEM_NOT_INTERESTED));
        assertFalse(data.isMenuItemEnabled(MainUIData.MENU_SUBSCRIPTIONS, MainUIData.MENU_ITEM_NOT_INTERESTED));
    }

    private static void assertAboveTheSidebarOne(MainUIData data, int menu) {
        assertEquals("menu " + menu, data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_PIN_TO_SIDEBAR) - 1,
                data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP));
    }

    /**
     * Right below Rename playlist in the Playlists menu, Add/Remove from playlist in the others
     */
    private static void assertBelowItsNeighbour(MainUIData data, int menu) {
        long neighbour = menu == MainUIData.MENU_PLAYLISTS ? MainUIData.MENU_ITEM_RENAME_PLAYLIST : MainUIData.MENU_ITEM_ADD_TO_PLAYLIST;
        assertEquals("menu " + menu, data.getMenuItemIndex(menu, neighbour) + 1,
                data.getMenuItemIndex(menu, MainUIData.MENU_ITEM_SAVE_REMOVE_PLAYLIST));
    }

    /**
     * Where Add to Playlists/Delete playlist was by default
     */
    private static void putBelowHomeScreen(List<Long> order) {
        order.remove((Long) MainUIData.MENU_ITEM_SAVE_REMOVE_PLAYLIST);
        order.add(order.indexOf(MainUIData.MENU_ITEM_ADD_TO_HOME_SCREEN) + 1, MainUIData.MENU_ITEM_SAVE_REMOVE_PLAYLIST);
    }

    private static void assertMenus(long menuItem, int... menus) {
        for (int menu = 0; menu < MainUIData.MENU_COUNT; menu++) {
            assertEquals("menu " + menu + " item " + menuItem, contains(menus, menu),
                    getData().getMenuItemsOrdered(menu).contains(menuItem));
        }
    }

    /**
     * Saved like MainUIData did before each menu had its own items and order
     */
    private static String oldMenuSettings(long menuItems, List<Long> menuItemsOrdered) {
        Object[] data = new Object[18];
        data[12] = menuItems;
        data[17] = Helpers.mergeList(menuItemsOrdered);
        return Helpers.mergeData(data);
    }

    /**
     * Each menu's items on and their order, saved like MainUIData did before the subscription group item was on by default
     */
    private static class SavedMenus {
        final long[] items = new long[MainUIData.MENU_COUNT];
        final List<List<Long>> orders = new ArrayList<>();

        /**
         * The defaults then: the subscription group item last and off in each card menu
         */
        static SavedMenus oldDefaults() {
            MainUIData data = getData();
            SavedMenus result = new SavedMenus();

            for (int menu = 0; menu < MainUIData.MENU_COUNT; menu++) {
                List<Long> order = new ArrayList<>(data.getMenuItemsOrdered(menu));

                for (Long menuItem : order) {
                    if (data.isMenuItemEnabled(menu, menuItem)) {
                        result.items[menu] |= menuItem;
                    }
                }

                if (order.remove((Long) MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP)) {
                    order.add(MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP);
                    result.items[menu] &= ~MainUIData.MENU_ITEM_SUBSCRIPTION_GROUP;
                }

                result.orders.add(order);
            }

            return result;
        }

        /**
         * Without the value after the menus (31): that it was moved
         */
        void save() {
            Object[] data = new Object[31];
            List<Long> menuItems = new ArrayList<>();

            for (long menuItem : items) {
                menuItems.add(menuItem);
            }

            data[25] = Helpers.mergeList(menuItems);

            for (int menu = 0; menu < MainUIData.MENU_COUNT; menu++) {
                data[26 + menu] = Helpers.mergeList(orders.get(menu));
            }

            getPrefs().setProfileData(DATA_KEY, Helpers.mergeData(data));
            MainUIData.resetInstanceForTesting();
        }
    }

    /**
     * Saved like MainUIData does, the values after the color scheme left out: the defaults
     */
    private static String sharedSettings(ColorScheme scheme) {
        return Helpers.mergeData(null, 1.0f, 1.0f, scheme.id);
    }

    /**
     * The skin the app shows (Skins). Without one set, as in the other tests, it's the classic one.
     */
    private static void setAppliedSkin(int skinId) {
        Skins.setProvider(new Skins.Provider() {
            @Override
            public List<Integer> getSkinIds() {
                return Arrays.asList(MainUIData.SKIN_CLASSIC, MainUIData.SKIN_HYBRID, MainUIData.SKIN_HYBRID_CLASSIC_PLAYER,
                        MainUIData.SKIN_MODERN);
            }

            @Override
            public int getSkinNameResId(int id) {
                return 0;
            }

            @Override
            public int getAppliedSkinId() {
                return skinId;
            }

            @Override
            public int getAppliedLookId() {
                return skinId;
            }

            @Override
            public SkinTraits getTraits(int id) {
                return SkinTraits.CLASSIC;
            }

            @Override
            public void applyPickedSkin(Context context) {
            }

            @Override
            public boolean isPickedSkinInPlace(Context context) {
                return true;
            }

            @Override
            public boolean replace(Activity activity) {
                return false;
            }
        });
    }

    private static ColorScheme getOtherScheme(MainUIData data, int... ids) {
        for (ColorScheme scheme : data.getColorSchemes()) {
            if (!contains(ids, scheme.id)) {
                return scheme;
            }
        }

        throw new AssertionError("No other color scheme");
    }

    private static boolean contains(int[] ids, int id) {
        for (int item : ids) {
            if (item == id) {
                return true;
            }
        }

        return false;
    }

    private static void clearSaved() {
        TestAccounts.clearProfiles(getPrefs());
        // As at the first start
        getPrefs().setNewProfileForTesting(true);
        MainUIData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static MainUIData getData() {
        return MainUIData.instance(RuntimeEnvironment.getApplication());
    }
}
