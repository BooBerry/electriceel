package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.reflect.Field;

import io.reactivex.plugins.RxJavaPlugins;

/**
 * The Rx task the main thread ran last, for a hold of it (see MainThreadHolds): the looper names only Rx's own runnable,
 * "io.reactivex.android.schedulers.HandlerScheduler$ScheduledRunnable". SVSS1QSG #1-#2: holds of 2.1-2.4 s with a heap at 250 of 256 MB,
 * and nothing told which task ran. Told by what the task delivers to: the subscriber's own class, e.g. a presenter's lambda.
 */
public final class MainThreadRxTasks {
    /**
     * The looper's name of Rx's runnable on the main thread
     */
    static final String SCHEDULED_RUNNABLE = "HandlerScheduler$ScheduledRunnable";
    /**
     * The fields Rx's tasks and observers hold what they run or deliver to in, in the order looked at
     */
    private static final String[] INNER_FIELDS = {"decoratedRun", "run", "task", "downstream", "actual", "observer", "parent"};
    /**
     * The fields of Rx's lambda observers, whose classes are the subscriber's
     */
    private static final String[] CALLBACK_FIELDS = {"onNext", "onSuccess", "onComplete", "onError"};
    private static final int MAX_DEPTH = 8;
    @Nullable
    private static volatile Thread sMainThread;
    /**
     * The task the main thread ran last, null for none since it was taken
     */
    @Nullable
    private static volatile Object sLast;

    private MainThreadRxTasks() {
    }

    /**
     * Every Rx task is wrapped: one that runs on the main thread is kept, till the next
     */
    public static void install() {
        sMainThread = Looper.getMainLooper().getThread();
        RxJavaPlugins.setScheduleHandler(Tagged::new);
    }

    /**
     * The task the main thread ran last: the subscriber's class, else the task's own. Null for none. Taken once.
     */
    @Nullable
    static String takeLast() {
        Object last = sLast;
        sLast = null;

        return last != null ? describe(last) : null;
    }

    /**
     * The task the main thread ran last isn't asked for (a short hold's)
     */
    static void clearLast() {
        sLast = null;
    }

    @VisibleForTesting
    static String describe(Object task) {
        Object current = task;

        for (int depth = 0; depth < MAX_DEPTH && current != null; depth++) {
            String name = current.getClass().getName();

            if (!name.startsWith("io.reactivex.")) {
                return name;
            }

            Object callback = findField(current, CALLBACK_FIELDS);

            if (callback != null && !callback.getClass().getName().startsWith("io.reactivex.")) {
                return callback.getClass().getName();
            }

            current = findField(current, INNER_FIELDS);
        }

        return task.getClass().getName();
    }

    @Nullable
    private static Object findField(Object object, String[] names) {
        for (Class<?> type = object.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (String name : names) {
                try {
                    Field field = type.getDeclaredField(name);
                    field.setAccessible(true);
                    Object value = field.get(object);

                    if (value != null && value != object) {
                        return value;
                    }
                } catch (NoSuchFieldException | IllegalAccessException | RuntimeException e) {
                    // Not this one's
                }
            }
        }

        return null;
    }

    private static final class Tagged implements Runnable {
        private final Runnable mTask;

        Tagged(Runnable task) {
            mTask = task;
        }

        @Override
        public void run() {
            if (Thread.currentThread() == sMainThread) {
                sLast = mTask;
            }

            mTask.run();
        }
    }
}
