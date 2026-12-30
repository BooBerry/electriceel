package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase;

import java.io.File;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Signed in accounts for the settings each account has its own of: only the name (its profile) matters
 */
final class TestAccounts {
    static final Account FIRST = named("First");
    static final Account SECOND = named("Second");

    private TestAccounts() {
    }

    /**
     * AppPrefs outlives the test, so do the saved values: the shared ones and the ones of each account the tests use
     */
    static void clearSaved(AppPrefs prefs, String key) {
        File unreadable = prefs.getDataFile("anonymous_" + key);

        // Left by a test that failed (see makeUnreadable)
        if (unreadable.isDirectory()) {
            assertTrue(unreadable.delete());
        }

        prefs.setData(key, "");
        prefs.setData("anonymous_" + key, "");
        prefs.setData(FIRST.getName() + "_" + key, "");
        prefs.setData(SECOND.getName() + "_" + key, "");
    }

    /**
     * Every setting of the profiles the tests use, as before their first start: a profile picked is new (see
     * AppPrefs.isNewProfile), whatever another test saved
     */
    static void clearProfiles(AppPrefs prefs) {
        for (String key : AppPrefs.getProfileKeys()) {
            clearSaved(prefs, key);
        }
    }

    /**
     * None's setting there, but not to be read: a directory in its file's place, which root can't read either
     */
    static void makeUnreadable(AppPrefs prefs, String key) {
        SharedPreferencesBase.awaitWrites();
        File file = prefs.getDataFile("anonymous_" + key);
        assertTrue(!file.exists() || file.delete());
        assertTrue(file.mkdirs());
        File temp = prefs.getDataFile("anonymous_" + key + ".tmp");
        assertTrue(!temp.exists() || temp.delete());
    }

    /**
     * Since makeUnreadable: a save that can't replace the directory leaves its temporary file
     */
    static void assertNotSaved(AppPrefs prefs, String key) {
        SharedPreferencesBase.awaitWrites();
        assertFalse(key, prefs.getDataFile("anonymous_" + key + ".tmp").exists());
    }

    /**
     * To be read again, as it was saved
     */
    static void makeReadable(AppPrefs prefs, String key, String data) {
        SharedPreferencesBase.awaitWrites();
        File file = prefs.getDataFile("anonymous_" + key);
        assertTrue(file.delete());
        // Not setData: the same as it saved last isn't written again
        FileHelpers.stringToFileAtomic(data, file);
    }

    static Account named(String name) {
        return withProfile(name, null, name.replace(" ", "_"), null);
    }

    /**
     * @param profileName the settings are kept under it (see Account.getProfileName)
     * @param sharedProfileName shared with the others of its name before (see Account.getSharedProfileName)
     */
    static Account withProfile(String name, String email, String profileName, String sharedProfileName) {
        return new Account() {
            @Override
            public int getId() {
                return profileName.hashCode();
            }

            @Override
            public String getName() {
                return name;
            }

            @Override
            public String getEmail() {
                return email;
            }

            @Override
            public String getAvatarImageUrl() {
                return null;
            }

            @Override
            public boolean isSelected() {
                return true;
            }

            @Override
            public boolean isEmpty() {
                return false;
            }

            @Override
            public String getProfileName() {
                return profileName;
            }

            @Override
            public boolean hasChannel() {
                return true;
            }

            @Override
            public String getSharedProfileName() {
                return sharedProfileName;
            }
        };
    }
}
