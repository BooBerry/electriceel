package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import io.reactivex.functions.Consumer;
import io.reactivex.internal.functions.Functions;
import io.reactivex.internal.observers.LambdaObserver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * SVSS1QSG #1-#2: main-thread holds of 2.1-2.4 s named only "HandlerScheduler$ScheduledRunnable". The task is told by what it delivers to.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MainThreadRxTasksTest {
    @Test
    public void anRxObserverIsToldByItsSubscribersCallback() {
        Consumer<Object> onNext = value -> { };
        LambdaObserver<Object> observer = new LambdaObserver<>(onNext, Functions.ON_ERROR_MISSING, Functions.EMPTY_ACTION,
                Functions.emptyConsumer());

        assertEquals(onNext.getClass().getName(), MainThreadRxTasks.describe(observer));
        assertTrue(MainThreadRxTasks.describe(observer).startsWith(MainThreadRxTasksTest.class.getName()));
    }

    @Test
    public void anAppsOwnTaskIsToldByItsClass() {
        Runnable task = new AppTask();

        assertEquals(AppTask.class.getName(), MainThreadRxTasks.describe(task));
    }

    private static final class AppTask implements Runnable {
        @Override
        public void run() {
        }
    }
}
