package com.liskovsoft.smartyoutubetv2.common.prefs;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;

import java.util.ArrayList;
import java.util.List;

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
    // By the setting: its changes not saved yet, in their order. Made again on the saved value once it's read.
    private final List<List<Change>> mChanges = new ArrayList<>();
    private boolean mIsUnread;

    interface Change {
        String apply(String value);
    }

    /**
     * Not read yet (see read)
     */
    SettingsRecord(AppPrefs prefs, String key, Object... defaults) {
        mPrefs = prefs;
        mKey = key;
        mDefaults = defaults;
        mValues = new String[defaults.length];

        for (int i = 0; i < defaults.length; i++) {
            mChanges.add(new ArrayList<>());
        }
    }

    /**
     * @param isSameAccount what's changed and not saved yet is kept (see saveEdits)
     */
    synchronized void read(boolean isSameAccount) {
        if (!isSameAccount) {
            clearEdits();
        }

        readFile();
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
        mChanges.get(index).clear();
        change(index, old -> String.valueOf(value));
    }

    /**
     * A part of a setting, e.g. an item of a list: the others stay as saved, also when they can't be read yet. Not saved yet (see save).
     */
    synchronized void change(int index, Change change) {
        readAgain();
        mChanges.get(index).add(change);
        mValues[index] = change.apply(get(index));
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
     * What was changed and not saved yet, if anything
     */
    synchronized void saveEdits() {
        if (hasEdits()) {
            save();
        }
    }

    synchronized boolean hasEdits() {
        for (List<Change> changes : mChanges) {
            if (!changes.isEmpty()) {
                return true;
            }
        }

        return false;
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
            mValues[i] = saved != null && i < saved.length ? saved[i] : null;

            for (Change change : mChanges.get(i)) {
                mValues[i] = change.apply(mValues[i] != null ? mValues[i] : String.valueOf(mDefaults[i]));
            }
        }
    }

    private void clearEdits() {
        for (List<Change> changes : mChanges) {
            changes.clear();
        }
    }
}
