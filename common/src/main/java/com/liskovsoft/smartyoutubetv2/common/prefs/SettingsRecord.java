package com.liskovsoft.smartyoutubetv2.common.prefs;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;

import java.util.Arrays;

/**
 * FIX (fork): a data file of the profile with a few settings of the fork's, saved together. While it's there and can't be read, the
 * settings are their defaults, or as changed meanwhile, and nothing is written over it. It's read again at each use and before each
 * save, and the changes are kept over it (see AppPrefs#getProfileDataIfReadable).
 */
class SettingsRecord {
    private final AppPrefs mPrefs;
    private final String mKey;
    private final Object[] mDefaults;
    private final String[] mValues; // null for the default
    // Changed while the file couldn't be read, not saved yet
    private final boolean[] mIsEdited;
    private boolean mIsUnread;

    /**
     * Not read yet (see read)
     */
    SettingsRecord(AppPrefs prefs, String key, Object... defaults) {
        mPrefs = prefs;
        mKey = key;
        mDefaults = defaults;
        mValues = new String[defaults.length];
        mIsEdited = new boolean[defaults.length];
    }

    /**
     * @param isSameAccount what's changed and not saved yet is kept, and saved if the file can be read
     */
    synchronized void read(boolean isSameAccount) {
        if (!isSameAccount) {
            clearEdits();
        }

        readFile();

        if (isSameAccount) {
            saveEdits();
        }
    }

    synchronized boolean getBoolean(int index) {
        return Helpers.parseBoolean(get(index));
    }

    synchronized int getInt(int index) {
        return Helpers.parseInt(get(index), (int) mDefaults[index]);
    }

    synchronized String get(int index) {
        if (mIsUnread && mPrefs.isProfileDataReadable(mKey)) {
            readFile();
        }

        return mValues[index] != null ? mValues[index] : String.valueOf(mDefaults[index]);
    }

    /**
     * Not saved yet (see save)
     */
    synchronized void set(int index, Object value) {
        readAgain();
        mValues[index] = String.valueOf(value);
        mIsEdited[index] |= mIsUnread;
    }

    /**
     * Once the file can be read, else its settings would be saved as the defaults
     */
    synchronized void save() {
        readAgain();

        if (mIsUnread) {
            return;
        }

        String[] values = new String[mValues.length];

        for (int i = 0; i < values.length; i++) {
            values[i] = get(i);
        }

        mPrefs.setProfileData(mKey, Helpers.mergeData((Object[]) values));
        clearEdits();
    }

    /**
     * What was changed while the file couldn't be read, if anything
     */
    synchronized void saveEdits() {
        for (boolean isEdited : mIsEdited) {
            if (isEdited) {
                save();
                return;
            }
        }
    }

    /**
     * The saved values as they're used now, e.g. of an older version
     */
    @Nullable
    protected String[] convert(String[] saved) {
        return saved;
    }

    private void readAgain() {
        if (mIsUnread) {
            readFile();
        }
    }

    private void readFile() {
        String data = mPrefs.getProfileDataIfReadable(mKey);
        String[] saved = data == null || data.trim().isEmpty() ? null : convert(Helpers.splitData(data));
        mIsUnread = data == null;

        for (int i = 0; i < mValues.length; i++) {
            if (!mIsEdited[i]) {
                mValues[i] = saved != null && i < saved.length ? saved[i] : null;
            }
        }
    }

    private void clearEdits() {
        Arrays.fill(mIsEdited, false);
    }
}
