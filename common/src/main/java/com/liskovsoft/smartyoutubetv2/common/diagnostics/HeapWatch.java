package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase;
import com.liskovsoft.youtubeapi.lounge.LoungeSessions;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The Java heap of the process while it has no player: its size every few minutes, told with a crash, an exit and the last state, and
 * the end of a process whose heap is full with nothing of the app in front.
 * <p>
 * CW46K6EB #1: the TV was turned off at 14:45, the heap had 24 MB at 14:31, 362 of 384 MB at 16:32 and 378 at 17:38, with no player, no
 * buffers and the browse screen stopped. The collector had run for 22 minutes, 14 of them blocking the app, till the finalizers'
 * watchdog crashed it, and nothing told what had grown or when. 3VJH4Y29 #1 is the same. Ended at FULL_SHARE of the limit instead, after a
 * collection: Android starts the remote control's service again (it's sticky) in a process with an empty heap, and a screen the user
 * comes back to is made again, as after a low memory kill.
 * <p>
 * Used on the main thread, but for the collection and the end (see #endIfFull).
 */
public final class HeapWatch {
    /**
     * Of the app_exit failure it records (see AppExits)
     */
    static final String REASON_HEAP_FULL = "heap_full";
    @VisibleForTesting
    static final long CHECK_MS = 5 * 60 * 1_000;
    /**
     * Once the heap holds NEAR_SHARE of its limit
     */
    @VisibleForTesting
    static final long CHECK_NEAR_MS = 60 * 1_000;
    private static final double NEAR_SHARE = 0.6;
    private static final double FULL_SHARE = 0.85;
    /**
     * The sizes kept. One more, and every other one goes: the trail covers all the time without a player, farther apart
     */
    @VisibleForTesting
    static final int MAX_TRAIL = 24;
    private static final long MAX_WRITES_WAIT_MS = 10_000;
    private static final int MB = 1024 * 1024;
    private static final List<long[]> sTrail = new ArrayList<>();
    /**
     * A size is kept this many checks after the last one (see MAX_TRAIL)
     */
    private static int sKeepEvery = 1;
    private static int sSkipped;
    // Set by the main thread, and let go by the one that ends the process
    private static volatile boolean sIsEnding;
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;

    private HeapWatch() {
    }

    /**
     * From the application's onCreate
     */
    public static void start(Context context) {
        Context app = context.getApplicationContext();
        Handler handler = new Handler(Looper.getMainLooper());

        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                boolean isNear = check(app);
                handler.postDelayed(this, isNear ? CHECK_NEAR_MS : CHECK_MS);
            }
        }, CHECK_MS);
    }

    /**
     * @return the heap holds NEAR_SHARE of its limit
     */
    private static boolean check(Context context) {
        long[] heap = readHeap();
        boolean isNear = heap[0] >= heap[1] * NEAR_SHARE;

        if (HeapContents.hasOpenPlayer()) {
            // Its buffers come and go, and its checks save the state (see LastState#onPlayer)
            clearTrail();
            return isNear;
        }

        addToTrail(heap[0] / MB);
        LastState.onHeapWatched(context);

        if (heap[0] >= heap[1] * FULL_SHARE && isIdle() && !sIsEnding) {
            sIsEnding = true;
            // A collection of a heap this big takes seconds
            new Thread(() -> endIfFull(context), "heap-watch").start();
        }

        return isNear;
    }

    /**
     * Nothing the user would miss: no player, nothing of the app in front or in picture-in-picture, and no worker running (e.g. a backup)
     */
    private static boolean isIdle() {
        return !HeapContents.hasOpenPlayer() && !LastState.isShown() && !BackgroundWork.isRunning();
    }

    private static void endIfFull(Context context) {
        try {
            Runtime.getRuntime().gc();
            long[] heap = readHeap();

            if (heap[0] < heap[1] * FULL_SHARE || !isIdle()) {
                return;
            }

            PlayerFailure failure = PlayerFailure.create(context, AppExits.KIND_APP_EXIT)
                    .detail("reason", REASON_HEAP_FULL)
                    .detail("foreground", false)
                    .detail("heapUsedMb", heap[0] / MB)
                    .detail("heapMaxMb", heap[1] / MB);
            BackgroundWork.addDetails(failure);
            addDetails(failure);
            failure.recordNow();
            // The settings still being written: not waited for forever, a write may be stuck for memory too
            Thread writes = new Thread(SharedPreferencesBase::awaitWrites, "heap-watch-writes");
            writes.setDaemon(true);
            writes.start();
            writes.join(MAX_WRITES_WAIT_MS);
            Runtime.getRuntime().exit(0);
        } catch (Throwable e) {
            // E.g. no memory left to record it: the next check tries again
            android.util.Log.e("HeapWatch", "Can't end the process: " + e);
        } finally {
            sIsEnding = false;
        }
    }

    @VisibleForTesting
    static synchronized void addToTrail(long heapMb) {
        if (++sSkipped < sKeepEvery) {
            return;
        }

        sSkipped = 0;
        sTrail.add(new long[]{sClock.now(), heapMb});

        if (sTrail.size() > MAX_TRAIL) {
            for (int i = sTrail.size() - 2; i > 0; i -= 2) {
                sTrail.remove(i);
            }

            sKeepEvery *= 2;
        }
    }

    private static synchronized void clearTrail() {
        sTrail.clear();
        sKeepEvery = 1;
        sSkipped = 0;
    }

    /**
     * To a last state (see LastState), or a crash's details: heapTrail, the heap's sizes since the last player was released, as {agoMs,
     * mb}, oldest first; and lounge, the remote control's sessions since the process started (see LoungeSessions), as {opened, failed,
     * lastFailure, lastFailureAgoMs, shortestGapMs}. Each left out with nothing to tell.
     */
    static void addTo(JSONObject state) throws JSONException {
        JSONArray trail = buildTrail();

        if (trail.length() > 0) {
            state.put("heapTrail", trail);
        }

        JSONObject lounge = buildLounge();

        if (lounge != null) {
            state.put("lounge", lounge);
        }
    }

    static void addDetails(PlayerFailure failure) {
        try {
            JSONObject details = new JSONObject();
            addTo(details);

            if (details.has("heapTrail")) {
                failure.detail("heapTrail", details.get("heapTrail"));
            }

            if (details.has("lounge")) {
                failure.detail("lounge", details.get("lounge"));
            }
        } catch (JSONException e) {
            // Told without them
        }
    }

    private static synchronized JSONArray buildTrail() throws JSONException {
        long nowMs = sClock.now();
        JSONArray result = new JSONArray();

        for (long[] size : sTrail) {
            result.put(new JSONObject().put("agoMs", nowMs - size[0]).put("mb", size[1]));
        }

        return result;
    }

    @Nullable
    private static JSONObject buildLounge() throws JSONException {
        int opened = LoungeSessions.getOpened();
        int failed = LoungeSessions.getFailed();

        if (opened == 0 && failed == 0) {
            return null;
        }

        JSONObject result = new JSONObject();
        result.put("opened", opened);
        result.put("failed", failed);

        if (failed > 0) {
            String lastFailure = LoungeSessions.getLastFailure();
            result.put("lastFailure", lastFailure != null ? Scrubber.scrub(lastFailure) : "unknown");
            result.put("lastFailureAgoMs", LoungeSessions.getLastFailureAgoMs());
        }

        if (LoungeSessions.getShortestGapMs() >= 0) {
            result.put("shortestGapMs", LoungeSessions.getShortestGapMs());
        }

        return result;
    }

    /**
     * @return the bytes in use, and the most the heap may grow to
     */
    private static long[] readHeap() {
        Runtime runtime = Runtime.getRuntime();

        return new long[]{runtime.totalMemory() - runtime.freeMemory(), runtime.maxMemory()};
    }

    @VisibleForTesting
    static synchronized void resetForTesting() {
        clearTrail();
        sIsEnding = false;
        sClock = SystemClock::elapsedRealtime;
    }
}
