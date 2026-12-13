package com.google.android.exoplayer2.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.SurfaceTexture;
import android.view.Surface;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.mediacodec.MediaCodecSelector;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The frame rate told to the surface (see MediaCodecVideoRenderer#updateSurfaceFrameRate): the surface left, the hint forgotten and a
 * call refused. Here, not with the vendored ExoPlayer: that module's tests don't compile.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 31)
public class MediaCodecVideoRendererFrameRateTest {
    private static final int SEAMLESS = VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS;

    private MediaCodecVideoRenderer mRenderer;

    @Before
    public void setUp() {
        mRenderer = new MediaCodecVideoRenderer(RuntimeEnvironment.getApplication(), MediaCodecSelector.DEFAULT);
    }

    @Test
    public void theSurfaceLeftForAnotherIsClearedOfItsRate() throws Exception {
        RecordingSurface first = new RecordingSurface();
        RecordingSurface second = new RecordingSurface();
        mRenderer.handleMessage(C.MSG_SET_SURFACE, first);
        hint(24);

        mRenderer.handleMessage(C.MSG_SET_SURFACE, second);

        assertEquals(Arrays.asList(24f, 0f), first.mRates);
        assertEquals(Arrays.asList(24f), second.mRates);
        assertEquals(24f, mRenderer.getSurfaceFrameRate(), 0);
    }

    @Test
    public void theSurfaceLeftForNoneIsClearedOfItsRate() throws Exception {
        // E.g. background playback: nothing on the screen plays at the video's rate
        RecordingSurface surface = new RecordingSurface();
        mRenderer.handleMessage(C.MSG_SET_SURFACE, surface);
        hint(24);

        mRenderer.handleMessage(C.MSG_SET_SURFACE, null);

        assertEquals(Arrays.asList(24f, 0f), surface.mRates);
        assertEquals(0f, mRenderer.getSurfaceFrameRate(), 0);
    }

    @Test
    public void theSurfaceLeftWithNoRateIsntTold() throws Exception {
        RecordingSurface first = new RecordingSurface();
        mRenderer.handleMessage(C.MSG_SET_SURFACE, first);
        hint(0);

        mRenderer.handleMessage(C.MSG_SET_SURFACE, new RecordingSurface());

        assertEquals("none told already", Arrays.asList(0f), first.mRates);
    }

    @Test
    public void theSurfaceLeftReleasedIsntTold() throws Exception {
        RecordingSurface first = new RecordingSurface();
        mRenderer.handleMessage(C.MSG_SET_SURFACE, first);
        hint(24);
        first.release();

        mRenderer.handleMessage(C.MSG_SET_SURFACE, new RecordingSurface());

        assertEquals(Arrays.asList(24f), first.mRates);
    }

    @Test
    public void aSurfaceGivenAfterTheHintIsForgottenIsntTold() throws Exception {
        // E.g. the view's surface made again while the next video loads: its hint not come yet
        RecordingSurface first = new RecordingSurface();
        RecordingSurface second = new RecordingSurface();
        mRenderer.handleMessage(C.MSG_SET_SURFACE, first);
        hint(24);

        mRenderer.handleMessage(C.MSG_FORGET_VIDEO_FRAME_RATE_HINT, null);
        mRenderer.handleMessage(C.MSG_SET_SURFACE, second);

        assertTrue("the video before's rate isn't for it", second.mRates.isEmpty());
        assertEquals("the surface there keeps its own", Arrays.asList(24f), first.mRates);

        hint(30);

        assertEquals(Arrays.asList(30f), second.mRates);
        assertEquals("cleared once the next hint is told", Arrays.asList(24f, 0f), first.mRates);
    }

    @Test
    public void theSameHintIsntToldTwice() throws Exception {
        RecordingSurface surface = new RecordingSurface();
        mRenderer.handleMessage(C.MSG_SET_SURFACE, surface);
        hint(24);

        hint(24);

        assertEquals(Arrays.asList(24f), surface.mRates);
    }

    @Test
    public void aRateRefusedIsAskedForAgain() throws Exception {
        RecordingSurface surface = new RecordingSurface();
        surface.mIsRefused = true;
        mRenderer.handleMessage(C.MSG_SET_SURFACE, surface);
        hint(24);

        assertTrue(mRenderer.isSurfaceFrameRateFailed());

        surface.mIsRefused = false;
        hint(24);

        assertEquals(Arrays.asList(24f, 24f), surface.mRates);
        assertFalse(mRenderer.isSurfaceFrameRateFailed());
    }

    /**
     * 0 for a hint of none
     */
    private void hint(float frameRate) throws Exception {
        mRenderer.handleMessage(C.MSG_SET_VIDEO_FRAME_RATE_HINT, frameRate > 0 ? VideoFrameRateHint.ofRate(frameRate, SEAMLESS) : null);
    }

    /**
     * Records the rates it's told (see Surface#setFrameRate), refused when asked to be
     */
    private static class RecordingSurface extends Surface {
        private final List<Float> mRates = new ArrayList<>();
        private boolean mIsRefused;

        RecordingSurface() {
            super(new SurfaceTexture(0));
        }

        @Override
        public void setFrameRate(float frameRate, int compatibility, int changeFrameRateStrategy) {
            mRates.add(frameRate);

            if (mIsRefused) {
                throw new IllegalArgumentException("refused");
            }
        }
    }
}
