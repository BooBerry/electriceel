package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.youtubeapi.service.ServiceProfileData;

import java.io.File;

/**
 * The accounts signed in here stay over a restored backup that has none (e.g. made before signing in, or after every account was
 * removed): restoring it signed the user out. Then the backup's settings, the ones of no account, become the selected account's,
 * in place of the ones it had: the app's when it starts again (see AppPrefs#takeRestoredSettings), the services' right away.
 * Taken out before the restore copies the backup's files, put back after (see BackupAndRestoreManager, GDriveBackupManager).
 */
final class RestoredAccounts {
    /**
     * Where GlobalPreferences keeps the accounts: its dir and key (see SharedPreferencesBase#getData)
     */
    private static final String ACCOUNTS_FILE = "global_prefs/media_service_account_data";
    /**
     * The accounts in GlobalPreferences' own preferences: a backup from before they were moved to their file
     */
    private static final String ACCOUNTS_PREFS_ENTRY = "name=\"media_service_account_data\"";
    /**
     * The services' data each account has its own of that's the user's, not YouTube's (see ServiceProfileData)
     */
    private static final String[] SERVICE_KEYS = {
            ServiceProfileData.SUBSCRIPTION_GROUPS, ServiceProfileData.PLAYLIST_GROUPS, ServiceProfileData.SEARCH_TAGS
    };
    private final Context mContext;
    @Nullable
    private final String mAccounts;
    @Nullable
    private final String mProfileName;

    @VisibleForTesting
    RestoredAccounts(Context context, @Nullable String accounts, @Nullable String profileName) {
        mContext = context;
        mAccounts = accounts;
        mProfileName = profileName;
    }

    /**
     * Before the restore copies the backup's files: the accounts are taken out, so that after it they're the backup's, or none.
     * Kept with the profile of the selected one.
     */
    static RestoredAccounts takeOut(Context context) {
        File file = getAccountsFile(context);
        String accounts = FileHelpers.getFileContents(file);
        Account selected = MediaServiceManager.instance().getSelectedAccount();
        FileHelpers.delete(file);

        return new RestoredAccounts(context, accounts, selected != null ? selected.getProfileName() : null);
    }

    /**
     * After the restore copied the backup's files, before the app closes: the backup has no accounts, so the ones taken out are put
     * back, and the selected one takes the backup's settings. With None selected they're None's, as they were in the backup.
     */
    void putBack() {
        if (isEmpty(mAccounts) || !isEmpty(FileHelpers.getFileContents(getAccountsFile(mContext))) || hasAccountsInPrefs()) {
            return;
        }

        FileHelpers.stringToFileAtomic(mAccounts, getAccountsFile(mContext));

        if (mProfileName == null) {
            return;
        }

        AppPrefs.instance(mContext).setRestoredSettingsProfile(mProfileName);
        takeServiceData(mProfileName);
    }

    /**
     * The services' data of no account becomes the account's: its subscription groups, playlists kept on the device and search
     * tags. Written as files, as the restore's are: the services read them when the app starts again.
     */
    private void takeServiceData(String profileName) {
        File dir = new File(FileHelpers.getFilesDir(mContext), ServiceProfileData.PREFS_DIR);

        for (String key : SERVICE_KEYS) {
            String data = FileHelpers.getFileContents(new File(dir, ServiceProfileData.dataKey(null, key)));
            File to = new File(dir, profileName + "_" + key);

            if (data != null) {
                FileHelpers.stringToFileAtomic(data, to);
            } else {
                // None had none: the account has none either
                FileHelpers.delete(to);
            }
        }
    }

    private boolean hasAccountsInPrefs() {
        File prefs = new File(new File(mContext.getApplicationInfo().dataDir, "shared_prefs"), GlobalPreferences.class.getName() + ".xml");
        String contents = FileHelpers.getFileContents(prefs);

        return contents != null && contents.contains(ACCOUNTS_PREFS_ENTRY);
    }

    private static File getAccountsFile(Context context) {
        return new File(FileHelpers.getFilesDir(context), ACCOUNTS_FILE);
    }

    /**
     * No accounts are kept as a space (see Helpers.mergeArray)
     */
    private static boolean isEmpty(@Nullable String accounts) {
        return accounts == null || accounts.trim().isEmpty();
    }
}
