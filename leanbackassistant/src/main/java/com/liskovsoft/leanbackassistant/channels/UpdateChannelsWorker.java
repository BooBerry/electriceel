package com.liskovsoft.leanbackassistant.channels;

import android.content.Context;
import android.os.Build.VERSION;
import android.os.PowerManager;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import com.liskovsoft.leanbackassistant.utils.SafeWorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Work to synchronize the TV provider database with the desired list of channels and
 * programs. This sample app runs this once at install time to publish an initial set of channels
 * and programs, however in a real-world setting this might be run at other times to synchronize
 * a server's database with the TV provider database.
 * This code will ensure that the channels from "SampleClipApi.getDesiredPublishedChannelSet()"
 * appear in the TV provider database, and that these and all other programs are synchronized with
 * TV provider database.
 */
@RequiresApi(21)
public class UpdateChannelsWorker extends Worker {
    private static final String TAG = UpdateChannelsWorker.class.getSimpleName();
    private static final String WORK_NAME = "Update channels";
    private static final long REPEAT_INTERVAL_MINUTES = 15; // 15 - minimal interval
    /**
     * One update, at its time: as the launcher is about to be seen (see UpdateChannelsTrigger), then every POLL_INTERVAL_MS while it may
     * be. Each enqueues the next one, as WorkManager repeats a work every 15 minutes at most. The periodic work stays: it starts them
     * again (e.g. the TV was off), and is the only one with the TV off.
     */
    @VisibleForTesting
    static final String SOON_WORK_NAME = "Update channels soon";
    /**
     * Besides SOON_WORK_NAME, of the ones made as time passed: nothing was changed or asked for
     */
    @VisibleForTesting
    static final String POLL_TAG = "Update channels poll";
    /**
     * A change made on another device is mostly seen within about 5 minutes, the app not opened: electriceel #271. Not 5 minutes: Android
     * begins the work of a frozen process late, by up to 75% of its delay and seldom more (seen on an onn 4K Pro with Android 14).
     */
    @VisibleForTesting
    static final long POLL_INTERVAL_MS = 3 * 60 * 1_000;
    /**
     * The app opened and left again and again doesn't update them each time
     */
    @VisibleForTesting
    static final long MIN_PAUSE_MS = 30_000;
    private static final long NEVER = -1;
    private final UpdateChannelsTask mTask;
    /**
     * The work asked for last (see #schedule and #scheduleSoon), till it begins, of this process. By its id: the periodic one it takes the
     * place of may begin at the same time, and is stopped then.
     */
    @Nullable
    private static UUID sAskedId;
    /**
     * When the last update that came to every row ended (SystemClock#elapsedRealtime), of this process
     */
    private static volatile long sLastDoneMs = NEVER;
    /**
     * Of the last update of this process: none, and there's nothing to look for every POLL_INTERVAL_MS
     */
    private static volatile int sLastRows;
    /**
     * The updates going on or waiting for one, of this process
     */
    private static final AtomicInteger sUpdates = new AtomicInteger();

    public UpdateChannelsWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);

        mTask = new UpdateChannelsTask(context);
    }

    /**
     * Enqueues the work, or cancels it when the channels service is disabled: the work enqueued before would keep running
     */
    public static void schedule(Context context) {
        if (VERSION.SDK_INT >= 23 && GlobalPreferences.instance(context).isChannelsServiceEnabled()) {
            SafeWorkManager workManager = SafeWorkManager.getInstance(context);
            PeriodicWorkRequest request =
                    new PeriodicWorkRequest.Builder(UpdateChannelsWorker.class, REPEAT_INTERVAL_MINUTES, TimeUnit.MINUTES).addTag(WORK_NAME).build();
            setAsked(request.getId());

            // This one is made now, in place of the one that waits (after a reboot both are due). It enqueues the next one as it ends.
            workManager.cancelUniqueWork(SOON_WORK_NAME);

            // https://stackoverflow.com/questions/50943056/avoiding-duplicating-periodicworkrequest-from-workmanager
            // Called after 15 minutes
            workManager.enqueueUniquePeriodicWork(
                    WORK_NAME,
                    //ExistingPeriodicWorkPolicy.UPDATE, // fix duplicates (when old worker is running)
                    //ExistingPeriodicWorkPolicy.KEEP, // only enqueue if no work with this name exists
                    ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, // called immediately!
                    request
            );
        } else {
            cancel(context);
        }
    }

    public static void cancel(Context context) {
        if (VERSION.SDK_INT >= 23) {
            Log.d(TAG, "Unregistering Channels update job...");
            setAsked(null);

            SafeWorkManager workManager = SafeWorkManager.getInstance(context);
            workManager.cancelUniqueWork(WORK_NAME);
            workManager.cancelUniqueWork(SOON_WORK_NAME);
        }
    }

    /**
     * One update, besides the periodic ones.
     *
     * @param delayMs later when the last one just ended (see MIN_PAUSE_MS)
     * @param isAsked the user may have changed something: in place of the one that waits already, and of one going on, that began before
     *                it. The rows it didn't come to are the first of this one (see RowOrder). Not asked, the one that waits or goes on does:
     *                it isn't far away (see POLL_INTERVAL_MS).
     */
    @WorkerThread
    static void scheduleSoon(Context context, long delayMs, boolean isAsked) {
        if (!Helpers.isATVChannelsSupported(context) || !GlobalPreferences.instance(context).isChannelsServiceEnabled()) {
            return;
        }

        long lastDoneMs = sLastDoneMs;
        long pauseMs = lastDoneMs != NEVER ? lastDoneMs + MIN_PAUSE_MS - SystemClock.elapsedRealtime() : 0;

        enqueueSoon(context, Math.max(delayMs, pauseMs), isAsked, isAsked ? ExistingWorkPolicy.REPLACE : ExistingWorkPolicy.KEEP);
    }

    private static synchronized void enqueueSoon(Context context, long delayMs, boolean isAsked, ExistingWorkPolicy policy) {
        // Not in place of the one asked for just now (e.g. the app was left as this update ended): that one enqueues the next as it ends
        if (!isAsked && policy == ExistingWorkPolicy.REPLACE && sAskedId != null) {
            return;
        }

        OneTimeWorkRequest.Builder builder = new OneTimeWorkRequest.Builder(UpdateChannelsWorker.class)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .addTag(SOON_WORK_NAME);

        if (!isAsked) {
            builder.addTag(POLL_TAG);
        }

        OneTimeWorkRequest request = builder.build();

        if (isAsked) {
            sAskedId = request.getId();
        }

        SafeWorkManager.getInstance(context).enqueueUniqueWork(SOON_WORK_NAME, policy, request);
    }

    private static synchronized void setAsked(@Nullable UUID workId) {
        sAskedId = workId;
    }

    /**
     * @return the work is the one asked for last. It isn't waited for anymore: it begins.
     */
    private static synchronized boolean takeAsked(UUID workId) {
        if (!workId.equals(sAskedId)) {
            return false;
        }

        sAskedId = null;

        return true;
    }

    @NonNull
    @Override
    public Result doWork() {
        Log.d(TAG, "Starting worker %s...", this);

        // Enqueued before the channels service was disabled: removes itself, even when the app isn't started again
        if (!GlobalPreferences.instance(getApplicationContext()).isChannelsServiceEnabled()) {
            cancel(getApplicationContext());
            return Result.success();
        }

        boolean isSoon = getTags().contains(SOON_WORK_NAME);
        // Something may have changed just before (see #schedule and #scheduleSoon): it's shown after this one. Not asked, it's made as time
        // passed: another update does as well. Told by the tag too, as the process may have been started for it.
        boolean isAsked = takeAsked(getId()) || isSoon && !getTags().contains(POLL_TAG);

        if (isSoon ? isLauncherShown() && (isAsked || !isJustDone(POLL_INTERVAL_MS / 2)) : isAsked || isPeriodicDue()) {
            update(isSoon, isAsked);
        } else if (isAsked) {
            // E.g. the TV was turned off in the app: the next one shows what changed there, however soon after the last one it is
            sLastDoneMs = NEVER;
        }

        // Stopped, it's cancelled or another one is enqueued already
        if (!isStopped() && sLastRows > 0 && isLauncherShown()) {
            // This one is the one that waits, till it ends: the next takes its place
            enqueueSoon(getApplicationContext(), POLL_INTERVAL_MS, false, isSoon ? ExistingWorkPolicy.REPLACE : ExistingWorkPolicy.KEEP);
        }

        return Result.success();
    }

    private void update(boolean isSoon, boolean isAsked) {
        // Android often lets the periodic one and the one of every POLL_INTERVAL_MS go at once (e.g. the app's process was frozen)
        boolean isOnly = sUpdates.getAndIncrement() == 0;

        try {
            if (!isOnly && !isAsked) {
                Log.d(TAG, "The channels are updated already");
                return;
            }

            // Stopped (its 10 minutes are over, or it's cancelled), the run ends before its next row (see UpdateRunLimit). So does one of
            // these once the app is opened: they're often going on then, and a video may be played (see isPeriodicDue). It goes on as the
            // app is left.
            String ended = mTask.run(() -> isStopped() || isSoon && UpdateChannelsTrigger.isAppShown());

            if (UpdateChannelsTask.ENDED_BUSY.equals(ended)) { // it did nothing
                return;
            }

            sLastRows = mTask.getRows();

            if (UpdateChannelsTask.ENDED_DONE.equals(ended)) {
                sLastDoneMs = SystemClock.elapsedRealtime();
            }
        } finally {
            sUpdates.decrementAndGet();
        }
    }

    private static boolean isPeriodicDue() {
        // Foreground ⇒ possible playback; skip sync to avoid CPU contention during video decode (#6234)
        // Just done: by the ones made every POLL_INTERVAL_MS, mostly
        return !Helpers.isAppInForeground() && !isJustDone(POLL_INTERVAL_MS);
    }

    /**
     * @return an update came to every row, periodMs ago at most
     */
    private static boolean isJustDone(long periodMs) {
        long lastDoneMs = sLastDoneMs;

        return lastDoneMs != NEVER && SystemClock.elapsedRealtime() - lastDoneMs < periodMs;
    }

    /**
     * It may be: the TV is on, and the app isn't on its screen. Another app may be.
     */
    private boolean isLauncherShown() {
        PowerManager powerManager = getApplicationContext().getSystemService(PowerManager.class);

        return !UpdateChannelsTrigger.isAppShown() && powerManager != null && powerManager.isInteractive();
    }

    @VisibleForTesting
    static void resetForTesting() {
        setAsked(null);
        sLastDoneMs = NEVER;
        sLastRows = 0;
    }
}
