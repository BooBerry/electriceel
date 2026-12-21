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

    /**
     * DMSTNYZ2 #1, WJC1078J #1: a start whose request hung waited 20 s, and its reload played in 0.8 s. Found hung, it's acted on from
     * 10 s, checked every 2 s on; the stalls after it aren't checked so.
     */
    @Test
    public void aHungStartIsActedOnFrom10Seconds() {
        boolean[] isHung = {false};
        long[] hungStartMs = {0};
        BufferingDetector[] detectors = new BufferingDetector[1];
        BufferingDetector detector = new BufferingDetector(new BufferingDetector.OnLongBuffering() {
            @Override
            public void onLongBuffering() {
                mStalls++;
                hungStartMs[0] = detectors[0].takeHungStartMs();
            }

            @Override
            public boolean isStartHung() {
                return isHung[0];
            }
        });
        detectors[0] = detector;
        detector.start();
        detector.onStartBuffering();
        idle(Duration.ofSeconds(11));
        assertEquals(0, mStalls);

        isHung[0] = true;
        idle(Duration.ofMillis(999));
        assertEquals(0, mStalls);
        idle(Duration.ofMillis(1));
        assertEquals(1, mStalls);
        assertEquals(12_000, hungStartMs[0]);
        // Read once, in the long buffering it came with
        assertEquals(-1, detector.takeHungStartMs());

        // Played: a stall after it is timed in full
        detector.onStartBuffering();
        detector.onStopBuffering();
        detector.onStartBuffering();
        idle(Duration.ofMillis(19_999));
        assertEquals(1, mStalls);
        idle(Duration.ofMillis(1));
        assertEquals(2, mStalls);
        assertEquals(-1, hungStartMs[0]);
    }

    /**
     * 0A4V80D1 #1: a 4K60 stalled 21.7 s on a load that came at a quarter of real time, lowered only at 20 s. A stall whose loads can't
     * keep up is acted on from 10 s, checked every 2 s on; a start isn't checked so.
     */
    @Test
    public void aHopelessStallIsActedOnFrom10Seconds() {
        boolean[] isHopeless = {true};
        long[] stallMs = {0};
        BufferingDetector[] detectors = new BufferingDetector[1];
        BufferingDetector detector = new BufferingDetector(new BufferingDetector.OnLongBuffering() {
            @Override
            public void onLongBuffering() {
                mStalls++;
                stallMs[0] = detectors[0].takeHopelessStallMs();
            }

            @Override
            public boolean isStallHopeless() {
                return isHopeless[0];
            }
        });
        detectors[0] = detector;
        detector.start();
        detector.onStartBuffering();
        idle(Duration.ofSeconds(19));
        // The start's: not checked so
        assertEquals(0, mStalls);
        detector.onStopBuffering();

        isHopeless[0] = false;
        detector.onStartBuffering();
        idle(Duration.ofSeconds(11));
        assertEquals(0, mStalls);

        isHopeless[0] = true;
        idle(Duration.ofMillis(999));
        assertEquals(0, mStalls);
        idle(Duration.ofMillis(1));
        assertEquals(1, mStalls);
        assertEquals(12_000, stallMs[0]);
        // Read once, in the long buffering it came with
        assertEquals(-1, detector.takeHopelessStallMs());
    }

    /**
     * YBVDMEDF #14: a start's 20 s ran out 0.3 s after its first frame, as it sought to its keyframe, and the reload played in 0.22 s.
     * Seeking on after a frame, it has at least 5 s left; one with more left keeps its time (PB228QS1: a keyframe seek 9.8 s in).
     */
    @Test
    public void aStartSeekingOnAfterAFrameHasSomeTimeLeft() {
        mDetector.start();
        mDetector.onStartBuffering();
        idle(Duration.ofMillis(19_700));
        mDetector.onStartSeekAfterFrame();
        idle(Duration.ofMillis(4_999));
        assertEquals(0, mStalls);
        idle(Duration.ofMillis(1));
        assertEquals(1, mStalls);

        mDetector.start();
        mDetector.onStartBuffering();
        idle(Duration.ofMillis(9_800));
        mDetector.onStartSeekAfterFrame();
        idle(Duration.ofMillis(10_200));
        assertEquals(2, mStalls);
    }

    /**
     * DC36KVQY #1: the user's five skips in a start's first 7 s, and the start was taken for hung 2.7 s after the last one. The user's
     * seek times the start's wait again from it, the hang's check and the long buffering both.
     */
    @Test
    public void aUsersSeekDuringTheStartTimesItsWaitAgain() {
        boolean[] isHung = {true};
        BufferingDetector detector = new BufferingDetector(new BufferingDetector.OnLongBuffering() {
            @Override
            public void onLongBuffering() {
                mStalls++;
            }

            @Override
            public boolean isStartHung() {
                return isHung[0];
            }
        });
        detector.start();
        detector.onStartBuffering();
        idle(Duration.ofSeconds(7));
        detector.onStartUserSeek();

        idle(Duration.ofMillis(9_999));
        assertEquals(0, mStalls);
        idle(Duration.ofMillis(1));
        assertEquals(1, mStalls);

        // Not hung: the long buffering comes 20 s after the seek
        isHung[0] = false;
        detector.start();
        detector.onStartBuffering();
        idle(Duration.ofSeconds(15));
        detector.onStartUserSeek();
        idle(Duration.ofMillis(19_999));
        assertEquals(1, mStalls);
        idle(Duration.ofMillis(1));
        assertEquals(2, mStalls);
    }
}
