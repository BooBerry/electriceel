package com.liskovsoft.smartyoutubetv2.common.prefs.common;

import android.content.Context;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SettingsLog;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The values are read and set on several threads (e.g. the filters of the cards), and read again on the main thread when the account or
 * a sync changes them. What's saved and can't be read isn't taken for nothing saved: it's tried again till it can be (see readAgain).
 * <br/>
 * Its own listener of the account, not one in a field (see AppPrefs.addListener): only the constructor read the field, so R8 removed it
 * from the releases, the listener was collected, and the values stayed those of the account the app was started in.
 */
public abstract class DataSaverBase extends DataChangeBase implements ProfileChangeListener {
    private static final String TAG = DataSaverBase.class.getSimpleName();
    /**
     * A save waits this long for the values that couldn't be read (see persistStateInt)
     */
    private static final long SAVE_AGAIN_DELAY_MS = 10_000;
    private final AppPrefs mAppPrefs;
    private final boolean mPersistImmediately;
    private final boolean mIsProfileData;
    private final String mDataKey;
    private final Object mLock = new Object();
    private final List<Object> mValues; // guarded by mLock
    // The saved values couldn't be read: the ones here are only those set since, the others give their defaults. Guarded by mLock.
    private boolean mIsUnread;
    private final Runnable mOnReadAgain = this::onDataChange;
    private final PendingSave mPersistStateInt = new PendingSave(this::persistStateInt);

    private interface Converter {
        Object convert(String input);
    }

    public DataSaverBase(Context context) {
        this(context, false);
    }

    public DataSaverBase(Context context, boolean persistImmediately) {
        this(context, persistImmediately, false);
    }

    /**
     * @param isProfileData each account has its own values (see AppPrefs.PROFILE_DATA_KEYS)
     */
    public DataSaverBase(Context context, boolean persistImmediately, boolean isProfileData) {
        this(context, persistImmediately, isProfileData, null);
    }

    /**
     * @param isProfileData each account has its own values (see AppPrefs.PROFILE_DATA_KEYS)
     * @param dataKey the name the values are saved under, or null for the name of the class (e.g. several instances of one class)
     */
    public DataSaverBase(Context context, boolean persistImmediately, boolean isProfileData, String dataKey) {
        mAppPrefs = AppPrefs.instance(context);
        mPersistImmediately = persistImmediately;
        mIsProfileData = isProfileData;
        mDataKey = dataKey != null ? dataKey : this.getClass().getSimpleName();
        mValues = new ArrayList<>();

        // Before the values are read: an account picked in between, on another thread, would be missed, and the values of the account
        // before kept for the rest of the run
        if (isProfileData) {
            mAppPrefs.addListener(this);
        }

        restoreState();
    }

    protected boolean getBoolean(int index) {
        return getBoolean(index, false);
    }

    protected boolean getBoolean(int index, boolean defaultValue) {
        return getValue(index, defaultValue, Helpers::parseBoolean);
    }

    protected void setBoolean(int index, boolean value) {
        setValue(index, value);
    }

    protected int getInt(int index) {
        return getInt(index, -1);
    }

    protected int getInt(int index, int defaultValue) {
        return getValue(index, defaultValue, Helpers::parseInt);
    }

    protected void setInt(int index, int value) {
        setValue(index, value);
    }

    protected String getString(int index, String defaultValue) {
        return getValue(index, defaultValue, Helpers::parseStr);
    }

    protected void setString(int index, String value) {
        setValue(index, value);
    }

    @SuppressWarnings("unchecked")
    private <T> T getValue(int index, T defaultValue, Converter converter) {
        // Together: the values read again in between (see onProfileChanged) would get the converted one of before
        synchronized (mLock) {
            readAgain();

            if (index >= mValues.size() || mValues.get(index) == null) {
                return defaultValue;
            }

            Object rawValue = mValues.get(index);
            if (rawValue instanceof String) {
                Object value = converter.convert((String) rawValue);
                mValues.set(index, value);
                return (T) value;
            } else {
                return (T) rawValue;
            }
        }
    }

    private <T> void setValue(int index, T value) {
        synchronized (mLock) {
            readAgain();
            checkCapacity(index);
            mValues.set(index, value);
        }

        persistState();
    }

    private void checkCapacity(int index) {
        int size = mValues.size();
        if (size <= index) { // fill with nulls
            for (int i = size; i <= index; i++) {
                mValues.add(null);
            }
        }
    }

    private void restoreState() {
        synchronized (mLock) {
            mValues.clear();
            mIsUnread = false;

            try {
                readSaved();
            } catch (IOException e) {
                Log.e(TAG, "Can't read %s, tried again when it's used: %s", mDataKey, e.getMessage());
                mIsUnread = true;
            }
        }
    }

    /**
     * The saved values couldn't be read before: tried again at each use, so they're the ones used as soon as they can be read, not at
     * the next start. Called with the lock held.
     */
    private void readAgain() {
        if (!mIsUnread) {
            return;
        }

        try {
            readSaved();
        } catch (IOException e) {
            return; // said when it was read first
        }

        Log.d(TAG, "%s is read now", mDataKey);
        mIsUnread = false;
        // Not here: the lock is held, maybe off the main thread
        Utils.post(mOnReadAgain);
    }

    /**
     * Takes the saved values. The ones set here while they couldn't be read stay: they're newer. Called with the lock held.
     */
    private void readSaved() throws IOException {
        String[] split = Helpers.splitData(mIsProfileData ? mAppPrefs.readProfileData(mDataKey) : mAppPrefs.readData(mDataKey));

        if (split == null) {
            return;
        }

        for (int i = 0; i < split.length; i++) {
            if (i >= mValues.size()) {
                mValues.add(split[i]);
            } else if (mValues.get(i) == null) {
                mValues.set(i, split[i]);
            }
        }
    }

    public void persistNow() {
        mPersistStateInt.post();
    }

    private void persistState() {
        onDataChange();

        if (mPersistImmediately) {
            mPersistStateInt.post();
        } else {
            mPersistStateInt.postDelayed(10_000);
        }
    }

    private void persistStateInt() {
        String data;

        synchronized (mLock) {
            readAgain();

            if (mIsUnread) {
                // The values that couldn't be read would be replaced with the defaults
                mPersistStateInt.postDelayed(SAVE_AGAIN_DELAY_MS);
                return;
            }

            data = Helpers.mergeData(mValues.toArray());
        }

        if (mIsProfileData) {
            mAppPrefs.setProfileData(mDataKey, data);
        } else {
            if (SettingsLog.isEnabled()) {
                SettingsLog.recordSave(mDataKey, mAppPrefs.getData(mDataKey), data);
            }

            mAppPrefs.setData(mDataKey, data);
        }
    }

    /**
     * The account (or the per account switch) has changed, the values are the new account's
     */
    @Override
    public final void onProfileChanged() {
        // Already the new account: a pending save would put the old values there
        mPersistStateInt.cancel();
        restoreState();
        onDataChange();
    }

    @Override
    public final void persistPendingData() {
        mPersistStateInt.flush();
    }

    @Override
    public final void onProfileDataSynced(Set<String> keys) {
        if (keys.contains(mDataKey)) {
            onProfileChanged();
        }
    }
}
