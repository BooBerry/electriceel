package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.Application;
import android.app.ApplicationStartInfo;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManager.DisplayListener;
import android.os.Build.VERSION;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * What the app was doing, kept for an app exit found on the next start to tell (see AppExits): a kill leaves no record of its own.
 * Saved when the process starts (with what started it, Android 15+), when the activity on top changes its state or goes in or out of
 * picture-in-picture, when a foreground service (e.g. the remote control's) starts or stops, when the player starts or stops playing,
 * and at most every 30 s while a video is loaded, and when Android asks for memory back (see #onTrimMemory). A process killed before any
 * activity showed (e.g. started for a job) says "none". With the memory of the whole process, not only the Java heap (see
 * ProcessMemory), and how it ended when the app knows (see #onEnding). No video id: the exit's record is sent without one. The process
 * before's is kept too: an exit is of a process before this one. With Super logging, the black box's record of it is taken when it's
 * newer (see BlackBox). Used on the main thread, written on a thread of its own (see sWriter).
 */
public final class LastState {
    public static final String SERVICE_REMOTE_CONTROL = "remote_control";
    /**
     * Of #onEnding: the app's uncaught exception handler recorded a crash
     */
    public static final String END_CRASH = "crash";
    /**
     * Of #onEnding: the app closed itself (e.g. a restart after a restore), which runs the shutdown hooks a kill or a crash doesn't
     */
    public static final String END_EXIT = "exit";
    private static final int MEGABYTE = 1024 * 1024;
    private static final String PREFS = "diagnostics_last_state";
    private static final String KEY_CURRENT = "current";
    private static final String KEY_PREVIOUS = "previous";
    /**
     * While a video is loaded and nothing changes: what it did minutes before the exit is what it did at it
     */
    @VisibleForTesting
    static final long MIN_INTERVAL_MS = 30_000;
    private static final long MEMORY_CRITICAL_MS = 5 * 60 * 1_000;
    /**
     * A display that changed again sooner isn't saved for it alone (see #onDisplay)
     */
    private static final long DISPLAY_SAVE_INTERVAL_MS = 5_000;
    private static final Set<String> sServices = new LinkedHashSet<>();
    private static boolean sHasPlayer;
    private static boolean sIsPlaying;
    /**
     * The activity on top and its state, e.g. "ModernPlaybackActivity resumed". Null before one is created.
     */
    @Nullable
    private static volatile String sActivity;
    @Nullable
    private static String sActivityName;
    private static volatile boolean sIsPip;
    /**
     * What started the process (Android 15+), e.g. "launcher" or "job". Null when not known.
     */
    @Nullable
    private static String sStartReason;
    private static long sSavedMs = -1;
    /**
     * The last memory trim level Android told (see #onTrimMemory), 0 for none, and when (elapsed realtime)
     */
    private static volatile int sTrimLevel;
    private static volatile long sTrimMs;
    /**
     * The display as last seen (see DeviceCapabilities#describeDisplay), and when it last changed (elapsed realtime), -1 for not since
     * the process started
     */
    @Nullable
    private static String sDisplay;
    private static volatile long sDisplayChangedMs = -1;
    /**
     * The state saved last, without what's read anew each time (see #putDynamic): of the main thread's, for the black box's thread and
     * the end's (see #buildNow). Null before the first save.
     */
    @Nullable
    private static volatile String sBase;
    /**
     * How the process is ending, once it's told (see #onEnding): a save still queued is older, and isn't written over it
     */
    @Nullable
    private static volatile String sEnd;
    private static final Object sCommitLock = new Object();
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    @VisibleForTesting
    static VideoStarts.Clock sWallClock = System::currentTimeMillis;
    /**
     * Of a state saved: when, on the boot's clock, and the boot it was of (see #getAgeMs). Not told: read and taken out by its reader.
     */
    private static final String KEY_SAVED_ELAPSED = "savedElapsedMs";
    private static final String KEY_BOOT = "boot";
    @VisibleForTesting
    static PidSource sPid = Process::myPid;
    /**
     * The saves, in turn, each committed on its thread. Not applied on the main thread: an activity's stop waits for the writes applied
     * till then (Android's QueuedWork), and each stop saves (see ActivityCallbacks). The player's screen stopping waited for a box's
     * slow storage to sync one till the app was called not responding: W1PJ6SBR #32, an ANR. The caller's thread after resetForTesting.
     */
    @VisibleForTesting
    static Executor sWriter = newWriter();
    /**
     * The memory's summary (see ProcessMemory#summarize), taken on the writer's thread for a summarized save (see #write)
     */
    @VisibleForTesting
    static MemorySummary sMemorySummary = ProcessMemory::summarize;

    /**
     * The process's memory by kind, in MB, null when it can't be read
     */
    @VisibleForTesting
    interface MemorySummary {
        @Nullable
        JSONObject summarize();
    }

    interface PidSource {
        int get();
    }

    private LastState() {
    }

    /**
     * When the process starts (see MainApplication): then each change of the activity on top
     */
    public static void onProcessStart(Application app) {
        app.registerActivityLifecycleCallbacks(new ActivityCallbacks(app));
        BackgroundWork.install(app);
        watchDisplay(app);
        save(app);
        // The process before's last record is read before this one writes its own
        BlackBox.init(app);
        // The app's own exits (Runtime.exit): a kill or a crash runs no hook
        Runtime.getRuntime().addShutdownHook(new Thread(() -> onEnding(app, END_EXIT), "last-state-exit"));

        if (VERSION.SDK_INT >= 35) {
            // A binder call, not on the main thread
            RxHelper.runAsync(() -> {
                String reason = findStartReason(app);

                if (reason != null) {
                    Utils.post(() -> {
                        sStartReason = reason;
                        save(app);
                    });
                }
            });
        }
    }

    /**
     * Each change of the display is saved: a TV put to sleep or woken, a mode set. 36TPTSHD #1: the app was called not responding while
     * its render thread waited for the system to take a frame, and nothing told whether the display was off or changing its mode then.
     */
    private static void watchDisplay(Application app) {
        try {
            DisplayManager manager = (DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE);

            if (manager == null) {
                return;
            }

            sDisplay = DeviceCapabilities.describeDisplay(app);
            manager.registerDisplayListener(new DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                    onDisplay(app);
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                    onDisplay(app);
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    onDisplay(app);
                }
            }, new Handler(Looper.getMainLooper()));
        } catch (RuntimeException e) {
            android.util.Log.e("LastState", "Can't watch the display: " + e);
        }
    }

    /**
     * Told for more than what's saved of it too (e.g. a phone's brightness, each refresh rate vote): only a change of that is one
     */
    private static void onDisplay(Context context) {
        String display = DeviceCapabilities.describeDisplay(context);

        if (Objects.equals(display, sDisplay)) {
            return;
        }

        long nowMs = sClock.now();
        // A phone's screen goes between its refresh rates all the time
        boolean isSaved = sDisplayChangedMs < 0 || nowMs - sDisplayChangedMs >= DISPLAY_SAVE_INTERVAL_MS;
        sDisplay = display;
        sDisplayChangedMs = nowMs;

        if (isSaved) {
            save(context);
        }
    }

    /**
     * The player went in or out of picture-in-picture (see PlaybackActivity)
     */
    public static void onPictureInPicture(Context context, boolean isPip) {
        if (isPip != sIsPip) {
            sIsPip = isPip;
            save(context);
        }
    }

    /**
     * The state of the activity on top. One that leaves (e.g. stopped once another is resumed) isn't the one on top anymore.
     */
    @VisibleForTesting
    static void onActivity(Context context, String name, String state, boolean isLeaving) {
        if (isLeaving && !name.equals(sActivityName)) {
            return;
        }

        sActivityName = name;
        sActivity = name + " " + state;
        save(context);
    }

    public static void onServiceStarted(Context context, String service) {
        BackgroundWork.onComponent("service " + service);
        sServices.add(service);
        save(context);
    }

    /**
     * A background worker began or ended (see BackgroundWork): saved with the ones running and the last one's heap, and the memory's
     * summary (see ProcessMemory#summarize), so an exit of a process that showed no screen tells what ran in it and where its memory
     * was. On the main thread.
     */
    static void onBackgroundWork(Context context) {
        save(context, true);
    }

    /**
     * The heap was looked at with no player (see HeapWatch): nothing else saves the state of a process that only waits
     */
    static void onHeapWatched(Context context) {
        save(context);
    }

    /**
     * Something of the app is in front, or in picture-in-picture
     */
    static boolean isShown() {
        String activity = sActivity;

        return sIsPip || activity != null && (activity.endsWith(" resumed") || activity.endsWith(" paused"));
    }

    public static void onServiceStopped(Context context, String service) {
        sServices.remove(service);
        save(context);
    }

    /**
     * At each check of the playback (see ExoPlayerController#checkHealth), and when the player is released
     *
     * @param hasPlayer a video is loaded
     */
    public static void onPlayer(Context context, boolean hasPlayer, boolean isPlaying) {
        boolean isChanged = hasPlayer != sHasPlayer || isPlaying != sIsPlaying;
        sHasPlayer = hasPlayer;
        sIsPlaying = isPlaying;

        if (isChanged || sSavedMs < 0 || sClock.now() - sSavedMs >= MIN_INTERVAL_MS) {
            save(context);
        }
    }

    /**
     * Android asked the app to give memory back (see MainApplication#onTrimMemory): saved at once, with the memory's summary (see
     * ProcessMemory#summarize). A foreground app is told RUNNING_LOW or RUNNING_CRITICAL as the cached ones are killed, before it is:
     * that told with an exit that has no crash is as near as Android 10 comes to saying it was killed for memory (8HZX9306, 12PSY2W4).
     */
    public static void onTrimMemory(Context context, int level) {
        sTrimLevel = level;
        sTrimMs = sClock.now();
        save(context, true);
    }

    /**
     * Android told the app in front, in the last MEMORY_CRITICAL_MS, that the device is about to kill what isn't (RUNNING_CRITICAL)
     */
    public static boolean isMemoryCritical() {
        return sTrimLevel == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL && sClock.now() - sTrimMs < MEMORY_CRITICAL_MS;
    }

    /**
     * The process is ending in a way the app knows (see END_CRASH, END_EXIT): saved now, on the caller's thread, with how, and to the
     * black box with Super logging. A save still queued isn't written after it. An exit the next start finds is then told apart from a
     * kill or a native crash: Android 10 and before keep no reason (see AppExits). The first end told is kept. Never throws.
     */
    public static void onEnding(Context context, String end) {
        if (sEnd != null) {
            return;
        }

        sEnd = end;

        try {
            JSONObject state = buildNow(context);
            state.put("end", end);
            commit(context, state.toString(), sPid.get(), true);
            BlackBox.recordNow(state);
        } catch (Throwable e) {
            // The process is ending
        }
    }

    /**
     * The state as it is now: the one saved last (see sBase) with what's read anew (see #putDynamic), and the whole process's memory
     * (see ProcessMemory#putUsage). Any thread but the main one: /proc is read.
     */
    static JSONObject buildNow(Context context) throws JSONException {
        String base = sBase;
        JSONObject state = base != null ? new JSONObject(base) : new JSONObject();
        state.put("pid", sPid.get());
        putDynamic(context, state);
        ProcessMemory.putUsage(state);

        return state;
    }

    private static void save(Context context) {
        save(context, false);
    }

    /**
     * @param isSummarized with the memory's summary, slow (see ProcessMemory#summarize): taken on the writer's thread
     */
    private static void save(Context context, boolean isSummarized) {
        try {
            JSONObject state = new JSONObject();
            state.put("ts", sWallClock.now());
            state.put("pid", sPid.get());
            state.put("services", new JSONArray(sServices));
            state.put("player", sHasPlayer);
            state.put("playing", sIsPlaying);
            state.put("activity", sActivity != null ? sActivity : "none");

            if (sIsPip) {
                state.put("pip", true);
            }

            if (sStartReason != null) {
                state.put("startReason", sStartReason);
            }

            // What started the process, the workers running and the last one's heap: a process with no screen has nothing else to tell
            BackgroundWork.addTo(state);
            HeapWatch.addTo(state);
            sBase = state.toString();
            putDynamic(context, state);
            // Its age by the boot's clock, the wall clock may be set since (see #getAgeMs)
            state.put(KEY_SAVED_ELAPSED, sClock.now());
            int boot = getBootCount(context);

            if (boot >= 0) {
                state.put(KEY_BOOT, boot);
            }

            Context app = context.getApplicationContext();
            int pid = sPid.get();
            sWriter.execute(() -> write(app, state, pid, isSummarized));
            sSavedMs = sClock.now();
        } catch (JSONException | RuntimeException e) {
            android.util.Log.e("LastState", "Can't save: " + e);
        }
    }

    /**
     * What changes without a save: the time, the process's age, its Java heap, the device's memory, its importance, the last trim level,
     * the display
     */
    private static void putDynamic(Context context, JSONObject state) throws JSONException {
        state.put("ts", sWallClock.now());
        // How long the process had run: before Android 11 its end isn't told (see AppExits#describePreviousExit), its age and what it
        // did last are all there is (SVSS1QSG: a heap at 250 of 256 MB, and no end recorded)
        state.put("upMs", Math.max(0, sClock.now() - Process.getStartElapsedRealtime()));
        Runtime runtime = Runtime.getRuntime();
        state.put("heapUsedMb", (runtime.totalMemory() - runtime.freeMemory()) / MEGABYTE);
        ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);

        if (activityManager != null) {
            ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
            activityManager.getMemoryInfo(memory);
            state.put("availMemMb", memory.availMem / MEGABYTE);
            // Below it, Android kills background processes (lowMemory)
            state.put("thresholdMb", memory.threshold / MEGABYTE);
            state.put("lowMemory", memory.lowMemory);
        }

        // E.g. 125 a foreground service (the remote control), 400 cached
        RunningAppProcessInfo process = new RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(process);
        state.put("importance", process.importance);
        int trimLevel = sTrimLevel;

        if (trimLevel > 0) {
            // E.g. 10 RUNNING_LOW, 15 RUNNING_CRITICAL, 20 UI_HIDDEN, 80 COMPLETE (see ComponentCallbacks2)
            state.put("trimLevel", trimLevel);
            state.put("trimAgoMs", Math.max(0, sClock.now() - sTrimMs));
        }

        // E.g. "on 3840x2160@23.98", and how long it had been so: a render thread that waits for the system to take a frame
        String display = DeviceCapabilities.describeDisplay(context);

        if (display != null) {
            state.put("display", display);
        }

        long displayChangedMs = sDisplayChangedMs;

        if (displayChangedMs >= 0) {
            state.put("displayChangedAgoMs", Math.max(0, sClock.now() - displayChangedMs));
        }
    }

    /**
     * On the writer's thread (see sWriter): with the whole process's memory, read here (see ProcessMemory)
     */
    private static void write(Context context, JSONObject state, int pid, boolean isSummarized) {
        try {
            ProcessMemory.putUsage(state);

            if (isSummarized) {
                JSONObject memory = sMemorySummary.summarize();

                if (memory != null) {
                    state.put("memory", memory);
                }
            }
        } catch (JSONException | RuntimeException e) {
            // Saved without it
        }

        commit(context, state.toString(), pid, false);
    }

    /**
     * The current state becomes the previous one when it's another process's
     *
     * @param isEnd of #onEnding: the saves after it are older, and aren't written
     */
    private static void commit(Context context, String state, int pid, boolean isEnd) {
        synchronized (sCommitLock) {
            if (!isEnd && sEnd != null) {
                return;
            }

            try {
                SharedPreferences prefs = getPrefs(context);
                SharedPreferences.Editor editor = prefs.edit();
                JSONObject current = parse(prefs.getString(KEY_CURRENT, null));

                if (current != null && current.optInt("pid") != pid) {
                    editor.putString(KEY_PREVIOUS, current.toString());
                }

                // Written here and now: the only writer of these prefs, so no write is left for an activity's stop to wait for
                if (!editor.putString(KEY_CURRENT, state).commit()) {
                    android.util.Log.e("LastState", "Can't save: not written");
                }
            } catch (RuntimeException e) {
                android.util.Log.e("LastState", "Can't save: " + e);
            }
        }
    }

    private static Executor newWriter() {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "last-state");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Of the process that exited, saved before it did: however long before, what changes is saved, so it's still what it did (e.g. idle
     * for hours with the remote control's service running). Null with none.
     *
     * @param exitTs wall clock
     */
    @Nullable
    static JSONObject find(Context context, int pid, long exitTs) {
        SharedPreferences prefs = getPrefs(context);
        JSONObject found = null;

        for (String key : new String[]{KEY_CURRENT, KEY_PREVIOUS}) {
            JSONObject state = parse(prefs.getString(key, null));

            if (state != null && state.optInt("pid", -1) == pid && state.optLong("ts") <= exitTs) {
                found = state;
                break;
            }
        }

        JSONObject recorded = BlackBox.getPrevious();

        // Of the same process, before its exit
        if (recorded != null && recorded.optInt("pid", -1) == pid && recorded.optLong("ts") <= exitTs) {
            found = newer(found, recorded);
        }

        if (found == null) {
            return null;
        }

        long agoMs = exitTs - found.optLong("ts");
        found.remove("ts");
        found.remove("pid");
        found.remove(KEY_SAVED_ELAPSED);
        found.remove(KEY_BOOT);

        try {
            found.put("agoMs", agoMs);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return found;
    }

    /**
     * How long ago the state was saved (see #findPrevious): by the boot's clock when it was saved in this boot, the wall clock having
     * maybe been set since; by the wall clock else. 24HGQG0D: a Mi Box 3 with no clock of its own starts at 2017-01-01, its last state
     * was told "87158h48m before" once the clock was set. Takes out the keys it reads, not ts. -1 for not known.
     *
     * @param nowWallMs now, on the wall clock
     */
    static long getAgeMs(Context context, JSONObject state, long nowWallMs) {
        long savedElapsedMs = state.optLong(KEY_SAVED_ELAPSED, -1);
        int boot = state.optInt(KEY_BOOT, -1);
        state.remove(KEY_SAVED_ELAPSED);
        state.remove(KEY_BOOT);
        long nowElapsedMs = sClock.now();

        if (savedElapsedMs >= 0 && boot >= 0 && boot == getBootCount(context) && nowElapsedMs >= savedElapsedMs) {
            return nowElapsedMs - savedElapsedMs;
        }

        long savedTs = state.optLong("ts", 0);

        return savedTs > 0 ? Math.max(0, nowWallMs - savedTs) : -1;
    }

    /**
     * The device's boots so far (Settings.Global#BOOT_COUNT), -1 for not known
     */
    private static int getBootCount(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /**
     * The last state the process before this one saved, with its "ts" (wall clock) and "pid" (see AppExits#describePreviousExit), or
     * the black box's record of it when that's newer (see BlackBox). Null when none was. Any thread.
     */
    @Nullable
    static JSONObject findPrevious(Context context) {
        SharedPreferences prefs = getPrefs(context);
        int pid = sPid.get();
        JSONObject found = null;

        // The current one is this process's once it saved: the one before moved to the previous one then (see #save)
        for (String key : new String[]{KEY_CURRENT, KEY_PREVIOUS}) {
            JSONObject state = parse(prefs.getString(key, null));

            if (state != null && state.optInt("pid", -1) != pid) {
                found = state;
                break;
            }
        }

        JSONObject recorded = BlackBox.getPrevious();

        // Of the same process as the one saved: an older process's is the black box's when Super logging was off since
        if (recorded != null && recorded.optInt("pid", -1) != pid
                && (found == null || recorded.optInt("pid", -1) == found.optInt("pid", -1))) {
            found = newer(found, recorded);
        }

        return found;
    }

    /**
     * The one saved later (by its "ts"), the saved one when they're of the same time
     */
    @Nullable
    private static JSONObject newer(@Nullable JSONObject saved, JSONObject recorded) {
        return saved == null || recorded.optLong("ts") > saved.optLong("ts") ? recorded : saved;
    }

    @Nullable
    private static JSONObject parse(@Nullable String json) {
        if (json == null) {
            return null;
        }

        try {
            return new JSONObject(json);
        } catch (JSONException e) {
            return null;
        }
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * What started this process, e.g. "launcher" or "job". Null when it isn't known (before Android 15).
     */
    @Nullable
    private static String findStartReason(Context context) {
        if (VERSION.SDK_INT < 35) {
            return null;
        }

        ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);

        if (activityManager == null) {
            return null;
        }

        try {
            for (ApplicationStartInfo info : activityManager.getHistoricalProcessStartReasons(1)) {
                if (info.getPid() == sPid.get()) {
                    return getStartReasonName(info.getReason());
                }
            }
        } catch (RuntimeException e) {
            // Not known
        }

        return null;
    }

    @RequiresApi(35)
    private static String getStartReasonName(int reason) {
        switch (reason) {
            case ApplicationStartInfo.START_REASON_LAUNCHER:
                return "launcher";
            case ApplicationStartInfo.START_REASON_LAUNCHER_RECENTS:
                return "launcher_recents";
            case ApplicationStartInfo.START_REASON_START_ACTIVITY:
                return "start_activity";
            case ApplicationStartInfo.START_REASON_SERVICE:
                return "service";
            case ApplicationStartInfo.START_REASON_BROADCAST:
                return "broadcast";
            case ApplicationStartInfo.START_REASON_JOB:
                return "job";
            case ApplicationStartInfo.START_REASON_CONTENT_PROVIDER:
                return "content_provider";
            case ApplicationStartInfo.START_REASON_BOOT_COMPLETE:
                return "boot_complete";
            case ApplicationStartInfo.START_REASON_ALARM:
                return "alarm";
            case ApplicationStartInfo.START_REASON_PUSH:
                return "push";
            case ApplicationStartInfo.START_REASON_BACKUP:
                return "backup";
            default:
                return "other";
        }
    }

    /**
     * The states that tell what the user saw: not created or started, which come right before resumed
     */
    private static final class ActivityCallbacks implements Application.ActivityLifecycleCallbacks {
        private final Context mContext;

        ActivityCallbacks(Context context) {
            mContext = context.getApplicationContext();
        }

        @Override
        public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
            // The process's first component is what it was started for (see BackgroundWork#onComponent)
            BackgroundWork.onComponent("activity " + activity.getClass().getSimpleName());
        }

        @Override
        public void onActivityStarted(@NonNull Activity activity) {
        }

        @Override
        public void onActivityResumed(@NonNull Activity activity) {
            onActivity(mContext, activity.getClass().getSimpleName(), "resumed", false);
            // Its frames are timed while the main thread's holds are watched (see MainThreadHolds#onWindowResumed)
            MainThreadHolds.onWindowResumed(activity.getWindow());
        }

        @Override
        public void onActivityPaused(@NonNull Activity activity) {
            onActivity(mContext, activity.getClass().getSimpleName(), "paused", true);
            MainThreadHolds.onWindowPaused(activity.getWindow());
        }

        @Override
        public void onActivityStopped(@NonNull Activity activity) {
            onActivity(mContext, activity.getClass().getSimpleName(), "stopped", true);
        }

        @Override
        public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(@NonNull Activity activity) {
            onActivity(mContext, activity.getClass().getSimpleName(), "destroyed", true);
        }
    }

    @VisibleForTesting
    static void resetForTesting(Context context) {
        sServices.clear();
        sHasPlayer = false;
        sIsPlaying = false;
        sActivity = null;
        sActivityName = null;
        sIsPip = false;
        sStartReason = null;
        sSavedMs = -1;
        sTrimLevel = 0;
        sTrimMs = 0;
        sDisplay = null;
        sDisplayChangedMs = -1;
        sBase = null;
        sEnd = null;
        sClock = SystemClock::elapsedRealtime;
        sWallClock = System::currentTimeMillis;
        sPid = Process::myPid;
        sMemorySummary = ProcessMemory::summarize;
        BackgroundWork.resetForTesting();
        // A test reads what was saved right after
        sWriter = Runnable::run;
        getPrefs(context).edit().clear().commit();
    }
}
