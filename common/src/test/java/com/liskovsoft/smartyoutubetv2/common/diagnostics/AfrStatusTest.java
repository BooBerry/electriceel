package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import com.google.android.exoplayer2.video.VideoFrameRateHint;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

/**
 * The AFR rows of the debug overlay (see DebugInfoManager#appendAfrInfo)
 */
@RunWith(RobolectricTestRunner.class)
public class AfrStatusTest {
    private static final float NTSC_FILM = 24_000f / 1_001f;

    @After
    public void tearDown() {
        AfrStatus.reset();
    }

    @Test
    public void aWholeMultipleIsEngaged() {
        assertEquals("Engaged: 23.976 fps on 47.952 Hz (2x)", AfrStatus.describeMatch(NTSC_FILM, 48_000f / 1_001f));
        assertEquals("Engaged: 24.000 fps on 24.000 Hz (1x)", AfrStatus.describeMatch(24f, 24f));
        assertEquals("Engaged: 30.000 fps on 60.000 Hz (2x)", AfrStatus.describeMatch(30f, 60f));
        // As Android reports a rate it calculates
        assertEquals("Engaged: 24.000 fps on 24.000 Hz (1x)", AfrStatus.describeMatch(24f, 23.999998f));
    }

    /**
     * The fps correction's rate (24 fps taken as NTSC film) on the NTSC mode AFR switched to: it was 23.97, a frame repeated each 167 s
     */
    @Test
    public void theCorrectedFrameRateIsEngagedOnTheNtscMode() {
        assertEquals("Engaged: 23.976 fps on 23.976 Hz (1x)",
                AfrStatus.describeMatch(AutoFrameRateHelper.getCorrectedFrameRate(24f, true), NTSC_FILM));
        assertEquals("Engaged: 29.970 fps on 59.940 Hz (2x)",
                AfrStatus.describeMatch(AutoFrameRateHelper.getCorrectedFrameRate(30f, true), 60_000f / 1_001f));
        assertEquals("Engaged: 59.940 fps on 59.940 Hz (1x)",
                AfrStatus.describeMatch(AutoFrameRateHelper.getCorrectedFrameRate(60f, true), 60_000f / 1_001f));
        // Without the correction, as it comes
        assertEquals(24f, AutoFrameRateHelper.getCorrectedFrameRate(24f, false), 0);
    }

    @Test
    public void aRateCloseToAMultipleSlips() {
        assertEquals("Not engaged: 23.976 fps on 24.000 Hz (a frame repeated or skipped every 42 s)", AfrStatus.describeMatch(NTSC_FILM, 24f));
        assertEquals("Not engaged: 30.000 fps on 59.940 Hz (a frame repeated or skipped every 33 s)",
                AfrStatus.describeMatch(30f, 60_000f / 1_001f));
    }

    @Test
    public void aRateFarFromAMultipleJudders() {
        assertEquals("Not engaged: 24.000 fps on 60.000 Hz (judder)", AfrStatus.describeMatch(24f, 60f));
        assertEquals("Not engaged: 25.000 fps on 60.000 Hz (judder)", AfrStatus.describeMatch(25f, 60f));
        assertEquals("Not engaged: 60.000 fps on 24.000 Hz (judder)", AfrStatus.describeMatch(60f, 24f));
    }

    @Test
    public void unknownRatesAreNotDescribed() {
        assertNull(AfrStatus.describeMatch(0, 60f));
        assertNull(AfrStatus.describeMatch(-1, 60f));
        assertNull(AfrStatus.describeMatch(24f, 0));
        assertNull(AfrStatus.describeMatch(Float.NaN, 60f));
    }

    @Test
    public void theSurfaceFrameRate() {
        assertEquals("Not available (Android 10 or older)", AfrStatus.describeSurfaceFrameRate(29, 24f, 0, false));
        assertEquals("None", AfrStatus.describeSurfaceFrameRate(31, 0, 0, false));
        assertEquals("None (Android refused the call)", AfrStatus.describeSurfaceFrameRate(31, 0, 0, true));
        // No strategy before Android 12
        assertEquals("23.976 fps", AfrStatus.describeSurfaceFrameRate(30, NTSC_FILM, VideoFrameRateHint.CHANGE_FRAME_RATE_ALWAYS, false));
        assertEquals("23.976 fps, only if seamless",
                AfrStatus.describeSurfaceFrameRate(31, NTSC_FILM, VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS, false));
        assertEquals("50.000 fps, always (Android refused the call)",
                AfrStatus.describeSurfaceFrameRate(34, 50f, VideoFrameRateHint.CHANGE_FRAME_RATE_ALWAYS, true));
    }

    @Test
    public void theMatchContentPreference() {
        assertEquals("Never", AfrStatus.describeMatchContentPreference(0));
        assertEquals("Seamless only", AfrStatus.describeMatchContentPreference(1));
        assertEquals("Always", AfrStatus.describeMatchContentPreference(2));
        assertEquals("Unknown", AfrStatus.describeMatchContentPreference(-1));
    }

    @Test
    public void resetForgetsTheVideo() {
        AfrStatus.onBackend("App: display mode switch");
        AfrStatus.onModeSwitch("Switched to 3840x2160@24.0");

        AfrStatus.reset();

        assertNull(AfrStatus.getBackend());
        assertNull(AfrStatus.getModeSwitch());
    }

    @Test
    public void thePanelRefreshRateTellsWhetherTheRateIsKept() {
        assertEquals("Not needed (no mode asked for)", AfrStatus.describePanelRefreshRate(0, 0));
        assertEquals("Kept at 23.976 Hz", AfrStatus.describePanelRefreshRate(5, 24_000f / 1_001f));
        assertEquals("Not kept (the mode isn't of the default size: the screen may blank)", AfrStatus.describePanelRefreshRate(5, 0));
    }

    @Test
    public void theSurfaceFrameRateIsUsableWithSeamlessRatesAndNotNever() {
        assertTrue(AfrStatus.isSurfaceFrameRateUsable(2, true)); // Always
        assertTrue(AfrStatus.isSurfaceFrameRateUsable(1, true)); // Seamless only
        assertTrue(AfrStatus.isSurfaceFrameRateUsable(-1, true)); // not known
        assertFalse(AfrStatus.isSurfaceFrameRateUsable(0, true)); // Never
        assertFalse(AfrStatus.isSurfaceFrameRateUsable(2, false)); // no seamless rates
    }
}
