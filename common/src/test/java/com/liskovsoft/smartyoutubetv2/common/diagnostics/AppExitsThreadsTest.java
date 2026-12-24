package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 3VJH4Y29 #1: a finalizer watchdog's timeout in a process with no screen and no player, its heap at 352 of 384 MB. The crash had the
 * watchdog's stack only: nothing said what the process's other threads ran, what it was started for, or which worker ran in it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AppExitsThreadsTest {
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    private final long[] mNow = {0};
    private int mSavedEngine;

    @Before
    public void setUp() {
        PlayerFailureLog.useForTesting(mFolder.getRoot());
        FormatAttempts.resetForTesting();
        BackgroundWork.resetForTesting();
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).getPlayerDataSource();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
    }

    @After
    public void tearDown() {
        PlayerFailureLog.useForTesting(null);
        FormatAttempts.resetForTesting();
        BackgroundWork.resetForTesting();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(mSavedEngine);
    }

    /**
     * The threads that run the app's code are told with their frames, a thread that only waits for work or does the system's is
     * counted, and the crashed one is left out: its stack is the error's
     */
    @Test
    public void theThreadsRunningTheAppsCodeAreTold() throws Exception {
        Thread crashed = new StateThread("FinalizerWatchdogDaemon", Thread.State.RUNNABLE);
        Map<Thread, StackTraceElement[]> traces = new LinkedHashMap<>();
        traces.put(crashed, stack("java.lang.Daemons$FinalizerWatchdogDaemon", 3));
        traces.put(new StateThread("DefaultDispatcher-worker-2", Thread.State.RUNNABLE),
                stack("com.google.gson.stream.JsonReader", 2, "com.liskovsoft.youtubeapi.browse.v2.BrowseService2", 4, "kotlinx.coroutines.DispatchedTask", 2));
        // A pool's thread waiting for work, a looper waiting for a message, a daemon of the runtime's
        traces.put(new StateThread("DefaultDispatcher-worker-3", Thread.State.TIMED_WAITING),
                stack("jdk.internal.misc.Unsafe", 1, "java.util.concurrent.locks.LockSupport", 1, "kotlinx.coroutines.scheduling.CoroutineScheduler$Worker", 3));
        traces.put(new StateThread("main", Thread.State.RUNNABLE),
                stack("android.os.MessageQueue", 2, "android.os.Looper", 1, "android.app.ActivityThread", 1, "com.android.internal.os.ZygoteInit", 1));
        traces.put(new StateThread("HeapTaskDaemon", Thread.State.WAITING), stack("dalvik.system.VMRuntime", 1, "java.lang.Daemons$HeapTaskDaemon", 2));

        JSONObject result = AppExits.describeThreads(crashed, traces);
        JSONArray threads = result.getJSONArray("threads");

        assertEquals(1, threads.length());
        assertEquals(3, result.getInt("idle"));
        assertFalse(result.has("more"));
        assertEquals("DefaultDispatcher-worker-2", threads.getJSONObject(0).getString("name"));
        assertEquals("RUNNABLE", threads.getJSONObject(0).getString("state"));
        JSONArray frames = threads.getJSONObject(0).getJSONArray("frames");
        assertEquals(frame("com.google.gson.stream.JsonReader", 0), frames.getString(0));
        assertEquals(frame("com.liskovsoft.youtubeapi.browse.v2.BrowseService2", 0), frames.getString(2));
        assertEquals(6, frames.length());
    }

    /**
     * A thread that waits deep in the platform's code for the app's (a blocking call): its top frames, then the app's own from the
     * first one on, with how many are left out between
     */
    @Test
    public void aThreadWaitingInThePlatformsCodeTellsTheAppsFramesBelow() throws Exception {
        Map<Thread, StackTraceElement[]> traces = new LinkedHashMap<>();
        traces.put(new StateThread("WorkManager-WorkManagerTaskExecutor-thread-1", Thread.State.WAITING),
                stack("java.lang.Object", 1, "java.util.concurrent.FutureTask", 9,
                        "com.liskovsoft.leanbackassistant.channels.UpdateChannelsTask", 9, "androidx.work.Worker", 2));

        JSONArray frames = AppExits.describeThreads(null, traces).getJSONArray("threads").getJSONObject(0).getJSONArray("frames");

        assertEquals(AppExits.CRASH_THREAD_TOP_FRAMES + 1 + AppExits.CRASH_THREAD_OWN_FRAMES, frames.length());
        assertEquals(frame("java.lang.Object", 0), frames.getString(0));
        assertEquals("... 7 more", frames.getString(3));
        assertEquals(frame("com.liskovsoft.leanbackassistant.channels.UpdateChannelsTask", 0), frames.getString(4));
        assertEquals(frame("com.liskovsoft.leanbackassistant.channels.UpdateChannelsTask", 5), frames.getString(9));
    }

    /**
     * The running ones first, MAX_CRASH_THREADS at most: the rest are counted
     */
    @Test
    public void theRunningThreadsComeFirstUpToALimit() throws Exception {
        Map<Thread, StackTraceElement[]> traces = new LinkedHashMap<>();

        for (int i = 0; i < AppExits.MAX_CRASH_THREADS + 2; i++) {
            traces.put(new StateThread("waiting-" + (char) ('a' + i), Thread.State.WAITING), stack("com.liskovsoft.smartyoutubetv2.common.Waits", 2));
        }

        traces.put(new StateThread("running", Thread.State.RUNNABLE), stack("com.liskovsoft.smartyoutubetv2.common.Runs", 2));

        JSONObject result = AppExits.describeThreads(null, traces);
        JSONArray threads = result.getJSONArray("threads");

        assertEquals(AppExits.MAX_CRASH_THREADS, threads.length());
        assertEquals("running", threads.getJSONObject(0).getString("name"));
        assertEquals("waiting-a", threads.getJSONObject(1).getString("name"));
        assertEquals(3, result.getInt("more"));
        assertEquals(0, result.getInt("idle"));
    }

    /**
     * A crash's record has them, with what the process was started for, the worker running and the last one's heap
     */
    @Test
    public void aCrashTellsWhatTheProcessRan() throws Exception {
        BackgroundWork.sClock = () -> mNow[0];
        BackgroundWork.sProcessStart = () -> -350;
        BackgroundWork.sHeap = () -> new long[]{352, 384};
        BackgroundWork.start(null, "AutoSubmitWorker").end(BackgroundWork.ENDED_DONE, -1);
        BackgroundWork.start(null, "UpdateChannelsWorker");
        mNow[0] += 38 * 60_000;

        AppExits.recordCrash(RuntimeEnvironment.getApplication(), new Thread("FinalizerWatchdogDaemon"),
                new java.util.concurrent.TimeoutException("finalize() timed out after 10 seconds"));

        String[] lines = new String(Files.readAllBytes(new File(mFolder.getRoot(), PlayerFailureLog.CURRENT).toPath()),
                StandardCharsets.UTF_8).trim().split("\n");
        JSONObject details = new JSONObject(lines[lines.length - 1]).getJSONObject("details");

        assertEquals("FinalizerWatchdogDaemon", details.getString("thread"));
        assertEquals("worker AutoSubmitWorker", details.getString("startedBy"));
        assertEquals(350, details.getLong("startedByAfterMs"));
        assertEquals("UpdateChannelsWorker", details.getJSONArray("workers").getJSONObject(0).getString("name"));
        assertEquals(38 * 60_000, details.getJSONArray("workers").getJSONObject(0).getLong("ms"));
        assertEquals("AutoSubmitWorker", details.getJSONObject("lastWork").getString("name"));
        assertEquals(BackgroundWork.ENDED_DONE, details.getJSONObject("lastWork").getString("ended"));
        assertFalse(details.getJSONObject("lastWork").has("rows"));
        assertEquals(352, details.getJSONObject("lastWork").getLong("heapUsedMb"));
        // The test's own threads: the one running this test runs code that isn't the platform's
        assertTrue(details.has("threads"));
        assertTrue(details.getInt("threadsIdle") >= 0);
    }

    /**
     * A worker's work is told while it runs, and ended when it throws too
     */
    @Test
    public void aWorkersWorkIsToldTillItEnds() throws Exception {
        JSONObject running = new JSONObject();
        JSONObject ended = new JSONObject();
        JSONObject failed = new JSONObject();

        String result = BackgroundWork.run(null, "GDriveBackupWorker", () -> {
            try {
                BackgroundWork.addTo(running);
            } catch (org.json.JSONException e) {
                throw new IllegalStateException(e);
            }

            return "success";
        });
        BackgroundWork.addTo(ended);

        try {
            BackgroundWork.run(null, "LocalDriveBackupWorker", () -> {
                throw new IllegalStateException("No storage");
            });
        } catch (IllegalStateException e) {
            // The worker's own
        }

        BackgroundWork.addTo(failed);

        assertEquals("success", result);
        assertEquals("GDriveBackupWorker", running.getJSONArray("workers").getJSONObject(0).getString("name"));
        assertFalse(ended.has("workers"));
        assertEquals(BackgroundWork.ENDED_DONE, ended.getJSONObject("lastWork").getString("ended"));
        assertFalse(failed.has("workers"));
        assertEquals("LocalDriveBackupWorker", failed.getJSONObject("lastWork").getString("name"));
        assertEquals(BackgroundWork.ENDED_FAILED, failed.getJSONObject("lastWork").getString("ended"));
        // The first component of the process only
        assertEquals("worker GDriveBackupWorker", failed.getString("startedBy"));
    }

    private static String frame(String className, int index) {
        return new StackTraceElement(className, "method" + index, "File.java", index + 1).toString();
    }

    /**
     * Frames of each class in turn: a class's name, then how many of its frames
     */
    private static StackTraceElement[] stack(Object... classesAndCounts) {
        java.util.List<StackTraceElement> frames = new java.util.ArrayList<>();

        for (int i = 0; i < classesAndCounts.length; i += 2) {
            for (int j = 0; j < (int) classesAndCounts[i + 1]; j++) {
                frames.add(new StackTraceElement((String) classesAndCounts[i], "method" + j, "File.java", j + 1));
            }
        }

        return frames.toArray(new StackTraceElement[0]);
    }

    /**
     * A thread in the state given, never started
     */
    private static final class StateThread extends Thread {
        private final State mState;

        StateThread(String name, State state) {
            super(name);
            mState = state;
        }

        @Override
        public State getState() {
            return mState;
        }
    }
}
