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
    /**
     * When the source was prepared (see #onPrepare): a message that began before isn't its hold, though the screen's watch saw it
     * begin (e.g. the player screen's launch, which the prepare runs in)
     */
    private static long sPreparedMs = -1;
    /**
     * The player screen opening is watched too, from the click (see #onScreenOpening): 35T6R91C's took 5.1 s and 7.7 s+ at a run's
     * first video, and nothing told what held it
     */
    @VisibleForTesting
    static final long SCREEN_WATCH_MS = 60_000;
    private static final Runnable sStopScreen = MainThreadHolds::stopScreen;
    private static boolean sIsScreenWatching;
    private static long sScreenLongestMs;
    /**
     * When the screen began to open (see #onScreenOpening): a message that began before isn't its hold
     */
    private static long sScreenFromMs = -1;
    @Nullable
    private static String sScreenLongest;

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
        sPreparedMs = sClock.now();

        if (!sIsWatching && !sIsScreenWatching) {
            sDispatchMs = -1;
            sDispatching = null;
        }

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

    /**
     * The player screen opens for a video: watched till #takeScreenHold, or SCREEN_WATCH_MS at most
     */
    public static void onScreenOpening() {
        sScreenLongestMs = 0;
        sScreenLongest = null;
        sScreenFromMs = sClock.now();

        try {
            Looper looper = Looper.getMainLooper();

            if (sHandler == null) {
                sHandler = new android.os.Handler(looper);
            }

            sHandler.removeCallbacks(sStopScreen);
            sHandler.postDelayed(sStopScreen, SCREEN_WATCH_MS);

            if (!sIsWatching && !sIsScreenWatching) {
                // Its first line is of the message going on now: not timed
                sDispatchMs = -1;
                sDispatching = null;
            }

            looper.setMessageLogging(sPrinter);
            sIsScreenWatching = true;
        } catch (RuntimeException e) {
            // Diagnostics only
            sIsScreenWatching = false;
        }
    }

    /**
     * The player screen opened: the longest message while it did, e.g. "held 4.6 s by Handler (android.app.ActivityThread$H) null:
     * 159". The one going on now counts (the screen is told from inside it). Null under MIN_HOLD_MS, or when not watched.
     */
    @Nullable
    public static String takeScreenHold() {
        if (!sIsScreenWatching) {
            return null;
        }

        long goingMs = sDispatchMs >= 0 && sDispatchMs >= sScreenFromMs ? sClock.now() - sDispatchMs : 0;
        long heldMs = Math.max(sScreenLongestMs, goingMs);
        String heldBy = heldMs == sScreenLongestMs ? sScreenLongest : sDispatching;
        stopScreen();

        if (heldMs < MIN_HOLD_MS) {
            return null;
        }

        return String.format(java.util.Locale.US, "held %.1f s by %s", heldMs / 1_000f, shorten(heldBy));
    }

    /**
     * Without the objects' hash codes, e.g. "Handler (android.app.ActivityThread$H) null: 159"
     */
    @VisibleForTesting
    static String shorten(@Nullable String message) {
        return message != null ? message.replaceAll(" \\{[0-9a-f]+\\}", "").replaceAll("@[0-9a-f]+", "") : "a message not known";
    }

    private static void stop() {
        if (!sIsWatching) {
            return;
        }

        sIsWatching = false;
        stopLogging();
    }

    private static void stopScreen() {
        if (!sIsScreenWatching) {
            return;
        }

        sIsScreenWatching = false;
        sScreenLongestMs = 0;
        sScreenLongest = null;

        if (sHandler != null) {
            sHandler.removeCallbacks(sStopScreen);
        }

        stopLogging();
    }

    /**
     * Neither watch goes on: the looper builds no line for its messages
     */
    private static void stopLogging() {
        if (sIsWatching || sIsScreenWatching) {
            return;
        }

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

            if (sIsWatching && sDispatchMs >= sPreparedMs && heldMs > sLongestMs) {
                sLongestMs = heldMs;
                sLongest = sDispatching;
            }

            if (sIsScreenWatching && sDispatchMs >= sScreenFromMs && heldMs > sScreenLongestMs) {
                sScreenLongestMs = heldMs;
                sScreenLongest = sDispatching;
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
        // One going on now (e.g. this failure's own check came late behind it) is as long as it's been, if it began after the prepare
        long goingMs = sDispatchMs >= 0 && sDispatchMs >= sPreparedMs ? sClock.now() - sDispatchMs : 0;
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
        stopScreen();
        sLongestMs = 0;
        sLongest = null;
        sPreparedMs = -1;
        sScreenFromMs = -1;
        sClock = SystemClock::elapsedRealtime;
    }
}
