package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.marqueetextviewcompat;

import android.app.Application;
import android.view.View;

import com.liskovsoft.smartyoutubetv2.tv.util.ViewUtil;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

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

    /**
     * An English title in Arabic isn't moved to the other side of its card by the scrolling, neither while it lasts nor after
     */
    @Test
    @Config(sdk = 34)
    // A text cut off has its width measured
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void scrolling_keepsTheAlignment() {
        MarqueeTextViewCompat view = new MarqueeTextViewCompat(RuntimeEnvironment.getApplication());
        view.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        view.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        view.setMaxLines(1);
        view.setText("A title far longer than the card it is on, so it scrolls");
        view.measure(View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        assertTrue(ViewUtil.isTruncated(view));

        ViewUtil.enableMarquee(view);
        assertAlignment(view);

        ViewUtil.disableMarquee(view);
        assertAlignment(view);
    }

    private static void assertAlignment(View view) {
        assertEquals(View.TEXT_ALIGNMENT_VIEW_START, view.getTextAlignment());
        assertEquals(View.TEXT_DIRECTION_FIRST_STRONG, view.getTextDirection());
        assertEquals(View.LAYOUT_DIRECTION_RTL, view.getLayoutDirection());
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
