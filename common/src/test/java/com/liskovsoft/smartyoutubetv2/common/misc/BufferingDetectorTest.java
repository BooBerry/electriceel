package com.liskovsoft.smartyoutubetv2.common.misc;

import android.os.Looper;

import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

/**
 * The long stall: 20 s of buffering in all within a minute (see BufferingDetector)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class BufferingDetectorTest {
    private int mStalls;
    private final BufferingDetector mDetector = new BufferingDetector(() -> mStalls++);

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * XH499Y5E #2: a 29.8 s start's 18 s of loading counted, and a format switch's 1.2 s rebuffer 15 s later was called a stall. The
     * start's loading has its own timer: the stalls after it are added up from its first play.
     */
    @Test
    public void theStartsLoadingDoesntCountTowardTheStalls() {
        mDetector.start();
        mDetector.onStartBuffering();
        idle(Duration.ofSeconds(18));
        mDetector.onStopBuffering();
        idle(Duration.ofSeconds(15));

        mDetector.onStartBuffering();
        idle(Duration.ofSeconds(3));
        assertEquals(0, mStalls);

        idle(Duration.ofSeconds(18));
        assertEquals(1, mStalls);
    }

    /**
     * Played since: a stall after the start is timed, as before
     */
    @Test
    public void aStallAfterTheStartIsTimed() {
        mDetector.start();
        mDetector.onStopBuffering();

        mDetector.onStartBuffering();
        idle(Duration.ofSeconds(19));
        assertEquals(0, mStalls);

        idle(Duration.ofSeconds(2));
        assertEquals(1, mStalls);
    }

    /**
     * Stalls within a minute add up, as before
     */
    @Test
    public void stallsAfterTheStartAddUp() {
        mDetector.start();
        mDetector.onStopBuffering();

        mDetector.onStartBuffering();
        idle(Duration.ofSeconds(15));
        mDetector.onStopBuffering();
        idle(Duration.ofSeconds(5));
        mDetector.onStartBuffering();
        idle(Duration.ofSeconds(4));
        assertEquals(0, mStalls);

        idle(Duration.ofSeconds(2));
        assertEquals(1, mStalls);
    }

    private static void idle(Duration duration) {
        shadowOf(Looper.getMainLooper()).idleFor(duration);
    }
}
