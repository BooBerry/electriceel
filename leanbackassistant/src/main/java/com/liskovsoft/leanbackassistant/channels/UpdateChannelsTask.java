package com.liskovsoft.leanbackassistant.channels;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.leanbackassistant.media.AccountChannels;
import com.liskovsoft.leanbackassistant.media.ClipService;
import com.liskovsoft.leanbackassistant.media.Playlist;
import com.liskovsoft.leanbackassistant.recommendations.RecommendationsProvider;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

@RequiresApi(21)
public class UpdateChannelsTask {
    private static final String TAG = UpdateChannelsTask.class.getSimpleName();
    /**
     * How a run ended (see #run): every row come to; given up waiting for the run before it; or thrown out of
     */
    public static final String ENDED_DONE = "done";
    public static final String ENDED_BUSY = "busy";
    public static final String ENDED_FAILED = "failed";
    /**
     * The name a run is told by (see RunListener)
     */
    public static final String RUN_NAME = "UpdateChannelsWorker";
    private static final ReentrantLock RUN_LOCK = new ReentrantLock();
    /**
     * How often a run that waits for the one before it looks at its limit
     */
    private static final long LOCK_POLL_MS = 1_000;
    /**
     * The launcher shows a card's new picture by then (see #updatePlayNext)
     */
    private static final long PICTURE_SHOWN_MS = 5_000;
    @Nullable
    private static volatile RunListener sRunListener;
    private final Context mContext;
    private final GlobalPreferences mPrefs;
    private final ClipService mService;
    private int mRows;

    public UpdateChannelsTask(Context context) {
        mContext = context;

        Log.d(TAG, "Creating GlobalPreferences...");
        mPrefs = GlobalPreferences.instance(context);
        mService = ClipService.instance(context);
    }

    /**
     * A run with no one to stop it but its own time limit (see #run(UpdateRunLimit.StopCheck))
     */
    public void run() {
        run(() -> false);
    }

    /**
     * One run at a time: rescheduling (see UpdateChannelsWorker.schedule) starts a run while the last one is still going,
     * and two runs would both publish a new channel.
     * <p>
     * Bounded (see UpdateRunLimit): it looks at its limit before each row and ends there, and one that waits for the run before it
     * gives up at the same limit. Each run is told to the app (see RunListener), with how it ended and its rows, for the heap it left.
     *
     * @param stop the worker's (see ListenableWorker#isStopped)
     * @return how it ended: ENDED_DONE, ENDED_BUSY, or the limit it came to (see UpdateRunLimit#getReached)
     */
    public String run(UpdateRunLimit.StopCheck stop) {
        UpdateRunLimit limit = new UpdateRunLimit(stop);
        RunListener listener = sRunListener;
        Object told = listener != null ? listener.onRunStarted(RUN_NAME) : null;
        String ended = ENDED_FAILED;
        mRows = 0;

        try {
            if (!lock(limit)) {
                ended = ENDED_BUSY;
                return ended;
            }

            try {
                mRows = updateChannels(limit);

                if (!limit.isReached()) {
                    updateRecommendations();
                }
            } finally {
                RUN_LOCK.unlock();
            }

            ended = limit.getReached() != null ? limit.getReached() : ENDED_DONE;

            if (limit.getReached() != null) {
                Log.e(TAG, "The update ended at its limit (" + ended + ") after " + mRows + " rows");
            }

            return ended;
        } finally {
            if (listener != null) {
                listener.onRunEnded(told, ended, mRows);
            }
        }
    }

    /**
     * @return the ones the last run came to
     */
    int getRows() {
        return mRows;
    }

    /**
     * Waits for the run going on, till the limit at most
     */
    private static boolean lock(UpdateRunLimit limit) {
        try {
            while (!RUN_LOCK.tryLock(LOCK_POLL_MS, TimeUnit.MILLISECONDS)) {
                if (limit.isReached()) {
                    return false;
                }
            }

            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * The channels every account chose, each with the videos of its account. The rest are deleted: the ones not chosen
     * anymore, and the ones of an account signed out of.
     *
     * @return the rows updated
     */
    private int updateChannels(UpdateRunLimit limit) {
        if (!Helpers.isATVChannelsSupported(mContext)) {
            return 0;
        }

        List<AccountChannels> accounts = mService.getAccountChannels();

        if (accounts == null) { // not known yet: left as they are
            return 0;
        }

        RowOrder order = RowOrder.read(mContext);
        RowsResult result = updateRows(accounts, new Rows() {
            @Override
            public List<Playlist> getChannels(AccountChannels account) {
                return mService.getChannels(account);
            }

            @Override
            public void update(AccountChannels account, Playlist playlist) throws Exception {
                mService.call(account, () -> {
                    updateOrPublishChannel(playlist);
                    return null;
                });
            }
        }, order, limit);

        order.save(mContext);

        // Not of a run that ended at its limit: the channels it didn't come to would be deleted with the ones not chosen
        if (result.isComplete) {
            try {
                ChannelsProvider.deleteChannelsExcept(mContext, result.providerIds);
            } catch (Exception e) {
                Log.e(TAG, e.getMessage());
                e.printStackTrace();
            }
        }

        updatePlayNext();
        ChannelsProvider.deleteUnusedPictures(mContext);

        return result.rows;
    }

    /**
     * In two steps after another launcher became the home screen: the bar in a card's picture goes, then the launcher draws its own. At
     * once there would be both for a moment.
     */
    private void updatePlayNext() {
        if (!ChannelsProvider.updatePlayNext(mContext)) {
            return;
        }

        try {
            Thread.sleep(PICTURE_SHOWN_MS);
        } catch (InterruptedException e) { // the next run does it
            Thread.currentThread().interrupt();
            return;
        }

        ChannelsProvider.updatePlayNext(mContext);
    }

    /**
     * The rows of all accounts, the ones that waited the longest first, each account's in turn otherwise. The limit is looked at before
     * each: a run ends between two rows, not inside one.
     */
    @VisibleForTesting
    static RowsResult updateRows(List<AccountChannels> accounts, Rows rows, RowOrder order, UpdateRunLimit limit) {
        RowsResult result = new RowsResult();
        Map<Playlist, AccountChannels> accountOf = new LinkedHashMap<>();

        for (AccountChannels account : accounts) {
            for (Playlist playlist : rows.getChannels(account)) {
                accountOf.put(playlist, account);
            }
        }

        for (Playlist playlist : order.sort(accountOf.keySet())) {
            if (limit.isReached()) {
                return result;
            }

            // Kept even when it can't be updated now (e.g. offline)
            result.providerIds.add(playlist.getPlaylistId());

            try {
                rows.update(accountOf.get(playlist), playlist);
            } catch (Exception e) { // the next channel is updated anyway
                Log.e(TAG, e.getMessage());
                e.printStackTrace();
            }

            order.onUpdated(playlist.getPlaylistId());
            result.rows++;
        }

        order.keepOnly(result.providerIds);
        result.isComplete = true;

        return result;
    }

    /**
     * What a run reads and writes its rows with (see #updateChannels)
     */
    @VisibleForTesting
    interface Rows {
        List<Playlist> getChannels(AccountChannels account);

        void update(AccountChannels account, Playlist playlist) throws Exception;
    }

    @VisibleForTesting
    static final class RowsResult {
        /**
         * Of the rows come to, updated or not
         */
        final Set<String> providerIds = new HashSet<>();
        int rows;
        /**
         * Every row of every account was come to: the limit wasn't reached before
         */
        boolean isComplete;
    }

    /**
     * Told of each run (see #run), by the app's diagnostics: what runs in a process with no screen, and the heap a run left
     */
    public interface RunListener {
        /**
         * @return its own note of the run, given back when it ends
         */
        @Nullable
        Object onRunStarted(String name);

        /**
         * @param ended ENDED_DONE, ENDED_BUSY, ENDED_FAILED, or the limit it came to (see UpdateRunLimit)
         * @param rows the rows it updated
         */
        void onRunEnded(@Nullable Object run, String ended, int rows);

        /**
         * A component of this module was called by the system, e.g. "receiver UpdateChannelsReceiver": what the process may have been
         * started for
         */
        void onComponent(String component);
    }

    public static void setRunListener(@Nullable RunListener listener) {
        sRunListener = listener;
    }

    /**
     * See RunListener#onComponent
     */
    static void onComponent(String component) {
        RunListener listener = sRunListener;

        if (listener != null) {
            listener.onComponent(component);
        }
    }

    private void updateRecommendations() {
        if (Helpers.isATVRecommendationsSupported(mContext)) {
            try {
                updateOrPublishRecommendations(getSinglePreferredPlaylist());
            } catch (Exception e) {
                Log.e(TAG, e.getMessage());
                e.printStackTrace();
            }
        }
    }

    private Playlist getSinglePreferredPlaylist() {
        Playlist playlist = null;

        switch (mPrefs.getRecommendedPlaylistType()) {
            case GlobalPreferences.PLAYLIST_TYPE_RECOMMENDATIONS:
                playlist = mService.getRecommendedPlaylist();
                break;
            case GlobalPreferences.PLAYLIST_TYPE_SUBSCRIPTIONS:
                playlist = mService.getSubscriptionsPlaylist();
                break;
            case GlobalPreferences.PLAYLIST_TYPE_HISTORY:
                playlist = mService.getHistoryPlaylist();
                break;
        }

        return playlist;
    }

    private void updateOrPublishRecommendations(Playlist playlist) {
        Log.d(TAG, "Syncing recommended: " + playlist.getName());
        RecommendationsProvider.createOrUpdateRecommendations(mContext, playlist);
    }

    private void updateOrPublishChannel(Playlist playlist) {
        Log.d(TAG, "Syncing channel: " + playlist.getName());
        ChannelsProvider.createOrUpdateChannel(mContext, playlist);
    }
}
