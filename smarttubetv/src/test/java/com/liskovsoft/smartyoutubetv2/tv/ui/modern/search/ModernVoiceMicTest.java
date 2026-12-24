package com.liskovsoft.smartyoutubetv2.tv.ui.modern.search;

import android.app.Application;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.widget.ImageView;

import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The mic of the voice search: in the accent and throbbing while it listens, at exactly its size when it stops
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernVoiceMicTest {
    private Context mContext;
    private ImageView mMic;
    private ModernVoiceMic mVoiceMic;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        mMic = new ImageView(mContext);
        mVoiceMic = new ModernVoiceMic(mMic);
    }

    @Test
    public void throbsWhileListening() {
        // The largest scale it took: Robolectric repeats an endless animation only once and moves its clock with the frames,
        // so the scale at a given time says nothing
        float[] largest = {0f, 0f};
        ImageView mic = new ImageView(mContext) {
            @Override
            public void setScaleX(float scaleX) {
                super.setScaleX(scaleX);
                largest[0] = Math.max(largest[0], scaleX);
            }

            @Override
            public void setScaleY(float scaleY) {
                super.setScaleY(scaleY);
                largest[1] = Math.max(largest[1], scaleY);
            }
        };
        ModernVoiceMic voiceMic = new ModernVoiceMic(mic);

        voiceMic.setListening(true);
        idle(ModernVoiceMic.THROB_MS);

        assertTrue(mic.isActivated());
        assertTrue("largest scale " + largest[0], largest[0] > 1f);
        assertTrue("largest scale " + largest[0], largest[0] <= ModernVoiceMic.SCALE_MAX);
        assertEquals(largest[0], largest[1], 0f);
    }

    @Test
    public void stopsAtExactlyItsSize() {
        mVoiceMic.setListening(true);
        idle(ModernVoiceMic.THROB_MS / 3);
        mVoiceMic.setListening(false);

        assertFalse(mMic.isActivated());
        assertEquals(1f, mMic.getScaleX(), 0f);
        assertEquals(1f, mMic.getScaleY(), 0f);

        // No throb left running
        idle(ModernVoiceMic.THROB_MS);
        assertEquals(1f, mMic.getScaleX(), 0f);
        assertEquals(1f, mMic.getScaleY(), 0f);
    }

    @Test
    public void throbStartsAndEndsAtItsSize() {
        // Also where the system animations off leave it: the end of a throb
        assertEquals(1f, ModernVoiceMic.scaleAt(0f), 0f);
        assertEquals(1f, ModernVoiceMic.scaleAt(1f), 0f);
        assertEquals(ModernVoiceMic.SCALE_MAX, ModernVoiceMic.scaleAt(0.5f), 1e-6f);
    }

    @Test
    public void listeningShowsTheAccentWhileFocused() {
        Drawable background = mMic.getBackground();

        background.setState(new int[] {android.R.attr.state_focused, android.R.attr.state_activated});
        assertEquals(ModernColorScheme.accent(mContext), colorOf(background.getCurrent()));

        background.setState(new int[] {android.R.attr.state_focused});
        assertEquals(ModernColorScheme.focusedPill(mContext), colorOf(background.getCurrent()));
    }

    @Test
    public void filtersShowTheFocusWhileOn() {
        Drawable background = ModernColorScheme.toggleBackground(mContext);

        background.setState(new int[] {android.R.attr.state_focused, android.R.attr.state_activated});
        assertEquals(ModernColorScheme.focusedPill(mContext), colorOf(background.getCurrent()));

        background.setState(new int[] {android.R.attr.state_activated});
        assertEquals(ModernColorScheme.accent(mContext), colorOf(background.getCurrent()));
    }

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private static int colorOf(Drawable drawable) {
        return ((GradientDrawable) drawable).getColor().getDefaultColor();
    }
}
