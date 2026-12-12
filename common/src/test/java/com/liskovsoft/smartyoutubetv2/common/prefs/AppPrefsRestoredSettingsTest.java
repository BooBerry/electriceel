package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.text.TextUtils;

import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarServiceTesting;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A backup made without an account restored while an account was selected: the account stays, and the backup's settings, the ones
 * of no account, become the account's own when the app starts again (see RestoredAccounts)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AppPrefsRestoredSettingsTest {
    private static final String[] KEYS = {
            GeneralData.GENERAL_DATA, AppPrefs.SIDEBAR_DATA, "state_updater_data", KeywordFilterData.KEYWORD_FILTER_DATA,
            AppPrefs.HOME_SCREEN_CHANNELS_DATA
    }; // see AppPrefs

    @Before
    public void setUp() {
        // One made by another test would save the default sidebar of each profile picked (see SidebarService.restoreState)
        SidebarServiceTesting.reset();
        getPrefs().onAccountChanged(null); // the backup's: no account
        getPrefs().resetSharedSettingsProfileForTesting();
        clearSaved();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().takeRestoredSettings(null); // the marker a test left
        getPrefs().onAccountChanged(null);
        getPrefs().resetSharedSettingsProfileForTesting();
        clearSaved();
    }

    @Test
    public void backupsSettingsBecomeTheAccounts() {
        AppPrefs prefs = getPrefs();
        prefs.setProfileData(GeneralData.GENERAL_DATA, "backup's");
        prefs.setSidebarData("backup's sidebar");
        prefs.setData(prefs.getStateUpdaterKey(), "backup's history");
        prefs.setData("First_" + GeneralData.GENERAL_DATA, "first's");
        prefs.setData("First_" + AppPrefs.SIDEBAR_DATA, "first's sidebar");
        prefs.setData("First_" + KeywordFilterData.KEYWORD_FILTER_DATA, "first's filter");

        prefs.setRestoredSettingsProfile("First");
        prefs.takeRestoredSettings(TestAccounts.FIRST);
        prefs.onAccountChanged(TestAccounts.FIRST);

        assertEquals("backup's", prefs.getProfileData(GeneralData.GENERAL_DATA));
        assertEquals("backup's sidebar", prefs.getSidebarData());
        assertEquals("backup's history", prefs.getStateUpdaterData());
        // The backup has none: the defaults
        assertTrue(TextUtils.isEmpty(prefs.getProfileData(KeywordFilterData.KEYWORD_FILTER_DATA)));
    }

    /**
     * The launcher would show each channel twice
     */
    @Test
    public void homeScreenChannelsStayTheAccounts() {
        AppPrefs prefs = getPrefs();
        prefs.setHomeScreenChannelsData("backup's channels");
        prefs.setData("First_" + AppPrefs.HOME_SCREEN_CHANNELS_DATA, "first's channels");

        prefs.setRestoredSettingsProfile("First");
        prefs.takeRestoredSettings(TestAccounts.FIRST);
        prefs.onAccountChanged(TestAccounts.FIRST);

        assertEquals("first's channels", prefs.getHomeScreenChannelsData());
    }

    /**
     * Shared settings (e.g. SmartTube's backup): no account read them, and the account takes them
     */
    @Test
    public void sharedSettingsBecomeTheAccounts() {
        AppPrefs prefs = getPrefs();
        prefs.initSharedSettingsProfile(); // no account's
        prefs.setData(GeneralData.GENERAL_DATA, "shared");

        prefs.setRestoredSettingsProfile("First");
        prefs.takeRestoredSettings(TestAccounts.FIRST);
        prefs.onAccountChanged(TestAccounts.FIRST);

        assertEquals("shared", prefs.getProfileData(GeneralData.GENERAL_DATA));
    }

    /**
     * Another account was selected at the start: it keeps its own. Once: the next start takes nothing.
     */
    @Test
    public void onlyTheAccountSelectedAtTheRestore() {
        AppPrefs prefs = getPrefs();
        prefs.setProfileData(GeneralData.GENERAL_DATA, "backup's");
        prefs.setData("Second_" + GeneralData.GENERAL_DATA, "second's");
        prefs.setData("First_" + GeneralData.GENERAL_DATA, "first's");

        prefs.setRestoredSettingsProfile("First");
        prefs.takeRestoredSettings(TestAccounts.SECOND);
        prefs.takeRestoredSettings(TestAccounts.FIRST);

        assertEquals("second's", prefs.getData("Second_" + GeneralData.GENERAL_DATA));
        assertEquals("first's", prefs.getData("First_" + GeneralData.GENERAL_DATA));
    }

    @Test
    public void noRestoreNoChange() {
        AppPrefs prefs = getPrefs();
        prefs.setProfileData(GeneralData.GENERAL_DATA, "none's");
        prefs.setData("First_" + GeneralData.GENERAL_DATA, "first's");

        prefs.takeRestoredSettings(TestAccounts.FIRST);

        assertEquals("first's", prefs.getData("First_" + GeneralData.GENERAL_DATA));
    }

    private static void clearSaved() {
        for (String key : KEYS) {
            TestAccounts.clearSaved(getPrefs(), key);
        }
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }
}
