package com.liskovsoft.leanbackassistant.channels;

import android.content.Context;
import android.text.TextUtils;
import android.util.AtomicFile;

import com.liskovsoft.leanbackassistant.media.Playlist;
import com.liskovsoft.sharedutils.mylogger.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Which rows of the home screen were updated the longest ago: a run begins with them, and with the ones never updated (e.g. just added).
 * In one order each time, the rows at its end were never come to by runs that ended at their limit (see UpdateRunLimit).
 * <p>
 * An order, not times: the clock of a TV may be behind till it has its network. Kept between the runs, as the process may not live from one
 * to the next. Not in the preferences: it's this device's, not for a backup.
 */
final class RowOrder {
    private static final String TAG = RowOrder.class.getSimpleName();
    private static final String FILE_NAME = "home_channels_order";
    private static final String DELIM = "\n";
    /**
     * Of the rows (see Playlist#getPlaylistId), the one updated the longest ago first
     */
    private final List<String> mProviderIds;
    private List<String> mSavedIds;

    RowOrder(List<String> providerIds) {
        mProviderIds = new ArrayList<>(providerIds);
        mSavedIds = new ArrayList<>(providerIds);
    }

    static RowOrder read(Context context) {
        List<String> providerIds = new ArrayList<>();

        try {
            for (String providerId : new String(getFile(context).readFully(), StandardCharsets.UTF_8).split(DELIM)) {
                if (!providerId.isEmpty()) {
                    providerIds.add(providerId);
                }
            }
        } catch (IOException e) {
            Log.d(TAG, "No order yet: " + e.getMessage());
        }

        return new RowOrder(providerIds);
    }

    /**
     * After a run that came to every row it's mostly the same again: it isn't written then
     */
    void save(Context context) {
        if (mProviderIds.equals(mSavedIds)) {
            return;
        }

        AtomicFile file = getFile(context);
        FileOutputStream out = null;

        try {
            out = file.startWrite();
            out.write(TextUtils.join(DELIM, mProviderIds).getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
            mSavedIds = new ArrayList<>(mProviderIds);
        } catch (IOException e) {
            Log.e(TAG, "Can't save the order: " + e.getMessage());
            file.failWrite(out);
        }
    }

    /**
     * @return the ones never updated first, the rest by how long ago they were: the ones alike stay as they come
     */
    List<Playlist> sort(Collection<Playlist> rows) {
        List<Playlist> result = new ArrayList<>(rows);
        Collections.sort(result, Comparator.comparingInt(row -> mProviderIds.indexOf(row.getPlaylistId())));

        return result;
    }

    /**
     * Also when it couldn't be: a row that always fails (e.g. a playlist that's gone) doesn't hold up the others
     */
    void onUpdated(String providerId) {
        mProviderIds.remove(providerId);
        mProviderIds.add(providerId);
    }

    /**
     * The rest aren't on the home screen anymore
     */
    void keepOnly(Set<String> providerIds) {
        mProviderIds.retainAll(providerIds);
    }

    private static AtomicFile getFile(Context context) {
        return new AtomicFile(new File(context.getNoBackupFilesDir(), FILE_NAME));
    }
}
