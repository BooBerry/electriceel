package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Every codec's 1080p dropped frames at 75 or more a second on the Sansui, the Changhong and the Sony TV, and kept up with 60. An AVC
 * video's are thinned to 60, then 45, where the screen gets fewer new pictures than that gives it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FrameThinningTest {
    private static final String VIDEO = "TIJtak4XU94";

    @Before
    @After
    public void reset() {
        FrameThinning.onNewVideo();
    }

    @Test
    public void onlyAvcOfTooManyFramesASecondAtTheSpeedIsThinned() {
        assertTrue(FrameThinning.canThin("avc", 60, 2));
        assertTrue(FrameThinning.canThin("avc", 50, 1.5f));
        assertFalse(FrameThinning.canThin("vp9", 60, 2));
        assertFalse(FrameThinning.canThin("av1", 60, 2));
        assertFalse(FrameThinning.canThin(null, 60, 2));
        // 60 a second or less
        assertFalse(FrameThinning.canThin("avc", 30, 2));
        assertFalse(FrameThinning.canThin("avc", 60, 1));
        // At 1x, whatever the rate
        assertFalse(FrameThinning.canThin("avc", 120, 1));
        // Not known
        assertFalse(FrameThinning.canThin("avc", -1, 2));
    }

    /**
     * A Fire TV Stick 4K's 60 Hz screen: 50 new pictures a second thinned to 60, 44 to 45, whatever is dropped
     */
    @Test
    public void onlyWhatTheScreenGetsMoreOfIsThinned() {
        assertEquals(0, drop(55.1f, 60));
        assertEquals(0, drop(50, 60));
        assertEquals(0, drop(-1, 60));
        assertEquals(0, drop(30, -1));
        assertEquals("avc 1080p120", kind());
        assertFalse(FrameThinning.isSpent());

        assertEquals(60, drop(49.9f, 60));
        assertEquals(0, drop(44, 60));
        assertEquals("avc/60 1080p120", kind());
        assertEquals(45, drop(43.9f, 60));
        // What 45 gives, less a few: nothing gives more
        assertEquals(0, drop(33, 60));
        assertFalse(FrameThinning.isSpent());
        assertEquals(0, drop(32.9f, 60));
        assertTrue(FrameThinning.isSpent());
    }

    /**
     * 50 of 60 in proportion on a slower screen (the auto frame rate's 50 Hz), no more on a faster one: 60 frames are decoded
     */
    @Test
    public void theScreensRateCounts() {
        assertFalse(FrameThinning.isShort(42, 50));
        assertTrue(FrameThinning.isShort(41, 50));
        assertFalse(FrameThinning.isShort(50, 120));
        assertTrue(FrameThinning.isShort(49, 120));
        assertFalse(FrameThinning.isShort(50, 59.94f));
        assertFalse(FrameThinning.isShort(-1, 60));
    }

    /**
     * Another codec's too: thinned AVC may play in its place
     */
    @Test
    public void aCodecThatLeftTheScreenShortIsKnown() {
        FrameThinning.addShort(getContext(), VIDEO, "vp9", 1080, 60, 2);
        assertTrue(FrameThinning.wasShort(getContext(), "vp9", 1080, 60, 2));
        // At more frames a second too, not at fewer, nor in another codec
        assertTrue(FrameThinning.wasShort(getContext(), "vp9", 1080, 60, 2.5f));
        assertFalse(FrameThinning.wasShort(getContext(), "vp9", 1080, 60, 1.5f));
        assertFalse(FrameThinning.wasShort(getContext(), "av1", 1080, 60, 2));
        assertEquals("avc 1080p120", kind());
        // At 1x a drop is the 1x fixes'
        FrameThinning.addShort(getContext(), VIDEO, "vp9", 1080, 60, 1);
        assertFalse(FrameThinning.wasShort(getContext(), "vp9", 1080, 60, 1));
    }

    /**
     * Each step's drops are its own kind's, not those of all of its frames, nor of 1x
     */
    @Test
    public void droppedAgainFewerAreDecodedTillThereIsNoLowerTarget() {
        assertEquals("avc 1080p120", kind());

        assertEquals(60, drop());
        assertEquals(60, FrameThinning.getTarget());
        assertEquals("avc/60 1080p120", kind());
        assertEquals(1, FrameDropCodecs.count(getContext(), "avc/short 1080p120"));
        assertEquals(0, FrameDropCodecs.count(getContext(), "avc/60 1080p120"));

        assertEquals(45, drop());
        assertEquals("avc/45 1080p120", kind());
        assertEquals(1, FrameDropCodecs.count(getContext(), "avc/60 1080p120"));
        assertFalse(FrameThinning.isSpent());

        assertEquals(0, drop());
        assertTrue(FrameThinning.isSpent());
        // Still thinned: the fewest dropped
        assertEquals(45, FrameThinning.getTarget());
        assertEquals(1, FrameDropCodecs.count(getContext(), "avc/45 1080p120"));
        assertEquals(0, FrameDropCodecs.count(getContext(), "avc 1080p60"));
    }

    /**
     * The next video starts where the device kept up
     */
    @Test
    public void whatDroppedBeforeIsKnownFromTheStart() {
        start();
        assertEquals(0, FrameThinning.getTarget());

        drop();
        FrameThinning.onNewVideo();
        assertEquals(0, FrameThinning.getTarget());
        start();
        assertEquals(60, FrameThinning.getTarget());

        drop();
        FrameThinning.onNewVideo();
        start();
        assertEquals(45, FrameThinning.getTarget());

        // Dropped at 2x, not at 1.25x
        FrameThinning.onNewVideo();
        FrameThinning.startIfShort(getContext(), "avc", 1080, 60, 1.25f);
        assertEquals(0, FrameThinning.getTarget());
    }

    /**
     * Of a stream made with no frames to leave out (e.g. a live one) they're all decoded still: not thinned, and what it drops is
     * counted as all of its frames
     */
    @Test
    public void aStreamWithNothingToLeaveOutIsntThinned() {
        drop();
        FrameThinning.onDecodedRate(118);

        assertEquals(0, drop());
        assertEquals(0, FrameThinning.getTarget());
        assertTrue(FrameThinning.isSpent());
        assertEquals("avc 1080p120", kind());
        assertEquals(0, FrameDropCodecs.count(getContext(), "avc/60 1080p120"));

        // Of this video only
        start();
        assertEquals(0, FrameThinning.getTarget());
        FrameThinning.onNewVideo();
        start();
        assertEquals(60, FrameThinning.getTarget());
    }

    /**
     * At 4x the reference frames alone are 88 a second: a lower target leaves out no more, but it's a third of the 240 there are
     */
    @Test
    public void referenceFramesAloneStayThinned() {
        assertEquals(60, FrameThinning.onDropped(getContext(), VIDEO, "avc", 1080, 60, 4, 9, 60));
        FrameThinning.onDecodedRate(88);

        assertEquals(0, FrameThinning.onDropped(getContext(), VIDEO, "avc", 1080, 60, 4, 9, 60));
        assertEquals(60, FrameThinning.getTarget());
        assertTrue(FrameThinning.isSpent());
    }

    private static int drop() {
        return drop(9, 60);
    }

    private static int drop(float newPictures, float refreshRate) {
        return FrameThinning.onDropped(getContext(), VIDEO, "avc", 1080, 60, 2, newPictures, refreshRate);
    }

    private static void start() {
        FrameThinning.startIfShort(getContext(), "avc", 1080, 60, 2);
    }

    private static String kind() {
        return FrameThinning.kindOf(getContext(), "avc", 1080, 60, 2);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
