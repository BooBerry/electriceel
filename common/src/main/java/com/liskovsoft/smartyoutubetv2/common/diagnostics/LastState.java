package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.Application;
import android.app.ApplicationStartInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build.VERSION;
import android.os.Bundle;
import android.os.Debug;
import android.os.Process;
import android.os.SystemClock;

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
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * What the app was doing, kept for an app exit found on the next start to tell (see AppExits): a kill leaves no record of its own.
 * Saved when the process starts (with what started it, Android 15+), when the activity on top changes its state or goes in or out of
 * picture-in-picture, when a foreground service (e.g. the remote control's) starts or stops, when the player starts or stops playing,
 * and at most every 30 s while a video is loaded. A process killed before any activity showed (e.g. started for a job) says "none".
 * No video id: the exit's record is sent without one. The process before's is kept too: an exit is of a process before this one.
 * Used on the main thread, written on a thread of its own (see sWriter).
 */
public final class LastState {
    public static final String SERVICE_REMOTE_CONTROL = "remote_control";
    private static final String PREFS = "diagnostics_last_state";
    private static final String KEY_CURRENT = "current";
    private static final String KEY_PREVIOUS = "previous";
    /**
     * While a video is loaded and nothing changes: what it did minutes before the exit is what it did at it
     */
    @VisibleForTesting
    static final long MIN_INTERVAL_MS = 30_000;
    private static final Set<String> sServices = new LinkedHashSet<>();
    private static boolean sHasPlayer;
    private static boolean sIsPlaying;
    /**
     * The activity on top and its state, e.g. "ModernPlaybackActivity resumed". Null before one is created.
     */
    @Nullable
    private static String sActivity;
    @Nullable
    private static String sActivityName;
    private static boolean sIsPip;
    /**
     * What started the process (Android 15+), e.g. "launcher" or "job". Null when not known.
     */
    @Nullable
    private static String sStartReason;
    private static long sSavedMs = -1;
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    @VisibleForTesting
    static VideoStarts.Clock sWallClock = System::currentTimeMillis;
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
     * The process's memory by kind (see #readMemory) is read anew for a save when the last reading is this old. Not while a video is
     * loaded: reading it walks the process's memory map, tens of ms and more of a core on a slow box, so the reading from before the
     * player opened is saved again with its age. 9XMZ646Y #1: killed for memory at 391 MB of PSS with a 53 MB Java heap, 0.7 s after
     * its browse screen stopped, and nothing said what the other 340 MB were (2KRA5BFN: 610 MB with a 32 MB heap).
     */
    @VisibleForTesting
    static final long MEMORY_INTERVAL_MS = 30_000;
    /**
     * And this old at least when the UI was hidden or a background worker began or ended: the save an exit after it is told with
     */
    @VisibleForTesting
    static final long MEMORY_HIDDEN_INTERVAL_MS = 2_000;
    /**
     * Each kind of Debug.MemoryInfo's summary, by the name it's saved under (in MB)
     */
    private static final String[][] MEMORY_STATS = {
            {"javaHeapMb", "summary.java-heap"},
            {"nativeHeapMb", "summary.native-heap"},
            {"codeMb", "summary.code"},
            {"stackMb", "summary.stack"},
            {"graphicsMb", "summary.graphics"},
            {"privateOtherMb", "summary.private-other"},
            {"systemMb", "summary.system"},
            {"totalPssMb", "summary.total-pss"},
            {"totalSwapMb", "summary.total-swap"},
    };
    /**
     * The last reading and when it was taken (on sClock), on the writer's thread (see #addMemory)
     */
    @Nullable
    private static JSONObject sMemory;
    private static long sMemoryMs = -1;
    @VisibleForTesting
    static MemoryReader sMemoryReader = LastState::readMemory;

    interface PidSource {
        int get();
    }

    /**
     * The process's memory by kind, in MB, null when it can't be read
     */
    @VisibleForTesting
    interface MemoryReader {
        @Nullable
        JSONObject read();
    }

    private LastState() {
    }

    /**
     * When the process starts (see MainApplication): then each change of the activity on top
     */
    public static void onProcessStart(Application app) {
        app.registerActivityLifecycleCallbacks(new ActivityCallbacks(app));
        BackgroundWork.install(app);
        save(app);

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
     * A background worker began or ended (see BackgroundWork): saved with the ones running and the last one's heap, so an exit of a
     * process that showed no screen tells what ran in it. On the main thread.
     */
    static void onBackgroundWork(Context context) {
        save(context, true);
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

    private static void save(Context context) {
        // The UI hidden (the activity on top stopped or gone, or none yet): the save a kill in the background is told with
        save(context, sActivity == null || sActivity.endsWith(" stopped") || sActivity.endsWith(" destroyed"));
    }

    /**
     * @param isMemoryDue the process's memory is read anew when its last reading is MEMORY_HIDDEN_INTERVAL_MS old (see #addMemory)
     */
    private static void save(Context context, boolean isMemoryDue) {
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

            // How long the process had run: before Android 11 its end isn't told (see AppExits#describePreviousExit), its age and what it
            // did last are all there is (SVSS1QSG: a heap at 250 of 256 MB, and no end recorded)
            state.put("upMs", Math.max(0, sClock.now() - Process.getStartElapsedRealtime()));
            Runtime runtime = Runtime.getRuntime();
            state.put("heapUsedMb", (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024));
            ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);

            if (activityManager != null) {
                ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
                activityManager.getMemoryInfo(memory);
                state.put("availMemMb", memory.availMem / (1024 * 1024));
            }

            // E.g. 125 a foreground service (the remote control), 400 cached
            RunningAppProcessInfo process = new RunningAppProcessInfo();
            ActivityManager.getMyMemoryState(process);
            state.put("importance", process.importance);
            // What started the process, the workers running and the last one's heap: a process with no screen has nothing else to tell
            BackgroundWork.addTo(state);

            Context app = context.getApplicationContext();
            int pid = sPid.get();
            long nowMs = sClock.now();
            // No reading taken while a video is loaded (see MEMORY_INTERVAL_MS)
            long memoryMaxAgeMs = sHasPlayer ? Long.MAX_VALUE : isMemoryDue ? MEMORY_HIDDEN_INTERVAL_MS : MEMORY_INTERVAL_MS;
            sWriter.execute(() -> write(app, addMemory(state, nowMs, memoryMaxAgeMs), pid));
            sSavedMs = nowMs;
        } catch (JSONException | RuntimeException e) {
            android.util.Log.e("LastState", "Can't save: " + e);
        }
    }

    /**
     * On the writer's thread: the state with the process's memory by kind (memory: javaHeapMb, nativeHeapMb, codeMb, stackMb,
     * graphicsMb, privateOtherMb, systemMb, totalPssMb, totalSwapMb, and agoMs, how long before the save it was read), read anew when
     * the last reading is older than maxAgeMs. Left out when it can't be read.
     *
     * @param savedMs when the state was saved, on sClock
     */
    private static String addMemory(JSONObject state, long savedMs, long maxAgeMs) {
        try {
            if (sMemory == null || savedMs - sMemoryMs >= maxAgeMs) {
                JSONObject memory = sMemoryReader.read();

                if (memory != null) {
                    sMemory = memory;
                    sMemoryMs = Math.max(savedMs, sClock.now());
                }
            }

            if (sMemory != null) {
                JSONObject memory = new JSONObject(sMemory.toString());
                memory.put("agoMs", Math.max(0, savedMs - sMemoryMs));
                state.put("memory", memory);
            }
        } catch (JSONException | RuntimeException e) {
            // Saved without it
        }

        return state.toString();
    }

    /**
     * Debug.MemoryInfo's summary of the process, as dumpsys meminfo's App Summary: where a large process's memory is (the Java heap,
     * native allocations, code, the graphics buffers and textures). Walks the process's memory map: not on the main thread. Null when
     * nothing is read (e.g. a test's runtime).
     */
    @Nullable
    private static JSONObject readMemory() {
        try {
            Debug.MemoryInfo info = new Debug.MemoryInfo();
            Debug.getMemoryInfo(info);
            JSONObject memory = new JSONObject();
            long totalKb = 0;

            for (String[] stat : MEMORY_STATS) {
                String value = info.getMemoryStat(stat[1]);

                if (value != null) {
                    long kb = Long.parseLong(value);
                    memory.put(stat[0], kb / 1024);
                    totalKb += kb;
                }
            }

            return totalKb > 0 ? memory : null;
        } catch (JSONException | RuntimeException e) {
            return null;
        }
    }

    /**
     * On the writer's thread (see sWriter): the current state becomes the previous one when it's another process's
     */
    private static void write(Context context, String state, int pid) {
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

        for (String key : new String[]{KEY_CURRENT, KEY_PREVIOUS}) {
            JSONObject state = parse(prefs.getString(key, null));

            if (state == null || state.optInt("pid", -1) != pid) {
                continue;
            }

            long agoMs = exitTs - state.optLong("ts");

            if (agoMs < 0) {
                continue;
            }

            state.remove("ts");
            state.remove("pid");

            try {
                state.put("agoMs", agoMs);
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }

            return state;
        }

        return null;
    }

    /**
     * The last state the process before this one saved, with its "ts" (wall clock) and "pid" (see AppExits#describePreviousExit). Null
     * when none was. Any thread.
     */
    @Nullable
    static JSONObject findPrevious(Context context) {
        SharedPreferences prefs = getPrefs(context);
        int pid = sPid.get();

        // The current one is this process's once it saved: the one before moved to the previous one then (see #save)
        for (String key : new String[]{KEY_CURRENT, KEY_PREVIOUS}) {
            JSONObject state = parse(prefs.getString(key, null));

            if (state != null && state.optInt("pid", -1) != pid) {
                return state;
            }
        }

        return null;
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
        sClock = SystemClock::elapsedRealtime;
        sWallClock = System::currentTimeMillis;
        sPid = Process::myPid;
        sMemory = null;
        sMemoryMs = -1;
        sMemoryReader = LastState::readMemory;
        BackgroundWork.resetForTesting();
        // A test reads what was saved right after
        sWriter = Runnable::run;
        getPrefs(context).edit().clear().commit();
    }
}
