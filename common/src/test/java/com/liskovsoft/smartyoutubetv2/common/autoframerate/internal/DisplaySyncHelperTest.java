package com.liskovsoft.smartyoutubetv2.common.autoframerate.internal;

import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DisplaySyncHelperTest {
    // As displays report them: calculated, e.g. 48000/1001
    private static final Mode MODE_23_976 = mode(1, 24_000f / 1_001f);
    private static final Mode MODE_24 = mode(2, 24f);
    private static final Mode MODE_47_952 = mode(3, 48_000f / 1_001f);
    private static final Mode MODE_48 = mode(4, 48f);
    private static final Mode MODE_59_94 = mode(5, 60_000f / 1_001f);
    private static final Mode MODE_60 = mode(6, 60f);
    private static final Mode MODE_50 = mode(7, 50f);
    private DisplaySyncHelper mHelper;

    @Before
    public void setUp() {
        mHelper = new DisplaySyncHelper(RuntimeEnvironment.getApplication());
        mHelper.setDoubleRefreshRateEnabled(true);
    }

    /**
     * 47.952 Hz was 4795, never the 4794 asked for 23.976 fps: the video was played at 48 Hz, one frame dropped each 42 s
     */
    @Test
    public void ntscFilmIsPlayedAtTheDoubleNtscRate() {
        List<Mode> modes = Arrays.asList(MODE_60, MODE_59_94, MODE_48, MODE_47_952, MODE_24, MODE_23_976);

        assertSame(MODE_47_952, mHelper.findCloserMode(modes, 24_000f / 1_001f, null));
        // The frame rate correction's 23.97
        assertSame(MODE_47_952, mHelper.findCloserMode(modes, 23.97f, null));
    }

    @Test
    public void filmIsPlayedAtTheDoubleRate() {
        List<Mode> modes = Arrays.asList(MODE_60, MODE_59_94, MODE_48, MODE_47_952, MODE_24, MODE_23_976);

        assertSame(MODE_48, mHelper.findCloserMode(modes, 24f, null));
    }

    @Test
    public void filmIsPlayedAtItsRateWithoutTheDoubleRate() {
        mHelper.setDoubleRefreshRateEnabled(false);
        List<Mode> modes = Arrays.asList(MODE_60, MODE_59_94, MODE_48, MODE_47_952, MODE_24, MODE_23_976);

        assertSame(MODE_23_976, mHelper.findCloserMode(modes, 24_000f / 1_001f, null));
        assertSame(MODE_24, mHelper.findCloserMode(modes, 24f, null));
    }

    /**
     * A 24 Hz mode reported as 23.999998 Hz was 2399, taken for 23.976
     */
    @Test
    public void aRateReportedJustBelowIsTheSame() {
        Mode mode24 = mode(8, 23.999998f);
        List<Mode> modes = Arrays.asList(MODE_60, MODE_23_976, mode24);

        assertSame(mode24, mHelper.findCloserMode(modes, 24f, null));
        assertSame(mode24, mHelper.findCloserMode(modes, 23.999998f, null));
    }

    @Test
    public void fortyEightFpsIsPlayedAtFortyEightHz() {
        List<Mode> modes = Arrays.asList(MODE_60, MODE_48, MODE_24);

        assertSame(MODE_48, mHelper.findCloserMode(modes, 48f, null));
    }

    @Test
    public void noModeForTheRate() {
        List<Mode> modes = Arrays.asList(MODE_50);

        assertNull(mHelper.findCloserMode(modes, 24f, null));
    }

    /**
     * Of the rates that show the frames as evenly, the one the display switches to seamlessly (e.g. HDMI QMS): 60 Hz for 30 fps
     */
    @Test
    public void aSeamlessModeOfTheSameCadenceGoesFirst() {
        mHelper.setDoubleRefreshRateEnabled(false);
        Mode mode30 = mode(8, 30f);
        Predicate<Mode> isSeamless = mode -> mode == MODE_60;

        assertSame(MODE_60, mHelper.findCloserMode(Arrays.asList(MODE_60, mode30), 30f, isSeamless));
    }

    /**
     * But not one that shows each frame fewer times: the double refresh rate goes first. 23.976 fps was played at 23.976 Hz, seamless
     * or the display's mode (e.g. kept from the video before), rather than 47.952 Hz.
     */
    @Test
    public void theDoubleRateIsntGivenUpForASeamlessModeShowingTheFramesFewerTimes() {
        Predicate<Mode> isSeamless = mode -> mode == MODE_60 || mode == MODE_24;

        assertSame(MODE_48, mHelper.findCloserMode(Arrays.asList(MODE_60, MODE_48, MODE_24), 24f, isSeamless));
        assertSame(MODE_47_952, mHelper.findCloserMode(Arrays.asList(MODE_60, MODE_47_952, MODE_23_976), 24_000f / 1_001f,
                mode -> mode == MODE_23_976));
    }

    /**
     * But not one that shows them less evenly: 3:2 pulldown at 60 Hz for 24 fps, or 24 Hz for 23.976 fps
     */
    @Test
    public void aSeamlessModeOfAWorseCadenceDoesntGoFirst() {
        mHelper.setDoubleRefreshRateEnabled(false);
        Predicate<Mode> isSeamless = mode -> mode == MODE_60 || mode == MODE_24;

        assertSame(MODE_24, mHelper.findCloserMode(Arrays.asList(MODE_60, MODE_24), 24f, isSeamless));
        assertSame(MODE_23_976, mHelper.findCloserMode(Arrays.asList(MODE_60, MODE_24, MODE_23_976), 24_000f / 1_001f, isSeamless));
    }

    /**
     * A display without an exact 24 Hz mode (only 23.976): 24 fps got no mode with the double rate, 60 Hz (3:2 pulldown) without it
     */
    @Test
    public void filmWithoutA24HzModeIsPlayedAtTheNtscRate() {
        List<Mode> modes = Arrays.asList(MODE_60, MODE_59_94, MODE_47_952, MODE_23_976);

        assertSame(MODE_47_952, mHelper.findCloserMode(modes, 24f, null));

        mHelper.setDoubleRefreshRateEnabled(false);

        assertSame(MODE_23_976, mHelper.findCloserMode(modes, 24f, null));
        // Not for the 60 Hz the display is in, which shows the frames less evenly
        assertSame(MODE_23_976, mHelper.findCloserMode(modes, 24f, mode -> mode == MODE_60));
        // An exact 24 Hz still goes first
        assertSame(MODE_24, mHelper.findCloserMode(Arrays.asList(MODE_60, MODE_23_976, MODE_24), 24f, null));
    }

    /**
     * An exact rate before a double one that isn't: with no 47.952 Hz mode, 23.976 fps was played at 48 Hz, a frame dropped each 42 s.
     * Seamless or the display's mode, 48 Hz doesn't go first either. Of the exact ones, the double rate still does.
     */
    @Test
    public void anExactRateGoesBeforeADoubleRateThatIsnt() {
        float ntscFilm = 24_000f / 1_001f;
        List<Mode> modes = Arrays.asList(MODE_60, MODE_48, MODE_24, MODE_23_976);

        assertSame(MODE_23_976, mHelper.findCloserMode(modes, ntscFilm, null));
        assertSame(MODE_23_976, mHelper.findCloserMode(modes, ntscFilm, mode -> mode == MODE_48));
        assertSame(MODE_47_952, mHelper.findCloserMode(Arrays.asList(MODE_48, MODE_47_952, MODE_23_976), ntscFilm, null));
        // 29.97 fps the same, with no 59.94 Hz mode
        Mode mode29 = mode(9, 30_000f / 1_001f);
        assertSame(mode29, mHelper.findCloserMode(Arrays.asList(MODE_60, mode29), 30_000f / 1_001f, null));
        // Neither exact: the double rate (47.952 Hz for 24 fps, no 48 or 24 Hz mode)
        assertSame(MODE_47_952, mHelper.findCloserMode(Arrays.asList(MODE_47_952, MODE_23_976), 24f, null));
    }

    /**
     * 30 and 60 fps on a display of NTSC rates only: a frame repeated each 33 or 17 s rather than none shown
     */
    @Test
    public void wholeRatesWithoutWholeModesArePlayedAtTheNtscRates() {
        List<Mode> modes = Arrays.asList(MODE_59_94, MODE_23_976);

        assertSame(MODE_59_94, mHelper.findCloserMode(modes, 30f, null));
        assertSame(MODE_59_94, mHelper.findCloserMode(modes, 60f, null));

        mHelper.setDoubleRefreshRateEnabled(false);

        assertSame(MODE_59_94, mHelper.findCloserMode(modes, 30f, null));
        assertSame(MODE_59_94, mHelper.findCloserMode(modes, 60f, null));
        // 59.94 Hz shows 29.97 fps evenly: before 30 Hz, which doesn't
        Mode mode30 = mode(9, 30f);
        assertSame(MODE_59_94, mHelper.findCloserMode(Arrays.asList(mode30, MODE_59_94), 30_000f / 1_001f, null));
    }

    @Test
    public void theRatesOffered() {
        assertEquals("23.976, 59.94, 60 Hz", DisplaySyncHelper.describeRates(Arrays.asList(MODE_60, MODE_23_976, MODE_59_94, MODE_60)));
        assertEquals("no modes", DisplaySyncHelper.describeRates(Arrays.asList()));
    }

    @Test
    public void cadenceError() {
        assertEquals(0, DisplaySyncHelper.getCadenceError(48f, 24f), 1e-6);
        assertEquals(0, DisplaySyncHelper.getCadenceError(24_000f / 1_001f, 24_000f / 1_001f), 1e-6);
        assertEquals(0.001f, DisplaySyncHelper.getCadenceError(24f, 24_000f / 1_001f), 1e-5);
        assertEquals(1 / 6f, DisplaySyncHelper.getCadenceError(60f, 24f), 1e-5); // 2.5 frames each: 3:2 pulldown
    }

    @Test
    public void sameRate() {
        assertTrue(UhdHelper.isSameRate(48_000f / 1_001f, DisplaySyncHelper.toRefreshRate(4794)));
        assertTrue(UhdHelper.isSameRate(59.94f, DisplaySyncHelper.toRefreshRate(5994)));
        assertFalse(UhdHelper.isSameRate(24f, DisplaySyncHelper.toRefreshRate(2397)));
        assertFalse(UhdHelper.isSameRate(48f, DisplaySyncHelper.toRefreshRate(4794)));
    }

    private static Mode mode(int id, float refreshRate) {
        return new Mode(id, 3840, 2160, refreshRate);
    }

    @Test
    public void ratesAreWrittenShort() {
        assertEquals("24", UhdHelper.formatRate(24f));
        assertEquals("24", UhdHelper.formatRate(23.999998f));
        assertEquals("23.976", UhdHelper.formatRate(24_000f / 1_001f));
        assertEquals("59.94", UhdHelper.formatRate(60_000f / 1_001f));
        assertEquals("120", UhdHelper.formatRate(120f));
        assertEquals("100", UhdHelper.formatRate(100f));
        assertEquals("0.5", UhdHelper.formatRate(0.5f));
        assertEquals("3840x2160@47.952", UhdHelper.toShortResolution(new Mode(1, 3840, 2160, 48_000f / 1_001f)));
    }
}
