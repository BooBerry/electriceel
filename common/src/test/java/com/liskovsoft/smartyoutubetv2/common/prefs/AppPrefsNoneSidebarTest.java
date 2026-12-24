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
 * The sidebar set up before signing in: the account picked from None that has no sidebar of its own yet starts from it, once.
 * An account picked from another account starts from the default one.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AppPrefsNoneSidebarTest {
    @Before
    public void setUp() {
        // One made by another test would save the default sidebar of each profile picked (see SidebarService.restoreState)
        SidebarServiceTesting.reset();
        getPrefs().onAccountChanged(null); // None
        TestAccounts.clearSaved(getPrefs(), AppPrefs.SIDEBAR_DATA);
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        TestAccounts.clearSaved(getPrefs(), AppPrefs.SIDEBAR_DATA);
    }

    @Test
    public void accountSignedInTakesNonesSidebar() {
        AppPrefs prefs = getPrefs();
        prefs.setSidebarData("none's");

        prefs.onAccountChanged(TestAccounts.FIRST);

        assertEquals("none's", prefs.getSidebarData());

        prefs.onAccountChanged(null);

        assertEquals("none's", prefs.getSidebarData());
    }

    /**
     * Saved, it's the account's own: a later change of None's isn't taken
     */
    @Test
    public void takenOnce() {
        AppPrefs prefs = getPrefs();
        prefs.setSidebarData("none's");
        prefs.onAccountChanged(TestAccounts.FIRST);
        prefs.onAccountChanged(null);

        prefs.setSidebarData("none's, changed");
        prefs.onAccountChanged(TestAccounts.FIRST);

        assertEquals("none's", prefs.getSidebarData());
    }

    @Test
    public void accountsOwnSidebarKept() {
        AppPrefs prefs = getPrefs();
        prefs.onAccountChanged(TestAccounts.FIRST);
        prefs.setSidebarData("first's");
        prefs.onAccountChanged(null);
        prefs.setSidebarData("none's");

        prefs.onAccountChanged(TestAccounts.FIRST);

        assertEquals("first's", prefs.getSidebarData());
    }

    /**
     * Picked from another account: the default sidebar, as the other settings start from the defaults
     */
    @Test
    public void accountPickedFromAnotherStartsFromTheDefault() {
        AppPrefs prefs = getPrefs();
        prefs.onAccountChanged(TestAccounts.FIRST);
        prefs.setSidebarData("first's");

        prefs.onAccountChanged(TestAccounts.SECOND);

        assertTrue(TextUtils.isEmpty(prefs.getSidebarData()));
    }

    /**
     * None never set up a sidebar: the account starts from the default one
     */
    @Test
    public void noneWithoutSidebarLeavesTheDefault() {
        AppPrefs prefs = getPrefs();

        prefs.onAccountChanged(TestAccounts.FIRST);

        assertTrue(TextUtils.isEmpty(prefs.getSidebarData()));
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }
}
