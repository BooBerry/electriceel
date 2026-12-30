package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Printer;
import android.view.FrameMetrics;
import android.view.Window;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What held the main thread longest while a source started: the message the main looper dispatched (its handler and callback) and how
 * long it ran. GBA6VF5G #1 and 8NVP9A7A #1: a start's first health sample ran 1.6 s late, 32-42 frames were dropped catching up, and
 * what ran on the main thread then wasn't known. Told with the failures of the playback's health while it's watched (see
 * #addDetails).
 * <p>
 * Watched through the main looper's message logging, from a source's prepare, a seek or a speed change for WATCH_MS (see #onPrepare), then
 * not: the looper builds a line for each message it dispatches while a printer is set. Meanwhile the frames of the window on top are
 * timed (see FrameMetrics), so a hold by a Choreographer frame says what the frame did (see #addDetails). Used on the main thread.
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
     * When the longest hold ended, -1 for none: a failure long after it (e.g. 44 min into the video, FBHSKBXY #13) was told the start's
     * hold, as if it went with its drops
     */
    private static long sLongestAtMs = -1;
    /**
     * What the screen showed as the longest hold ended (see UiDescriber), null for not told
     */
    @Nullable
    private static String sLongestUi;
    /**
     * Where the main thread was in the longest hold, sampled while it ran (see MainThreadSampler), null for not sampled
     */
    @Nullable
    private static String sLongestAt;
    @Nullable
    private static java.lang.ref.WeakReference<UiDescriber> sUiDescriber;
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
    static final long SCREEN_WATCH_MS = VideoStarts.MAX_RECORDED_MS + 15_000; // a start given up with the screen still being made has it
    private static final Runnable sStopScreen = MainThreadHolds::stopScreen;
    private static boolean sIsScreenWatching;
    private static long sScreenLongestMs;
    /**
     * When the screen began to open (see #onScreenOpening): a message that began before isn't its hold
     */
    private static long sScreenFromMs = -1;
    @Nullable
    private static String sScreenLongest;
    /**
     * Where the main thread was in it (see MainThreadSampler), null for not sampled
     */
    @Nullable
    private static String sScreenLongestAt;
    /**
     * From the player's engine up to the formats reaching it (see #onFormatsWaiting): every message counts, held long or not. ZDE2XT95's
     * cached opens had their formats 185-245 ms after the click, 54-121 ms after the screen was up, and BPK85E69's 91-112 ms, with nothing
     * to tell what ran meanwhile.
     */
    @VisibleForTesting
    static final long FORMATS_WATCH_MS = 10_000;
    private static final Runnable sStopFormats = MainThreadHolds::stopFormats;
    private static boolean sIsFormatsWatching;
    private static long sFormatsFromMs = -1;
    private static int sFormatsMessages;
    private static long sFormatsLongestMs;
    @Nullable
    private static String sFormatsLongest;
    /**
     * Each of those messages in the order they ran, the first FORMATS_EACH_MAX: what it was (see #brief) and its time, e.g.
     * "Choreographer$FrameHandler Choreographer$FrameDisplayEventReceiver 86 ms". HSF08C05's opens had 10-13 messages ahead of their
     * formats, 150 ms more since 32.80.9.5, and the count and the longest one didn't say which code posted them.
     */
    @VisibleForTesting
    static final int FORMATS_EACH_MAX = 16;
    private static final ArrayList<String> sFormatsEach = new ArrayList<>();
    /**
     * How long the message the watch began in (the one the engine came up in: the screen's start and resume) ran on from there, -1
     * while it runs: no message of the queue, and the first part of the formats' wait
     */
    private static long sFormatsOwnMs = -1;
    /**
     * A message as the looper tells it, its hash codes gone (see #shorten): the handler's class, the callback, the message's what, and
     * the Rx task found for it (see #onLine)
     */
    private static final Pattern MESSAGE = Pattern.compile("^Handler \\((\\S+)\\) (.*): (-?\\d+)( \\((.*)\\))?$", Pattern.DOTALL);
    /**
     * The holds of MIN_HOLD_MS and more that ended this long ago at most are kept (see #getLongestHoldSince): a start's first 10 s of
     * play and the second before them, read once they've played (see ExoPlayerController#maybeAddSpeedDrops), with its buffering and
     * pauses between
     */
    @VisibleForTesting
    static final long HOLD_HISTORY_MS = 20_000;
    /**
     * Of those: when each ended (the clock's time) and how long it was, the oldest first
     */
    private static final ArrayDeque<long[]> sRecentHolds = new ArrayDeque<>();
    /**
     * A frame and the hold it's told with are this far apart at most (see #describeHoldFrame): its times come once it's drawn
     */
    @VisibleForTesting
    static final long FRAME_MATCH_MS = 2_000;
    /**
     * The window on top (see LastState's activity callbacks), and the one whose frames are timed while a watch goes on (see
     * #timeFrames). The holds by a Choreographer frame of 0.4-1.9 s while the overlay and the controls were up (the Proeletronic boxes,
     * 1589PQQ7) didn't say what the frame did: its input, animation, layout, draw.
     */
    @Nullable
    private static WeakReference<Window> sWindow;
    @Nullable
    private static WeakReference<Window> sTimedWindow;
    private static final Window.OnFrameMetricsAvailableListener sFrameListener =
            (window, metrics, dropCount) -> onFrameMetrics(metrics);
    /**
     * The frames' times come on a thread of their own
     */
    @Nullable
    private static Handler sFrameHandler;
    /**
     * Of the watch, the frame whose main thread's part was longest, MIN_HOLD_MS at least (see #onFrameMetrics): that part, what it was
     * made of, and when its times came. Written on the frames' thread.
     */
    private static final Object sFrameLock = new Object();
    private static long sLongestFrameMs;
    @Nullable
    private static String sLongestFrame;
    private static long sLongestFrameAtMs = -1;

    @VisibleForTesting
    interface Clock {
        long now();
    }

    /**
     * What the screen shows, e.g. "overlay,suggestions" (see ErrorFixerController#describeUi): told with a hold, the drops of the
     * Allwinner box came with a 0.4-1.0 s Choreographer frame each time (FBHSKBXY #1, #12, #13; S1AVSRBN's 18), and what it drew wasn't
     * known. On the main thread.
     */
    public interface UiDescriber {
        @Nullable
        String describeUi();
    }

    private MainThreadHolds() {
    }

    /**
     * Told what the screen shows with each hold (see UiDescriber), kept weakly
     */
    public static void setUiDescriber(@Nullable UiDescriber describer) {
        sUiDescriber = describer != null ? new java.lang.ref.WeakReference<>(describer) : null;
    }

    /**
     * The playback's speed changed: watched for WATCH_MS from now. Its drops are reported again (see PlaybackHealth#onSpeedChanged):
     * FBHSKBXY #1's came 7 s after one, with a 1.0 s Choreographer frame. Within a watch (e.g. the speed set as the video starts) the
     * longest hold so far is kept, the watch goes on longer; past it, it starts over as from a prepare.
     */
    public static void onSpeedChanged() {
        watchOn();
    }

    /**
     * The playback was sent elsewhere (see PlayerCommands#onSeek): watched for WATCH_MS from now, as after a speed change. A failure's
     * hold was its start's, 545 s before, and nothing said whether one went with the drops after a seek (EQ82C19S). Any thread.
     */
    public static void onSeek() {
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                new Handler(Looper.getMainLooper()).post(MainThreadHolds::watchOn);
            } else {
                watchOn();
            }
        } catch (RuntimeException e) {
            // Diagnostics only
        }
    }

    /**
     * Within a watch, it goes on longer, the longest hold so far kept; past it, it starts over as from a prepare
     */
    private static void watchOn() {
        if (!sIsWatching || sHandler == null) {
            onPrepare();
            return;
        }

        sHandler.removeCallbacks(sStop);
        sHandler.postDelayed(sStop, WATCH_MS);
    }

    /**
     * A source is prepared: watched from now for WATCH_MS, the longest hold of the one before forgotten
     */
    public static void onPrepare() {
        sLongestMs = 0;
        sLongest = null;
        sLongestAtMs = -1;
        sLongestUi = null;
        sLongestAt = null;
        sPreparedMs = sClock.now();

        synchronized (sFrameLock) {
            sLongestFrameMs = 0;
            sLongestFrame = null;
            sLongestFrameAtMs = -1;
        }

        if (!sIsWatching && !sIsScreenWatching && !sIsFormatsWatching) {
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
            MainThreadSampler.start();
            sIsWatching = true;
        } catch (RuntimeException e) {
            // Diagnostics only
            sIsWatching = false;
        }

        if (sIsWatching) {
            timeFrames();
        }
    }

    /**
     * An activity is on top (see LastState): its window's frames are timed while a watch goes on
     */
    public static void onWindowResumed(@Nullable Window window) {
        sWindow = window != null ? new WeakReference<>(window) : null;

        if (sIsWatching) {
            timeFrames();
        }
    }

    /**
     * The activity is no longer on top: its frames aren't timed
     */
    public static void onWindowPaused(@Nullable Window window) {
        if (window == null) {
            return;
        }

        if (sWindow != null && sWindow.get() == window) {
            sWindow = null;
        }

        if (sTimedWindow != null && sTimedWindow.get() == window) {
            stopTimingFrames();
        }
    }

    /**
     * The frames of the window on top are timed (see #onFrameMetrics), from now till the watch stops
     */
    private static void timeFrames() {
        Window window = sWindow != null ? sWindow.get() : null;
        Window timed = sTimedWindow != null ? sTimedWindow.get() : null;

        if (window == null || window == timed) {
            return;
        }

        stopTimingFrames();

        try {
            if (sFrameHandler == null) {
                HandlerThread thread = new HandlerThread("FrameMetrics");
                thread.start();
                sFrameHandler = new Handler(thread.getLooper());
            }

            window.addOnFrameMetricsAvailableListener(sFrameListener, sFrameHandler);
            sTimedWindow = new WeakReference<>(window);
        } catch (RuntimeException e) {
            // Diagnostics only: e.g. a window with no view yet
        }
    }

    private static void stopTimingFrames() {
        Window window = sTimedWindow != null ? sTimedWindow.get() : null;
        sTimedWindow = null;

        if (window == null) {
            return;
        }

        try {
            window.removeOnFrameMetricsAvailableListener(sFrameListener);
        } catch (RuntimeException e) {
            // Diagnostics only: e.g. its view gone
        }
    }

    /**
     * A frame of the window was drawn, on the frames' thread: the main thread's part of it (its input, animation, layout and measure,
     * draw and sync), kept when it's the longest of the watch and MIN_HOLD_MS at least
     */
    private static void onFrameMetrics(FrameMetrics metrics) {
        long inputMs = toMs(metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION));
        long animationMs = toMs(metrics.getMetric(FrameMetrics.ANIMATION_DURATION));
        long layoutMs = toMs(metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION));
        long drawMs = toMs(metrics.getMetric(FrameMetrics.DRAW_DURATION));
        long syncMs = toMs(metrics.getMetric(FrameMetrics.SYNC_DURATION));
        long mainMs = inputMs + animationMs + layoutMs + drawMs + syncMs;

        if (mainMs < MIN_HOLD_MS) {
            return;
        }

        synchronized (sFrameLock) {
            if (mainMs <= sLongestFrameMs) {
                return;
            }

            sLongestFrameMs = mainMs;
            // E.g. "input 0 ms, animation 12 ms, layout 1412 ms, draw 230 ms, sync 4 ms, first draw"
            sLongestFrame = String.format(Locale.US, "input %d ms, animation %d ms, layout %d ms, draw %d ms, sync %d ms%s", inputMs,
                    animationMs, layoutMs, drawMs, syncMs, metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1 ? ", first draw" : "");
            sLongestFrameAtMs = sClock.now();
        }
    }

    private static long toMs(long ns) {
        return ns > 0 ? ns / 1_000_000 : 0;
    }

    /**
     * Of a hold by a Choreographer frame, what the frame did (see #onFrameMetrics), when its times came within FRAME_MATCH_MS of the
     * hold's end. Null for another hold, or no frame that long.
     *
     * @param heldBy the message, as the looper tells it
     * @param heldAtMs when the hold ended, now for one going on
     */
    @Nullable
    private static String describeHoldFrame(@Nullable String heldBy, long heldAtMs) {
        if (heldBy == null || !heldBy.contains("Choreographer")) {
            return null;
        }

        synchronized (sFrameLock) {
            if (sLongestFrame != null && Math.abs(sLongestFrameAtMs - heldAtMs) <= FRAME_MATCH_MS) {
                return sLongestFrame;
            }

            // Why it can't say: 9NVXJQCW #1's 8.5 s "Choreographer frame" came with nothing of what the frame did (see
            // #describeUntimedFrame)
            return describeUntimedFrame(sLongestFrame != null ? sLongestFrameAtMs - heldAtMs : null, sTimedWindow != null
                    && sTimedWindow.get() != null);
        }
    }

    /**
     * Of a hold by a Choreographer frame whose times weren't found: e.g. "not timed: no frame that long of the window timed (another
     * window's, e.g. a dialog)", "not timed: no window timed"
     *
     * @param longestFromHoldMs how long after the hold the longest frame timed came (before it, negative), null for none timed
     * @param isWindowTimed a window's frames are timed now (see #timeFrames)
     */
    @VisibleForTesting
    static String describeUntimedFrame(@Nullable Long longestFromHoldMs, boolean isWindowTimed) {
        if (longestFromHoldMs != null) {
            return String.format(Locale.US, "not timed: the longest frame timed came %.1f s %s it", Math.abs(longestFromHoldMs) / 1_000f,
                    longestFromHoldMs < 0 ? "before" : "after");
        }

        return isWindowTimed ? "not timed: no frame that long of the window timed (another window's, e.g. a dialog)"
                : "not timed: no window timed";
    }

    /**
     * The player screen opens for a video: watched till #takeScreenHold, or SCREEN_WATCH_MS at most
     */
    public static void onScreenOpening() {
        sScreenLongestMs = 0;
        sScreenLongest = null;
        sScreenLongestAt = null;
        sScreenFromMs = sClock.now();

        try {
            Looper looper = Looper.getMainLooper();

            if (sHandler == null) {
                sHandler = new android.os.Handler(looper);
            }

            sHandler.removeCallbacks(sStopScreen);
            sHandler.postDelayed(sStopScreen, SCREEN_WATCH_MS);

            if (!sIsWatching && !sIsScreenWatching && !sIsFormatsWatching) {
                // Its first line is of the message going on now: not timed
                sDispatchMs = -1;
                sDispatching = null;
            }

            looper.setMessageLogging(sPrinter);
            MainThreadSampler.start();
            sIsScreenWatching = true;
        } catch (RuntimeException e) {
            // Diagnostics only
            sIsScreenWatching = false;
        }
    }

    /**
     * The player screen opened: the longest message while it did, e.g. "held 4.6 s by Handler (android.app.ActivityThread$H) null:
     * 159". The one going on now counts (the screen is told from inside it). One of MainThreadSampler#LONG_HOLD_MS or more says where the
     * main thread was in it, too. Null under MIN_HOLD_MS, or when not watched.
     */
    @Nullable
    public static String takeScreenHold() {
        String hold = getScreenHold();
        stopScreen();

        return hold;
    }

    /**
     * As #takeScreenHold, of a screen still being made: the watch goes on
     */
    @Nullable
    public static String getScreenHold() {
        if (!sIsScreenWatching) {
            return null;
        }

        long goingMs = sDispatchMs >= 0 && sDispatchMs >= sScreenFromMs ? sClock.now() - sDispatchMs : 0;
        long heldMs = Math.max(sScreenLongestMs, goingMs);
        boolean isEnded = heldMs == sScreenLongestMs;

        if (heldMs < MIN_HOLD_MS) {
            return null;
        }

        String heldAt = heldMs < MainThreadSampler.LONG_HOLD_MS ? null : isEnded ? sScreenLongestAt : MainThreadSampler.getSampled();

        return String.format(java.util.Locale.US, "held %.1f s by %s%s", heldMs / 1_000f, shorten(isEnded ? sScreenLongest : sDispatching),
                heldAt != null ? ", in " + heldAt : "");
    }

    /**
     * The player's engine is up and the video's formats are to reach it: the main thread's messages till then are watched, till
     * #takeFormatsWait or FORMATS_WATCH_MS at most
     */
    public static void onFormatsWaiting() {
        sFormatsMessages = 0;
        sFormatsLongestMs = 0;
        sFormatsLongest = null;
        sFormatsEach.clear();
        sFormatsOwnMs = -1;
        sFormatsFromMs = sClock.now();

        try {
            Looper looper = Looper.getMainLooper();

            if (sHandler == null) {
                sHandler = new android.os.Handler(looper);
            }

            sHandler.removeCallbacks(sStopFormats);
            sHandler.postDelayed(sStopFormats, FORMATS_WATCH_MS);

            if (!sIsWatching && !sIsScreenWatching && !sIsFormatsWatching) {
                // Its first line is of the message going on now: not timed
                sDispatchMs = -1;
                sDispatching = null;
            }

            looper.setMessageLogging(sPrinter);
            MainThreadSampler.start();
            sIsFormatsWatching = true;
        } catch (RuntimeException e) {
            // Diagnostics only
            sIsFormatsWatching = false;
        }
    }

    /**
     * The formats reached the player (told from inside the message that brought them, not counted): the messages that ran before it since
     * #onFormatsWaiting, e.g. "4 messages before, the longest 85 ms by Handler (android.view.Choreographer$FrameHandler)…", then each
     * one in the order they ran with its time (see sFormatsEach), after how long the message the engine came up in ran on: "; 12 ms
     * left of the engine's message, then ActivityThread$H 159 3 ms, Choreographer$FrameHandler
     * Choreographer$FrameDisplayEventReceiver 85 ms, …, 2 more". With none ahead (brought at the queue's front, see
     * VideoLoaderController#takeFormatInfoObserve): "no messages before, 12 ms left of the engine's message". Null when not watched,
     * or brought inside the message the watch began in.
     */
    @Nullable
    public static String takeFormatsWait() {
        if (!sIsFormatsWatching) {
            return null;
        }

        int messages = sFormatsMessages;
        long longestMs = sFormatsLongestMs;
        String longest = sFormatsLongest;
        long ownMs = sFormatsOwnMs;
        StringBuilder each = new StringBuilder();

        for (String message : sFormatsEach) {
            each.append(each.length() > 0 ? ", " : "").append(message);
        }

        if (messages > sFormatsEach.size()) {
            each.append(", ").append(messages - sFormatsEach.size()).append(" more");
        }

        stopFormats();

        if (messages == 0) {
            return ownMs >= 0 ? String.format(Locale.US, "no messages before, %d ms left of the engine's message", ownMs) : null;
        }

        return String.format(java.util.Locale.US, "%d message%s before, the longest %d ms by %s; %s%s", messages, messages == 1 ? "" : "s",
                longestMs, shorten(longest),
                ownMs >= 0 ? String.format(Locale.US, "%d ms left of the engine's message, then ", ownMs) : "", each);
    }

    /**
     * A message by its handler and what it runs, their packages gone: "Choreographer$FrameHandler
     * Choreographer$FrameDisplayEventReceiver", "ActivityThread$H 159" (no callback: the message's what), "Handler
     * HandlerScheduler$ScheduledRunnable (VideoLoaderController$$ExternalSyntheticLambda3)" (an Rx task: what it delivers to). As the
     * looper tells it, without the hash codes, when it reads as neither.
     */
    @VisibleForTesting
    static String brief(@Nullable String message) {
        String text = shorten(message);
        Matcher matcher = MESSAGE.matcher(text);

        if (!matcher.matches()) {
            return text;
        }

        String callback = matcher.group(2);
        String rxTask = matcher.group(5);

        return simpleName(matcher.group(1)) + " " + ("null".equals(callback) ? matcher.group(3) : simpleName(callback))
                + (rxTask != null ? " (" + simpleName(rxTask) + ")" : "");
    }

    /**
     * Of a class's name, what follows its package
     */
    private static String simpleName(String name) {
        return name.substring(name.lastIndexOf('.') + 1);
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
        stopTimingFrames();
        stopLogging();
    }

    private static void stopFormats() {
        if (!sIsFormatsWatching) {
            return;
        }

        sIsFormatsWatching = false;
        sFormatsMessages = 0;
        sFormatsLongestMs = 0;
        sFormatsLongest = null;
        sFormatsEach.clear();
        sFormatsOwnMs = -1;

        if (sHandler != null) {
            sHandler.removeCallbacks(sStopFormats);
        }

        stopLogging();
    }

    private static void stopScreen() {
        if (!sIsScreenWatching) {
            return;
        }

        sIsScreenWatching = false;
        sScreenLongestMs = 0;
        sScreenLongest = null;
        sScreenLongestAt = null;

        if (sHandler != null) {
            sHandler.removeCallbacks(sStopScreen);
        }

        stopLogging();
    }

    /**
     * Neither watch goes on: the looper builds no line for its messages
     */
    private static void stopLogging() {
        if (sIsWatching || sIsScreenWatching || sIsFormatsWatching) {
            return;
        }

        sDispatchMs = -1;
        sDispatching = null;
        MainThreadSampler.stop();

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
            MainThreadSampler.onDispatch(sDispatchMs);
        } else if (line.startsWith(FINISHED) && sDispatchMs < 0) {
            // Of the message a watch began in: the formats' wait begins with what's left of it
            onFormatsOwnMessageEnded();
        } else if (line.startsWith(FINISHED)) {
            long heldMs = sClock.now() - sDispatchMs;
            // Where it was as it ran, for a hold's (see MainThreadSampler)
            String heldAt = MainThreadSampler.onFinished();
            boolean isRxTask = sDispatching != null && sDispatching.contains(MainThreadRxTasks.SCHEDULED_RUNNABLE);
            boolean isFormatsMessage = sIsFormatsWatching && sDispatchMs >= sFormatsFromMs;

            if (heldMs >= MIN_HOLD_MS) {
                sRecentHolds.addLast(new long[]{sClock.now(), heldMs});
                pruneRecentHolds(sClock.now());
            }

            if (isRxTask) {
                // An Rx task's: which one, as the looper says only Rx's runnable (see MainThreadRxTasks). Only a hold's and a message's
                // ahead of the formats (each of those is told, see #takeFormatsWait): it's looked up.
                String rxTask = heldMs >= MIN_HOLD_MS || isFormatsMessage ? MainThreadRxTasks.takeLast() : null;

                if (rxTask != null) {
                    sDispatching = sDispatching + " (" + rxTask + ")";
                } else {
                    MainThreadRxTasks.clearLast();
                }
            }

            if (sIsWatching && sDispatchMs >= sPreparedMs && heldMs > sLongestMs) {
                sLongestMs = heldMs;
                sLongest = sDispatching;
                sLongestAtMs = sClock.now();
                sLongestAt = heldMs >= MIN_HOLD_MS ? heldAt : null;
                // What it drew, as it ends: only of a hold that's told
                sLongestUi = heldMs >= MIN_HOLD_MS ? describeUi() : null;
            }

            if (sIsScreenWatching && sDispatchMs >= sScreenFromMs && heldMs > sScreenLongestMs) {
                sScreenLongestMs = heldMs;
                sScreenLongest = sDispatching;
                sScreenLongestAt = heldAt;
            }

            if (isFormatsMessage) {
                sFormatsMessages++;

                if (sFormatsEach.size() < FORMATS_EACH_MAX) {
                    sFormatsEach.add(brief(sDispatching) + " " + heldMs + " ms");
                }

                if (heldMs >= sFormatsLongestMs) {
                    sFormatsLongestMs = heldMs;
                    sFormatsLongest = sDispatching;
                }
            } else {
                // Began before the formats' watch (another watch saw it begin)
                onFormatsOwnMessageEnded();
            }

            sDispatchMs = -1;
            sDispatching = null;
        }
    }

    /**
     * The message the formats' watch began in ended (see sFormatsOwnMs): how long it ran on from there, told once
     */
    private static void onFormatsOwnMessageEnded() {
        if (sIsFormatsWatching && sFormatsOwnMs < 0 && sFormatsMessages == 0) {
            sFormatsOwnMs = Math.max(0, sClock.now() - sFormatsFromMs);
        }
    }

    /**
     * The longest hold of the main thread, MIN_HOLD_MS and more, that went on at fromMs or after (in the clock's time, elapsed
     * realtime): of the ones that ended in the last HOLD_HISTORY_MS, and the one going on now. For drops that came with one (see
     * PlaybackHealth): addDetails tells the longest since the prepare, which may be long before them. 0 for none, and when not watched
     * (holds are seen while a watch goes on only). On the main thread.
     */
    public static long getLongestHoldSince(long fromMs) {
        long now = sClock.now();
        pruneRecentHolds(now);
        long longestMs = 0;

        for (long[] hold : sRecentHolds) {
            if (hold[0] >= fromMs) {
                longestMs = Math.max(longestMs, hold[1]);
            }
        }

        long goingMs = sDispatchMs >= 0 && now >= fromMs ? now - sDispatchMs : 0;

        return goingMs >= MIN_HOLD_MS ? Math.max(longestMs, goingMs) : longestMs;
    }

    private static void pruneRecentHolds(long now) {
        for (Iterator<long[]> holds = sRecentHolds.iterator(); holds.hasNext(); ) {
            if (now - holds.next()[0] > HOLD_HISTORY_MS) {
                holds.remove();
            } else {
                break; // the oldest first
            }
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

        boolean isGoing = heldMs != sLongestMs;
        String heldBy = isGoing ? sDispatching : sLongest;
        failure.detail("mainThreadHoldMs", heldMs);
        failure.detail("mainThreadHeldBy", heldBy);
        // When it ended (0 for one going on), and what the screen showed then
        failure.detail("mainThreadHoldAgoMs", isGoing ? 0 : sLongestAtMs >= 0 ? sClock.now() - sLongestAtMs : null);
        failure.detail("mainThreadHoldUi", isGoing ? describeUi() : sLongestUi);
        // Where the main thread was in it, the app's frames (see MainThreadSampler): its message names a lambda's class, not its code
        failure.detail("mainThreadHeldAt", isGoing ? MainThreadSampler.getSampled() : sLongestAt);
        // A Choreographer frame's: what the frame did, e.g. "input 0 ms, animation 12 ms, layout 1412 ms, draw 230 ms, sync 4 ms"
        String frame = describeHoldFrame(heldBy, isGoing ? sClock.now() : sLongestAtMs);

        if (frame != null) {
            failure.detail("mainThreadHoldFrame", frame);
        }
    }

    @Nullable
    private static String describeUi() {
        UiDescriber describer = sUiDescriber != null ? sUiDescriber.get() : null;

        try {
            return describer != null ? describer.describeUi() : null;
        } catch (RuntimeException e) {
            // Diagnostics only: e.g. a view torn down meanwhile
            return null;
        }
    }

    /**
     * The state of a test, or of a run before it
     */
    @VisibleForTesting
    static void resetForTesting() {
        stop();
        stopScreen();
        stopFormats();
        sFormatsFromMs = -1;
        sLongestMs = 0;
        sLongest = null;
        sLongestAtMs = -1;
        sLongestUi = null;
        sLongestAt = null;
        sUiDescriber = null;
        sPreparedMs = -1;
        sScreenFromMs = -1;
        sWindow = null;
        sTimedWindow = null;
        sRecentHolds.clear();

        synchronized (sFrameLock) {
            sLongestFrameMs = 0;
            sLongestFrame = null;
            sLongestFrameAtMs = -1;
        }

        sClock = SystemClock::elapsedRealtime;
    }
}
