package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SettingsLog;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Settings → Debugging. The same for every account.<br/>
 * Synchronized: read and numbered on the main thread when a failure is recorded, and in the background when the report is built.
 */
public class DebuggingData extends DataSaverBase {
    // A value not set yet before one that is gets saved as "null", which reads back as false, not as the default (see
    // DataSaverBase#checkCapacity): every flag here is off by default
    private static final int ACCOUNT_KEYS = 0;
    /**
     * Video IDs are included by default: it's kept as excluded
     */
    private static final int VIDEO_IDS_EXCLUDED = 1;
    private static final int AUTO_SUBMIT = 2;
    private static final int LAST_SUBMITTED_FAILURE_TS = 3;
    private static final int LAST_SUBMISSION_ID = 4;
    private static final int LAST_SUBMISSION_TIME = 5;
    private static final int LAST_APP_EXIT_TS = 6;
    private static final int START_GRAPH = 7;
    private static final int LAST_SUBMITTED_START_TS = 8;
    private static final int LAST_SUBMITTED_DATA_API_CALL_TS = 9;
    private static final int SUPER_LOGGING = 10;
    /**
     * The window being sent and its key, "<window>|<key>" (see #getSubmissionKey), empty when none is pending
     */
    private static final int PENDING_SUBMISSION = 11;
    /**
     * FIX (fork): the settings log's before it had a key of its own: the next of upstream's values would be read from it
     */
    private static final int OLD_SETTINGS_LOG = 12;
    static final String SETTINGS_LOG_DATA = "settings_log_data";
    /**
     * This install's history of submissions: never another install's (see #onBackupRestored)
     */
    private static final int[] HISTORY = {LAST_SUBMITTED_FAILURE_TS, LAST_SUBMISSION_ID, LAST_SUBMISSION_TIME, LAST_APP_EXIT_TS,
            LAST_SUBMITTED_START_TS, LAST_SUBMITTED_DATA_API_CALL_TS, PENDING_SUBMISSION};
    private static final String KEYS_DELIM = ",";
    private static DebuggingData sInstance;
    private final Context mContext;
    private boolean mIsSettingsLogEnabled;

    private DebuggingData(Context context) {
        super(context, true);
        mContext = context.getApplicationContext();
        restoreSettingsLog();
        SettingsLog.setEnabled(context, mIsSettingsLogEnabled);
    }

    public static synchronized DebuggingData instance(Context context) {
        if (sInstance == null) {
            sInstance = new DebuggingData(context);
        }

        return sInstance;
    }

    static void resetInstanceForTesting() {
        sInstance = null;
    }

    /**
     * The submitted player failures have their video IDs. They're always recorded on the device.
     */
    public synchronized boolean isVideoIdsIncluded() {
        return !getBoolean(VIDEO_IDS_EXCLUDED, false);
    }

    public synchronized void setVideoIdsIncluded(boolean include) {
        setBoolean(VIDEO_IDS_EXCLUDED, !include);
    }

    /**
     * When the app starts, the data is submitted if player failures were recorded since the last submission
     */
    public synchronized boolean isAutoSubmitEnabled() {
        return getBoolean(AUTO_SUBMIT, false);
    }

    public synchronized void setAutoSubmitEnabled(boolean enable) {
        setBoolean(AUTO_SUBMIT, enable);
    }

    /**
     * The bug button in the player shows where the time of the video's start went, with its stats (see VideoStartController)
     */
    public synchronized boolean isStartGraphShown() {
        return getBoolean(START_GRAPH, false);
    }

    public synchronized void setStartGraphShown(boolean show) {
        setBoolean(START_GRAPH, show);
    }

    /**
     * Super logging: the app's state and memory are recorded every 2 s, so an exit the next start finds tells its last seconds (see
     * BlackBox)
     */
    public synchronized boolean isSuperLoggingEnabled() {
        return getBoolean(SUPER_LOGGING, false);
    }

    public synchronized void setSuperLoggingEnabled(boolean enable) {
        setBoolean(SUPER_LOGGING, enable);
    }

    /**
     * The settings changed, and what changed them, are recorded on the device (see SettingsLog)
     */
    public synchronized boolean isSettingsLogEnabled() {
        return mIsSettingsLogEnabled;
    }

    public synchronized void setSettingsLogEnabled(boolean enable) {
        SettingsLog.setEnabled(mContext, enable);
        mIsSettingsLogEnabled = enable;
        AppPrefs.instance(mContext).setData(SETTINGS_LOG_DATA, String.valueOf(enable));
    }

    /**
     * FIX (fork): taken from the old place once, saved in its own then, the default too: upstream's next value there would be taken for it
     * and cleared. Not while either is there and can't be read: the default would replace the one set.
     */
    private void restoreSettingsLog() {
        AppPrefs prefs = AppPrefs.instance(mContext);
        String data = prefs.getDataIfReadable(SETTINGS_LOG_DATA);

        if (data == null) {
            return;
        }

        if (!data.isEmpty()) {
            mIsSettingsLogEnabled = Helpers.parseBoolean(data);
            return;
        }

        if (prefs.getDataIfReadable(DebuggingData.class.getSimpleName()) == null) {
            return;
        }

        String old = getString(OLD_SETTINGS_LOG, null);
        boolean isOld = "true".equals(old) || "false".equals(old);
        mIsSettingsLogEnabled = isOld && Helpers.parseBoolean(old);
        prefs.setData(SETTINGS_LOG_DATA, String.valueOf(mIsSettingsLogEnabled));

        if (isOld) {
            setString(OLD_SETTINGS_LOG, null);
        }
    }

    /**
     * The time of the newest player failure submitted, 0 when none was
     */
    public synchronized long getLastSubmittedFailureTs() {
        return Helpers.parseLong(getString(LAST_SUBMITTED_FAILURE_TS, null), 0);
    }

    /**
     * The time of the newest video start submitted, 0 when none was
     */
    public synchronized long getLastSubmittedStartTs() {
        return Helpers.parseLong(getString(LAST_SUBMITTED_START_TS, null), 0);
    }

    /**
     * The time of the newest YouTube Data API request submitted (see DataApiCallLog), 0 when none was
     */
    public synchronized long getLastSubmittedDataApiCallTs() {
        return Helpers.parseLong(getString(LAST_SUBMITTED_DATA_API_CALL_TS, null), 0);
    }

    public synchronized void setLastSubmittedDataApiCallTs(long ts) {
        setString(LAST_SUBMITTED_DATA_API_CALL_TS, String.valueOf(ts));
    }

    /**
     * The ID the server gave the last submission, null when there was none
     */
    @Nullable
    public synchronized String getLastSubmissionId() {
        return getString(LAST_SUBMISSION_ID, null);
    }

    public synchronized long getLastSubmissionTime() {
        return Helpers.parseLong(getString(LAST_SUBMISSION_TIME, null), 0);
    }

    public synchronized void setLastSubmission(String id, long newestFailureTs, long newestStartTs, long time) {
        setString(LAST_SUBMITTED_FAILURE_TS, String.valueOf(newestFailureTs));
        setString(LAST_SUBMITTED_START_TS, String.valueOf(newestStartTs));
        setString(LAST_SUBMISSION_ID, id);
        setString(LAST_SUBMISSION_TIME, String.valueOf(time));
        // Stored: the next window is another
        setString(PENDING_SUBMISSION, "");
    }

    /**
     * The key a submission of the window is sent with (see DataSubmitter#send): the same window sent again has the same one, and the
     * server answers it with the ID it gave it, its answer lost the first time. YXRBF971 was M90SRQ58 byte for byte: the answer to
     * M90SRQ58 never reached the device on a line that dropped connections to Google, both named 07GRPCHC as their previous, and the
     * window was stored twice. Another window (more recorded since, or the last submission another) gets a new key.
     *
     * @param window what's unsent, e.g. its newest times and the last submission's ID
     */
    public synchronized String getSubmissionKey(String window) {
        String pending = getString(PENDING_SUBMISSION, null);
        int split = pending != null ? pending.lastIndexOf('|') : -1;

        if (split > 0 && pending.substring(0, split).equals(window) && split + 1 < pending.length()) {
            return pending.substring(split + 1);
        }

        String key = UUID.randomUUID().toString();
        setString(PENDING_SUBMISSION, window + "|" + key);

        return key;
    }

    /**
     * Of the newest app exit recorded (see AppExits), 0 when none was
     */
    public synchronized long getLastAppExitTs() {
        return Helpers.parseLong(getString(LAST_APP_EXIT_TS, null), 0);
    }

    public synchronized void setLastAppExitTs(long ts) {
        setString(LAST_APP_EXIT_TS, String.valueOf(ts));
    }

    /**
     * A backup was restored over this install's data (see BackupAndRestoreManager#restoreData): its settings are taken, its history
     * of submissions isn't. That was the other install's: XF9KYTK1, a tablet, named YNM4W0VE, a TV box's, as its previous
     * submission, and the newest failure, start and app exit the box had submitted or recorded would have kept this one's older ones
     * from ever being sent (a clock that was ahead). Called on the instance loaded before the restore, whose values are this
     * install's. Written to the file restored, which is read when the app starts again: a save of the values in memory is skipped
     * when they're the ones it saved last, whatever the restore put in the file.
     */
    public synchronized void onBackupRestored(Context context) {
        File file = getFile(context);
        String[] restored = Helpers.splitData(FileHelpers.getFileContents(file));

        // None restored: this install's file stayed as it was
        if (restored == null) {
            return;
        }

        List<Object> values = new ArrayList<Object>(Arrays.asList(restored));

        for (int index : HISTORY) {
            while (values.size() <= index) {
                values.add(null);
            }

            values.set(index, getString(index, null));
        }

        FileHelpers.stringToFileAtomic(Helpers.mergeData(values.toArray()), file);
    }

    /**
     * Where AppPrefs keeps the values (see SharedPreferencesBase#getData), read as the file is: the prefs migrate a missing one. In the
     * prefs' own files dir, by their context: the one they read the values from when the app starts again.
     */
    private static File getFile(Context context) {
        String dataKey = DebuggingData.class.getSimpleName();
        AppPrefs prefs = AppPrefs.instance(context);

        return new File(FileHelpers.getFilesDir(prefs.getContext()), prefs.getPrefsDir() + "/" + dataKey);
    }

    /**
     * Of the account in use, see {@link #getAccountNumber(Account)}
     */
    public int getAccountNumber() {
        return getAccountNumber(MediaServiceManager.instance().getSelectedAccount());
    }

    /**
     * Tells the accounts apart without naming them: 1, 2, 3… in the order this device first saw them, 0 when signed out.
     * Only a hash of the account's profile name is kept, to know it again.
     */
    public synchronized int getAccountNumber(@Nullable Account account) {
        String profileName = account != null ? account.getProfileName() : null;

        if (profileName == null) {
            return 0;
        }

        String key = hash(profileName);
        List<String> keys = getAccountKeys();
        int index = keys.indexOf(key);

        if (index == -1) {
            keys.add(key);
            setString(ACCOUNT_KEYS, Helpers.join(KEYS_DELIM, keys.toArray(new CharSequence[0])));
            index = keys.size() - 1;
        }

        return index + 1;
    }

    private List<String> getAccountKeys() {
        String keys = getString(ACCOUNT_KEYS, null);

        return keys == null || keys.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(keys.split(KEYS_DELIM)));
    }

    /**
     * The first 64 bits of SHA-256, in hex: enough to tell a device's few accounts apart
     */
    private static String hash(String profileName) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(profileName.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();

            for (int i = 0; i < 8; i++) {
                result.append(Character.forDigit((digest[i] >> 4) & 0xF, 16)).append(Character.forDigit(digest[i] & 0xF, 16));
            }

            return result.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Android has SHA-256
        }
    }
}
