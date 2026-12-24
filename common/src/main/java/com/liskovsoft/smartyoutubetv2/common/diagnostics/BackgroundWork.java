package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;
import android.os.Process;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.leanbackassistant.channels.UpdateChannelsTask;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * What the process runs with no screen: its WorkManager workers while they run, the last one that ended with the heap it left, and the
 * first component of the app the process ran (what it was started for). 3VJH4Y29 #1: a process that never showed a screen or made a
 * player died of a finalizer timeout 38 minutes after it started, its heap at 352 of 384 MB with 20 GB allocated, and nothing said what
 * it was started for or what ran in it; the home-channels update was the candidate, by inference.
 * <p>
 * Kept with the last state (see LastState#save), so an exit and the next run's first start tell it, and told with a crash (see
 * AppExits#recordCrash). Any thread.
 */
public final class BackgroundWork {
    /**
     * A run that ended as its work does
     */
    public static final String ENDED_DONE = "done";
    /**
     * A run that ended by throwing
     */
    public static final String ENDED_FAILED = "failed";
    private static final long MB = 1024 * 1024;
    private static final List<Run> sRunning = new ArrayList<>();
    /**
     * The last run that ended: its name, how it ended, its time and the heap before and after it. Null with none yet.
     */
    @Nullable
    private static Ended sLast;
    @Nullable
    private static String sStartedBy;
    private static long sStartedByAfterMs = -1;
    /**
     * When the Application's onCreate reached the diagnostics (see #install, from LastState#onProcessStart), on sClock: -1 for not yet.
     * Its part of a cold start's "app start" (see VideoStarts#addAppStartParts).
     */
    private static long sAppCreatedMs = -1;
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    @VisibleForTesting
    static HeapSource sHeap = () -> {
        Runtime runtime = Runtime.getRuntime();
        return new long[]{(runtime.totalMemory() - runtime.freeMemory()) / MB, runtime.maxMemory() / MB};
    };
    /**
     * When the process started, on sClock
     */
    @VisibleForTesting
    static VideoStarts.Clock sProcessStart = Process::getStartElapsedRealtime;

    /**
     * The heap used and its limit, in MB
     */
    @VisibleForTesting
    interface HeapSource {
        long[] read();
    }

    /**
     * A worker running: ended once, by #end
     */
    public static final class Run {
        @Nullable
        private final Context mContext;
        private final String mName;
        private final long mStartMs;
        private final long mHeapBeforeMb;
        private boolean mIsEnded;

        private Run(@Nullable Context context, String name, long startMs, long heapBeforeMb) {
            mContext = context;
            mName = name;
            mStartMs = startMs;
            mHeapBeforeMb = heapBeforeMb;
        }

        /**
         * @param ended how: ENDED_DONE, ENDED_FAILED, or the work's own word (e.g. the home channels' "time_limit")
         * @param rows what it did, in its own unit (e.g. the home channels' rows), -1 for none to tell
         */
        public void end(String ended, int rows) {
            BackgroundWork.end(this, ended, rows);
        }
    }

    private static final class Ended {
        final String name;
        final String ended;
        final int rows;
        final long tookMs;
        final long heapBeforeMb;
        final long heapUsedMb;
        final long heapMaxMb;
        final long endMs;

        Ended(String name, String ended, int rows, long tookMs, long heapBeforeMb, long heapUsedMb, long heapMaxMb, long endMs) {
            this.name = name;
            this.ended = ended;
            this.rows = rows;
            this.tookMs = tookMs;
            this.heapBeforeMb = heapBeforeMb;
            this.heapUsedMb = heapUsedMb;
            this.heapMaxMb = heapMaxMb;
            this.endMs = endMs;
        }
    }

    private BackgroundWork() {
    }

    /**
     * When the process starts (see LastState#onProcessStart): the home channels' update is another module's, and tells its runs and
     * its receiver through its own listener (see UpdateChannelsTask.RunListener)
     */
    static void install(Context context) {
        Context app = context.getApplicationContext();
        onApplicationCreated();

        UpdateChannelsTask.setRunListener(new UpdateChannelsTask.RunListener() {
            @Override
            public Object onRunStarted(String name) {
                return start(app, name);
            }

            @Override
            public void onRunEnded(@Nullable Object run, String ended, int rows) {
                if (run instanceof Run) {
                    ((Run) run).end(ended, rows);
                }
            }

            @Override
            public void onComponent(String component) {
                BackgroundWork.onComponent(component);
            }
        });
    }

    /**
     * A worker begins (see Worker#doWork), on its thread
     *
     * @param context for the last state's save, null for none
     * @param name the worker's class, e.g. UpdateChannelsWorker
     */
    public static Run start(@Nullable Context context, String name) {
        onComponent("worker " + name);
        Run run;

        synchronized (BackgroundWork.class) {
            run = new Run(context != null ? context.getApplicationContext() : null, name, sClock.now(), readHeap()[0]);
            sRunning.add(run);
        }

        saveLastState(run.mContext);

        return run;
    }

    /**
     * A worker's work (see Worker#doWork), told while it runs and once it ended: ENDED_DONE, or ENDED_FAILED when it threw
     */
    public static <T> T run(@Nullable Context context, String name, Work<T> work) {
        Run run = start(context, name);
        String ended = ENDED_FAILED;

        try {
            T result = work.run();
            ended = ENDED_DONE;
            return result;
        } finally {
            run.end(ended, -1);
        }
    }

    public interface Work<T> {
        T run();
    }

    private static void end(Run run, String ended, int rows) {
        synchronized (BackgroundWork.class) {
            if (run.mIsEnded) {
                return;
            }

            run.mIsEnded = true;
            sRunning.remove(run);
            long now = sClock.now();
            long[] heap = readHeap();
            sLast = new Ended(run.mName, ended, rows, now - run.mStartMs, run.mHeapBeforeMb, heap[0], heap[1], now);
        }

        saveLastState(run.mContext);
    }

    /**
     * A component of the app runs (an activity made, a service or a receiver called, a worker begun): the first one of the process is
     * what it was started for, when it came right after the process did (see #addTo). Android tells what started a process from 15 on
     * only (see LastState's startReason), and not which component.
     *
     * @param component its kind and class, e.g. "activity SplashActivity", "worker UpdateChannelsWorker"
     */
    public static void onComponent(String component) {
        synchronized (BackgroundWork.class) {
            if (sStartedBy == null) {
                sStartedBy = component;
                sStartedByAfterMs = Math.max(0, sClock.now() - sProcessStart.now());
            }
        }
    }

    /**
     * The Application's onCreate reached the diagnostics (see #install): a cold start's "app start" tells the system's part before it
     * apart (see VideoStarts#addAppStartParts)
     */
    @VisibleForTesting
    static synchronized void onApplicationCreated() {
        sAppCreatedMs = sClock.now();
    }

    /**
     * {when the Application's onCreate reached the diagnostics (see #install), when the process's first component ran (see
     * #onComponent)} on sClock, each -1 when not known
     */
    static synchronized long[] getStartTimes() {
        long processStart = sProcessStart.now();
        long componentMs = sStartedByAfterMs >= 0 && processStart > 0 ? processStart + sStartedByAfterMs : -1;

        return new long[]{sAppCreatedMs, componentMs};
    }

    static synchronized boolean isRunning() {
        return !sRunning.isEmpty();
    }

    /**
     * The process's first component (see #onComponent), e.g. "activity SplashActivity"; null for none yet
     */
    @Nullable
    static synchronized String getStartedBy() {
        return sStartedBy;
    }

    private static long[] readHeap() {
        try {
            return sHeap.read();
        } catch (RuntimeException e) {
            return new long[]{-1, -1};
        }
    }

    /**
     * The last state is the main thread's (see LastState)
     */
    private static void saveLastState(@Nullable Context context) {
        if (context != null) {
            Utils.post(() -> LastState.onBackgroundWork(context));
        }
    }

    /**
     * To a last state, or a crash's details: startedBy and startedByAfterMs (the first component of the app the process ran, and how
     * long after the process started), workers (the ones running, as {name, ms} with how long each has run; left out with none) and
     * lastWork (the last one that ended, as {name, ended, tookMs, rows, heapBeforeMb, heapUsedMb, heapMaxMb, agoMs}; left out with none)
     */
    static void addTo(JSONObject state) throws JSONException {
        synchronized (BackgroundWork.class) {
            long now = sClock.now();

            if (sStartedBy != null) {
                state.put("startedBy", sStartedBy);
                state.put("startedByAfterMs", sStartedByAfterMs);
            }

            if (!sRunning.isEmpty()) {
                JSONArray workers = new JSONArray();

                for (Run run : sRunning) {
                    JSONObject worker = new JSONObject();
                    worker.put("name", run.mName);
                    worker.put("ms", now - run.mStartMs);
                    workers.put(worker);
                }

                state.put("workers", workers);
            }

            if (sLast != null) {
                JSONObject last = new JSONObject();
                last.put("name", sLast.name);
                last.put("ended", sLast.ended);
                last.put("tookMs", sLast.tookMs);

                if (sLast.rows >= 0) {
                    last.put("rows", sLast.rows);
                }

                last.put("heapBeforeMb", sLast.heapBeforeMb);
                last.put("heapUsedMb", sLast.heapUsedMb);
                last.put("heapMaxMb", sLast.heapMaxMb);
                last.put("agoMs", now - sLast.endMs);
                state.put("lastWork", last);
            }
        }
    }

    /**
     * To a crash (see AppExits#recordCrash), as #addTo
     */
    static void addDetails(PlayerFailure failure) {
        try {
            JSONObject work = new JSONObject();
            addTo(work);

            for (String key : new String[]{"startedBy", "startedByAfterMs", "workers", "lastWork"}) {
                if (work.has(key)) {
                    failure.detail(key, work.get(key));
                }
            }
        } catch (JSONException e) {
            // Diagnostics only
        }
    }

    @VisibleForTesting
    static void resetForTesting() {
        synchronized (BackgroundWork.class) {
            sRunning.clear();
            sLast = null;
            sStartedBy = null;
            sStartedByAfterMs = -1;
            sAppCreatedMs = -1;
            sClock = SystemClock::elapsedRealtime;
            sProcessStart = Process::getStartElapsedRealtime;
            sHeap = () -> {
                Runtime runtime = Runtime.getRuntime();
                return new long[]{(runtime.totalMemory() - runtime.freeMemory()) / MB, runtime.maxMemory() / MB};
            };
        }
    }
}
