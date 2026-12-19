package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the main thread is while a message holds it (see MainThreadHolds): its stack sampled once, when the message has run
 * MainThreadHolds#MIN_HOLD_MS, the app's frames on top of it kept, e.g. "AiSListManager.applyData:977 < AiSListManager.lambda$load$3:931".
 * A hold told by its message alone says its handler and callback, and a lambda's callback can't be placed in the code: QZYS3XHS #1's
 * 711 ms, 2 s before a cold start's frame drops, was "AiSListManager$$ExternalSyntheticLambda9". Sampled on a thread of its own while
 * the looper's messages are watched (see MainThreadHolds#onLine).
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
        String sampled = sSampledCount == sDispatchCount ? sSampled : null;
        sDispatchMs = -1;

        return sampled;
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

        if (dispatchMs >= 0 && count != sSampledCount && MainThreadHolds.sClock.now() - dispatchMs >= MainThreadHolds.MIN_HOLD_MS) {
            String frames = describe(Looper.getMainLooper().getThread().getStackTrace());

            // Still the same message: one that ended meanwhile isn't where it is now
            if (count == sDispatchCount) {
                sSampled = frames;
                sSampledCount = count;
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

            String simpleName = className.substring(className.lastIndexOf('.') + 1);
            frames.add(simpleName + "." + frame.getMethodName() + (frame.getLineNumber() > 0 ? ":" + frame.getLineNumber() : ""));

            if (frames.size() >= MAX_FRAMES) {
                break;
            }
        }

        if (frames.isEmpty()) {
            return null;
        }

        StringBuilder result = new StringBuilder();

        for (String frame : frames) {
            result.append(result.length() > 0 ? " < " : "").append(frame);
        }

        return result.toString();
    }
}
