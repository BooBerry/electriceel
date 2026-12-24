package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build.VERSION;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.smartyoutubetv2.common.prefs.DebuggingData;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The app dying, to the player failure log: a crash when it happens, and on the next start the ANRs, native crashes and kills for
 * memory Android 11+ kept, or before Android 11 a process that ended while in use, found from its last state (see #recordExitBefore30)
 */
public final class AppExits {
    public static final String KIND_CRASH = "crash";
    public static final String KIND_APP_EXIT = "app_exit";
    /**
     * How the process before ended, before Android 11: not told (see #describePreviousExit)
     */
    static final String REASON_NOT_TOLD = "not_told";
    /**
     * Of a native crash: before Android 11, found in the crash log (see #readCrashLog)
     */
    static final String REASON_CRASH_NATIVE = "crash_native";
    /**
     * Of the crash log's lines of a native crash told (see #selectCrashLines): its signal, abort message and backtrace
     */
    static final int MAX_CRASH_LOG_LINES = 64;
    /**
     * Of logcat's lines read: its fatal ones only, since the last state was saved
     */
    private static final int MAX_CRASH_LOG_READ_LINES = 2_000;
    private static final long CRASH_LOG_TIMEOUT_MS = 2_000;
    /**
     * Before the last state was saved: the clocks of the app and of logcat's lines
     */
    private static final long CRASH_LOG_SINCE_MARGIN_MS = 1_000;
    /**
     * Before the exit of a native crash that Android 11+ tells: the crash's dump is written first, and takes seconds on a slow box
     */
    private static final long CRASH_LOG_BEFORE_EXIT_MS = 30_000;
    /**
     * "F/libc    ( 1234): Fatal signal 11 (SIGSEGV)…": the priority, the tag, the writer's pid and the message (logcat -v brief)
     */
    private static final Pattern BRIEF_LINE = Pattern.compile("^([VDIWEFA])/(.+?)\\(\\s*(\\d+)\\): (.*)$");
    /**
     * A line of registers in a tombstone, e.g. "    x0  0000007b8c1e2000  x1  0000000000000000": two names and values at least, the
     * line's last ones too (arm64's x28 and x29)
     */
    private static final Pattern REGISTERS = Pattern.compile("^\\s*(?:[a-z]{1,3}\\d{0,2}\\s+[0-9a-f]{8,16}(?:\\s+|$)){2}");
    private static final int MAX_EXITS = 16;
    /**
     * Apart at most: processes that went together
     */
    private static final long SAME_EXIT_MS = 5_000;
    /**
     * Of a thread of an ANR's traces, the main one or the one holding the lock it waits for. A longer one keeps its first and last lines:
     * the frames that tell how the work got there (e.g. a pool's rejection handler) are deep, 30 lines left them out.
     */
    static final int MAX_TRACE_LINES = 100;
    static final int TRACE_TAIL_LINES = 30;
    private static final int MAX_TRACE_BYTES = 256 * 1024;
    /**
     * Of a crash's other threads (see #describeThreads): how many are told, and of each its top frames and the ones from its first
     * frame of the app's code on
     */
    @VisibleForTesting
    static final int MAX_CRASH_THREADS = 12;
    @VisibleForTesting
    static final int CRASH_THREAD_TOP_FRAMES = 3;
    @VisibleForTesting
    static final int CRASH_THREAD_OWN_FRAMES = 6;
    /**
     * The classes whose frames aren't the app's or a library's it brings: the platform, the runtime, and what only carries the work
     * (the pools and schedulers of Java, Kotlin's coroutines and Rx, OkHttp's own threads). A thread with only such frames waits for
     * work, or does the system's.
     */
    private static final String[] NOT_OWN_FRAMES = {"java.", "javax.", "sun.", "jdk.", "libcore.", "dalvik.", "android.", "com.android.",
            "androidx.", "kotlin.", "kotlinx.", "io.reactivex.", "okhttp3.", "okio."};
    /**
     * "- waiting to lock <0x053c914c> (a java.lang.Object) held by thread 37": the thread's tid
     */
    private static final Pattern LOCK_HOLDER = Pattern.compile("held by thread (\\d+)");
    /**
     * Where the newest exit recorded is kept (see getLastSeenTs)
     */
    private static final String PREFS = "app_exits";
    private static final String KEY_LAST_SEEN_TS = "last_seen_ts";
    /**
     * How the process before this one ended, as Android kept it (see #findPreviousExit): its reason, description, ts (wall clock) and
     * importance. Null till it's found, or when it isn't known. Written once, by #recordNew or by the run's first video start, whichever
     * looks first (see #describePreviousExit); read on the main thread.
     */
    @Nullable
    private static volatile JSONObject sPreviousExit;
    /**
     * Under sPreviousExitLock: #findPreviousExit runs once a process
     */
    private static boolean sIsPreviousExitSearched;
    /**
     * Its own lock, not the class's: #recordNew holds that one while it reads an ANR's traces, and the main thread mustn't wait for them
     */
    private static final Object sPreviousExitLock = new Object();

    private AppExits() {
    }

    /**
     * From the app's uncaught exception handler: written before it returns, with what's still in memory. Never throws.
     */
    public static void recordCrash(Context context, Thread thread, Throwable error) {
        try {
            FormatAttempts.flush(context, true);
            PlayerFailure failure = PlayerFailure.create(context, KIND_CRASH)
                    .videoId(FormatAttempts.getVideoId())
                    .error(error)
                    .detail("thread", thread.getName());
            addProcessDetails(failure, thread);
            failure.recordNow();
        } catch (Throwable e) {
            // The crash goes on as it would
        }

        // Recorded: the next start doesn't tell it again as an exit (see #recordExitBefore30)
        LastState.onEnding(context, LastState.END_CRASH);
    }

    /**
     * What else the process ran as it crashed: what it was started for, its background workers (see BackgroundWork#addDetails), and
     * its other threads that ran the app's code (see #describeThreads). A crash on a thread of the runtime's (3VJH4Y29 #1: the
     * finalizer watchdog's timeout, in a process with no screen and no player) had that thread's stack only, and nothing said what
     * filled the heap. Never throws: the crash is recorded without them.
     */
    private static void addProcessDetails(PlayerFailure failure, Thread crashed) {
        try {
            BackgroundWork.addDetails(failure);
            HeapWatch.addDetails(failure);
            JSONObject threads = describeThreads(crashed, Thread.getAllStackTraces());
            failure.detail("threads", threads.opt("threads"));
            failure.detail("threadsIdle", threads.opt("idle"));

            if (threads.has("more")) {
                failure.detail("threadsMore", threads.opt("more"));
            }
        } catch (Throwable e) {
            // E.g. no memory left for the stacks
        }
    }

    /**
     * The threads that run code of the app's or of a library it brings (anything but the platform's, the runtime's and the pools' own
     * frames), each as {name, state, frames}: the first MAX_CRASH_THREADS, the running ones first. The frames are the top
     * CRASH_THREAD_TOP_FRAMES, then from the first frame of such code on, CRASH_THREAD_OWN_FRAMES more, with "... N more" for what's
     * between. The others (a pool's thread waiting for work, the system's daemons, a looper waiting for a message) are counted: idle.
     *
     * @param crashed left out: its stack is the error's
     * @return threads, idle, and more (the ones past the limit) when there are any
     */
    @VisibleForTesting
    static JSONObject describeThreads(@Nullable Thread crashed, Map<Thread, StackTraceElement[]> traces) throws JSONException {
        List<ThreadTrace> busy = new ArrayList<>();
        int idle = 0;

        for (Map.Entry<Thread, StackTraceElement[]> entry : traces.entrySet()) {
            if (entry.getKey() == crashed || entry.getValue() == null) {
                continue;
            }

            if (findOwnFrame(entry.getValue()) < 0) {
                idle++;
            } else {
                // Its state and name as they are now: the threads run on, and a sort by a state that changes under it throws
                busy.add(new ThreadTrace(entry.getKey(), entry.getValue()));
            }
        }

        Collections.sort(busy, (first, second) -> first.isRunning != second.isRunning ? (first.isRunning ? -1 : 1)
                : first.name.compareTo(second.name));

        JSONArray threads = new JSONArray();

        for (ThreadTrace trace : busy) {
            if (threads.length() >= MAX_CRASH_THREADS) {
                break;
            }

            StackTraceElement[] stack = trace.stack;
            int own = findOwnFrame(stack);
            JSONArray frames = new JSONArray();

            for (int i = 0; i < stack.length && i < CRASH_THREAD_TOP_FRAMES; i++) {
                frames.put(stack[i].toString());
            }

            if (own > CRASH_THREAD_TOP_FRAMES) {
                frames.put("... " + (own - CRASH_THREAD_TOP_FRAMES) + " more");
            }

            for (int i = Math.max(own, CRASH_THREAD_TOP_FRAMES); i < stack.length && i < own + CRASH_THREAD_OWN_FRAMES; i++) {
                frames.put(stack[i].toString());
            }

            JSONObject thread = new JSONObject();
            thread.put("name", Scrubber.scrub(trace.name));
            thread.put("state", trace.state);
            thread.put("frames", frames);
            threads.put(thread);
        }

        JSONObject result = new JSONObject();
        result.put("threads", threads);
        result.put("idle", idle);

        if (busy.size() > threads.length()) {
            result.put("more", busy.size() - threads.length());
        }

        return result;
    }

    /**
     * A thread of a crash's (see #describeThreads): its name and state read once, with its stack
     */
    private static final class ThreadTrace {
        final String name;
        final String state;
        final boolean isRunning;
        final StackTraceElement[] stack;

        ThreadTrace(Thread thread, StackTraceElement[] stack) {
            Thread.State state = thread.getState();
            String name = thread.getName();
            this.name = name != null ? name : "";
            this.state = state != null ? state.name() : "UNKNOWN";
            this.isRunning = state == Thread.State.RUNNABLE;
            this.stack = stack;
        }
    }

    /**
     * The first frame of a stack that isn't the platform's, the runtime's or a pool's own, -1 when all are: a thread with none waits
     * for work, or does the system's
     */
    private static int findOwnFrame(StackTraceElement[] stack) {
        for (int i = 0; i < stack.length; i++) {
            String name = stack[i].getClassName();
            boolean isOwn = true;

            for (String prefix : NOT_OWN_FRAMES) {
                if (name.startsWith(prefix)) {
                    isOwn = false;
                    break;
                }
            }

            if (isOwn) {
                return i;
            }
        }

        return -1;
    }

    /**
     * The exits since the last start, each once: the ones Android 11+ kept, or before it the one the last state tells (see
     * #recordExitBefore30). Not on the main thread: an ANR's traces, or the crash log, are read.
     */
    public static synchronized void recordNew(Context context) {
        try {
            if (VERSION.SDK_INT >= 30) {
                recordNewExits(context);
            } else {
                recordExitBefore30(context);
            }
        } catch (RuntimeException e) {
            android.util.Log.e("PlayerFailure", "Can't read the app exits: " + e);
        }
    }

    /**
     * Android 10 and before keep no exits: the process before's last state tells one (see LastState#findPrevious). One that ended
     * while in use (see #isInUse), with no crash recorded and no exit of the app's own (see LastState#onEnding), was killed (the low
     * memory killer's SIGKILL leaves nothing; its last state tells the memory and the last trim level) or crashed in native code, which
     * the crash log tells (see #readCrashLog). Before, only the next run's first video start told it, as its previous exit: one followed
     * by no video was never told, and the Onn 2k stick's process died in front of the user twice in half an hour (8HZX9306, 12PSY2W4).
     * The exit's own time isn't known: its last state tells how long before this start it was saved (savedAgoMs).
     */
    private static void recordExitBefore30(Context context) {
        JSONObject lastState = LastState.findPrevious(context);

        if (lastState == null) {
            return;
        }

        long savedTs = lastState.optLong("ts", 0);
        int pid = lastState.optInt("pid", 0);

        if (savedTs <= 0 || pid <= 0 || savedTs <= getLastSeenTs(context)) {
            return;
        }

        setLastSeenTs(context, savedTs);

        // Android ended it, nothing went wrong: the device restarted since (a TV stick powered by the TV's USB loses its power with the
        // TV, a video playing), or the app was updated
        if (lastState.has("end") || !isInUse(lastState) || isRestartedSince(savedTs) || isUpdatedSince(context, savedTs)) {
            return;
        }

        // Its lines are scrubbed as they're read: the proxy's host first (see PlayerFailure#createOfApp)
        Scrubber.update(context);
        List<String> crashLog = readCrashLog(pid, savedTs);
        // By the boot's clock when it's this boot's (see LastState#getAgeMs)
        long savedAgoMs = LastState.getAgeMs(context, lastState, System.currentTimeMillis());
        lastState.remove("ts");
        lastState.remove("pid");
        int importance = lastState.optInt("importance", RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

        try {
            lastState.put("savedAgoMs", Math.max(0, savedAgoMs));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        // Now, not at the save: a failure the process submitted after its last save would be newer, and one older than the last
        // submission's newest is never sent (see DataSubmitter.Unsent#after)
        PlayerFailure failure = PlayerFailure.create(context, KIND_APP_EXIT)
                .withoutState()
                .detail("reason", crashLog.isEmpty() ? REASON_NOT_TOLD : REASON_CRASH_NATIVE)
                .detail("foreground", importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE)
                .detail("importance", importance)
                .detail("lastState", lastState);

        if (!crashLog.isEmpty()) {
            failure.detail("crashLog", new JSONArray(crashLog));
        }

        failure.record();
    }

    /**
     * The device booted after the time
     *
     * @param wallMs wall clock
     */
    private static boolean isRestartedSince(long wallMs) {
        return System.currentTimeMillis() - SystemClock.elapsedRealtime() > wallMs;
    }

    /**
     * The app was installed again (an update) after the time
     *
     * @param wallMs wall clock
     */
    private static boolean isUpdatedSince(Context context, long wallMs) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime > wallMs;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    /**
     * The crash log's lines of the process's native crash (see #selectCrashLines), from the main and the crash buffers: the main one
     * fills in minutes (SabrStream's lines: 2 min on shield1), the crash one keeps them. Both are of the app's uid, so the app reads
     * them without a permission (see OwnLog). Empty for none: a kill leaves nothing, or the lines are gone.
     *
     * @param sinceWallMs when the process's last state was saved, or a while before its exit: it ended after
     */
    private static List<String> readCrashLog(int pid, long sinceWallMs) {
        try {
            List<String> lines = OwnLog.read(CRASH_LOG_TIMEOUT_MS, MAX_CRASH_LOG_READ_LINES, "-d", "-b", "main", "-b", "crash", "-v", "brief",
                    "-t", OwnLog.formatSince(sinceWallMs - CRASH_LOG_SINCE_MARGIN_MS), "*:F");

            return selectCrashLines(lines, pid);
        } catch (IOException | RuntimeException e) {
            return Collections.emptyList();
        }
    }

    /**
     * Of the process's native crash, scrubbed: its own fatal lines (libc's "Fatal signal 11 (SIGSEGV)…", the runtime's abort), and the
     * tombstone's summary crash_dump wrote, its lines of its own pid (the header naming the process, "pid: 1234, tid: 1240…", the
     * signal, the abort message, the backtrace), without the registers. At most MAX_CRASH_LOG_LINES.
     *
     * @param lines as logcat -v brief writes them
     */
    @VisibleForTesting
    static List<String> selectCrashLines(List<String> lines, int pid) {
        String ownPid = String.valueOf(pid);
        String header = "pid: " + pid + ", tid: ";
        Set<String> dumpPids = new HashSet<>();

        for (String line : lines) {
            Matcher matcher = BRIEF_LINE.matcher(line);

            if (matcher.matches() && !ownPid.equals(matcher.group(3)) && matcher.group(4).contains(header)) {
                dumpPids.add(matcher.group(3));
            }
        }

        List<String> result = new ArrayList<>();

        for (String line : lines) {
            Matcher matcher = BRIEF_LINE.matcher(line);

            if (!matcher.matches()) {
                continue;
            }

            String message = matcher.group(4);
            boolean isOfCrash = ownPid.equals(matcher.group(3)) || dumpPids.contains(matcher.group(3));

            if (!isOfCrash || message.trim().isEmpty() || REGISTERS.matcher(message).find()) {
                continue;
            }

            String scrubbed = Scrubber.scrub(matcher.group(2).trim() + ": " + message);

            if (scrubbed != null) {
                result.add(scrubbed);
            }

            if (result.size() == MAX_CRASH_LOG_LINES) {
                break;
            }
        }

        return result;
    }

    @RequiresApi(30)
    private static void recordNewExits(Context context) {
        ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);

        if (activityManager == null) {
            return;
        }

        try {
            findPreviousExit(context, activityManager);
        } catch (RuntimeException e) {
            // The exits are recorded without it
            android.util.Log.e("PlayerFailure", "Can't read the previous exit: " + e);
        }

        long lastSeen = getLastSeenTs(context);
        // New app data (a new install, the data cleared or replaced): Android still keeps the exits of the data before it. Only the ones
        // of a process that saved its state in this data are this app's (see LastState). 7S3DHT55 #1-#17: seven exits of the days
        // before, written 17 times, as this version's, each time its data began anew.
        boolean isNewData = lastSeen <= 0;
        // Kept from the first look on, with an exit or without: the next one is of this data
        long newest = isNewData ? System.currentTimeMillis() : lastSeen;
        List<ApplicationExitInfo> exits = activityManager.getHistoricalProcessExitReasons(context.getPackageName(), 0, MAX_EXITS);

        // Newest first: recorded oldest first
        for (int i = exits.size() - 1; i >= 0; i--) {
            ApplicationExitInfo exit = exits.get(i);

            if (exit.getTimestamp() <= lastSeen) {
                continue;
            }

            newest = Math.max(newest, exit.getTimestamp());
            String reason = getReasonName(exit.getReason());

            // A Java crash was recorded when it happened (see recordCrash); the user closing it or the app updating isn't a failure
            if (reason == null) {
                continue;
            }

            // Android closing a cached app to make room: nobody was using it. With the low memory killer's reports, its kills are
            // low_memory ones.
            if (isReclaimed(exit) || isOfMainExit(context, exit, exits)) {
                continue;
            }

            // What it was doing (e.g. the remote control's service running, a video playing): Android doesn't say
            JSONObject lastState = LastState.find(context, exit.getPid(), exit.getTimestamp());

            if (isNewData && lastState == null) {
                continue;
            }

            PlayerFailure failure = PlayerFailure.create(context, KIND_APP_EXIT)
                    .at(exit.getTimestamp())
                    .withoutState()
                    .detail("reason", reason)
                    .detail("description", Scrubber.scrub(exit.getDescription()))
                    .detail("process", exit.getProcessName())
                    .detail("foreground", exit.getImportance() <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE)
                    // E.g. 400 cached, 125 a foreground service (background playback, the remote control)
                    .detail("importance", exit.getImportance())
                    // The signal of a "signaled" one (9: killed)
                    .detail("status", exit.getStatus())
                    // Without it the low memory killer's kills are "signaled" ones
                    .detail("lowMemoryKillReport", ActivityManager.isLowMemoryKillReportSupported())
                    .detail("pssMb", exit.getPss() / 1024)
                    .detail("rssMb", exit.getRss() / 1024);

            // The record's version is this process's: not the one that exited, when the app was updated since
            if (isUpdatedSince(context, exit.getTimestamp())) {
                failure.detail("beforeUpdate", true);
            }

            if (exit.getReason() == ApplicationExitInfo.REASON_ANR) {
                addTraces(failure, exit);
            } else if (exit.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                addCrashLog(failure, exit);
            }

            // Taken back while idle, as a cached one is: nobody was using it
            if (isIdleReclaimed(exit, lastState)) {
                continue;
            }

            if (lastState != null) {
                failure.detail("lastState", lastState);
            }

            failure.record();
        }

        if (newest > lastSeen) {
            setLastSeenTs(context, newest);
        }
    }

    /**
     * What crashed in native code: Android tells the signal only (KBRKV6MW #2, a SIGABRT with nothing to say what aborted), and Android 11
     * keeps no trace of it
     */
    @RequiresApi(30)
    private static void addCrashLog(PlayerFailure failure, ApplicationExitInfo exit) {
        List<String> crashLog = readCrashLog(exit.getPid(), exit.getTimestamp() - CRASH_LOG_BEFORE_EXIT_MS);

        if (!crashLog.isEmpty()) {
            failure.detail("crashLog", new JSONArray(crashLog));
        }
    }

    /**
     * The exit of the process before this one (see LastState#findPrevious), whatever its reason: the ones not recorded as failures too
     * (the user's, the app's own, a cached kill), for the run's first video start (see #describePreviousExit). Once a process.
     */
    @RequiresApi(30)
    private static void findPreviousExit(Context context, ActivityManager activityManager) {
        synchronized (sPreviousExitLock) {
            if (sIsPreviousExitSearched) {
                return;
            }

            sIsPreviousExitSearched = true;
            findPreviousExitOnce(context, activityManager);
        }
    }

    @RequiresApi(30)
    private static void findPreviousExitOnce(Context context, ActivityManager activityManager) {
        JSONObject previous = LastState.findPrevious(context);
        int pid = previous != null ? previous.optInt("pid", 0) : 0;

        if (pid <= 0) {
            return;
        }

        List<ApplicationExitInfo> exits = activityManager.getHistoricalProcessExitReasons(context.getPackageName(), pid, 1);

        // Its pid may be another's since: the exit is after its last state was saved
        if (exits.isEmpty() || exits.get(0).getTimestamp() < previous.optLong("ts", 0)) {
            return;
        }

        ApplicationExitInfo exit = exits.get(0);

        try {
            JSONObject result = new JSONObject();
            result.put("reason", getAnyReasonName(exit.getReason()));
            result.put("description", Scrubber.scrub(exit.getDescription()));
            result.put("ts", exit.getTimestamp());
            // E.g. 100 foreground, 125 a foreground service, 400 cached
            result.put("importance", exit.getImportance());
            sPreviousExit = result;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * For the run's first video start (see VideoStart#previousExit): how the process before this one ended, as Android kept it (Android
     * 11+), e.g. {"reason": "user_requested", "agoMs": 34000}, and its last state saved (see LastState), with how
     * long before now. A82ZMX0Z's process restarted three times, 13-34 s after the user left a video, and nothing said why: the exits
     * recordNew skips (the user's, the app's own, a cached kill) leave no failure. Null when nothing is known. On the main thread.
     */
    @Nullable
    public static JSONObject describePreviousExit(Context context) {
        // The run's first start usually ends before #recordNew runs, 10 s after the app starts (see SplashPresenter#runPerInstanceTasks):
        // it looks for the exit itself then, or it would have only the last state (a cold start by a link, 5.8 s, on 2026-12-06)
        if (VERSION.SDK_INT >= 30) {
            searchPreviousExit(context);
        }

        JSONObject lastState = LastState.findPrevious(context);
        JSONObject exit = sPreviousExit;

        if (lastState == null && exit == null) {
            return null;
        }

        long nowMs = System.currentTimeMillis();
        JSONObject result = new JSONObject();

        try {
            if (exit != null) {
                result.put("reason", exit.optString("reason"));
                result.put("description", exit.opt("description"));
                result.put("agoMs", nowMs - exit.optLong("ts"));
                result.put("importance", exit.optInt("importance"));
            } else if (VERSION.SDK_INT < 30) {
                // Android 10 and before keep no exit: its last state (when, its age, what it did) is all there is
                result.put("reason", REASON_NOT_TOLD);
            }

            if (lastState != null) {
                // By the boot's clock when it's this boot's: the wall clock may be set since (see LastState#getAgeMs)
                long savedAgoMs = LastState.getAgeMs(context, lastState, nowMs);
                lastState.remove("ts");
                lastState.remove("pid");

                if (savedAgoMs >= 0) {
                    lastState.put("savedAgoMs", savedAgoMs);
                }

                result.put("lastState", lastState);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    /**
     * #findPreviousExit, unless it ran: one lookup of the system's exits for one pid, on the main thread once a process
     */
    @RequiresApi(30)
    private static void searchPreviousExit(Context context) {
        ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);

        if (activityManager == null) {
            return;
        }

        try {
            findPreviousExit(context, activityManager);
        } catch (RuntimeException e) {
            // The start is described without it
            android.util.Log.e("PlayerFailure", "Can't read the previous exit: " + e);
        }
    }

    /**
     * The newest exit recorded, kept in its own file and written before recordNew returns. DebuggingData saved it on the main thread:
     * a process whose main thread hung (an ANR) never did, and the next one recorded the same exits again. Its value is the one until
     * this file has one. 0 for neither: the app's data is new.
     */
    private static long getLastSeenTs(Context context) {
        SharedPreferences prefs = getPrefs(context);

        return prefs.contains(KEY_LAST_SEEN_TS) ? prefs.getLong(KEY_LAST_SEEN_TS, 0) : DebuggingData.instance(context).getLastAppExitTs();
    }

    private static void setLastSeenTs(Context context, long ts) {
        // On the disk now: the process may hang or die right after
        getPrefs(context).edit().putLong(KEY_LAST_SEEN_TS, ts).commit();
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @VisibleForTesting
    static void resetForTesting(Context context) {
        getPrefs(context).edit().clear().commit();
    }

    /**
     * A WebView's sandboxed process that went with the app's main one: one exit, recorded for the main one. Alone, its renderer failed.
     */
    @RequiresApi(30)
    private static boolean isOfMainExit(Context context, ApplicationExitInfo exit, List<ApplicationExitInfo> exits) {
        String process = exit.getProcessName();

        if (process == null || !process.contains(":sandboxed_process")) {
            return false;
        }

        for (ApplicationExitInfo other : exits) {
            if (context.getPackageName().equals(other.getProcessName()) && Math.abs(other.getTimestamp() - exit.getTimestamp()) <= SAME_EXIT_MS) {
                return true;
            }
        }

        return false;
    }

    /**
     * Android took it back while it was cached: killed by a signal, or by the low memory killer where it reports its kills
     */
    @RequiresApi(30)
    private static boolean isReclaimed(ApplicationExitInfo exit) {
        return (exit.getReason() == ApplicationExitInfo.REASON_SIGNALED || exit.getReason() == ApplicationExitInfo.REASON_LOW_MEMORY)
                && exit.getImportance() >= RunningAppProcessInfo.IMPORTANCE_CACHED;
    }

    /**
     * Android took it back for memory while it wasn't seen (perceptible or less, not cached) and did nothing: no player, no service, no
     * activity in front or in picture-in-picture, or nothing saved of what it did (see LastState). MZX5291X: 94 of its 95 app exits were
     * low_memory kills at importance 230 with no player, activity or service, about 4 a day, each written as a failure.
     */
    @RequiresApi(30)
    @VisibleForTesting
    static boolean isIdleReclaimed(ApplicationExitInfo exit, @Nullable JSONObject lastState) {
        return isIdleReclaimed(exit.getReason(), exit.getImportance(), lastState);
    }

    @RequiresApi(30)
    @VisibleForTesting
    static boolean isIdleReclaimed(int reason, int importance, @Nullable JSONObject lastState) {
        boolean isForMemory = reason == ApplicationExitInfo.REASON_SIGNALED || reason == ApplicationExitInfo.REASON_LOW_MEMORY;

        if (!isForMemory || importance < RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE) {
            return false;
        }

        return lastState == null || !isInUse(lastState);
    }

    /**
     * It did what the user would miss: a video loaded, a service running, an activity in front or in picture-in-picture (see LastState)
     */
    @VisibleForTesting
    static boolean isInUse(JSONObject lastState) {
        JSONArray services = lastState.optJSONArray("services");
        String activity = lastState.optString("activity", "none");
        boolean isActivityShown = activity.endsWith(" resumed") || activity.endsWith(" paused") || lastState.optBoolean("pip");

        return lastState.optBoolean("player") || (services != null && services.length() > 0) || isActivityShown;
    }

    /**
     * Of every reason (see ApplicationExitInfo#REASON_UNKNOWN), e.g. user_requested
     */
    @RequiresApi(30)
    private static String getAnyReasonName(int reason) {
        String recorded = getReasonName(reason);

        if (recorded != null) {
            return recorded;
        }

        switch (reason) {
            case ApplicationExitInfo.REASON_EXIT_SELF:
                return "exit_self";
            case ApplicationExitInfo.REASON_CRASH:
                return "crash";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE:
                return "permission_change";
            case ApplicationExitInfo.REASON_USER_REQUESTED:
                return "user_requested";
            case ApplicationExitInfo.REASON_USER_STOPPED:
                return "user_stopped";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED:
                return "dependency_died";
            case ApplicationExitInfo.REASON_OTHER:
                return "other";
            case 14: // ApplicationExitInfo.REASON_FREEZER, API 33
                return "freezer";
            case 15: // ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE, API 34
                return "package_state_change";
            case 16: // ApplicationExitInfo.REASON_PACKAGE_UPDATED, API 34
                return "package_updated";
            case ApplicationExitInfo.REASON_UNKNOWN:
                return "unknown";
            default:
                return "reason_" + reason;
        }
    }

    @Nullable
    private static String getReasonName(int reason) {
        switch (reason) {
            case ApplicationExitInfo.REASON_ANR:
                return "anr";
            case ApplicationExitInfo.REASON_CRASH_NATIVE:
                return "crash_native";
            case ApplicationExitInfo.REASON_LOW_MEMORY:
                return "low_memory";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE:
                return "excessive_resource_usage";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE:
                return "initialization_failure";
            case ApplicationExitInfo.REASON_SIGNALED:
                return "signaled";
            default:
                return null;
        }
    }

    /**
     * The main thread of the traces Android took, the thread holding the lock it waits for, if it does (e.g. a poToken being made,
     * which needs the main thread back: a deadlock), and hwui's RenderThread
     */
    @RequiresApi(30)
    private static void addTraces(PlayerFailure failure, ApplicationExitInfo exit) {
        List<List<String>> threads = readThreads(exit);
        List<String> main = threads != null ? findThread(threads, "\"main\"") : null;

        if (main == null) {
            // Why nothing of the main thread is told: MZX5291X #105's ANR had none, and why wasn't known
            failure.detail("tracesMissing", threads == null ? "no trace stream" : threads.isEmpty() ? "no threads" : "no main thread");
            return;
        }

        failure.detail("mainThread", toJson(main));

        String holderTid = findLockHolderTid(main);
        List<String> holder = holderTid != null ? findThread(threads, " tid=" + holderTid + " ") : null;

        if (holder != null) {
            failure.detail("lockHolderThread", toJson(holder));
        }

        // hwui's: a main thread waiting on it in a draw (e.g. HardwareRenderer.setStopped, RenderProxy) waits for what it does, a GPU
        // or display call. AX3FKJJ1 #3's main thread waited there with no frame of the app's and no lock held, and its own stack wasn't
        // kept.
        List<String> renderThread = findThread(threads, "\"RenderThread\"");

        if (renderThread != null) {
            failure.detail("renderThread", toJson(renderThread));
        }
    }

    /**
     * Each thread of the traces, its lines from its header (e.g. "main" prio=5 tid=1 Blocked) to the blank line after it. Empty when
     * there are none, null when Android kept no traces of the exit.
     */
    @RequiresApi(30)
    @Nullable
    private static List<List<String>> readThreads(ApplicationExitInfo exit) {
        List<List<String>> threads = new ArrayList<>();

        try (InputStream traces = exit.getTraceInputStream()) {
            if (traces == null) {
                return null;
            }

            BufferedReader reader = new BufferedReader(new InputStreamReader(traces, StandardCharsets.UTF_8));
            List<String> thread = null;
            int bytes = 0;
            String line;

            while ((line = reader.readLine()) != null && bytes < MAX_TRACE_BYTES) {
                bytes += line.length() + 1;

                if (line.startsWith("\"")) {
                    thread = new ArrayList<>();
                    threads.add(thread);
                } else if (line.trim().isEmpty()) {
                    thread = null;
                }

                if (thread != null) {
                    thread.add(line);
                }
            }
        } catch (IOException e) {
            // What was read
        }

        return threads;
    }

    /**
     * @param headerPart in the header line of the thread, e.g. "main" or " tid=37 "
     */
    @Nullable
    static List<String> findThread(List<List<String>> threads, String headerPart) {
        for (List<String> thread : threads) {
            String header = thread.get(0) + " ";

            if (header.startsWith(headerPart) || (!headerPart.startsWith("\"") && header.contains(headerPart))) {
                return thread;
            }
        }

        return null;
    }

    /**
     * The tid of the thread that holds the lock the thread waits for, null when it doesn't wait for one
     */
    @Nullable
    static String findLockHolderTid(List<String> thread) {
        for (String line : thread) {
            Matcher matcher = LOCK_HOLDER.matcher(line);

            if (matcher.find()) {
                return matcher.group(1);
            }
        }

        return null;
    }

    /**
     * Scrubbed, its first and last lines when it's longer than MAX_TRACE_LINES, with how many were left out between them
     */
    static JSONArray toJson(List<String> thread) {
        JSONArray result = new JSONArray();
        int size = thread.size();

        if (size <= MAX_TRACE_LINES) {
            for (String line : thread) {
                result.put(Scrubber.scrub(line));
            }

            return result;
        }

        int head = MAX_TRACE_LINES - TRACE_TAIL_LINES - 1;

        for (int i = 0; i < head; i++) {
            result.put(Scrubber.scrub(thread.get(i)));
        }

        result.put("  ... " + (size - head - TRACE_TAIL_LINES) + " lines left out");

        for (int i = size - TRACE_TAIL_LINES; i < size; i++) {
            result.put(Scrubber.scrub(thread.get(i)));
        }

        return result;
    }
}
