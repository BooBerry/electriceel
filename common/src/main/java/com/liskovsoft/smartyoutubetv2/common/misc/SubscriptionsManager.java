package com.liskovsoft.smartyoutubetv2.common.misc;

import android.annotation.SuppressLint;
import android.content.Context;

import androidx.annotation.VisibleForTesting;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.io.File;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.subjects.BehaviorSubject;

/**
 * Knows the channels the signed-in account is subscribed to, by id and by name, for the filters of the channels (see ChannelGroupFilter):
 * every subscribed channel, hidden from the areas picked for them, and a channel of a subscription group by the name it has now, when the
 * card has its name alone (see ChannelGroupServiceWrapper.containsChannel).<br/>
 * The list (a single request) is read before the first cards that need it are shown (see HiddenVideoResolver), for {@link #MAX_HOLD_MS}
 * at most. It's kept on disk, so a start doesn't wait for it, and read again in the background once it's {@link #REFRESH_PERIOD_MS} old.
 * A channel subscribed to or unsubscribed from in the app counts right away (see {@link #onSubscriptionChanged}).<br/>
 * Signed out, nothing is known: the channels kept on the device aren't read.
 */
public class SubscriptionsManager {
    private static final String TAG = SubscriptionsManager.class.getSimpleName();
    private static final String CHANNELS_FILE = "subscriptions/channels.txt";
    private static final long REFRESH_PERIOD_MS = 30 * 60 * 1_000;
    private static final long RETRY_PERIOD_MS = 60 * 1_000;
    private static final long SAVE_DELAY_MS = 10_000;
    // A single request: the cards aren't held longer than a slow one takes
    private static final long MAX_HOLD_MS = 5_000;
    @SuppressLint("StaticFieldLeak")
    private static SubscriptionsManager sInstance;
    private final File mChannelsFile;
    private Loader mLoader;
    private AccountSource mAccountSource;
    private volatile Snapshot mSnapshot; // null while no list is known
    private final Map<String, Observable<Boolean>> mRunningLoads = new ConcurrentHashMap<>(); // by account
    private final Map<String, Long> mLoadStartTimes = new ConcurrentHashMap<>(); // by account
    private String mFailedAccount;
    private long mFailedTimeMs;
    // The list saved on disk is known
    private final BehaviorSubject<Boolean> mRestored = BehaviorSubject.create();
    private final Runnable mSaveChannels = () -> RxHelper.runAsync(this::saveChannels);

    interface Loader {
        /**
         * @return the name of each subscribed channel (or null) by its id, an error when they can't be read
         */
        Observable<Map<String, String>> getChannels();
    }

    interface AccountSource {
        /**
         * @return the signed-in account or null
         */
        String getAccount();
    }

    /**
     * The subscriptions of one account
     */
    private static final class Snapshot {
        final String account;
        final Map<String, String> namesById;
        final Map<String, Set<String>> idsByName; // two channels may have one name
        final long loadedTimeMs;

        Snapshot(String account, Map<String, String> namesById, long loadedTimeMs) {
            this.account = account;
            this.namesById = Collections.unmodifiableMap(namesById);
            this.loadedTimeMs = loadedTimeMs;
            Map<String, Set<String>> idsByName = new HashMap<>();

            for (Map.Entry<String, String> channel : namesById.entrySet()) {
                if (channel.getValue() != null) {
                    Set<String> ids = idsByName.get(channel.getValue());

                    if (ids == null) {
                        ids = new HashSet<>();
                        idsByName.put(channel.getValue(), ids);
                    }

                    ids.add(channel.getKey());
                }
            }

            this.idsByName = idsByName;
        }
    }

    private SubscriptionsManager(Context context) {
        mLoader = () -> YouTubeServiceManager.instance().getContentService().getSubscribedChannelsWithIdsObserve().map(SubscriptionsManager::toChannels);
        mAccountSource = () -> WatchLaterManager.getAccountKey(MediaServiceManager.instance().getSelectedAccount());
        mChannelsFile = new File(FileHelpers.getFilesDir(context), CHANNELS_FILE);
        RxHelper.runAsync(this::restoreChannels);
    }

    /**
     * Also off the main thread: the cards are filtered there too (see ChannelGroupServiceWrapper.containsChannel)
     */
    public static synchronized SubscriptionsManager instance(Context context) {
        if (sInstance == null) {
            sInstance = new SubscriptionsManager(context.getApplicationContext());
        }

        return sInstance;
    }

    private static Map<String, String> toChannels(MediaGroup group) {
        Map<String, String> channels = new HashMap<>();
        List<MediaItem> items = group.getMediaItems();

        if (items != null) {
            for (MediaItem item : items) {
                if (item != null && item.getChannelId() != null) {
                    channels.put(item.getChannelId(), item.getTitle());
                }
            }
        }

        return channels;
    }

    /**
     * The signed-in account is subscribed to the channel, as far as it's known: by the id when the card has one, otherwise by the name
     */
    public boolean contains(String channelId, String name) {
        Snapshot snapshot = getSnapshot();

        if (snapshot == null) {
            return false;
        }

        return channelId != null ? snapshot.namesById.containsKey(channelId) : name != null && snapshot.idsByName.containsKey(name);
    }

    /**
     * The name of the subscribed channel, null when it isn't known
     */
    public String getName(String channelId) {
        Snapshot snapshot = getSnapshot();

        return snapshot != null && channelId != null ? snapshot.namesById.get(channelId) : null;
    }

    /**
     * The ids of the subscribed channels of the name, as far as they're known
     */
    public Collection<String> getChannelIds(String name) {
        Snapshot snapshot = getSnapshot();
        Set<String> ids = snapshot != null && name != null ? snapshot.idsByName.get(name) : null;

        return ids != null ? ids : Collections.emptySet();
    }

    /**
     * The list of the signed-in account
     */
    private Snapshot getSnapshot() {
        Snapshot snapshot = mSnapshot;

        return snapshot != null && snapshot.account.equals(mAccountSource.getAccount()) ? snapshot : null;
    }

    /**
     * Reads the list of the signed-in account before the cards are shown (see HiddenVideoResolver).
     * A known list is used as it is and read again in the background once it's old.
     * Completes once the list is known, can't be read, or {@link #MAX_HOLD_MS} after the read started: the read goes on, and applies
     * to the cards after.
     */
    public Observable<Boolean> resolve() {
        return mRestored.take(1).concatMap(restored -> resolveNow());
    }

    private Observable<Boolean> resolveNow() {
        String account = mAccountSource.getAccount();

        // Signed out: subscribed to nothing
        if (account == null) {
            return Observable.just(true);
        }

        Snapshot snapshot = mSnapshot;
        long now = System.currentTimeMillis();

        if (snapshot != null && account.equals(snapshot.account)) {
            if (now - snapshot.loadedTimeMs >= REFRESH_PERIOD_MS && !isRetryPending(account, now)) {
                RxHelper.execute(load(account));
            }

            return Observable.just(true);
        }

        // Show the cards rather than wait again for a list that just failed
        if (isRetryPending(account, now)) {
            return Observable.just(true);
        }

        Observable<Boolean> load = load(account);
        Long startTimeMs = mLoadStartTimes.get(account);
        // The same end for every group that waits
        long leftMs = startTimeMs != null ? MAX_HOLD_MS - (System.currentTimeMillis() - startTimeMs) : MAX_HOLD_MS;

        if (leftMs <= 0) {
            return Observable.just(true);
        }

        // The load goes on after the wait ends (see load)
        return load.timeout(leftMs, TimeUnit.MILLISECONDS, AndroidSchedulers.mainThread(), Observable.just(true));
    }

    private boolean isRetryPending(String account, long now) {
        return account.equals(mFailedAccount) && now - mFailedTimeMs < RETRY_PERIOD_MS;
    }

    /**
     * One load per account at a time, shared by the groups that need it. It ends even when nobody waits for it anymore (cache).
     */
    private Observable<Boolean> load(String account) {
        return mRunningLoads.computeIfAbsent(account, key -> {
            mLoadStartTimes.put(account, System.currentTimeMillis());

            return mLoader.getChannels()
                    .map(channels -> {
                        apply(account, channels);
                        return true;
                    })
                    .onErrorReturn(error -> {
                        Log.e(TAG, "Can't read the subscriptions: %s", error.getMessage());
                        mFailedAccount = account;
                        mFailedTimeMs = System.currentTimeMillis();
                        return true;
                    })
                    .doFinally(() -> {
                        mRunningLoads.remove(account);
                        mLoadStartTimes.remove(account);
                    })
                    .cache();
        });
    }

    private void apply(String account, Map<String, String> channels) {
        // Another account was picked while it loaded
        if (!account.equals(mAccountSource.getAccount())) {
            return;
        }

        mSnapshot = new Snapshot(account, new HashMap<>(channels), System.currentTimeMillis());
        mFailedAccount = null;
        Utils.postDelayed(mSaveChannels, SAVE_DELAY_MS);
    }

    /**
     * The signed-in account subscribed to the channel in the app, or unsubscribed from it
     *
     * @param name the channel's name or null. A collaboration's "X and Y" isn't one (see CollaborationManager).
     */
    public void onSubscriptionChanged(String channelId, String name, boolean isSubscribed) {
        Snapshot snapshot = getSnapshot();

        if (CollaborationManager.isCandidate(name)) {
            name = null;
        }

        if (channelId == null || snapshot == null) {
            return;
        }

        boolean isKnown = snapshot.namesById.containsKey(channelId);
        // The name it has now, when the card knows it
        boolean isRenamed = name != null && !name.equals(snapshot.namesById.get(channelId));

        if (isSubscribed ? isKnown && !isRenamed : !isKnown) {
            return;
        }

        Map<String, String> channels = new HashMap<>(snapshot.namesById);

        if (isSubscribed) {
            channels.put(channelId, name != null ? name : channels.get(channelId));
        } else {
            channels.remove(channelId);
        }

        mSnapshot = new Snapshot(snapshot.account, channels, snapshot.loadedTimeMs);
        Utils.postDelayed(mSaveChannels, SAVE_DELAY_MS);
    }

    /**
     * Reads with the given ones from now on and forgets the list
     */
    @VisibleForTesting
    void resetForTesting(Loader loader, AccountSource accountSource) {
        mLoader = loader;
        mAccountSource = accountSource;
        mSnapshot = null;
        mRunningLoads.clear();
        mLoadStartTimes.clear();
        mFailedAccount = null;
        mFailedTimeMs = 0;
        mRestored.onNext(true);
    }

    /**
     * Makes the list look read the given time ago
     */
    @VisibleForTesting
    void setLoadedTimeForTesting(long agoMs) {
        Snapshot snapshot = mSnapshot;

        if (snapshot != null) {
            mSnapshot = new Snapshot(snapshot.account, new HashMap<>(snapshot.namesById), System.currentTimeMillis() - agoMs);
        }
    }

    @VisibleForTesting
    void setFailedTimeForTesting(long agoMs) {
        mFailedTimeMs = System.currentTimeMillis() - agoMs;
    }

    /**
     * Forgets the list in memory and reads the one on disk again, as a start of the app does
     */
    @VisibleForTesting
    void restoreForTesting() {
        Utils.sHandler.removeCallbacks(mSaveChannels);
        saveChannels();
        mSnapshot = null;
        restoreChannels();
    }

    private void restoreChannels() {
        Snapshot restored = null;

        try {
            restored = readChannels();
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't read %s: %s", mChannelsFile, e.getMessage());
        }

        Snapshot result = restored;

        // Changed on the main thread only. Always emitted: the cards wait for it.
        Utils.post(() -> {
            // A list read from the network meanwhile is newer
            if (mSnapshot == null && result != null) {
                mSnapshot = result;
            }

            mRestored.onNext(true);
        });
    }

    /**
     * The file: the account, the time the list was read, then a channel per line: its id, a tab and its name (none when unknown)
     */
    private Snapshot readChannels() {
        String content = FileHelpers.getFileContents(mChannelsFile);
        String[] lines = content != null ? content.split("\n") : new String[0];

        if (lines.length < 2 || lines[0].isEmpty()) {
            return null;
        }

        Map<String, String> channels = new HashMap<>();

        for (int i = 2; i < lines.length; i++) {
            int tab = lines[i].indexOf('\t');

            if (tab > 0) {
                String name = lines[i].substring(tab + 1);
                channels.put(lines[i].substring(0, tab), name.isEmpty() ? null : name);
            }
        }

        // An unreadable time makes it old: it's read again at the first use
        return new Snapshot(lines[0], channels, Helpers.parseLong(lines[1], 0));
    }

    private void saveChannels() {
        Snapshot snapshot = mSnapshot;

        if (snapshot == null || snapshot.account.contains("\n")) {
            return;
        }

        StringBuilder content = new StringBuilder()
                .append(snapshot.account).append('\n')
                .append(snapshot.loadedTimeMs).append('\n');

        for (Map.Entry<String, String> channel : snapshot.namesById.entrySet()) {
            String name = channel.getValue();
            // A name on two lines is left out: the id still tells the channel
            content.append(channel.getKey()).append('\t').append(name != null && name.indexOf('\n') == -1 ? name : "").append('\n');
        }

        File parent = mChannelsFile.getParentFile();

        if (parent != null && (parent.exists() || parent.mkdirs())) {
            FileHelpers.stringToFile(content.toString(), mChannelsFile);
        }
    }
}
