package com.google.android.exoplayer2.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.media.MediaCodec;
import android.os.Bundle;
import android.os.Looper;

import com.google.android.exoplayer2.mediacodec.MediaCodecSelector;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowMediaCodec;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A tunneled decoder's first frame while paused, and the frames it tells it showed. Here, not with the vendored ExoPlayer: that
 * module's tests don't compile.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = MediaCodecVideoRendererTunnelingTest.ShadowPeekMediaCodec.class)
public class MediaCodecVideoRendererTunnelingTest {
    private static final List<Integer> sPeeks = new ArrayList<>();
    private static boolean sIsInErrorState;

    private final List<Long> mShownUs = new ArrayList<>();
    private MediaCodecVideoRenderer mRenderer;

    @Before
    public void setUp() throws Exception {
        sPeeks.clear();
        sIsInErrorState = false;
        mRenderer = new MediaCodecVideoRenderer(RuntimeEnvironment.getApplication(), MediaCodecSelector.DEFAULT) {
            @Override
            protected void onProcessedTunneledBuffer(long presentationTimeUs) {
                mShownUs.add(presentationTimeUs);
            }
        };
        ReflectionHelpers.setField(mRenderer, "codec", MediaCodec.createByCodecName("tunneled"));
        ReflectionHelpers.setField(mRenderer, "tunneling", true);
    }

    @Config(sdk = 33)
    @Test
    public void toldToShowTheFirstFrameWhilePaused() {
        mRenderer.onCodecInitialized("tunneled", 0, 0);
        assertEquals(Collections.singletonList(1), sPeeks);

        // A seek
        ReflectionHelpers.callInstanceMethod(mRenderer, "clearRenderedFirstFrame");
        assertEquals(Arrays.asList(1, 1), sPeeks);
    }

    @Config(sdk = 33)
    @Test
    public void notTunneled_notTold() {
        ReflectionHelpers.setField(mRenderer, "tunneling", false);

        mRenderer.onCodecInitialized("plain", 0, 0);

        assertTrue(sPeeks.isEmpty());
    }

    @Config(sdk = 33)
    @Test
    public void refused_goesOn() {
        sIsInErrorState = true;

        mRenderer.onCodecInitialized("tunneled", 0, 0);
    }

    @Test
    public void unknownBeforeAndroid13_notTold() {
        mRenderer.onCodecInitialized("tunneled", 0, 0);

        assertTrue(sPeeks.isEmpty());
    }

    /**
     * Out of MediaCodec's call, which holds a lock: a call back into it could deadlock
     */
    @Test
    public void beforeAndroid11_framesAreHandledAfterTheCall_inOrder() {
        ShadowLooper looper = org.robolectric.Shadows.shadowOf(Looper.getMainLooper());
        looper.pause();
        MediaCodec.OnFrameRenderedListener listener = listener();

        listener.onFrameRendered(codec(), 1, 0);
        assertTrue(mShownUs.isEmpty());
        looper.idle();
        listener.onFrameRendered(codec(), 2, 0);
        looper.idle();

        assertEquals(Arrays.asList(1L, 2L), mShownUs);
    }

    /**
     * The decoder was released before the frame is handled
     */
    @Test
    public void beforeAndroid11_releasedMeanwhile_isStale() {
        ShadowLooper looper = org.robolectric.Shadows.shadowOf(Looper.getMainLooper());
        looper.pause();
        listener().onFrameRendered(codec(), 1, 0);
        ReflectionHelpers.setField(mRenderer, "codec", null);

        looper.idle();

        assertTrue(mShownUs.isEmpty());
    }

    @Config(sdk = 30)
    @Test
    public void fromAndroid11_framesAreHandledAtOnce() {
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).pause();

        listener().onFrameRendered(codec(), 1, 0);

        assertEquals(Collections.singletonList(1L), mShownUs);
    }

    private MediaCodec codec() {
        return ReflectionHelpers.getField(mRenderer, "codec");
    }

    private MediaCodec.OnFrameRenderedListener listener() {
        ReflectionHelpers.callInstanceMethod(mRenderer, "clearRenderedFirstFrame");
        return ReflectionHelpers.getField(mRenderer, "tunnelingOnFrameRenderedListener");
    }

    @Implements(MediaCodec.class)
    public static final class ShadowPeekMediaCodec extends ShadowMediaCodec {
        @Implementation
        protected void setParameters(Bundle parameters) {
            if (sIsInErrorState) {
                throw new IllegalStateException();
            }

            sPeeks.add(parameters.getInt(MediaCodec.PARAMETER_KEY_TUNNEL_PEEK));
        }
    }
}
