package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.youtubeapi.service.ServiceProfileData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/**
 * A restored backup without accounts doesn't sign the user out: the accounts taken out before the restore are put back, and the
 * selected one takes the backup's settings, the ones of no account
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class RestoredAccountsTest {
    private static final String ACCOUNTS = "the accounts signed in here";
    private static final String MARKER = "restored_settings_profile_name"; // see AppPrefs

    @Before
    public void setUp() {
        clear();
    }

    @After
    public void tearDown() {
        clear();
    }

    @Test
    public void backupWithoutAccounts_accountsPutBack() {
        new RestoredAccounts(getContext(), ACCOUNTS, "First").putBack();

        assertEquals(ACCOUNTS, FileHelpers.getFileContents(getAccountsFile()));
        // The app's settings are taken when it starts again
        assertEquals("First", FileHelpers.getFileContents(getMarker()));
    }

    /**
     * Its accounts were all removed before it was made: none is kept as a space
     */
    @Test
    public void backupWithRemovedAccounts_accountsPutBack() {
        FileHelpers.stringToFileAtomic(" ", getAccountsFile());

        new RestoredAccounts(getContext(), ACCOUNTS, "First").putBack();

        assertEquals(ACCOUNTS, FileHelpers.getFileContents(getAccountsFile()));
    }

    @Test
    public void backupWithAccounts_itsAccountsStay() {
        FileHelpers.stringToFileAtomic("the backup's accounts", getAccountsFile());

        new RestoredAccounts(getContext(), ACCOUNTS, "First").putBack();

        assertEquals("the backup's accounts", FileHelpers.getFileContents(getAccountsFile()));
        assertFalse(getMarker().exists());
    }

    /**
     * From before the accounts had a file: they're in GlobalPreferences' own preferences, and moved to the file at the start
     */
    @Test
    public void backupWithAccountsInItsPreferences_itsAccountsStay() {
        FileHelpers.stringToFileAtomic("<map><string name=\"media_service_account_data\">the backup's accounts</string></map>",
                getGlobalPreferencesFile());

        new RestoredAccounts(getContext(), ACCOUNTS, "First").putBack();

        assertNull(FileHelpers.getFileContents(getAccountsFile()));
        assertFalse(getMarker().exists());
    }

    /**
     * None was selected: the backup's settings are None's, as they were
     */
    @Test
    public void noneSelected_onlyTheAccountsPutBack() {
        FileHelpers.stringToFileAtomic("none's groups", getServiceFile("anonymous_" + ServiceProfileData.SUBSCRIPTION_GROUPS));
        FileHelpers.stringToFileAtomic("first's groups", getServiceFile("First_" + ServiceProfileData.SUBSCRIPTION_GROUPS));

        new RestoredAccounts(getContext(), ACCOUNTS, null).putBack();

        assertEquals(ACCOUNTS, FileHelpers.getFileContents(getAccountsFile()));
        assertFalse(getMarker().exists());
        assertEquals("first's groups", FileHelpers.getFileContents(getServiceFile("First_" + ServiceProfileData.SUBSCRIPTION_GROUPS)));
    }

    /**
     * Its subscription groups, playlists kept on the device and search tags are the backup's too: None's, or none
     */
    @Test
    public void selectedAccountTakesTheServicesDataOfNone() {
        FileHelpers.stringToFileAtomic("none's groups", getServiceFile("anonymous_" + ServiceProfileData.SUBSCRIPTION_GROUPS));
        FileHelpers.stringToFileAtomic("first's groups", getServiceFile("First_" + ServiceProfileData.SUBSCRIPTION_GROUPS));
        FileHelpers.stringToFileAtomic("first's tags", getServiceFile("First_" + ServiceProfileData.SEARCH_TAGS));

        new RestoredAccounts(getContext(), ACCOUNTS, "First").putBack();

        assertEquals("none's groups", FileHelpers.getFileContents(getServiceFile("First_" + ServiceProfileData.SUBSCRIPTION_GROUPS)));
        assertFalse(getServiceFile("First_" + ServiceProfileData.SEARCH_TAGS).exists());
    }

    /**
     * None were signed in here: nothing to put back
     */
    @Test
    public void noAccountsHere_nothingPutBack() {
        new RestoredAccounts(getContext(), null, null).putBack();

        assertNull(FileHelpers.getFileContents(getAccountsFile()));
    }

    private static void clear() {
        FileHelpers.delete(getAccountsFile());
        FileHelpers.delete(getGlobalPreferencesFile());
        FileHelpers.delete(getMarker());

        for (String profile : new String[] {"anonymous_", "First_"}) {
            for (String key : new String[] {ServiceProfileData.SUBSCRIPTION_GROUPS, ServiceProfileData.PLAYLIST_GROUPS,
                    ServiceProfileData.SEARCH_TAGS}) {
                FileHelpers.delete(getServiceFile(profile + key));
            }
        }
    }

    private static File getAccountsFile() {
        return new File(getContext().getFilesDir(), "global_prefs/media_service_account_data"); // see GlobalPreferences
    }

    private static File getGlobalPreferencesFile() {
        return new File(new File(getContext().getApplicationInfo().dataDir, "shared_prefs"), GlobalPreferences.class.getName() + ".xml");
    }

    private static File getMarker() {
        return AppPrefs.instance(getContext()).getDataFile(MARKER);
    }

    private static File getServiceFile(String name) {
        return new File(new File(getContext().getFilesDir(), ServiceProfileData.PREFS_DIR), name);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
