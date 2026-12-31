package com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer;

import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.os.SystemClock;
import android.view.Surface;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.RendererConfiguration;
import com.google.android.exoplayer2.mediacodec.MediaCodecSelector;
import com.google.android.exoplayer2.source.EmptySampleStream;
import com.google.android.exoplayer2.util.MimeTypes;
import com.google.android.exoplayer2.video.MediaCodecVideoRenderer;
import com.google.android.exoplayer2.video.VideoFrameReleaseTimeHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The time a frame is shown at, by the playback speed: 40 ms of the video are 20 ms at 2x
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FrameReleaseSpeedTest {
    private static final Format FORMAT = Format.createVideoSampleFormat(
            null, MimeTypes.VIDEO_VP9, null, Format.NO_VALUE, Format.NO_VALUE, 1920, 1080, 25, null, null);
    private static final long POSITION_US = 10_000_000;
    private Surface mSurface;
    private RecordingRenderer mRenderer;

    @Before
    public void setUp() throws Exception {
        mSurface = new Surface(new SurfaceTexture(0));
        mRenderer = new RecordingRenderer();
        mRenderer.enable(new RendererConfiguration(0), new Format[] {FORMAT}, new EmptySampleStream(), 0, false, 0);
        mRenderer.handleMessage(C.MSG_SET_SURFACE, mSurface);
        // Not rounded to the display's refresh: its clock is the whole process's, running or not by the tests before
        ReflectionHelpers.setField(ReflectionHelpers.getField(mRenderer, "frameReleaseTimeHelper"), "vsyncDurationNs", C.TIME_UNSET);
        mRenderer.start();
        // The first frame is shown at once
        assertTrue(mRenderer.process(POSITION_US - 40_000, 0));
    }

    @After
    public void tearDown() throws Exception {
        mRenderer.stop();
        mRenderer.disable();
        mSurface.release();
    }

    @Test
    public void aFrameIsShownWhenThePositionGetsToIt() throws Exception {
        for (float speed : new float[] {1, 1.5f, 2, 1}) {
            mRenderer.setOperatingRate(speed);
            assertTrue(mRenderer.process(40_000));
            assertEquals(speed + "x", 40 / speed, mRenderer.mReleaseInMs, 3);
        }

        // 80 ms away: not given to the display yet
        mRenderer.setOperatingRate(0.5f);
        assertFalse(mRenderer.process(40_000));
        assertEquals(80, mRenderer.getNextFrameDueInMs());
    }

    @Test
    public void aFrameIsLateInRealTime() throws Exception {
        for (Object[] row : new Object[][] {{1f, -40_000, true}, {2f, -40_000, false}, {2f, -80_000, true}, {0.5f, -20_000, true}}) {
            mRenderer.setOperatingRate((float) row[0]);
            mRenderer.mIsDropped = false;
            assertTrue(mRenderer.process((int) row[1]));
            assertEquals(row[0] + "x, " + row[1], row[2], mRenderer.mIsDropped);
        }
    }

    /**
     * Frames asked for up to 3 ms off are shown evenly, faster and slower too. Another speed on the way is followed at once.
     */
    @Test
    public void theFramesAreEvenlySpaced() {
        VideoFrameReleaseTimeHelper helper = new VideoFrameReleaseTimeHelper();
        long intervalUs = 41_667;
        long timeUs = 60_000_000;
        double releaseNs = 5_000_000_000d;

        for (float speed : new float[] {1, 2, 0.5f, 1.5f}) {
            helper.setPlaybackSpeed(speed);
            double startNs = releaseNs;

            for (int i = 0; i < 48; i++) {
                long offNs = i == 0 ? 0 : (i % 3 - 1) * 3_000_000L;
                long adjustedNs = helper.adjustReleaseTime(timeUs, (long) releaseNs + offNs);

                if (i > 8) {
                    assertEquals(speed + "x, frame " + i, releaseNs - startNs, adjustedNs - startNs, 100_000);
                }

                timeUs += intervalUs;
                releaseNs += intervalUs * 1_000 / speed;
            }
        }
    }

    private static final class RecordingRenderer extends DebugInfoMediaCodecVideoRenderer {
        private double mReleaseInMs;
        private boolean mIsDropped;

        private RecordingRenderer() {
            super(RuntimeEnvironment.getApplication(), MediaCodecSelector.DEFAULT, 0, null, false, false, null, null, 0);
        }

        private boolean process(long earlyUs) throws Exception {
            return process(POSITION_US, earlyUs);
        }

        private boolean process(long positionUs, long earlyUs) throws Exception {
            return processOutputBuffer(positionUs, SystemClock.elapsedRealtime() * 1_000, null, null, 0, 0, positionUs + earlyUs,
                    false, false, FORMAT);
        }

        @Override
        protected void renderOutputBufferV21(MediaCodec codec, int index, long presentationTimeUs, long releaseTimeNs) {
            mReleaseInMs = (releaseTimeNs - System.nanoTime()) / 1_000_000d;
            onRendered();
        }

        @Override
        protected void dropOutputBuffer(MediaCodec codec, int index, long presentationTimeUs) {
            mIsDropped = true;
        }

        private void onRendered() {
            ReflectionHelpers.setField(MediaCodecVideoRenderer.class, this,
                    "renderedFirstFrame", true);
            ReflectionHelpers.setField(MediaCodecVideoRenderer.class, this,
                    "lastRenderTimeUs", SystemClock.elapsedRealtime() * 1_000);
        }
    }
}
