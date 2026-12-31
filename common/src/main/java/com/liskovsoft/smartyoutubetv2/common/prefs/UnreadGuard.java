package com.liskovsoft.smartyoutubetv2.common.prefs;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * FIX (fork): for the big data files SmartTube shares, whose settings are read once and saved all together. One that's there and couldn't
 * be read had its settings replaced with the defaults by the next save of any of them. Nothing is saved over it now till it's read: it's
 * tried again every 10 s, before each save and before another account is selected, and only what was changed meanwhile goes over it.
 * <p>
 * Till upstream has its own: only read, onRestored, readBeforeSave and isUnread are used there. New settings of the fork have a file of
 * their own (see SettingsRecord).
 */
class UnreadGuard {
    private static final long READ_AGAIN_DELAY_MS = 10_000;
    private static final String PAIR_DELIM = "%PR%"; // see Helpers#mergeMap
    private static final int KIND_LIST = 1;
    private static final int KIND_NEWEST_FIRST = 2;
    private static final int KIND_BITS = 3;

    interface Data {
        /**
         * The settings as they're saved
         */
        String get();
    }

    private final AppPrefs mPrefs;
    private final String mKey;
    private final Data mData;
    private final Runnable mReadAgain;
    private final Runnable mRetry = this::retry;
    private final Map<Integer, Integer> mKinds = new HashMap<>();
    private final Map<Integer, String> mKeyDelims = new HashMap<>();
    private boolean mIsUnread;
    // The settings as restored while the file can't be read, null when it's read. Taken each time: some are written another way once read
    // (e.g. the subtitles' format).
    @Nullable
    private String mRestored;
    // Before and after each change that had to wait: one turned on and off again was changed too
    private final List<String[]> mChanges = new ArrayList<>();

    /**
     * @param readAgain restores the settings, of the same account: calls read(true) and onRestored
     */
    UnreadGuard(AppPrefs prefs, String key, Data data, Runnable readAgain) {
        mPrefs = prefs;
        mKey = key;
        mData = data;
        mReadAgain = readAgain;
    }

    /**
     * Of these settings a change is of an item, the others stay as saved
     */
    UnreadGuard withLists(Integer... indexes) {
        return with(KIND_LIST, indexes);
    }

    UnreadGuard withNewestFirst(Integer... indexes) {
        return with(KIND_NEWEST_FIRST, indexes);
    }

    UnreadGuard withMaps(Integer... indexes) {
        return withKeys(PAIR_DELIM, indexes);
    }

    /**
     * Lists of items with a key up to the delimiter
     */
    UnreadGuard withKeys(String delim, Integer... indexes) {
        for (int index : indexes) {
            mKeyDelims.put(index, delim);
        }

        return with(KIND_LIST, indexes);
    }

    /**
     * Numbers whose bits are the settings, or lists of them
     */
    UnreadGuard withBits(Integer... indexes) {
        return with(KIND_BITS, indexes);
    }

    private UnreadGuard with(int kind, Integer... indexes) {
        for (int index : indexes) {
            mKinds.put(index, kind);
        }

        return this;
    }

    boolean isUnread() {
        return mIsUnread;
    }

    /**
     * @param isSameAccount what's changed since the file couldn't be read is kept
     * @return the settings to restore, null for the defaults
     */
    @Nullable
    String read(boolean isSameAccount) {
        String saved = mPrefs.getProfileDataIfReadable(mKey);
        String last = null;

        if (!isSameAccount) {
            mChanges.clear();
        } else if (mRestored != null) {
            last = mData.get();

            if (!last.equals(mRestored)) {
                mChanges.add(new String[] {mRestored, last});
            }
        }

        mIsUnread = saved == null;

        if (mIsUnread) {
            return last;
        }

        String data = saved;

        for (String[] change : mChanges) {
            data = merge(change[0], change[1], data);
        }

        if (!mChanges.isEmpty()) {
            mPrefs.setProfileData(mKey, data);
        }

        mChanges.clear();
        mRestored = null;
        return data;
    }

    /**
     * After read, once the settings are set
     */
    void onRestored() {
        if (!mIsUnread) {
            Utils.removeCallbacks(mRetry);
            return;
        }

        mRestored = mData.get();
        Utils.postDelayed(mRetry, READ_AGAIN_DELAY_MS);
    }

    /**
     * @return false when nothing can be saved yet: it's saved once the file is read
     */
    boolean readBeforeSave() {
        if (mIsUnread) {
            mReadAgain.run();
        }

        return !mIsUnread;
    }

    private void retry() {
        if (!mIsUnread) {
            return;
        }

        if (mPrefs.isProfileDataReadable(mKey)) {
            mReadAgain.run();
        } else {
            Utils.postDelayed(mRetry, READ_AGAIN_DELAY_MS);
        }
    }

    /**
     * The saved settings with the ones changed. The ones only saved has, of a newer version, stay.
     */
    private String merge(String before, String after, String saved) {
        String[] from = Helpers.splitData(before);
        String[] to = Helpers.splitData(after);
        String[] result = Helpers.splitData(saved);
        int savedLength = result.length;
        result = Arrays.copyOf(result, Math.max(savedLength, to.length));

        for (int i = 0; i < to.length; i++) {
            String old = i < from.length ? from[i] : null;

            if (i >= savedLength) {
                result[i] = to[i];
            } else if (!to[i].equals(old)) {
                result[i] = mergeSetting(i, old, to[i], result[i]);
            }
        }

        return Helpers.mergeData((Object[]) result);
    }

    private String mergeSetting(int index, @Nullable String from, String to, String saved) {
        Integer kind = mKinds.get(index);

        if (kind == null) {
            return to;
        }

        return kind == KIND_BITS ? mergeBits(from, to, saved) : mergeItems(from, to, saved, mKeyDelims.get(index), kind == KIND_NEWEST_FIRST);
    }

    private static String mergeBits(@Nullable String from, String to, String saved) {
        List<String> oldItems = split(from);
        List<String> newItems = split(to);
        List<String> result = split(saved);

        for (int i = 0; i < newItems.size(); i++) {
            if (i >= result.size()) {
                result.add(newItems.get(i));
            } else if (i < oldItems.size()) {
                long changedBits = Helpers.parseLong(newItems.get(i)) ^ Helpers.parseLong(oldItems.get(i));
                long bits = (Helpers.parseLong(result.get(i)) & ~changedBits) | (Helpers.parseLong(newItems.get(i)) & changedBits);
                result.set(i, String.valueOf(bits));
            }
        }

        return Helpers.mergeList(result);
    }

    private static String mergeItems(@Nullable String from, String to, String saved, @Nullable String keyDelim, boolean isNewestFirst) {
        Map<String, String> oldItems = toMap(from, keyDelim);
        Map<String, String> newItems = toMap(to, keyDelim);
        Map<String, String> result = toMap(saved, keyDelim);
        Map<String, String> added = new LinkedHashMap<>();

        for (String key : oldItems.keySet()) {
            if (!newItems.containsKey(key)) {
                result.remove(key);
            }
        }

        for (Map.Entry<String, String> item : newItems.entrySet()) {
            if (!item.getValue().equals(oldItems.get(item.getKey()))) {
                added.put(item.getKey(), item.getValue());
            }
        }

        if (isNewestFirst) {
            result.keySet().removeAll(added.keySet());
            added.putAll(result);
            return Helpers.mergeList(added.values());
        }

        result.putAll(added);
        return Helpers.mergeList(result.values());
    }

    private static Map<String, String> toMap(@Nullable String items, @Nullable String keyDelim) {
        Map<String, String> result = new LinkedHashMap<>();

        for (String item : split(items)) {
            int end = keyDelim != null ? item.indexOf(keyDelim) : -1;
            result.put(end != -1 ? item.substring(0, end) : item, item);
        }

        return result;
    }

    private static List<String> split(@Nullable String items) {
        String[] result = Helpers.parseStr(items) != null ? Helpers.splitArray(items) : null;
        return new ArrayList<>(result != null ? Arrays.asList(result) : Collections.<String>emptyList());
    }
}
