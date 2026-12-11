package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.marqueetextviewcompat;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import static org.junit.Assert.assertEquals;

/**
 * How far a title scrolls a step (see MarqueeTextViewCompat#getFrames): by the time since the previous one, whatever the refresh rate
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MarqueeTextViewCompatTest {
    private static final long START_NANOS = 5_000_000_000L;
    private static final float DELTA = 0.001f;

    @Test
    public void firstStep_isAFrame() {
        assertEquals(1f, MarqueeTextViewCompat.getFrames(0, START_NANOS), DELTA);
    }

    /**
     * A second scrolls the same at 60 Hz and at 30 Hz (Auto Frame Rate playing a 30 fps video), not twice as far at one of them
     */
    @Test
    public void aSecondScrollsTheSameAtAnyRefreshRate() {
        assertEquals(60f, scrolledInASecond(60), DELTA);
        assertEquals(60f, scrolledInASecond(30), DELTA);
        assertEquals(60f, scrolledInASecond(24), DELTA);
    }

    /**
     * A stall (e.g. a long layout) doesn't jump the text
     */
    @Test
    public void stall_isCapped() {
        assertEquals(4f, MarqueeTextViewCompat.getFrames(START_NANOS, START_NANOS + 1_000_000_000L), DELTA);
    }

    private static float scrolledInASecond(int refreshRate) {
        long frameNanos = 1_000_000_000L / refreshRate;
        float frames = 0;

        for (int i = 1; i <= refreshRate; i++) {
            frames += MarqueeTextViewCompat.getFrames(START_NANOS + (i - 1) * frameNanos, START_NANOS + i * frameNanos);
        }

        return frames;
    }
}
