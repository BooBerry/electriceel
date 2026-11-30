package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.Looper;
import android.os.SystemClock;
import android.util.Printer;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

/**
 * What held the main thread longest while a source started: the message the main looper dispatched (its handler and callback) and how
 * long it ran. GBA6VF5G #1 and 8NVP9A7A #1: a start's first health sample ran 1.6 s late, 32-42 frames were dropped catching up, and
 * what ran on the main thread then wasn't known. Told with the failures of the playback's health while it's watched (see
 * #addDetails).
 * <p>
 * Watched through the main looper's message logging, from a source's prepare for WATCH_MS (see #onPrepare), then not: the looper builds
 * a line for each message it dispatches while a printer is set. Used on the main thread.
 */
public final class MainThreadHolds {
    /**
     * From a source's prepare, its start and first seconds played
     */
    @VisibleForTesting
    static final long WATCH_MS = 20_000;
    /**
     * Shorter, a message isn't told: the frame drops of a hold start about there
     */
    @VisibleForTesting
    static final long MIN_HOLD_MS = 250;
    private static final String DISPATCHING = ">>>>> Dispatching to ";
    private static final String FINISHED = "<<<<< Finished to ";
    @VisibleForTesting
    static Clock sClock = SystemClock::elapsedRealtime;
    private static final Printer sPrinter = MainThreadHolds::onLine;
    private static final Runnable sStop = MainThreadHolds::stop;
    @Nullable
    private static android.os.Handler sHandler;
    private static boolean sIsWatching;
    private static long sDispatchMs = -1;
    @Nullable
    private static String sDispatching;
    private static long sLongestMs;
    @Nullable
    private static String sLongest;

    @VisibleForTesting
    interface Clock {
        long now();
    }

    private MainThreadHolds() {
    }

    /**
     * A source is prepared: watched from now for WATCH_MS, the longest hold of the one before forgotten
     */
    public static void onPrepare() {
        sLongestMs = 0;
        sLongest = null;
        sDispatchMs = -1;
        sDispatching = null;

        try {
            Looper looper = Looper.getMainLooper();

            if (sHandler == null) {
                sHandler = new android.os.Handler(looper);
            }

            sHandler.removeCallbacks(sStop);
            sHandler.postDelayed(sStop, WATCH_MS);
            looper.setMessageLogging(sPrinter);
            sIsWatching = true;
        } catch (RuntimeException e) {
            // Diagnostics only
            sIsWatching = false;
        }
    }

    private static void stop() {
        if (!sIsWatching) {
            return;
        }

        sIsWatching = false;
        sDispatchMs = -1;
        sDispatching = null;

        try {
            Looper.getMainLooper().setMessageLogging(null);
        } catch (RuntimeException e) {
            // Diagnostics only
        }
    }

    /**
     * A line of the looper's: a message's dispatch begins or ends
     */
    @VisibleForTesting
    static void onLine(@Nullable String line) {
        if (line == null) {
            return;
        }

        if (line.startsWith(DISPATCHING)) {
            sDispatchMs = sClock.now();
            sDispatching = line.substring(DISPATCHING.length());
        } else if (line.startsWith(FINISHED) && sDispatchMs >= 0) {
            long heldMs = sClock.now() - sDispatchMs;

            if (heldMs > sLongestMs) {
                sLongestMs = heldMs;
                sLongest = sDispatching;
            }

            sDispatchMs = -1;
            sDispatching = null;
        }
    }

    /**
     * The longest hold since the source was prepared, as a health failure's details: mainThreadHoldMs and mainThreadHeldBy (the message:
     * its handler, callback and what, as the looper tells it). None under MIN_HOLD_MS, or when not watched.
     */
    public static void addDetails(PlayerFailure failure) {
        // One going on now (e.g. this failure's own check came late behind it) is as long as it's been
        long goingMs = sDispatchMs >= 0 ? sClock.now() - sDispatchMs : 0;
        long heldMs = Math.max(sLongestMs, goingMs);

        if (heldMs < MIN_HOLD_MS) {
            return;
        }

        failure.detail("mainThreadHoldMs", heldMs);
        failure.detail("mainThreadHeldBy", heldMs == sLongestMs ? sLongest : sDispatching);
    }

    /**
     * The state of a test, or of a run before it
     */
    @VisibleForTesting
    static void resetForTesting() {
        stop();
        sLongestMs = 0;
        sLongest = null;
        sClock = SystemClock::elapsedRealtime;
    }
}
