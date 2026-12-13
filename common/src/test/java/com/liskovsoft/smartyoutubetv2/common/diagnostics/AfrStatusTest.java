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
        AfrStatus.onBackend(null);
        AfrStatus.onModeSwitch(null);
    }

    @Test
    public void aWholeMultipleIsEngaged() {
        assertEquals("Engaged: 23.976 fps on 47.952 Hz (2x)", AfrStatus.describeMatch(NTSC_FILM, 48_000f / 1_001f));
        assertEquals("Engaged: 24 fps on 24 Hz (1x)", AfrStatus.describeMatch(24f, 24f));
        assertEquals("Engaged: 30 fps on 60 Hz (2x)", AfrStatus.describeMatch(30f, 60f));
        // As Android reports a rate it calculates
        assertEquals("Engaged: 24 fps on 24 Hz (1x)", AfrStatus.describeMatch(24f, 23.999998f));
    }

    /**
     * The fps correction's rate (24 fps taken as NTSC film) on the NTSC mode AFR switched to: it was 23.97, a frame repeated each 167 s
     */
    @Test
    public void theCorrectedFrameRateIsEngagedOnTheNtscMode() {
        assertEquals("Engaged: 23.976 fps on 23.976 Hz (1x)",
                AfrStatus.describeMatch(AutoFrameRateHelper.getCorrectedFrameRate(24f, true), NTSC_FILM));
        assertEquals("Engaged: 29.97 fps on 59.94 Hz (2x)",
                AfrStatus.describeMatch(AutoFrameRateHelper.getCorrectedFrameRate(30f, true), 60_000f / 1_001f));
        assertEquals("Engaged: 59.94 fps on 59.94 Hz (1x)",
                AfrStatus.describeMatch(AutoFrameRateHelper.getCorrectedFrameRate(60f, true), 60_000f / 1_001f));
        // 48 too, as 47 is (see AutoFrameRateHelper#CUT_RATE_MAPPING): it was played as 48 fps
        assertEquals("Engaged: 47.952 fps on 47.952 Hz (1x)",
                AfrStatus.describeMatch(AutoFrameRateHelper.getCorrectedFrameRate(48f, true), 48_000f / 1_001f));
        // Without the correction, as it comes
        assertEquals(24f, AutoFrameRateHelper.getCorrectedFrameRate(24f, false), 0);
    }

    /**
     * The rate timed from the frames (see FrameRateMeter) is the one played at, the fps correction's or not: 60 fps told is 59.94 or
     * 60. Not one of another rate than told (e.g. another format's), nor none.
     */
    @Test
    public void theFrameRateTimedIsTheOnePlayedAt() {
        float ntsc60 = 60_000f / 1_001f;

        assertEquals(60f, AutoFrameRateHelper.getPlayFrameRate(60f, 60f, true), 0);
        assertEquals(59.94f, AutoFrameRateHelper.getPlayFrameRate(60f, 59.94f, false), 0);
        assertEquals(29.97f, AutoFrameRateHelper.getPlayFrameRate(30f, 29.97f, false), 0);
        assertEquals(23.976f, AutoFrameRateHelper.getPlayFrameRate(24f, 23.976f, true), 0);
        assertEquals(60f, AutoFrameRateHelper.getPlayFrameRate(59f, 60f, true), 0);
        // Of another rate: as told
        assertEquals(ntsc60, AutoFrameRateHelper.getPlayFrameRate(60f, 30f, true), 0);
        assertEquals(60f, AutoFrameRateHelper.getPlayFrameRate(60f, 50f, false), 0);
        // Not timed (yet)
        assertEquals(ntsc60, AutoFrameRateHelper.getPlayFrameRate(60f, 0, true), 0);
        assertEquals(60f, AutoFrameRateHelper.getPlayFrameRate(60f, -1, false), 0);
    }

    @Test
    public void theFrameRateRowSaysWhatTheRateIsFrom() {
        assertEquals("59.94 fps (timed)", AfrStatus.describeFrameRate(60f, 59.94f, true));
        assertEquals("60 fps (timed)", AfrStatus.describeFrameRate(60f, 60f, true));
        assertEquals("60 fps (YouTube)", AfrStatus.describeFrameRate(60f, 0, false));
        assertEquals("59.94 fps (YouTube 60, Fix fps)", AfrStatus.describeFrameRate(60f, -1, true));
        assertEquals("59.94 fps (YouTube)", AfrStatus.describeFrameRate(59f, 0, false));
        assertEquals("25 fps (YouTube)", AfrStatus.describeFrameRate(25f, 0, true));
        assertNull(AfrStatus.describeFrameRate(-1, 0, true));
    }

    /**
     * The NTSC rates YouTube tells as their whole number cut down (e.g. 59 for 59.94), with the fps correction off too: 59 fps on
     * 59.94 Hz was a frame slipped each second
     */
    @Test
    public void aCutDownNtscRateIsTheExactOne() {
        assertEquals("Engaged: 59.94 fps on 59.94 Hz (1x)",
                AfrStatus.describeMatch(AutoFrameRateHelper.getCorrectedFrameRate(59f, false), 60_000f / 1_001f));
        assertEquals("Engaged: 29.97 fps on 59.94 Hz (2x)",
                AfrStatus.describeMatch(AutoFrameRateHelper.getCorrectedFrameRate(29f, true), 60_000f / 1_001f));
        assertEquals("Engaged: 23.976 fps on 47.952 Hz (2x)",
                AfrStatus.describeMatch(AutoFrameRateHelper.getCorrectedFrameRate(23f, false), 48_000f / 1_001f));
        assertEquals(48_000f / 1_001f, AutoFrameRateHelper.toExactFrameRate(47f), 0);
        // Whole rates that are rates (25, 50 fps) as they come
        assertEquals(25f, AutoFrameRateHelper.toExactFrameRate(25f), 0);
        assertEquals(50f, AutoFrameRateHelper.toExactFrameRate(50f), 0);
    }

    @Test
    public void aRateCloseToAMultipleSlips() {
        assertEquals("Not engaged: 23.976 fps on 24 Hz (slip every 42 s)", AfrStatus.describeMatch(NTSC_FILM, 24f));
        // A refresh short every 17 s (59.94 refreshes a second for 60): a frame's every 33 s, as it was told
        assertEquals("Not engaged: 30 fps on 59.94 Hz (slip every 17 s)",
                AfrStatus.describeMatch(30f, 60_000f / 1_001f));
    }

    /**
     * A refresh more or less now and then, not a frame: 23.976 fps on 48 Hz holds a frame a third refresh every 500 frames (21 s), on
     * 120 Hz a sixth every 200 (8 s). It was told as a frame's slip, 42 s for both.
     */
    @Test
    public void aRateCloseToAHigherMultipleSlipsInRefreshes() {
        assertEquals("Not engaged: 23.976 fps on 48 Hz (slip every 21 s)", AfrStatus.describeMatch(NTSC_FILM, 48f));
        assertEquals("Not engaged: 23.976 fps on 120 Hz (slip every 8 s)", AfrStatus.describeMatch(NTSC_FILM, 120f));
    }

    @Test
    public void aRateFarFromAMultipleJudders() {
        assertEquals("Not engaged: 24 fps on 60 Hz (judder)", AfrStatus.describeMatch(24f, 60f));
        assertEquals("Not engaged: 25 fps on 60 Hz (judder)", AfrStatus.describeMatch(25f, 60f));
        assertEquals("Not engaged: 60 fps on 24 Hz (judder)", AfrStatus.describeMatch(60f, 24f));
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
        assertEquals("None", AfrStatus.describeSurfaceFrameRate(0, 0, false));
        assertEquals("None (Android refused the call)", AfrStatus.describeSurfaceFrameRate(0, 0, true));
        assertEquals("23.976 fps, only if seamless",
                AfrStatus.describeSurfaceFrameRate(NTSC_FILM, VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS, false));
        assertEquals("50.000 fps, always (Android refused the call)",
                AfrStatus.describeSurfaceFrameRate(50f, VideoFrameRateHint.CHANGE_FRAME_RATE_ALWAYS, true));
    }

    @Test
    public void theMatchContentPreference() {
        assertEquals("Never", AfrStatus.describeMatchContentPreference(0));
        assertEquals("Seamless only", AfrStatus.describeMatchContentPreference(1));
        assertEquals("Always", AfrStatus.describeMatchContentPreference(2));
        assertEquals("Unknown", AfrStatus.describeMatchContentPreference(-1));
    }

    @Test
    public void thePanelRefreshRateTellsWhetherTheRateIsKept() {
        assertEquals("Not needed", AfrStatus.describePanelRefreshRate(0, 0));
        assertEquals("Kept at 23.976 Hz", AfrStatus.describePanelRefreshRate(5, 24_000f / 1_001f));
        assertEquals("Kept at 50 Hz", AfrStatus.describePanelRefreshRate(5, 50f));
        assertEquals("Not kept: not the default size", AfrStatus.describePanelRefreshRate(5, 0));
    }

    @Test
    public void theSurfaceFrameRateIsUsableWithSeamlessRatesAndNotNever() {
        assertTrue(AfrStatus.isSurfaceFrameRateUsable(2, true)); // Always
        assertTrue(AfrStatus.isSurfaceFrameRateUsable(1, true)); // Seamless only
        assertTrue(AfrStatus.isSurfaceFrameRateUsable(-1, true)); // not known
        assertFalse(AfrStatus.isSurfaceFrameRateUsable(0, true)); // Never
        assertFalse(AfrStatus.isSurfaceFrameRateUsable(2, false)); // no seamless rates
    }

    /**
     * Audit 14: the surface's frame rate not usable (no seamless rates, or "Match content frame rate" Never): not told as the backend's
     * either, as the surface's row says "Not used"
     */
    @Test
    public void theBackendLeavesOutTheSurfaceFrameRateNotUsable() {
        String backend = "App: display mode switch" + AfrStatus.SURFACE_FRAME_RATE_BACKEND;

        assertEquals("App: display mode switch + Surface.setFrameRate", AfrStatus.describeBackend(backend, true));
        assertEquals("App: display mode switch", AfrStatus.describeBackend(backend, false));
        assertEquals("None (app AFR off)", AfrStatus.describeBackend("None (app AFR off)", false));
        assertNull(AfrStatus.describeBackend(null, false));
    }
}
