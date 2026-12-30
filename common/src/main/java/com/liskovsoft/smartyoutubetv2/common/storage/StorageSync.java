package com.liskovsoft.smartyoutubetv2.common.storage;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Build;
import android.os.FileObserver;
import android.provider.Settings;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.helpers.ServiceHelper;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.AppInfoHelpers;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;
import com.liskovsoft.smartyoutubetv2.common.prefs.RemoteControlData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SyncedSettings;
import com.liskovsoft.smartyoutubetv2.common.prefs.SyncedSettings.Field;
import com.liskovsoft.smartyoutubetv2.common.prefs.SyncedSettings.Store;
import com.liskovsoft.smartyoutubetv2.common.storage.StorageClient.Change;
import com.liskovsoft.smartyoutubetv2.common.storage.StorageClient.DeviceUnknownException;
import com.liskovsoft.smartyoutubetv2.common.storage.StorageClient.PullResult;
import com.liskovsoft.smartyoutubetv2.common.storage.StorageClient.PushChange;
import com.liskovsoft.smartyoutubetv2.common.storage.StorageClient.PushResult;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.ServiceProfileData;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Shares the settings listed in {@link SyncedSettings} with the other devices of the device group, through electriceel-storage.
 * The settings stay where they are (the app reads and saves them as always): the sync only mirrors them, so the app works the
 * same with the server down, unreachable or gone.<br/>
 * Two threads: the loop waits for the server's changes (a pull that waits up to {@link StorageClient#WAIT_SEC}), the worker
 * owns the sync state, sends the changes made here (seen by a {@link FileObserver} on the saved settings) and applies the ones
 * from the server, on the main thread, where the settings live.<br/>
 * Each scope ("global", "account:<key>") is joined once: pulled whole, the server's values taken, then this device's values
 * the server lacks sent. Afterwards a change made here is sent on top of the revision last seen, and the server keeps the newer
 * of two concurrent changes. While Child mode is on for an account, its settings aren't synced either way, and when it ends
 * the account joins again: the child's restrictions never reach the other devices, and the other devices' settings never
 * lift them.
 */
public final class StorageSync {
    private static final String TAG = StorageSync.class.getSimpleName();
    private static final String RESTORED_MARKER = "restored";
    private static final long MAX_BACKOFF_MS = 5 * 60_000;
    private static final long PUSH_DELAY_MS = 1_500;
    private static final long CHECK_PERIOD_MS = 5 * 60_000;
    private static final long MAIN_THREAD_TIMEOUT_MS = 10_000;
    private static final int PUSH_BATCH = 500;
    private static final long PUSH_BATCH_BYTES = 400_000;
    @SuppressLint("StaticFieldLeak")
    private static StorageSync sInstance;

    public enum State {
        /**
         * Storage sync is off
         */
        OFF,
        NO_SERVER,
        NOT_AUTHORIZED,
        /**
         * Waiting for the authorization in the web interface: the status has the code
         */
        PAIRING,
        CONNECTING,
        SYNCED,
        /**
         * The server can't be reached (or refused a request): retried, with a growing delay
         */
        OFFLINE
    }

    public static final class Status {
        public final State state;
        @Nullable
        public final String detail;
        public final long lastSyncAt;

        Status(State state, @Nullable String detail, long lastSyncAt) {
            this.state = state;
            this.detail = detail;
            this.lastSyncAt = lastSyncAt;
        }
    }

    public interface Listener {
        void onStatusChanged(Status status);
    }

    /**
     * Where a scope's settings are: the global data keys, or the profile of an account (null: signed out)
     */
    private static final class Target {
        final String scope;
        final boolean isGlobal;
        @Nullable
        final Account account;
        final String name;

        Target(String scope, boolean isGlobal, @Nullable Account account, String name) {
            this.scope = scope;
            this.isGlobal = isGlobal;
            this.account = account;
            this.name = name;
        }

        boolean has(Field field) {
            return field.isAccount != isGlobal;
        }
    }

    /**
     * A server value to save here. expected: the value the worker read; if the saved one differs by the time it's written on
     * the main thread, it was just changed here, and it's sent instead.
     */
    private static final class Write {
        final Target target;
        final Field field;
        final String json;
        final long revision;
        @Nullable
        final String expected;
        boolean isDone;

        Write(Target target, Field field, String json, long revision, @Nullable String expected) {
            this.target = target;
            this.field = field;
            this.json = json;
            this.revision = revision;
            this.expected = expected;
        }
    }

    private final Context mContext;
    private final AppPrefs mPrefs;
    private final StorageConfig mConfig;
    private final File mDir;
    private final ScheduledExecutorService mWorker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ee-storage-sync");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private final CopyOnWriteArrayList<Listener> mListeners = new CopyOnWriteArrayList<>();
    private final Object mLoopLock = new Object();
    // The worker's
    private SyncState mState;
    private Map<String, Target> mTargets = new LinkedHashMap<>();
    @Nullable
    private ScheduledFuture<?> mPushTask;
    // The loop's
    @Nullable
    private volatile Thread mLoop;
    @Nullable
    private volatile StorageClient mClient;
    private volatile boolean mIsWoken;
    private volatile boolean mNeedsReport = true;
    private volatile Status mStatus = new Status(State.OFF, null, 0);
    private volatile long mLastSyncAt;
    // Strong: an observer that's collected stops watching
    private final List<FileObserver> mObservers = new ArrayList<>();
    @Nullable
    private ScheduledFuture<?> mPeriodicCheck;
    // Strong: AppPrefs keeps its listeners weakly
    private final ProfileChangeListener mProfileListener = new ProfileChangeListener() {
        @Override
        public void onProfileChanged() {
            // Another account: other scopes, maybe; Child mode of the new one
            mNeedsReport = true;
            wake();
        }
    };

    private StorageSync(Context context) {
        mContext = context.getApplicationContext();
        mPrefs = AppPrefs.instance(mContext);
        mConfig = new StorageConfig(mContext);
        mDir = new File(FileHelpers.getFilesDir(mContext), StorageConfig.DIR);
        mWorker.execute(() -> mState = new SyncState(mDir));
        mPrefs.addListener(mProfileListener);
    }

    public static StorageSync instance(Context context) {
        if (sInstance == null) {
            sInstance = new StorageSync(context);
        }

        return sInstance;
    }

    /**
     * Whether it's on, without making it (e.g. from another thread than the main one)
     */
    public static boolean isEnabled(Context context) {
        StorageSync sync = sInstance;

        return (sync != null ? sync.mConfig : new StorageConfig(context)).isEnabled();
    }

    public StorageConfig getConfig() {
        return mConfig;
    }

    public Status getStatus() {
        return mStatus;
    }

    public void addListener(Listener listener) {
        mListeners.addIfAbsent(listener);
    }

    public void removeListener(Listener listener) {
        mListeners.remove(listener);
    }

    private void setStatus(State state, @Nullable String detail) {
        Status status = new Status(state, detail, mLastSyncAt);
        Status old = mStatus;
        mStatus = status;

        if (old.state != state || !TextUtils.equals(old.detail, detail) || old.lastSyncAt != status.lastSyncAt) {
            Utils.post(() -> {
                for (Listener listener : mListeners) {
                    listener.onStatusChanged(status);
                }
            });
        }
    }

    /**
     * When the app starts (and whenever storage sync is turned on): nothing happens while it's off. Never waits for the server.
     */
    public synchronized void start() {
        if (!mConfig.isEnabled()) {
            setStatus(State.OFF, null);
            return;
        }

        consumeRestoredMarker();

        if (mLoop == null || !mLoop.isAlive()) {
            mLoop = new Thread(this::loop, "ee-storage-loop");
            mLoop.setPriority(Thread.MIN_PRIORITY);
            mLoop.setDaemon(true);
            mLoop.start();
        }

        startObserver();
        wake();
    }

    public synchronized void stop() {
        stopObserver();
        Thread loop = mLoop;
        mLoop = null;

        if (loop != null) {
            loop.interrupt();
        }

        wake();
        setStatus(State.OFF, null);
    }

    /**
     * The loop re-reads the settings of the sync and syncs at once, without waiting for the server's next change
     */
    public void wake() {
        mIsWoken = true;
        StorageClient client = mClient;

        if (client != null) {
            client.cancel();
        }

        synchronized (mLoopLock) {
            mLoopLock.notifyAll();
        }
    }

    /**
     * A backup of the app is about to be restored over the settings (see BackupAndRestoreManager): nothing is sent until the next
     * start, when every scope joins again, taking the server's values, so the restored ones don't overwrite the other devices'
     * unasked.
     */
    public static void onBackupRestored(Context context) {
        File marker = new File(new File(FileHelpers.getFilesDir(context), StorageConfig.DIR), RESTORED_MARKER);
        FileHelpers.stringToFileAtomic("1", marker);
    }

    private void consumeRestoredMarker() {
        File marker = new File(mDir, RESTORED_MARKER);

        if (marker.exists()) {
            mWorker.execute(() -> {
                Log.i(TAG, "A backup was restored: every scope joins again");
                mState.resetAll();
                mState.save();
                marker.delete();
            });
        }
    }

    private void loop() {
        long backoffMs = 0;
        // The last wait was cut short by wake (a change made here, Sync now...): its retry isn't one more wait run out
        boolean isRetriedEarly = false;

        while (mLoop == Thread.currentThread() && mConfig.isEnabled()) {
            mIsWoken = false;
            String url = mConfig.getServerUrl();

            if (url == null) {
                setStatus(State.NO_SERVER, null);
                waitForWake(0);
                continue;
            }

            StorageClient client = new StorageClient(url, mConfig.getToken());
            mClient = client;

            try {
                if (!mConfig.isAuthorized()) {
                    if (mConfig.getPairingId() != null) {
                        pairStep(client);
                    } else {
                        setStatus(State.NOT_AUTHORIZED, mStatus.state == State.NOT_AUTHORIZED ? mStatus.detail : null);
                        waitForWake(0);
                    }
                    backoffMs = 0;
                    continue;
                }

                if (mStatus.state != State.SYNCED) {
                    setStatus(State.CONNECTING, null);
                }

                if (mNeedsReport) {
                    mNeedsReport = false;
                    report(client);
                }

                Map<String, Long> cursors = onWorker(() -> prepare(client));
                mLastSyncAt = System.currentTimeMillis();
                setStatus(State.SYNCED, null);
                backoffMs = 0;

                if (cursors.isEmpty()) {
                    // No scope: no account picked, or Child mode
                    waitForWake(CHECK_PERIOD_MS);
                    continue;
                }

                // What this device knows before it sends the pull: a push made meanwhile (pushNow) can come back before the pull does
                long known = onWorker(() -> mState.highestRevision(cursors.keySet()));

                if (mIsWoken) {
                    continue;
                }

                PullResult result = client.pull(cursors, StorageClient.WAIT_SEC);
                onWorker(() -> {
                    applyPull(result, cursors, known);
                    return null;
                });

                if (!result.changes.isEmpty()) {
                    mLastSyncAt = System.currentTimeMillis();
                    setStatus(State.SYNCED, null);
                }
            } catch (DeviceUnknownException e) {
                Log.w(TAG, "No longer authorized: %s", e.getMessage());
                mConfig.clearAuthorization();
                mWorker.execute(() -> {
                    mState.resetAll();
                    mState.save();
                });
                setStatus(State.NOT_AUTHORIZED, "revoked");
            } catch (IOException e) {
                if (mIsWoken || mLoop != Thread.currentThread()) {
                    continue; // canceled by wake: not an error
                }

                Log.w(TAG, "Sync failed: %s", e.getMessage());
                mNeedsReport = true;
                setStatus(State.OFFLINE, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                // Longer only after a wait run out: retries that wakes start early would take it to minutes within seconds
                backoffMs = backoffMs == 0 ? 2_000 : isRetriedEarly ? backoffMs : Math.min(MAX_BACKOFF_MS, backoffMs * 2);
                isRetriedEarly = waitForWake(backoffMs);
            } catch (RuntimeException e) {
                // A bug must not take the app down: the sync stops trying for a while
                Log.e(TAG, "Sync error: %s", e);
                setStatus(State.OFFLINE, e.getClass().getSimpleName());
                waitForWake(MAX_BACKOFF_MS);
            } finally {
                mClient = null;
            }
        }
    }

    /**
     * Returns true when woken (see wake), false when the wait ran out
     */
    private boolean waitForWake(long ms) {
        synchronized (mLoopLock) {
            if (mIsWoken) {
                return true;
            }

            try {
                if (ms > 0) {
                    mLoopLock.wait(ms);
                } else {
                    mLoopLock.wait();
                }
            } catch (InterruptedException e) {
                // stop()
            }

            return mIsWoken;
        }
    }

    private <T> T onWorker(Callable<T> task) throws IOException {
        try {
            return mWorker.submit(task).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();

            if (cause instanceof IOException) {
                throw (IOException) cause;
            }

            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }

            throw new IOException(cause);
        }
    }

    // Authorization

    /**
     * Asks the server to authorize this device: the web interface lists it with the code shown here. Off the main thread.
     */
    void requestAuthorization() throws IOException {
        String url = mConfig.getServerUrl();

        if (url == null) {
            throw new IOException("no server");
        }

        StorageClient.Pairing pairing = new StorageClient(url, null).createPairing(deviceInfo());
        mConfig.setPairing(pairing.id, pairing.secret, pairing.code, pairing.expiresAt);
        wake();
    }

    void cancelAuthorization() {
        String url = mConfig.getServerUrl();
        String id = mConfig.getPairingId();
        String secret = mConfig.getPairingSecret();
        mConfig.clearPairing();
        setStatus(State.NOT_AUTHORIZED, null);
        wake();

        // The server drops the request too: otherwise it waits there until it expires, and approved, puts a device that will never
        // connect in the group
        if (url != null && id != null && secret != null) {
            mWorker.execute(() -> {
                try {
                    new StorageClient(url, null).withdrawPairing(id, secret);
                } catch (IOException e) {
                    // Gone already, a server without it, or unreachable: it expires there by itself
                    Log.w(TAG, "Withdrawing the authorization request: %s", e.getMessage());
                }
            });
        }
    }

    private void pairStep(StorageClient client) throws IOException {
        setStatus(State.PAIRING, mConfig.getPairingCode());
        String id = mConfig.getPairingId();
        String secret = mConfig.getPairingSecret();

        if (id == null || secret == null) {
            return;
        }

        StorageClient.PairingStatus st = client.pollPairing(id, secret, StorageClient.WAIT_SEC);

        switch (st.status) {
            case "approved":
                if (st.token == null) {
                    throw new IOException("approved without a token");
                }
                mConfig.setAuthorization(st.deviceId, st.token, st.groupId, st.groupName);
                onWorker(() -> {
                    // A new group: every scope joins it
                    mState.resetAll();
                    mState.save();
                    return null;
                });
                mNeedsReport = true;
                setStatus(State.CONNECTING, null);
                break;
            case "denied":
                mConfig.clearPairing();
                setStatus(State.NOT_AUTHORIZED, "denied");
                break;
            case "expired":
                mConfig.clearPairing();
                setStatus(State.NOT_AUTHORIZED, "expired");
                break;
            default:
                // Still waiting
        }
    }

    /**
     * The server forgets this device; it keeps its settings. Off the main thread.
     */
    void forgetServer() {
        String url = mConfig.getServerUrl();
        String token = mConfig.getToken();

        if (url != null && token != null) {
            try {
                new StorageClient(url, token).deleteDevice();
            } catch (IOException e) {
                // Revoked already, or the server is down: an admin removes it from the web interface then
                Log.w(TAG, "Unpairing: %s", e.getMessage());
            }
        }

        mConfig.clearAuthorization();
        mWorker.execute(() -> {
            mState.resetAll();
            mState.save();
        });
        setStatus(State.NOT_AUTHORIZED, null);
        wake();
    }

    /**
     * An account (or the global settings) is no longer synced: when it's synced again, it joins again
     */
    void onScopeDropped(String scope) {
        mWorker.execute(() -> {
            forget(scope);
            mState.save();
        });
        mNeedsReport = true;
        wake();
    }

    /**
     * On the worker: what's known of the scope, and of an account not joined since its key changed, under its old keys too (see
     * reconcile). Else what's changed until it joins would be sent as changed before.
     */
    private void forget(String scope) {
        mState.reset(scope);
        List<Account> accounts = MediaServiceManager.instance().getAccounts();

        if (accounts == null) {
            return;
        }

        for (Account account : accounts) {
            if (scope.equals("account:" + AccountKeys.of(account))) {
                for (String oldKey : AccountKeys.oldOf(account)) {
                    mState.reset("account:" + oldKey);
                }
            }
        }
    }

    /**
     * "All accounts" was turned off: the accounts not picked one by one stop being synced
     */
    void onAllAccountsDropped() {
        mWorker.execute(() -> {
            for (String scope : mState.names()) {
                if (scope.startsWith("account:") && !mConfig.isAccountSynced(scope.substring("account:".length()))) {
                    mState.reset(scope);
                }
            }

            mState.save();
        });
    }

    /**
     * Turned on again (before start): the settings changed here while it was off weren't seen then (no FileObserver), so they'd be
     * sent as changed now, and win over the other devices' later changes. Every scope joins again instead: the group's values are
     * taken, and only what the group hasn't got is sent, as when an account is ticked.
     */
    void onTurnedOn() {
        mWorker.execute(() -> {
            mState.resetAll();
            mState.save();
        });
    }

    void onOptionsChanged() {
        mNeedsReport = true;
        wake();
    }

    /**
     * The names given in the web interface (the device's, the group's) are learned from the device report: sent now, as when the
     * Storage sync panel opens, rather than at the next start
     */
    public void refreshDeviceInfo() {
        mNeedsReport = true;
        wake();
    }

    private JSONObject deviceInfo() {
        JSONObject json = new JSONObject();

        try {
            String name = null;

            if (Build.VERSION.SDK_INT >= 25) {
                name = Settings.Global.getString(mContext.getContentResolver(), Settings.Global.DEVICE_NAME);
            }

            json.put("deviceName", !TextUtils.isEmpty(name) ? name : Build.MODEL);
            json.put("manufacturer", Build.MANUFACTURER);
            json.put("model", Build.MODEL);
            json.put("sdk", Build.VERSION.SDK_INT);
            json.put("appPackage", mContext.getPackageName());
            json.put("appVersion", AppInfoHelpers.getAppVersionName(mContext));
            json.put("appVersionCode", AppInfoHelpers.getAppVersionCode(mContext));
            json.put("syncSchema", SyncedSettings.SCHEMA);
        } catch (JSONException e) {
            // Not with these values
        }

        return json;
    }

    // What's synced

    /**
     * The scopes to sync now. Read on the worker: the accounts of MediaServiceManager and the choices of the config.
     */
    private Map<String, Target> targets() {
        Map<String, Target> targets = new LinkedHashMap<>();

        if (mConfig.isGlobalSynced()) {
            targets.put("global", new Target("global", true, null, "global"));
        }

        List<Account> accounts = MediaServiceManager.instance().getAccounts();

        if (accounts != null) {
            for (Account account : accounts) {
                if (AccountKeys.isAccount(account) && mConfig.isAccountSynced(account)) {
                    String scope = "account:" + AccountKeys.of(account);
                    String name = account.getName() != null ? account.getName() : "";
                    targets.put(scope, new Target(scope, false, account, name));
                }
            }
        }

        if (mConfig.isAccountSynced(AccountKeys.SIGNED_OUT)) {
            String scope = "account:" + AccountKeys.SIGNED_OUT;
            targets.put(scope, new Target(scope, false, null, "Signed out"));
        }

        return targets;
    }

    /**
     * The file name the field's data is kept under for the target: the app's and the services' name the profiles alike, but the
     * app's shared settings have no name (see AppPrefs.getProfileKey)
     */
    private String fileKey(Target target, Field field) {
        if (target.isGlobal) {
            return field.dataKey;
        }

        return field.store == Store.SERVICE ? ServiceProfileData.dataKey(target.account, field.dataKey)
                : mPrefs.getAccountDataKey(target.account, field.dataKey);
    }

    private File dataFile(Field field, String fileKey) {
        return field.store == Store.SERVICE ? ServiceProfileData.dataFile(fileKey) : mPrefs.getDataFile(fileKey);
    }

    @Nullable
    private String readData(Target target, Field field, Map<String, String> cache) {
        String fileKey = fileKey(target, field);
        String cacheKey = field.store + "/" + fileKey;

        if (cache.containsKey(cacheKey)) {
            return cache.get(cacheKey);
        }

        String data = FileHelpers.getFileContents(dataFile(field, fileKey));
        cache.put(cacheKey, data);
        return data;
    }

    private boolean isChildMode(Target target) {
        if (target.isGlobal) {
            return false;
        }

        String general = FileHelpers.getFileContents(mPrefs.getDataFile(mPrefs.getAccountDataKey(target.account, SyncedSettings.generalDataKey())));
        return SyncedSettings.isChildMode(general);
    }

    /**
     * On the worker, before each pull: which scopes are synced, Child mode, the joins, the changes made here. Returns the
     * cursors to pull from.
     */
    private Map<String, Long> prepare(StorageClient client) throws IOException {
        // The settings saved and still being written (see PendingSave) are read as files below: a wake right after a save (Child mode
        // turned off) read the old file, saw Child mode on, and slept till the file's own change woke it, or CHECK_PERIOD_MS where none
        // came (Robolectric's FileObserver tells no MOVED_TO or CLOSE_WRITE)
        SharedPreferencesBase.awaitWrites();
        mTargets = targets();
        settlePending();
        Map<String, Long> cursors = new LinkedHashMap<>();

        for (Target target : mTargets.values()) {
            SyncState.Scope scope = mState.scope(target.scope);

            if (pauseForChildMode(target)) {
                continue;
            }

            if (scope.paused) {
                // Child mode ended: the account takes the group's settings again
                mState.reset(target.scope);
                scope = mState.scope(target.scope);
            }

            if (!scope.joined) {
                reconcile(client, target, scope);
            }

            cursors.put(target.scope, scope.cursor);
        }

        pushLocal(client);
        return cursors;
    }

    /**
     * On the worker: the server's values a kill (or a main thread that didn't answer in time) left noted but not known written
     * (see applyWrites). Written: the sync state follows. Not written: written now. Changed here since: a change made here,
     * sent as such. Without this, a written value the sync state hadn't followed yet would look changed here, and be sent
     * back with the time of the next start: newer than any change made meanwhile on another device, it would win.
     */
    private void settlePending() throws IOException {
        boolean isChanged = false;

        for (Target target : mTargets.values()) {
            SyncState.Scope scope = mState.scope(target.scope);
            Map<String, String> cache = new HashMap<>();
            List<Write> rewrite = new ArrayList<>();

            for (Map.Entry<String, SyncState.Key> e : scope.keys.entrySet()) {
                SyncState.Key key = e.getValue();

                if (key.pendingValue == null) {
                    continue;
                }

                isChanged = true;
                Field field = SyncedSettings.get(e.getKey());

                // Not joined: the join takes the server's values anyway
                if (field == null || !target.has(field) || !scope.joined || scope.paused) {
                    key.clearPending();
                    continue;
                }

                String current = SyncValues.read(field, readData(target, field, cache));

                if (SyncValues.same(current, key.pendingValue)) {
                    key.base = key.pendingRevision;
                    key.value = key.pendingValue;
                    key.dirtyAt = 0;
                } else if (SyncValues.same(current, key.pendingExpected)) {
                    rewrite.add(new Write(target, field, key.pendingValue, key.pendingRevision, key.pendingExpected));
                }

                key.clearPending();
            }

            if (!rewrite.isEmpty()) {
                Log.i(TAG, "%s: %d settings from the server weren't saved, saving them", target.scope, rewrite.size());
                applyWrites(rewrite, scope);
            }
        }

        if (isChanged) {
            mState.save();
        }
    }

    /**
     * While Child mode is on for the account its scope is paused, and forgotten: when it ends, the account joins again
     */
    private boolean pauseForChildMode(Target target) {
        if (!isChildMode(target)) {
            return false;
        }

        if (!mState.scope(target.scope).paused) {
            Log.i(TAG, "Child mode: %s isn't synced until it ends", target.name);
            forget(target.scope);
            mState.scope(target.scope).paused = true;
            mState.save();
        }

        return true;
    }

    /**
     * The scope's whole state on the server, put in settings. Returns the cursor to pull from next.
     */
    private long pullWhole(StorageClient client, String scope, Map<String, Change> settings) throws IOException {
        long cursor = 0;
        PullResult result;

        do {
            Map<String, Long> cursors = new HashMap<>();
            cursors.put(scope, cursor);
            result = client.pull(cursors, 0);

            for (Change change : result.changes) {
                settings.put(change.key, change);
            }

            Long next = result.cursors.get(scope);
            cursor = next != null ? next : cursor;

            if (mState.getDatabaseId() == null) {
                // Joined from this database: a restore before the next pull shows (an ID known already is checked there)
                mState.setDatabaseId(result.databaseId);
            }
        } while (result.more);

        return cursor;
    }

    /**
     * Joins a scope: its whole state is pulled, the server's values taken; the settings the server hasn't got are sent next
     * (see pushLocal). An account the server has nothing of may have been synced under an old key (see AccountKeys.oldOf): its
     * values there are taken the same way, and sent under the key of now.
     */
    private void reconcile(StorageClient client, Target target, SyncState.Scope scope) throws IOException {
        Map<String, Change> server = new HashMap<>();
        long cursor = pullWhole(client, target.scope, server);
        Set<String> oldKeys = AccountKeys.oldOf(target.account);
        // Null: the values are the scope's own
        SyncState.Scope old = null;

        for (String oldKey : oldKeys) {
            if (!server.isEmpty()) {
                break;
            }

            pullWhole(client, "account:" + oldKey, server);
            old = server.isEmpty() ? null : mState.scope("account:" + oldKey);
        }

        Map<String, String> cache = new HashMap<>();
        List<Write> writes = new ArrayList<>();

        for (Field field : SyncedSettings.all()) {
            Change change = server.get(field.key);

            if (!target.has(field) || change == null || change.json == null) {
                continue;
            }

            SyncState.Key key = scope.key(field.key);
            String json = SyncValues.canonical(field, change.json);
            String current = SyncValues.read(field, readData(target, field, cache));
            SyncState.Key known = old != null ? old.keys.get(field.key) : null;

            if (known != null && known.value != null && current != null && !current.equals(known.value)) {
                continue; // changed here, and not sent under the old key yet: sent next
            }

            if (json == null) {
                Log.w(TAG, "%s: the server's value doesn't fit this version, kept the own", field.key);
                key.base = change.revision;
                continue;
            }

            if (json.equals(current)) {
                key.base = change.revision;
                key.value = json;
            } else {
                writes.add(new Write(target, field, json, change.revision, current));
            }
        }

        applyWrites(writes, scope);

        if (old != null) {
            // The revisions are the old key's: the scope itself has nothing on the server, so all of it is sent
            scope.keys.clear();
        }

        for (String oldKey : oldKeys) {
            mState.reset("account:" + oldKey);
        }

        scope.cursor = cursor;
        scope.joined = true;
        mState.save();
        Log.i(TAG, "Joined %s: %d settings on the server%s, %d taken", target.scope, server.size(), old != null ? " under an old key" : "",
                writes.size());
    }

    /**
     * On the worker: sends the settings changed here since they were last synced. Returns true when the server answered (there
     * was something to send).
     */
    private boolean pushLocal(StorageClient client) throws IOException {
        // A backup is being restored over the settings: they're not changes made here (the app is killed next, see start)
        if (new File(mDir, RESTORED_MARKER).exists()) {
            return false;
        }

        List<PushChange> changes = new ArrayList<>();
        Map<String, Field> fields = new HashMap<>();
        long now = System.currentTimeMillis();

        for (Target target : mTargets.values()) {
            // Child mode just turned on: what it changed isn't sent (the player buttons, the menus...)
            if (pauseForChildMode(target)) {
                continue;
            }

            SyncState.Scope scope = mState.scope(target.scope);

            if (!scope.joined || scope.paused) {
                continue;
            }

            Map<String, String> cache = new HashMap<>();

            for (Field field : SyncedSettings.all()) {
                if (!target.has(field)) {
                    continue;
                }

                String current = SyncValues.read(field, readData(target, field, cache));

                if (current == null) {
                    continue; // the default: nothing saved
                }

                SyncState.Key key = scope.keys.get(field.key);

                if (key != null && current.equals(key.value)) {
                    continue;
                }

                // Never had from the server: e.g. a setting this version just started to sync. Like a join, the group's value wins
                // if another device sent it first (the Home rows and the subscription groups of one device go together).
                boolean isNeverSynced = key == null || key.base == 0 && key.value == null;
                key = scope.key(field.key);

                if (key.dirtyAt == 0) {
                    key.dirtyAt = now;
                }

                changes.add(new PushChange(target.scope, field.key, current, key.base, key.dirtyAt, isNeverSynced));
                fields.put(field.key, field);
            }
        }

        if (changes.isEmpty()) {
            return false;
        }

        Map<String, PushChange> sent = new HashMap<>();

        for (PushChange change : changes) {
            sent.put(change.scope + "|" + change.key, change);
        }

        List<Write> superseded = new ArrayList<>();

        for (int from = 0; from < changes.size(); ) {
            // By count and by size: the server takes requests of up to 1 MB
            int to = from;
            long bytes = 0;

            while (to < changes.size() && to - from < PUSH_BATCH && (to == from || bytes + changes.get(to).json.length() <= PUSH_BATCH_BYTES)) {
                bytes += changes.get(to).json.length();
                to++;
            }

            List<PushResult> results = client.push(changes.subList(from, to));
            from = to;

            for (PushResult result : results) {
                PushChange change = sent.get(result.scope + "|" + result.key);
                Field field = fields.get(result.key);
                Target target = mTargets.get(result.scope);

                if (change == null || field == null || target == null) {
                    continue;
                }

                SyncState.Key key = mState.scope(result.scope).key(result.key);

                switch (result.status) {
                    case "applied":
                    case "unchanged":
                        key.base = result.revision;
                        key.value = change.json;
                        key.dirtyAt = 0;
                        break;
                    case "superseded":
                        // Another device changed it later: its value is taken here
                        String json = SyncValues.canonical(field, result.json);
                        key.dirtyAt = 0;
                        // What the data holds until the write is done: not a change made here
                        key.value = change.json;

                        if (json != null) {
                            // Noted with the batch: saved before the write, so a kill can't send the own value back (see
                            // settlePending)
                            key.setPending(result.revision, json, change.json);
                            superseded.add(new Write(target, field, json, result.revision, change.json));
                        } else {
                            key.base = result.revision;
                        }
                        break;
                    default:
                        Log.w(TAG, "%s refused: %s", result.key, result.error);
                        key.value = change.json; // not sent again until it changes
                        key.dirtyAt = 0;
                }
            }

            mState.save();
        }

        for (Write write : superseded) {
            applyWrites(java.util.Collections.singletonList(write), mState.scope(write.target.scope));
        }

        if (!superseded.isEmpty()) {
            mState.save();
        }

        mLastSyncAt = System.currentTimeMillis();
        Log.d(TAG, "Sent %d settings", changes.size());
        return true;
    }

    /**
     * The server's database ID changed: it was restored from a backup (each restore gets a new one). Every scope joins again,
     * however far the other devices have taken the group since: once they're past this device's cursor, the revisions show
     * nothing. The first ID seen is only noted.
     */
    private boolean isRestored(@Nullable String databaseId) {
        String known = mState.getDatabaseId();

        if (databaseId == null || databaseId.equals(known)) {
            return false;
        }

        if (known != null) {
            Log.w(TAG, "The server's database was restored from a backup (%s, was %s): every scope joins again", databaseId, known);
            mState.resetAll();
        }

        mState.setDatabaseId(databaseId);
        return known != null;
    }

    /**
     * On the worker: the server's changes since the cursors. If the group's database was restored from a backup, the revisions
     * this device knows mean something else now, so the scopes join again (see isRestored).
     */
    private void applyPull(PullResult result, Map<String, Long> sent, long knownAtPull) throws IOException {
        if (isRestored(result.databaseId)) {
            mState.save();
            mIsWoken = true;
            return;
        }

        // Without a page cut each cursor is the group's revision, and that never goes below one the server gave before the pull
        // was sent: the cursors sent, and the revisions of this device's own pushes too, which are past its cursor until it pulls
        // past them. Of the scopes pulled only: one no longer synced keeps what it knew, and would make every pull look like a
        // restore.
        long known = result.more ? 0 : knownAtPull;
        boolean isRewound = false;

        for (Map.Entry<String, Long> e : result.cursors.entrySet()) {
            Long before = sent.get(e.getKey());
            long last = Math.max(before != null ? before : 0, known);

            if (e.getValue() < last) {
                Log.w(TAG, "%s: the server's revision went back from %s to %s, joining again", e.getKey(), last, e.getValue());
                mState.reset(e.getKey());
                isRewound = true;
            }
        }

        if (isRewound) {
            mState.save();
            mIsWoken = true;
            return;
        }

        Map<String, String> cache = new HashMap<>();
        List<Write> writes = new ArrayList<>();
        Map<String, SyncState.Scope> scopes = new HashMap<>();

        for (Change change : result.changes) {
            Target target = mTargets.get(change.scope);
            Field field = SyncedSettings.get(change.key);
            SyncState.Scope scope = mState.scope(change.scope);

            if (target == null || !scope.joined || scope.paused) {
                continue;
            }

            if (field == null || !target.has(field)) {
                continue; // a setting of another app version
            }

            SyncState.Key key = scope.key(change.key);

            if (change.revision <= key.base) {
                continue; // known: this device's own change, or one taken already
            }

            if (change.json == null) {
                // Removed from the group in the web interface: kept here, and sent again if changed here
                key.base = change.revision;
                continue;
            }

            String json = SyncValues.canonical(field, change.json);
            String current = SyncValues.read(field, readData(target, field, cache));

            if (json == null) {
                Log.w(TAG, "%s: the server's value doesn't fit this version, kept the own", field.key);
                key.base = change.revision;
                continue;
            }

            if (SyncValues.same(current, json)) {
                key.base = change.revision;
                key.value = json;
                key.dirtyAt = 0;
                continue;
            }

            boolean isChangedHere = key.dirtyAt != 0 || key.value != null && current != null && !current.equals(key.value);

            if (isChangedHere) {
                continue; // sent next, and the server keeps the newer of the two
            }

            writes.add(new Write(target, field, json, change.revision, current));
            scopes.put(change.scope, scope);
        }

        for (Map.Entry<String, SyncState.Scope> e : scopes.entrySet()) {
            List<Write> own = new ArrayList<>();

            for (Write write : writes) {
                if (write.target.scope.equals(e.getKey())) {
                    own.add(write);
                }
            }

            applyWrites(own, e.getValue());
        }

        for (Map.Entry<String, Long> e : result.cursors.entrySet()) {
            SyncState.Scope scope = mState.scope(e.getKey());

            if (scope.joined && !scope.paused) {
                scope.cursor = e.getValue();
            }
        }

        mState.save();

        if (result.more) {
            mIsWoken = true; // the rest right away
        }

        if (!writes.isEmpty()) {
            Log.i(TAG, "Took %d settings from the server", writes.size());
        }
    }

    /**
     * Saves server values here, on the main thread: the values waiting to be saved first (see AppPrefs.persistPendingData), then
     * each data key read, changed and written, then its owner told to read it again. The sync state follows only for what was
     * written.
     */
    private void applyWrites(List<Write> writes, SyncState.Scope scope) throws IOException {
        if (writes.isEmpty()) {
            return;
        }

        // Noted before the data is written: a kill before the sync state follows would leave values that look changed here
        // (see settlePending)
        for (Write write : writes) {
            scope.key(write.field.key).setPending(write.revision, write.json, write.expected);
        }

        mState.save();
        // The settings saved and still being written (see PendingSave): waited for here, not on the main thread, where a slow disk
        // held the app till it was called not responding
        SharedPreferencesBase.awaitWrites();
        CountDownLatch done = new CountDownLatch(1);

        Utils.post(() -> {
            try {
                mPrefs.persistPendingData();
                // The files are read as files below: the settings saved since the wait above are written first (none, mostly)
                SharedPreferencesBase.awaitWrites();
                Map<String, List<Write>> byKey = new LinkedHashMap<>();

                for (Write write : writes) {
                    String key = write.field.store + "/" + fileKey(write.target, write.field);
                    List<Write> list = byKey.get(key);

                    if (list == null) {
                        list = new ArrayList<>();
                        byKey.put(key, list);
                    }

                    list.add(write);
                }

                Set<String> selectedKeys = new HashSet<>();
                Map<String, String> selectedServiceData = new LinkedHashMap<>();
                boolean isRemoteControlChanged = false;
                boolean isLauncherChanged = false;

                for (List<Write> list : byKey.values()) {
                    Target target = list.get(0).target;
                    Field first = list.get(0).field;
                    String fileKey = fileKey(target, first);
                    File file = dataFile(first, fileKey);
                    String data = FileHelpers.getFileContents(file);
                    String original = data;

                    for (Write write : list) {
                        if (!Objects.equals(SyncValues.read(write.field, data), write.expected)) {
                            continue; // just changed here: sent instead
                        }

                        String changed = SyncValues.write(write.field, data, write.json);

                        if (changed != null) {
                            data = changed;
                            write.isDone = true;
                        }
                    }

                    if (data != null && !data.equals(original)) {
                        if (first.store == Store.SERVICE) {
                            ServiceProfileData.setData(fileKey, data);
                        } else {
                            mPrefs.setData(fileKey, data);
                        }

                        if (target.isGlobal) {
                            isRemoteControlChanged |= SyncedSettings.REMOTE_CONTROL_DATA.equals(first.dataKey);
                        } else if (mPrefs.isSelectedProfile(target.account)) {
                            selectedKeys.add(first.dataKey);

                            if (first.store == Store.SERVICE) {
                                selectedServiceData.put(first.dataKey, data);
                            }
                        }

                        // The launcher shows the channels of every account
                        isLauncherChanged |= SyncedSettings.isLauncherData(first.dataKey);
                    }
                }

                // The services first: the app's listeners read them (e.g. the channels of the subscription groups)
                for (Map.Entry<String, String> e : selectedServiceData.entrySet()) {
                    ServiceProfileData.onDataSynced(e.getKey(), e.getValue());
                }

                if (!selectedKeys.isEmpty()) {
                    mPrefs.onProfileDataSynced(selectedKeys);
                }

                if (isRemoteControlChanged) {
                    RemoteControlData.instance(mContext).onDataSynced();
                }

                if (isLauncherChanged) {
                    Utils.updateChannels(mContext);
                }

                // A settings panel shown has the states of before: it takes the new ones (see AppDialogPresenter.onSettingsSynced)
                if (!selectedKeys.isEmpty() || isRemoteControlChanged) {
                    AppDialogPresenter.onSettingsSynced();
                }
            } catch (RuntimeException e) {
                Log.e(TAG, "Applying the server's settings: %s", e);
            } finally {
                done.countDown();
            }
        });

        try {
            if (!done.await(MAIN_THREAD_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                throw new IOException("the app is busy");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }

        for (Write write : writes) {
            SyncState.Key key = scope.key(write.field.key);
            key.clearPending();

            if (write.isDone) {
                key.base = write.revision;
                key.value = write.json;
                key.dirtyAt = 0;
            }
        }
    }

    // The server's records of the device

    private void report(StorageClient client) throws IOException {
        String manifest = manifest();
        JSONObject report = deviceInfo();
        Map<String, Target> targets = targets();

        try {
            report.put("manifestHash", sha256(manifest));
            report.put("syncGlobal", mConfig.isGlobalSynced());
            JSONArray accounts = new JSONArray();
            List<Account> list = MediaServiceManager.instance().getAccounts();

            if (list != null) {
                for (Account account : list) {
                    if (!AccountKeys.isAccount(account)) {
                        continue;
                    }

                    String key = AccountKeys.of(account);
                    JSONObject item = new JSONObject();
                    item.put("key", key);
                    item.put("name", account.getName() != null ? ServiceHelper.removeDirectionMarks(account.getName()) : "");
                    item.put("synced", targets.containsKey("account:" + key));
                    accounts.put(item);
                }
            }

            if (mConfig.isAccountSynced(AccountKeys.SIGNED_OUT)) {
                JSONObject item = new JSONObject();
                item.put("key", AccountKeys.SIGNED_OUT);
                item.put("name", "Signed out");
                item.put("synced", true);
                accounts.put(item);
            }

            report.put("accounts", accounts);
        } catch (JSONException e) {
            throw new IOException(e);
        }

        StorageClient.DeviceResponse response = client.putDevice(report);
        mConfig.setDeviceInfo(response.deviceName, response.groupId, response.groupName);

        if (response.needsManifest) {
            client.putManifest(manifest);
        }
    }

    /**
     * What this version syncs, for the web interface's editor: the same text, so the same hash, for the same version
     */
    String manifest() {
        try {
            JSONArray settings = new JSONArray();

            for (Field field : SyncedSettings.all()) {
                JSONObject item = new JSONObject();
                item.put("scope", field.isAccount ? "account" : "global");
                item.put("key", field.key);
                item.put("type", field.type.name);
                item.put("section", field.section);
                item.put("label", field.label);

                if (!field.options.isEmpty()) {
                    JSONArray options = new JSONArray();

                    for (SyncedSettings.Option option : field.options) {
                        options.put(new JSONObject().put("value", option.value).put("label", option.label));
                    }

                    item.put("options", options);
                }

                settings.put(item);
            }

            JSONObject json = new JSONObject();
            json.put("syncSchema", SyncedSettings.SCHEMA);
            json.put("appVersion", AppInfoHelpers.getAppVersionName(mContext));
            json.put("appVersionCode", AppInfoHelpers.getAppVersionCode(mContext));
            json.put("settings", settings);
            return json.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();

            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }

            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // The changes made here

    /**
     * The settings are saved as files: a write of one (renamed into place, see FileHelpers.stringToFileAtomic) is sent a moment
     * later, so a burst of changes goes in one request. A check every few minutes catches what the observer missed.
     */
    private void startObserver() {
        if (!mObservers.isEmpty()) {
            return;
        }

        File appDir = mPrefs.getDataFile(SyncedSettings.generalDataKey()).getParentFile();
        File serviceDir = ServiceProfileData.dataDir();

        for (File dir : new File[] {appDir, serviceDir}) {
            if (dir == null) {
                continue;
            }

            dir.mkdirs();
            int mask = FileObserver.MOVED_TO | FileObserver.CLOSE_WRITE;
            FileObserver observer = Build.VERSION.SDK_INT >= 29 ? new FileObserver(dir, mask) {
                @Override
                public void onEvent(int event, @Nullable String path) {
                    onFileChanged(path);
                }
            } : new FileObserver(dir.getAbsolutePath(), mask) {
                @Override
                public void onEvent(int event, @Nullable String path) {
                    onFileChanged(path);
                }
            };
            observer.startWatching();
            mObservers.add(observer);
        }

        mPeriodicCheck = mWorker.scheduleWithFixedDelay(() -> schedulePush(0), CHECK_PERIOD_MS, CHECK_PERIOD_MS, TimeUnit.MILLISECONDS);
    }

    private void stopObserver() {
        for (FileObserver observer : mObservers) {
            observer.stopWatching();
        }

        mObservers.clear();

        if (mPeriodicCheck != null) {
            mPeriodicCheck.cancel(false);
            mPeriodicCheck = null;
        }
    }

    private void onFileChanged(@Nullable String path) {
        if (path == null || path.endsWith(".tmp")) {
            return;
        }

        schedulePush(PUSH_DELAY_MS);
    }

    private void schedulePush(long delayMs) {
        mWorker.execute(() -> {
            if (mPushTask != null && !mPushTask.isDone()) {
                return; // the burst goes with it
            }

            mPushTask = mWorker.schedule(this::pushNow, delayMs, TimeUnit.MILLISECONDS);
        });
    }

    private void pushNow() {
        String url = mConfig.getServerUrl();

        if (!mConfig.isEnabled() || !mConfig.isAuthorized() || url == null || mState == null) {
            return;
        }

        try {
            // As the loop's (see prepare): the settings still being written are read as files below
            SharedPreferencesBase.awaitWrites();
            mTargets = targets();
            // Before the loop's first round at a start, maybe: a write a kill cut short isn't sent back as a change made here
            settlePending();
            boolean isAnswered = pushLocal(new StorageClient(url, mConfig.getToken()));

            // The server answers again while the loop waits out its backoff: it syncs now, the other devices' changes too
            if (isAnswered && mStatus.state == State.OFFLINE) {
                wake();
            }

            // Child mode just ended (it's seen here, once per burst of saves): the loop joins the account again now
            for (Target target : mTargets.values()) {
                if (mState.scope(target.scope).paused && !isChildMode(target)) {
                    wake();
                    break;
                }
            }
        } catch (DeviceUnknownException e) {
            wake(); // the loop deals with it
        } catch (IOException e) {
            Log.w(TAG, "Sending failed, retried by the loop: %s", e.getMessage());

            // The loop learns of it now. Offline already, it retries on its own schedule: woken, it would only fail again at once.
            if (mStatus.state != State.OFFLINE) {
                wake();
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Sending: %s", e);
        }
    }

    // For the tests

    /**
     * Stops it and drops the instance: the next one reads its files again
     */
    static void resetForTesting() {
        if (sInstance != null) {
            sInstance.stop();
            sInstance.mWorker.shutdownNow();
            sInstance.mPrefs.removeListener(sInstance.mProfileListener);
            sInstance = null;
        }
    }

    /**
     * Runs on the worker and waits: the tests see its state settled
     */
    void awaitWorker() throws InterruptedException, ExecutionException, TimeoutException {
        mWorker.submit(() -> null).get(10, TimeUnit.SECONDS);
    }

    /**
     * Sends the changes made here as a save would (see onFileChanged), and waits: the FileObserver doesn't run in the tests
     */
    void pushForTesting() throws InterruptedException, ExecutionException, TimeoutException {
        mWorker.submit(this::pushNow).get(30, TimeUnit.SECONDS);
    }
}
