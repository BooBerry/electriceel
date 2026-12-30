package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Where the main thread is while a message holds it (see MainThreadHolds): its stack sampled once, when the message has run
 * MainThreadHolds#MIN_HOLD_MS, the app's frames on top of it kept, e.g. "AiSListManager.applyData:977 < AiSListManager.lambda$load$3:931".
 * A hold told by its message alone says its handler and callback, and a lambda's callback can't be placed in the code: QZYS3XHS #1's
 * 711 ms, 2 s before a cold start's frame drops, was "AiSListManager$$ExternalSyntheticLambda9". Sampled on a thread of its own while
 * the looper's messages are watched (see MainThreadHolds#onLine).
 * <p>
 * One that goes on for LONG_HOLD_MS is looked at again, then each LONG_HOLD_MS, MAX_SAMPLES in all, with the platform's frames on top
 * too, e.g. "PlaybackFragment.onCreate:120; at 5.0 s: BinderProxy.transactNative < … < PlaybackFragment.onCreate:131": what it was in at
 * 250 ms isn't what kept it for 26 s (TSXEVZD3: a player screen of 26.1 s, and one not made in 61 s).
 */
final class MainThreadSampler {
    /**
     * How often the message going on is looked at
     */
    private static final long CHECK_MS = 100;
    /**
     * The app's frames kept, the innermost first
     */
    @VisibleForTesting
    static final int MAX_FRAMES = 3;
    static final long LONG_HOLD_MS = 5_000;
    private static final int MAX_SAMPLES = 4;
    /**
     * Of a long hold's sample, the frames on top of the stack told whosever they are (see #describeTop)
     */
    @VisibleForTesting
    static final int MAX_TOP_FRAMES = 4;
    private static final String APP_PACKAGE = "com.liskovsoft.";
    /**
     * The message going on: when its dispatch began (MainThreadHolds' clock), -1 for none, and its count. Written on the main thread.
     */
    private static volatile long sDispatchMs = -1;
    private static volatile int sDispatchCount;
    /**
     * The sample taken of the message of that count, null for none yet
     */
    private static volatile int sSampledCount = -1;
    @Nullable
    private static volatile String sSampled;
    /**
     * Of that message, how many samples were taken, and the last long one's frames. On the sampler's thread.
     */
    private static int sSamples;
    @Nullable
    private static String sLastTop;
    @Nullable
    private static Handler sHandler;
    private static final Runnable sCheck = MainThreadSampler::check;

    private MainThreadSampler() {
    }

    /**
     * A message's dispatch began. On the main thread.
     */
    static void onDispatch(long nowMs) {
        sDispatchCount++;
        sDispatchMs = nowMs;
    }

    /**
     * Its dispatch ended: where the main thread was in it, when it ran long enough to be sampled, null otherwise. On the main thread.
     */
    @Nullable
    static String onFinished() {
        String sampled = getSampled();
        sDispatchMs = -1;

        return sampled;
    }

    /**
     * Where the main thread was so far in the message going on, null for not sampled (yet). On the main thread.
     */
    @Nullable
    static String getSampled() {
        return sSampledCount == sDispatchCount ? sSampled : null;
    }

    /**
     * The looper's messages are watched: sampled from now
     */
    static synchronized void start() {
        if (sHandler != null) {
            return;
        }

        try {
            HandlerThread thread = new HandlerThread("MainThreadSampler");
            thread.start();
            sHandler = new Handler(thread.getLooper());
            sHandler.postDelayed(sCheck, CHECK_MS);
        } catch (RuntimeException e) {
            // Diagnostics only
            sHandler = null;
        }
    }

    /**
     * Not watched anymore: no more samples
     */
    static synchronized void stop() {
        Handler handler = sHandler;
        sHandler = null;
        sDispatchMs = -1;

        if (handler != null) {
            handler.removeCallbacks(sCheck);
            handler.getLooper().quitSafely();
        }
    }

    private static void check() {
        long dispatchMs = sDispatchMs;
        int count = sDispatchCount;

        long heldMs = dispatchMs >= 0 ? MainThreadHolds.sClock.now() - dispatchMs : -1;
        boolean isFirst = count != sSampledCount;

        if (heldMs >= (isFirst ? MainThreadHolds.MIN_HOLD_MS : LONG_HOLD_MS * sSamples) && (isFirst || sSamples < MAX_SAMPLES)) {
            StackTraceElement[] stack = Looper.getMainLooper().getThread().getStackTrace();

            // Still the same message: one that ended meanwhile isn't where it is now
            if (count == sDispatchCount) {
                if (isFirst) {
                    sSamples = 1;
                    sLastTop = null;
                    sSampled = describe(stack);
                    sSampledCount = count;
                } else {
                    String top = describeTop(stack);
                    sSamples++;
                    sSampled = addSample(sSampled, top.equals(sLastTop) ? "the same" : top, heldMs);
                    sLastTop = top;
                }
            }
        }

        synchronized (MainThreadSampler.class) {
            if (sHandler != null) {
                sHandler.postDelayed(sCheck, CHECK_MS);
            }
        }
    }

    /**
     * The app's frames on top of the stack, MAX_FRAMES at most, e.g. "AiSListManager.applyData:977 < HiddenVideoResolver.resolve:183":
     * null for none (e.g. the framework's own work, a layout)
     */
    @VisibleForTesting
    @Nullable
    static String describe(StackTraceElement[] stack) {
        List<String> frames = new ArrayList<>(MAX_FRAMES);

        for (StackTraceElement frame : stack) {
            String className = frame.getClassName();

            if (!className.startsWith(APP_PACKAGE) || className.startsWith(MainThreadHolds.class.getName())
                    || className.startsWith(MainThreadSampler.class.getName())) {
                continue;
            }

            frames.add(describe(frame));

            if (frames.size() >= MAX_FRAMES) {
                break;
            }
        }

        return frames.isEmpty() ? null : join(frames);
    }

    /**
     * The frames on top of the stack, MAX_TOP_FRAMES at most, whosever they are, then the app's when none of those is, e.g.
     * "BinderProxy.transactNative < BinderProxy.transact:571 < … < PlaybackFragment.onCreate:131"
     */
    @VisibleForTesting
    static String describeTop(StackTraceElement[] stack) {
        List<String> frames = new ArrayList<>(MAX_TOP_FRAMES);
        boolean hasApp = false;

        for (int i = 0; i < stack.length && i < MAX_TOP_FRAMES; i++) {
            frames.add(describe(stack[i]));
            hasApp |= stack[i].getClassName().startsWith(APP_PACKAGE);
        }

        String app = hasApp ? null : describe(stack);

        return join(frames) + (app != null ? " < … < " + app : "");
    }

    /**
     * E.g. "PlaybackFragment.onCreate:120; at 5.0 s: the same"
     *
     * @param sampled so far, null for no frames of the app's in the first
     */
    @VisibleForTesting
    static String addSample(@Nullable String sampled, String frames, long heldMs) {
        return (sampled != null ? sampled + "; " : "") + String.format(Locale.US, "at %.1f s: %s", heldMs / 1_000f, frames);
    }

    private static String describe(StackTraceElement frame) {
        String className = frame.getClassName();

        return className.substring(className.lastIndexOf('.') + 1) + "." + frame.getMethodName()
                + (frame.getLineNumber() > 0 ? ":" + frame.getLineNumber() : "");
    }

    private static String join(List<String> frames) {
        StringBuilder result = new StringBuilder();

        for (String frame : frames) {
            result.append(result.length() > 0 ? " < " : "").append(frame);
        }

        return result.toString();
    }
}
